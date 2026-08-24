package com.clancheck;

import com.clancheck.api.AiClient;
import com.clancheck.api.ImgBBApi;
import com.clancheck.config.ClanCheckConfig;
import com.clancheck.util.TooltipRectHolder;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ClanScanner {

    private static final int NEXT_PAGE_SLOT = 50;
    private static final int BATCH_SIZE = 20;

    /** Рамка тултипа — ровно 4px с каждой стороны, см. TooltipBackgroundRenderer.render. */
    private static final int TOOLTIP_FRAME = 4;
    /** Одинаковый запас вокруг рамки, чтобы кроп был симметричным. */
    private static final int CROP_MARGIN = 4;
    /** Сколько раз подряд страница может прийти той же, прежде чем считаем список законченным. */
    private static final int SAME_PAGE_LIMIT = 3;

    // Паттерны для парсинга создателя
    private static final List<Pattern> CREATOR_PATTERNS = List.of(
            Pattern.compile("Создатель:\\s*(\\S+)"),
            Pattern.compile("Creator:\\s*(\\S+)"),
            Pattern.compile("Владелец:\\s*(\\S+)"),
            Pattern.compile("Owner:\\s*(\\S+)")
    );

    private static volatile boolean running = false;
    private static volatile int sessionId = 0;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Set<String> checkedClans = new HashSet<>();

    /** Причина, по которой загрузки выключены; пока не null — в этом скане не пробуем. */
    private static volatile String uploadsOffReason = null;
    /** Сколько отказов подряд. Один отказ ничего не значит — бывает на конкретный файл. */
    private static volatile int uploadFailStreak = 0;
    private static final int MAX_UPLOAD_FAILS = 3;
    private static final String KEEPS_CROPS =
            "Кропы остаются в screenshots и пишутся в лог — аудитор проверит их без ссылок.";

    public static boolean isRunning() { return running; }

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
        String title = screen.getTitle().getString();
        if (!title.equals("Список кланов")) {
            sendMessage("§cЭто не меню кланов! Заголовок: §f" + title);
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
        checkedClans.clear();
        uploadsOffReason = null;   // новый скан — новая попытка, хостинг мог подняться
        uploadFailStreak = 0;

        int pruned = LogManager.pruneCrops(cfg.cropKeepDays);
        if (pruned > 0)
            sendMessage("§7Убрал " + pruned + " кропов старше " + cfg.cropKeepDays + " дней.");
        sendMessage("§aClanCheck запущен!");
        int mySession = ++sessionId;
        EXECUTOR.submit(() -> scanLoop(mySession));
    }

    public static void stop() {
        if (!running) return;
        running = false;
        sessionId++;
        sendMessage("§eClanCheck остановлен.");
    }

    private static void scanLoop(int mySession) {
        MinecraftClient client = MinecraftClient.getInstance();
        Set<String> prevPageKeys = null;
        int samePageCount = 0;

        while (running && sessionId == mySession) {
            if (!(client.currentScreen instanceof GenericContainerScreen screen)) {
                running = false;
                sendMessage("§eClanCheck остановлен: меню закрыто.");
                break;
            }

            List<ClanEntry> entries = extractClanEntries(screen);
            sendMessage("§7[DEBUG] Найдено кланов на странице: §f" + entries.size());

            if (entries.isEmpty()) {
                sendMessage("§e[DEBUG] Кланов не найдено, жду...");
                sleep(1000);
                continue;
            }

            Set<String> pageKeys = new LinkedHashSet<>();
            for (ClanEntry e : entries) pageKeys.add(e.clanName.toLowerCase());

            // Страница не сменилась после листания — список кончился. Даём серверу
            // несколько попыток, чтобы не спутать медленный ответ с концом списка.
            if (pageKeys.equals(prevPageKeys)) {
                if (++samePageCount >= SAME_PAGE_LIMIT) {
                    sendMessage("§aСписок кланов закончился — сканирование завершено.");
                    running = false;
                    break;
                }
                sendMessage("§7Страница не сменилась, жду... §8("
                        + samePageCount + "/" + SAME_PAGE_LIMIT + ")");
                sleep(1000);
                continue;
            }
            samePageCount = 0;
            prevPageKeys  = pageKeys;

            // Отбираем непроверенные. Помечаем не здесь, а после успешного ответа ИИ —
            // иначе упавший запрос навсегда съедает пачку.
            List<ClanEntry> toCheck = new ArrayList<>();
            Set<String> seenOnPage = new HashSet<>();
            for (ClanEntry e : entries) {
                String key = e.clanName.toLowerCase();
                if (checkedClans.contains(key)) continue;
                if (!seenOnPage.add(key)) continue;
                toCheck.add(e);
            }

            if (toCheck.isEmpty()) {
                sendMessage("§7Все кланы на этой странице уже проверены, листаю...");
            } else {
                // Пакетная проверка
                List<List<ClanEntry>> batches = partition(toCheck, BATCH_SIZE);

                for (List<ClanEntry> batch : batches) {
                    if (!running || sessionId != mySession) break;

                    List<String> names = batch.stream().map(e -> e.clanName).toList();
                    sendMessage("§7Отправляю §f" + names.size() + " §7кланов на проверку...");

                    List<AiClient.ViolationResult> violations;
                    try {
                        violations = AiClient.checkBatch(names);
                    } catch (AiClient.AiException ex) {
                        sendMessage("§cПроверка не удалась: §f" + ex.getMessage());
                        sendMessage("§7Пачка не помечена проверенной — вернусь к ней позже.");
                        sleep(2000);
                        continue;
                    }

                    // Ответ получен и разобран — только теперь пачка считается проверенной
                    for (ClanEntry e : batch) checkedClans.add(e.clanName.toLowerCase());

                    if (violations.isEmpty()) {
                        sendMessage("§a✔ Нарушений не найдено.");
                    } else {
                        sendMessage("§c[!] Нарушений: §f" + violations.size());
                    }

                    for (AiClient.ViolationResult viol : violations) {
                        if (!running || sessionId != mySession) break;

                        ClanEntry entry = resolveEntry(batch, viol.name);

                        if (entry == null) {
                            // Не смогли однозначно сопоставить ответ ИИ со слотом.
                            // Скринить наугад нельзя: попадёт чужой клан, а в логе
                            // будет стоять это название — именно так и появлялись
                            // записи «ник один, а на скрине другой клан».
                            sendMessage("§e  [?] §f" + viol.name
                                    + " §e— не нашёл этот клан в пачке однозначно, скрин не делаю");
                            LogManager.logViolation(viol.name, "неизвестен",
                                    "[слот не определён]", viol.reason, null);
                            continue;
                        }

                        String clanName  = entry.clanName;   // то, что реально висит в слоте
                        String creator   = entry.creator.isEmpty() ? "неизвестен" : entry.creator;
                        int    slotIndex = entry.slotIndex;

                        sendMessage("§c  [!] §f" + clanName + " §c(создатель: §f" + creator + "§c) — " + viol.reason);

                        String screenshotUrl = "[скриншот не загружен]";
                        String cropName = null;

                        if (slotIndex >= 0) {
                            // Вычисляем координаты слота (GUI-координаты, фолбэк для обрезки)
                            var accessor = (com.clancheck.mixin.HandledScreenAccessor) screen;
                            int col = slotIndex % 9;
                            int row = slotIndex / 9;

                            int slotX = accessor.getX() + 8 + col * 18 + 9;
                            int slotY = accessor.getY() + 18 + row * 18 + 9;

                            TooltipRectHolder.clear();
                            hoverSlot(client, screen, slotIndex);
                            sleep(450); // Костыльная задержка на рендер тултипа

                            Capture cap = takeScreenshot(client);
                            if (cap == null) {
                                sendMessage("§e  Скриншот не создан!");
                            } else {
                                // Режем строго по тултипу того кадра, что попал на скриншот
                                File cropped = cropScreenshot(cap.file(), cap.rect(), slotX, slotY);
                                cropName = cropped.getName();
                                screenshotUrl = cropped.getAbsolutePath();

                                // Если загрузки уже выключены — молчим и не тратим по запросу
                                // и по секунде на каждый из оставшихся кланов. Про причину
                                // сказали один раз, когда она появилась.
                                if (uploadsOffReason == null) {
                                    sendMessage("§7  Загружаю на ImgBB...");
                                    ImgBBApi.Result up = ImgBBApi.upload(cropped);

                                    if (up.ok()) {
                                        screenshotUrl = up.url();
                                        uploadFailStreak = 0;
                                        sendMessage("§a  Загружено: §f" + up.url());
                                    } else if (up.kind() == ImgBBApi.Result.Kind.BAD_KEY) {
                                        // Без годного ключа не заработает ни один файл.
                                        uploadsOffReason = up.reason();
                                        sendMessage("§c  ImgBB: §f" + up.reason());
                                        sendMessage("§7  Загрузки выключены до конца скана. " + KEEPS_CROPS);
                                    } else {
                                        // Отказ бывает и на один конкретный файл: ImgBB так
                                        // отвечает на картинку из своего чёрного списка, а
                                        // соседние грузит как ни в чём не бывало. Поэтому
                                        // сдаёмся только на серии подряд.
                                        uploadFailStreak++;
                                        sendMessage("§e  ImgBB не принял: §f" + up.reason());
                                        if (uploadFailStreak >= MAX_UPLOAD_FAILS) {
                                            uploadsOffReason = up.reason();
                                            sendMessage("§c  " + MAX_UPLOAD_FAILS + " отказа подряд — "
                                                    + "дальше в этом скане не пробую. " + KEEPS_CROPS);
                                        }
                                    }
                                }
                                // Локальный кроп не удаляем: ссылки на хостинге
                                // умирают, и тогда сверять запись будет нечем.
                            }
                        }

                        LogManager.logViolation(clanName, creator, screenshotUrl, viol.reason, cropName);
                        sendMessage("§7  Записано в лог.");
                    }
                }
            }

            if (!running || sessionId != mySession) break;

            sendMessage("§7Переход на следующую страницу...");
            clickSlot(client, screen, NEXT_PAGE_SLOT);
            sleep(1000);
        }
    }

    // ── Обрезка скриншота ────────────────────────────────────────────────────

    private static File cropScreenshot(File original, TooltipRectHolder.TooltipRect rect,
                                       int slotX, int slotY) {
        try {
            BufferedImage img = ImageIO.read(original);
            if (img == null) {
                sendMessage("§e  PNG не читается — залит полный кадр.");
                return original;
            }
            int width  = img.getWidth();
            int height = img.getHeight();

            // Точный множитель GUI→пиксели. Производный (width / getScaledWidth())
            // занижен, потому что getScaledWidth() округляется вверх, и срезает правый край.
            double scale = MinecraftClient.getInstance().getWindow().getScaleFactor();

            int startX;
            int startY;
            int cropW;
            int cropH;

            if (rect != null && rect.width > 0 && rect.height > 0) {
                // Одинаковый отступ со всех сторон: рамка тултипа + запас
                int pad = TOOLTIP_FRAME + CROP_MARGIN;
                startX = (int) Math.floor((rect.x - pad) * scale);
                startY = (int) Math.floor((rect.y - pad) * scale);
                cropW  = (int) Math.ceil((rect.x + rect.width  + pad) * scale) - startX;
                cropH  = (int) Math.ceil((rect.y + rect.height + pad) * scale) - startY;
            } else {
                // Фолбэк: крупный кроп вокруг слота, если тултип не отрисовался
                sendMessage("§e  Тултип не отрисовался — режу приблизительно по слоту.");
                startX = (int) (slotX * scale) - 70;
                startY = (int) (slotY * scale) - 400;
                cropW = 520;
                cropH = 620;
            }

            if (startX < 0) { cropW += startX; startX = 0; }
            if (startY < 0) { cropH += startY; startY = 0; }
            if (startX + cropW > width)  cropW = width  - startX;
            if (startY + cropH > height) cropH = height - startY;

            if (cropW <= 0 || cropH <= 0) {
                sendMessage("§e  Кроп вышел за пределы кадра — залит полный кадр.");
                return original;
            }

            // Копия, а не getSubimage(): тот отдаёт view на растр оригинала со смещением
            int type = img.getType() == BufferedImage.TYPE_CUSTOM
                    ? BufferedImage.TYPE_INT_RGB
                    : img.getType();
            BufferedImage cropped = new BufferedImage(cropW, cropH, type);
            Graphics2D g = cropped.createGraphics();
            g.drawImage(img, 0, 0, cropW, cropH,
                    startX, startY, startX + cropW, startY + cropH, null);
            g.dispose();

            File croppedFile = new File(original.getParent(), "cropped_" + original.getName());
            ImageIO.write(cropped, "png", croppedFile);

            original.delete();
            return croppedFile;
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка обрезки: " + e.getMessage());
            sendMessage("§e  Ошибка обрезки — залит полный кадр: §f" + e.getMessage());
            return original;
        }
    }

    // ── Извлечение кланов ────────────────────────────────────────────────────

    private static List<ClanEntry> extractClanEntries(GenericContainerScreen screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        CompletableFuture<List<ClanEntry>> future = new CompletableFuture<>();
        // Читаем слоты на клиентском потоке — NBT/ItemStack не потокобезопасны
        client.execute(() -> {
            try {
                future.complete(extractClanEntriesOnClient(screen));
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

    private static List<ClanEntry> extractClanEntriesOnClient(GenericContainerScreen screen) {
        List<ClanEntry> result = new ArrayList<>();
        GenericContainerScreenHandler handler = screen.getScreenHandler();
        int containerSlots = handler.getRows() * 9;

        for (int i = 0; i < containerSlots; i++) {
            Slot slot = handler.slots.get(i);
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || stack.getItem() != Items.PLAYER_HEAD) continue;

            String displayName = stack.hasCustomName() ? stack.getName().getString() : null;
            List<String> lore  = getLore(stack);

            String clanName = parseClanName(displayName);
            String creator  = parseCreator(lore, displayName);

            if (clanName != null && !clanName.isEmpty()) {
                if (creator == null || creator.isEmpty()) {
                    creator = "неизвестен";
                }
                result.add(new ClanEntry(clanName, creator, i));
            }
        }
        return result;
    }

    private static String parseClanName(String displayName) {
        if (displayName == null || displayName.isBlank()) return null;
        int pipeIdx = displayName.indexOf('|');
        String name = (pipeIdx > 0) ? displayName.substring(0, pipeIdx).trim() : displayName.trim();
        return name.isEmpty() ? null : name;
    }

    private static String parseCreator(List<String> lore, String displayName) {
        for (String line : lore) {
            for (Pattern p : CREATOR_PATTERNS) {
                Matcher m = p.matcher(line);
                if (m.find()) return m.group(1).trim();
            }
        }
        if (displayName != null) {
            for (Pattern p : CREATOR_PATTERNS) {
                Matcher m = p.matcher(displayName);
                if (m.find()) return m.group(1).trim();
            }
        }
        return null;
    }

    private static List<String> getLore(ItemStack stack) {
        List<String> lines = new ArrayList<>();
        NbtCompound nbt = stack.getNbt();
        if (nbt == null) return lines;

        if (nbt.contains("display")) {
            NbtCompound display = nbt.getCompound("display");
            if (display.contains("Lore")) {
                NbtList loreNbt = display.getList("Lore", 8);
                for (int i = 0; i < loreNbt.size(); i++) {
                    String raw = loreNbt.getString(i);
                    try {
                        Text text = Text.Serializer.fromJson(raw);
                        if (text != null) {
                            lines.add(text.getString());
                            continue;
                        }
                    } catch (Exception ignored) {}
                    lines.add(raw.replace("\"", "").trim());
                }
            }
        }

        if (nbt.contains("PublicBukkitValues")) {
            NbtCompound pbv = nbt.getCompound("PublicBukkitValues");
            for (String key : pbv.getKeys()) {
                String val = pbv.getString(key);
                if (!val.isEmpty()) lines.add(key + ": " + val);
            }
        }

        return lines;
    }

    // ── Hover курсора на слот ────────────────────────────────────────────────

    private static void hoverSlot(MinecraftClient client, GenericContainerScreen screen, int slotIndex) {
        client.execute(() -> {
            try {
                var accessor = (com.clancheck.mixin.HandledScreenAccessor) screen;
                int guiX = accessor.getX();
                int guiY = accessor.getY();

                int col = slotIndex % 9;
                int row = slotIndex / 9;
                int slotScreenX = guiX + 8  + col * 18 + 9;
                int slotScreenY = guiY + 18 + row * 18 + 9;

                double scale  = client.getWindow().getScaleFactor();
                long   handle = client.getWindow().getHandle();
                org.lwjgl.glfw.GLFW.glfwSetCursorPos(handle, slotScreenX * scale, slotScreenY * scale);
            } catch (Exception e) {
                System.err.println("[ClanCheck] Hover ошибка: " + e.getMessage());
            }
        });
    }

    // ── Скриншот ─────────────────────────────────────────────────────────────

    /** Кадр и прямоугольник тултипа, снятые в одном и том же тике. */
    private record Capture(File file, TooltipRectHolder.TooltipRect rect) {}

    private static Capture takeScreenshot(MinecraftClient client) {
        // Пишем сразу в свою папку, а не в screenshots: и полный кадр, и кроп рядом
        // с ним — тогда обычные скриншоты игрока остаются нетронутыми. Кроп ложится
        // туда же, потому что берёт папку у оригинала.
        File dir = LogManager.getCropDir().toFile();
        File target = new File(dir, "clancheck-" + System.currentTimeMillis() + ".png");

        // Значение может быть null (тултип не отрисовался) — потому холдер, а не сам rect
        CompletableFuture<Optional<TooltipRectHolder.TooltipRect>> done = new CompletableFuture<>();

        // Пишем PNG сами и синхронно. ScreenshotRecorder.saveScreenshot отдаёт запись
        // на IO-воркер, из-за чего файл успевает появиться пустым до конца записи,
        // и ImageIO читает обрезок. Рект снимаем здесь же — он относится к этому кадру.
        client.execute(() -> {
            try (NativeImage image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
                Optional<TooltipRectHolder.TooltipRect> rect =
                        Optional.ofNullable(TooltipRectHolder.getLastRect());
                image.writeTo(target);
                done.complete(rect);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });

        try {
            return new Capture(target, done.get(5, TimeUnit.SECONDS).orElse(null));
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка скриншота: " + e.getMessage());
            target.delete();
            return null;
        }
    }

    // ── Клик по слоту ────────────────────────────────────────────────────────

    private static void clickSlot(MinecraftClient client, GenericContainerScreen screen, int slot) {
        client.execute(() -> {
            GenericContainerScreenHandler handler = screen.getScreenHandler();
            if (slot < handler.slots.size()) {
                client.interactionManager.clickSlot(
                        handler.syncId, slot, 0,
                        net.minecraft.screen.slot.SlotActionType.PICKUP,
                        client.player);
            }
        });
    }

    // ── Утилиты ──────────────────────────────────────────────────────────────

    private static <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size)
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        return parts;
    }

    private static void sendMessage(String msg) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.player != null)
                client.player.sendMessage(Text.literal(msg), false);
        });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    /**
     * Ищет слот, о котором говорит ИИ. Возвращает null, если однозначного
     * ответа нет — и это нормальный исход, а не повод угадать.
     *
     * <p>Раньше здесь был фази-матч по подстроке с выбором «ближайшего по длине».
     * Он всегда что-то возвращал: на ответ ИИ «2» подходили все кланы, где есть
     * двойка, и мод шёл наводиться на случайный из них. Скрин получался чужого
     * клана, а в лог писалось название из ответа ИИ — ровно та ошибка, из-за
     * которой логу нельзя было верить.
     */
    private static ClanEntry resolveEntry(List<ClanEntry> batch, String aiName) {
        if (aiName == null || aiName.isBlank()) return null;

        for (ClanEntry e : batch) {
            if (e.clanName.equalsIgnoreCase(aiName)) return e;
        }
        // ИИ любит терять регистр, пробелы и подчёркивания. Такое совпадение
        // принимаем, но только если кандидат ровно один.
        ClanEntry only = onlyMatch(batch, e -> squash(e.clanName).equals(squash(aiName)));
        if (only != null) return only;
        // Подстрока — последняя попытка и тоже лишь при единственном кандидате.
        String needle = squash(aiName);
        return onlyMatch(batch, e -> {
            String hay = squash(e.clanName);
            return !needle.isEmpty() && !hay.isEmpty()
                    && (hay.contains(needle) || needle.contains(hay));
        });
    }

    private static ClanEntry onlyMatch(List<ClanEntry> batch, java.util.function.Predicate<ClanEntry> p) {
        ClanEntry found = null;
        for (ClanEntry e : batch) {
            if (!p.test(e)) continue;
            if (found != null) return null;   // неоднозначно
            found = e;
        }
        return found;
    }

    /** Название -> вид без регистра и без разделителей, для сравнения. */
    private static String squash(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toLowerCase().toCharArray()) {
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    public static class ClanEntry {
        public final String clanName;
        public final String creator;
        public final int    slotIndex;

        ClanEntry(String clanName, String creator, int slotIndex) {
            this.clanName  = clanName;
            this.creator   = creator;
            this.slotIndex = slotIndex;
        }
    }
}