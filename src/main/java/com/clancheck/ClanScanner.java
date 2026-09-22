package com.clancheck;

import com.clancheck.api.AiClient;
import com.clancheck.api.ImgBBApi;
import com.clancheck.config.ClanCheckConfig;
import com.clancheck.mixin.HandledScreenAccessor;
import com.clancheck.scanner.ClanEntry;
import com.clancheck.scanner.ClanItemParser;
import com.clancheck.scanner.ScreenNavigator;
import com.clancheck.scanner.ScreenshotService;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;

import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Главный контроллер сканирования кланов.
 * Управляет жизненным циклом сессии, координацией проверок, статистикой и асинхронными очередями.
 */
public class ClanScanner {

    private static final int SAME_PAGE_LIMIT = 2;
    private static final long PAGE_CHANGE_TIMEOUT_MS = 5000;
    private static final long TOOLTIP_TIMEOUT_MS = 2000;
    private static final long FIRST_PAGE_WAIT_MS = 5000;
    private static final long UPLOAD_DRAIN_MS = 30_000;
    private static final int MAX_AI_FAILS = 5;
    private static final int MAX_UPLOAD_FAILS = 3;

    private static final String KEEPS_CROPS =
            "Кропы остаются в папке логов и пишутся в лог — аудитор проверит их без ссылок.";

    private static volatile boolean running = false;
    private static volatile int sessionId = 0;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ClanCheck-Scan");
        t.setDaemon(true);
        return t;
    });

    /** Отдельный поток для загрузки скриншотов: скан не блокируется на время сетевого запроса. */
    private static final ExecutorService UPLOAD_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ClanCheck-Upload");
        t.setDaemon(true);
        return t;
    });

    private static final AtomicInteger pendingUploads = new AtomicInteger();
    private static volatile String uploadsOffReason = null;
    private static volatile int uploadFailStreak = 0;

    /** Проверенные в рамках текущего скана названия кланов. */
    private static final Set<String> checkedThisScan = ConcurrentHashMap.newKeySet();

    // ── Прогресс для HUD ─────────────────────────────────────────────────────
    private static volatile String status = "";
    private static volatile int pagesScanned = 0;
    private static volatile int clansChecked = 0;
    private static volatile int violationsFound = 0;
    private static volatile long scanStartMs = 0;
    private static final Set<Integer> violatorSlots = ConcurrentHashMap.newKeySet();

    public static boolean isRunning() { return running; }
    public static String getStatus() { return status; }
    public static int getPagesScanned() { return pagesScanned; }
    public static int getClansChecked() { return clansChecked; }
    public static int getViolationsFound() { return violationsFound; }
    public static long getScanStartMs() { return scanStartMs; }
    public static boolean isViolatorSlot(int slotIndex) { return violatorSlots.contains(slotIndex); }

    public static void toggle() {
        if (running) stop(); else start();
    }

    public static void start() {
        if (running) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
            sendMessage("§cОткрой меню «Список кланов» перед запуском!");
            return;
        }
        if (!ScreenNavigator.isClanMenu(screen)) {
            sendMessage("§cЭто не меню кланов! Заголовок: §f" + screen.getTitle().getString());
            return;
        }

        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        if (cfg.aiProvider == null || cfg.aiProvider.isBlank()) {
            sendMessage("§cAI провайдер не настроен! §7/clancheck setprovider ...");
            return;
        }
        if (!cfg.aiProvider.equalsIgnoreCase("ollama")
                && (cfg.aiApiKey == null || cfg.aiApiKey.isBlank())) {
            sendMessage("§cAI ключ не задан! §7/clancheck setprovider §f" + cfg.aiProvider + " §7<ключ>");
            return;
        }

        running = true;
        uploadsOffReason = null;
        uploadFailStreak = 0;
        checkedThisScan.clear();
        violatorSlots.clear();
        pagesScanned = 0;
        clansChecked = 0;
        violationsFound = 0;
        scanStartMs = System.currentTimeMillis();
        status = "Запуск...";

        int pruned = LogManager.pruneCrops(cfg.cropKeepDays);
        if (pruned > 0)
            sendMessage("§7Убрал " + pruned + " кропов старше " + cfg.cropKeepDays + " дней.");

        Path logFile = LogManager.startNewLog();
        if (logFile != null)
            sendMessage("§7Лог скана: §f" + logFile.getFileName());

        List<String> imgbbKeys = cfg.getImgbbKeys();
        if (imgbbKeys.isEmpty()) {
            sendMessage("§eВнимание: ключи ImgBB не заданы (/clancheck addkey imgbb <ключ>), скриншоты будут сохраняться только локально.");
        }

        ScanCache.load();
        int prunedCache = ScanCache.pruneOlderThanDays(cfg.cacheKeepDays);
        if (prunedCache > 0)
            sendMessage("§7Убрал " + prunedCache + " старых записей кэша.");
        if (cfg.useCache && ScanCache.size() > 0)
            sendMessage("§7Кэш: §f" + ScanCache.size() + " §7кланов — повторные не пойдут в ИИ.");

        sendMessage("§aClanCheck запущен!");
        ChatUtil.toast("ClanCheck", "Сканирование запущено");
        int mySession = ++sessionId;
        EXECUTOR.submit(() -> scanLoop(mySession));
    }

    public static void stop() {
        if (!running) return;
        running = false;
        sessionId++;
        status = "Остановлен";
        sendMessage("§eClanCheck остановлен.");

        if (scanStartMs > 0) {
            long elapsed = Math.max(1, System.currentTimeMillis() - scanStartMs) / 1000;
            String summary = "Успел проверить: §f" + clansChecked + " §7кланов, нарушений: §f"
                    + violationsFound + " §7за §f" + elapsed / 60 + ":" + String.format("%02d", elapsed % 60);
            sendMessage("§7" + summary);
            LogManager.logSummary("Скан остановлен вручную — кланов: " + clansChecked
                    + ", нарушений: " + violationsFound);
        }
    }

    // ── Основной цикл ────────────────────────────────────────────────────────

    private static void scanLoop(int mySession) {
        MinecraftClient client = MinecraftClient.getInstance();
        int cacheHits = 0;

        try {
            List<ClanEntry> entries = waitForFirstPage(client, mySession);
            if (entries == null) return;

            while (running && sessionId == mySession) {
                if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
                    running = false;
                    sendMessage("§eClanCheck остановлен: меню закрыто.");
                    return;
                }

                debug("Найдено кланов на странице: " + entries.size());
                pagesScanned++;
                cacheHits += processPage(client, screen, entries, mySession);

                if (!running || sessionId != mySession) return;

                entries = flipToNextPage(client, screen, entries, mySession);
                if (entries == null) return;
            }
        } finally {
            finishScan(cacheHits, mySession);
        }
    }

    private static List<ClanEntry> waitForFirstPage(MinecraftClient client, int mySession) {
        if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
            running = false;
            sendMessage("§eClanCheck остановлен: меню закрыто.");
            return null;
        }
        status = "Жду первую страницу...";
        List<ClanEntry> entries = waitForSettledEntries(client, screen, mySession, null, FIRST_PAGE_WAIT_MS);
        if (entries == null || entries.isEmpty()) {
            running = false;
            sendMessage("§cКланов в меню не нашлось — останавливаюсь.");
            return null;
        }
        return entries;
    }

    private static List<ClanEntry> flipToNextPage(MinecraftClient client, GenericContainerScreen screen,
                                                  List<ClanEntry> current, int mySession) {
        Set<String> oldKeys = pageKeys(current);

        for (int attempt = 1; attempt <= SAME_PAGE_LIMIT; attempt++) {
            if (!running || sessionId != mySession) return null;
            if (!(client.currentScreen instanceof GenericContainerScreen)) {
                running = false;
                sendMessage("§eClanCheck остановлен: меню закрыто.");
                return null;
            }

            int nextSlot = ScreenNavigator.findNextPageSlot(client, screen);
            if (nextSlot == -1) {
                sendMessage("§aСписок кланов закончился — сканирование завершено.");
                running = false;
                return null;
            }

            status = "Листаю страницу...";
            ScreenNavigator.clickSlot(client, screen, nextSlot);

            List<ClanEntry> next = waitForSettledEntries(client, screen, mySession, oldKeys, PAGE_CHANGE_TIMEOUT_MS);
            if (next != null && !next.isEmpty() && !pageKeys(next).equals(oldKeys)) {
                violatorSlots.clear();
                return next;
            }
            debug("Страница не сменилась (" + attempt + "/" + SAME_PAGE_LIMIT + ")");
        }

        sendMessage("§aСписок кланов закончился — сканирование завершено.");
        running = false;
        return null;
    }

    private static List<ClanEntry> waitForSettledEntries(MinecraftClient client, GenericContainerScreen screen, int mySession, Set<String> oldKeys, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean startedChanging = (oldKeys == null);
        Set<String> lastKeys = null;
        int stableCount = 0;

        while (System.currentTimeMillis() < deadline && running && sessionId == mySession) {
            if (!(client.currentScreen instanceof GenericContainerScreen s)) {
                return null;
            }
            List<ClanEntry> current = extractClanEntriesSafely(client, s);
            Set<String> currentKeys = pageKeys(current);

            if (!startedChanging) {
                if (!current.isEmpty() && !currentKeys.equals(oldKeys)) {
                    startedChanging = true;
                    lastKeys = currentKeys;
                    stableCount = 0;
                }
            } else {
                if (!current.isEmpty()) {
                    if (currentKeys.equals(lastKeys)) {
                        stableCount++;
                        if (stableCount >= 3) { // ~450ms стабильности
                            return current;
                        }
                    } else {
                        stableCount = 0;
                        lastKeys = currentKeys;
                    }
                }
            }
            sleep(150);
        }
        return extractClanEntriesSafely(client, screen);
    }

    // ── Обработка страницы ───────────────────────────────────────────────────

    private static int processPage(MinecraftClient client, GenericContainerScreen screen,
                                   List<ClanEntry> entries, int mySession) {
        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        int cacheHits = 0;

        List<ClanEntry> toCheck = new ArrayList<>();
        Set<String> seenOnPage = new HashSet<>();
        for (ClanEntry e : entries) {
            String key = e.clanName().toLowerCase();
            if (checkedThisScan.contains(key) || !seenOnPage.add(key)) continue;

            if (cfg.useCache) {
                ScanCache.CachedEntry cached = ScanCache.get(key);
                if (cached != null) {
                    cacheHits++;
                    clansChecked++;
                    checkedThisScan.add(key);
                    if (cached.violation()) {
                        handleViolation(client, screen, e, cached.reason(), "кэш");
                    }
                    continue;
                }
            }

            if (ScanCache.quickCheck(e.clanName()) == ScanCache.LocalVerdict.VIOLATION) {
                String reason = ScanCache.localReason(e.clanName());
                if (cfg.useCache) ScanCache.put(e.clanName(), true, reason);
                checkedThisScan.add(key);
                clansChecked++;
                handleViolation(client, screen, e, reason, "локальный фильтр");
                continue;
            }

            toCheck.add(e);
        }

        if (toCheck.isEmpty()) {
            sendMessage("§7Все кланы на этой странице уже проверены.");
            return cacheHits;
        }

        int batchSize = Math.max(1, cfg.batchSize);
        List<List<ClanEntry>> batches = partition(toCheck, batchSize);
        int aiFails = 0;

        for (int b = 0; b < batches.size(); b++) {
            if (!running || sessionId != mySession) break;
            List<ClanEntry> batch = batches.get(b);

            List<String> names = batch.stream().map(ClanEntry::clanName).toList();
            status = "ИИ: пачка " + (b + 1) + "/" + batches.size();
            sendMessage("§7Отправляю §f" + names.size() + " §7кланов на проверку...");

            List<AiClient.ViolationResult> violations;
            try {
                violations = AiClient.checkBatch(names);
            } catch (AiClient.AiException ex) {
                aiFails++;
                sendMessage("§cПроверка не удалась: §f" + ex.getMessage());
                if (aiFails >= MAX_AI_FAILS) {
                    sendMessage("§c" + MAX_AI_FAILS + " неудач подряд — останавливаю скан.");
                    running = false;
                    return cacheHits;
                }
                sendMessage("§7Пачка не помечена проверенной — вернусь к ней позже.");
                sleep(2000);
                continue;
            }
            aiFails = 0;

            for (int i = 0; i < batch.size(); i++) {
                ClanEntry e = batch.get(i);
                clansChecked++;
                checkedThisScan.add(e.clanName().toLowerCase());
                AiClient.ViolationResult mine = violationFor(violations, i, e.clanName());
                if (cfg.useCache)
                    ScanCache.put(e.clanName(), mine != null, mine != null ? mine.reason() : null);
            }

            if (violations.isEmpty()) {
                sendMessage("§a✔ Нарушений не найдено.");
            } else {
                violationsFound += violations.size();
                sendMessage("§c[!] Нарушений: §f" + violations.size());
            }

            for (AiClient.ViolationResult viol : violations) {
                if (!running || sessionId != mySession) break;

                ClanEntry entry = resolveEntry(batch, viol);

                if (entry == null) {
                    sendMessage("§e  [?] §f" + viol.name()
                            + " §e— не нашёл этот клан в пачке однозначно, скрин не делаю");
                    LogManager.logViolation(viol.name(), "неизвестен",
                            "[слот не определён]", viol.reason(), null);
                    continue;
                }

                handleViolation(client, screen, entry, viol.reason(), "ИИ");
            }

            if (cfg.useCache) ScanCache.saveIfDirty();
        }
        return cacheHits;
    }

    // ── Обработка нарушения ──────────────────────────────────────────────────

    private static void handleViolation(MinecraftClient client, GenericContainerScreen screen,
                                        ClanEntry entry, String reason, String source) {
        String clanName  = entry.clanName();
        String creator   = entry.creator().isEmpty() ? "неизвестен" : entry.creator();
        int    slotIndex = entry.slotIndex();

        sendMessage("§c  [!] §f" + clanName + " §c(создатель: §f" + creator + "§c) — " + reason
                + " §8[" + source + "]");
        ChatUtil.toast("Нарушение: " + clanName, reason);

        if (slotIndex >= 0) violatorSlots.add(slotIndex);

        String screenshotRef = "[скриншот не создан]";
        String cropName = null;
        String marker = null;

        if (slotIndex >= 0) {
            status = "Скриншот: " + clanName;
            ScreenNavigator.hoverSlot(client, screen, slotIndex);
            long tooltipTimeout = ScreenNavigator.isWindowIconified()
                    ? TOOLTIP_TIMEOUT_MS * 2 : TOOLTIP_TIMEOUT_MS;
            ScreenshotService.waitForTooltip(client, screen, slotIndex, tooltipTimeout);

            ScreenshotService.Capture cap = ScreenshotService.takeScreenshot(client);
            if (cap == null) {
                sendMessage("§e  Скриншот не создан!");
            } else {
                try {
                    int slotX = ScreenNavigator.getSlotCenterX(screen, slotIndex);
                    int slotY = ScreenNavigator.getSlotCenterY(screen, slotIndex);
                    File cropped = ScreenshotService.saveCrop(cap, slotX, slotY, LogManager.getCropDir().toFile());
                    if (cropped != null) {
                        cropName = cropped.getName();
                        if (uploadsOffReason == null) {
                            marker = LogManager.newPendingMarker();
                            screenshotRef = marker;
                        } else {
                            screenshotRef = cropped.getAbsolutePath();
                        }
                    }
                } finally {
                    cap.image().close();
                }
            }
        }

        LogManager.logViolation(clanName, creator, screenshotRef, reason, cropName);

        if (marker != null) {
            final String m = marker;
            final File cropFile = new File(LogManager.getCropDir().toFile(), cropName);
            final String clan = clanName;
            pendingUploads.incrementAndGet();
            UPLOAD_EXECUTOR.submit(() -> {
                try {
                    doUpload(m, cropFile, clan);
                } finally {
                    pendingUploads.decrementAndGet();
                }
            });
        }

        sendMessage("§7  Записано в лог.");
    }

    private static void doUpload(String marker, File crop, String clanName) {
        if (uploadsOffReason != null) {
            LogManager.resolveMarker(marker, "[не загружено: " + uploadsOffReason + "]");
            return;
        }
        sendMessage("§7  Загружаю на ImgBB: §f" + clanName);
        ImgBBApi.Result up = ImgBBApi.upload(crop);

        if (up.ok()) {
            uploadFailStreak = 0;
            LogManager.resolveMarker(marker, up.url());
            sendMessage("§a  [ImgBB] §f" + clanName + "§a: " + up.url());
        } else if (up.kind() == ImgBBApi.Result.Kind.BAD_KEY) {
            uploadsOffReason = up.reason();
            LogManager.resolveMarker(marker, "[не загружено: ключ ImgBB]");
            sendMessage("§c  ImgBB: §f" + up.reason());
            sendMessage("§7  Загрузки выключены до конца скана. " + KEEPS_CROPS);
        } else {
            uploadFailStreak++;
            LogManager.resolveMarker(marker, "[не загружено: ImgBB отказал]");
            sendMessage("§e  ImgBB не принял: §f" + up.reason());
            if (uploadFailStreak >= MAX_UPLOAD_FAILS) {
                uploadsOffReason = up.reason();
                sendMessage("§c  " + MAX_UPLOAD_FAILS + " отказа подряд — "
                        + "дальше в этом скане не пробую. " + KEEPS_CROPS);
            }
        }
    }

    private static void finishScan(int cacheHits, int mySession) {
        if (sessionId != mySession) return;

        running = false;
        status = "Завершён";

        if (pendingUploads.get() > 0) {
            status = "Жду загрузки ImgBB (" + pendingUploads.get() + ")...";
            sendMessage("§7Жду завершения загрузок ImgBB...");
            try {
                CompletableFuture<Void> drain = new CompletableFuture<>();
                UPLOAD_EXECUTOR.submit(() -> drain.complete(null));
                drain.get(UPLOAD_DRAIN_MS, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                sendMessage("§eЧасть загрузок не дождалась ответа — ссылки допишутся позже, "
                        + "либо останутся локальные пути.");
            }
        }

        if (ClanCheckConfig.getInstance().useCache) ScanCache.saveIfDirty();

        long elapsed = Math.max(1, System.currentTimeMillis() - scanStartMs) / 1000;
        String time = elapsed / 60 + ":" + String.format("%02d", elapsed % 60);
        String summary = "Скан завершён за " + time
                + " — страниц: " + pagesScanned
                + ", кланов: " + clansChecked
                + " (из кэша: " + cacheHits + ")"
                + ", нарушений: " + violationsFound;
        sendMessage("§a" + summary);
        LogManager.logSummary(summary);
        ChatUtil.toast("ClanCheck завершён",
                "Кланов: " + clansChecked + ", нарушений: " + violationsFound);
        status = "";
    }

    private static List<ClanEntry> extractClanEntriesSafely(MinecraftClient client, GenericContainerScreen screen) {
        CompletableFuture<List<ClanEntry>> future = new CompletableFuture<>();
        client.execute(() -> {
            try {
                future.complete(ClanItemParser.extractClanEntries(screen));
            } catch (Exception e) {
                future.complete(List.of());
            }
        });
        try {
            return future.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Таймаут чтения контейнера: " + e.getMessage());
            return List.of();
        }
    }

    private static AiClient.ViolationResult violationFor(List<AiClient.ViolationResult> violations,
                                                         int index, String clanName) {
        // Приоритет 1: точное совпадение по названию клана
        for (AiClient.ViolationResult v : violations) {
            if (v.name() != null && v.name().equalsIgnoreCase(clanName)) return v;
        }
        // Приоритет 2: нормализованное (squash) совпадение
        String sClan = squash(clanName);
        for (AiClient.ViolationResult v : violations) {
            if (v.name() != null && squash(v.name()).equals(sClan)) return v;
        }
        // Приоритет 3: совпадение по индексу (только если имя не противоречит)
        for (AiClient.ViolationResult v : violations) {
            if (v.index() == index) {
                if (v.name() == null || v.name().isBlank() || squash(v.name()).equals(sClan)) {
                    return v;
                }
            }
        }
        return null;
    }

    private static ClanEntry resolveEntry(List<ClanEntry> batch, AiClient.ViolationResult viol) {
        if (viol == null) return null;

        // Приоритет 1: точное совпадение имени клана
        if (viol.name() != null && !viol.name().isBlank()) {
            for (ClanEntry e : batch) {
                if (e.clanName().equalsIgnoreCase(viol.name())) return e;
            }

            // Приоритет 2: нормализованное совпадение (без цвета, регистра, символов)
            ClanEntry only = onlyMatch(batch, e -> squash(e.clanName()).equals(squash(viol.name())));
            if (only != null) return only;
        }

        // Приоритет 3: совпадение по индексу только если имя клана совместимо
        if (viol.index() >= 0 && viol.index() < batch.size()) {
            ClanEntry byIndex = batch.get(viol.index());
            if (viol.name() == null || viol.name().isBlank()
                    || squash(byIndex.clanName()).contains(squash(viol.name()))
                    || squash(viol.name()).contains(squash(byIndex.clanName()))) {
                return byIndex;
            }
        }

        // Приоритет 4: частичное совпадение подстроки
        if (viol.name() != null && !viol.name().isBlank()) {
            String needle = squash(viol.name());
            return onlyMatch(batch, e -> {
                String hay = squash(e.clanName());
                return !needle.isEmpty() && !hay.isEmpty()
                        && (hay.contains(needle) || needle.contains(hay));
            });
        }

        return null;
    }

    private static ClanEntry onlyMatch(List<ClanEntry> batch, java.util.function.Predicate<ClanEntry> p) {
        ClanEntry found = null;
        for (ClanEntry e : batch) {
            if (!p.test(e)) continue;
            if (found != null) return null;
            found = e;
        }
        return found;
    }

    private static String squash(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toLowerCase().toCharArray()) {
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    private static Set<String> pageKeys(List<ClanEntry> entries) {
        Set<String> keys = new LinkedHashSet<>();
        for (ClanEntry e : entries) keys.add(e.clanName().toLowerCase());
        return keys;
    }

    private static <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size)
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        return parts;
    }

    static void sendMessage(String msg) {
        ChatUtil.send(msg);
    }

    private static void debug(String msg) {
        ChatUtil.debug(msg);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
