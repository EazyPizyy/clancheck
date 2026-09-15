package com.clancheck;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class LogManager {

    private static final Path LOG_DIR = FabricLoader.getInstance()
            .getGameDir().resolve("clancheck-logs");
    /**
     * Кропы держим своей папкой, а не в screenshots: там они мешают — их сотни
     * за скан, и обычные скриншоты в этой куче не найти. Здесь же они лежат
     * рядом с логом, который на них ссылается.
     */
    private static final Path CROP_DIR = LOG_DIR.resolve("crops");
    private static final DateTimeFormatter FILE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter SESSION_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final DateTimeFormatter LINE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Файл текущего скана; каждый запуск скана создаёт свой. */
    private static Path currentFile;

    /**
     * Начинает новый файл лога под очередной скан. Имя — с точностью до
     * секунды, поэтому сканы один за другим не смешиваются: все записи,
     * сводка и отложенные ссылки ImgBB попадают в файл своего скана.
     */
    public static synchronized Path startNewLog() {
        try {
            Files.createDirectories(LOG_DIR);
            currentFile = LOG_DIR.resolve("violations-"
                    + LocalDateTime.now().format(SESSION_FMT) + ".txt");
            Files.writeString(currentFile,
                    "[" + LocalDateTime.now().format(LINE_FMT) + "] === Скан запущен ==="
                            + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Не создать файл лога: " + e.getMessage());
            currentFile = null;
        }
        return currentFile;
    }

    private static final java.util.Map<String, Path> PENDING_MARKERS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Записывает нарушение в лог файл.
     * Формат: [дата время] Создатель - ссылка [Клан: имя] [Причина: текст] [Файл: кроп.png]
     *
     * <p>Если скриншот ещё грузится на ImgBB, в качестве ссылки пишется
     * маркер вида «@upload-1234abcd@» — фоновая загрузка заменит его на
     * настоящую ссылку методом {@link #resolveMarker}. Так строка лога
     * появляется сразу, а не после ответа хостинга.
     *
     * @param clanName    название клана — ровно то, что висело в слоте, а не то,
     *                    что вернул ИИ: иначе лог и скриншот описывают разное
     * @param creatorNick ник создателя
     * @param screenshotUrl ссылка на скриншот, маркер загрузки
     *                    или путь к файлу, если загрузка не удалась
     * @param reason      причина нарушения от ИИ
     * @param cropFileName имя локального кропа или null. Ссылки на хостинге
     *                    умирают, а файл на диске остаётся — по нему запись
     *                    можно перепроверить и через месяц
     */
    public static synchronized void logViolation(String clanName, String creatorNick, String screenshotUrl,
                                                 String reason, String cropFileName) {
        try {
            Files.createDirectories(LOG_DIR);
            Path target = logFile();
            if (screenshotUrl != null && screenshotUrl.startsWith("@upload-")) {
                PENDING_MARKERS.put(screenshotUrl, target);
            }
            String line = line(clanName, creatorNick, screenshotUrl, reason, cropFileName);
            Files.writeString(target, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            System.out.println("[ClanCheck] Записано нарушение: " + creatorNick + " - " + clanName);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка записи лога: " + e.getMessage());
        }
    }

    private static String line(String clanName, String creatorNick, String screenshotUrl,
                               String reason, String cropFileName) {
        return "[" + LocalDateTime.now().format(LINE_FMT) + "] " + creatorNick + " - " + screenshotUrl
                + " [Клан: " + clanName + "] [Причина: " + reason + "]"
                + (cropFileName == null ? "" : " [Файл: " + cropFileName + "]")
                + System.lineSeparator();
    }

    /** Маркер для ещё не загруженной ссылки; заменяется через {@link #resolveMarker}. */
    public static String newPendingMarker() {
        return "@upload-" + Long.toHexString(System.nanoTime()) + "@";
    }

    /**
     * Подставляет готовую ссылку вместо маркера в уже записанной строке лога.
     * Вызывается фоновым потоком загрузки, когда ImgBB ответил.
     */
    public static synchronized void resolveMarker(String marker, String url) {
        if (marker == null || url == null) return;
        Path target = PENDING_MARKERS.remove(marker);
        if (target != null && updateFileMarker(target, marker, url)) {
            return;
        }

        // Если в мапе не найден или не обновился (например, сессия перезапустилась), пробуем текущий файл
        Path current = logFile();
        if (current != null && !current.equals(target) && updateFileMarker(current, marker, url)) {
            return;
        }

        // Аварийный фолбэк: поиск по недавним логам
        try (DirectoryStream<Path> files = Files.newDirectoryStream(LOG_DIR, "violations-*.txt")) {
            for (Path file : files) {
                if (!Files.isRegularFile(file)) continue;
                if (updateFileMarker(file, marker, url)) {
                    return;
                }
            }
        } catch (Exception e) {
            System.err.println("[ClanCheck] Не дописать ссылку в лог: " + e.getMessage());
        }
    }

    private static boolean updateFileMarker(Path file, String marker, String url) {
        if (!Files.exists(file)) return false;
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            if (content.contains(marker)) {
                Files.writeString(file, content.replace(marker, url), StandardCharsets.UTF_8);
                return true;
            }
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка обновления маркера в " + file + ": " + e.getMessage());
        }
        return false;
    }

    /** Итоговая строка скана — в файл своего скана. */
    public static synchronized void logSummary(String summary) {
        try {
            Files.createDirectories(LOG_DIR);
            Files.writeString(logFile(),
                    "[" + LocalDateTime.now().format(LINE_FMT) + "] === " + summary + " ==="
                            + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка записи сводки: " + e.getMessage());
        }
    }

    /** Файл текущего скана; без запущенного скана — файл по дате. */
    private static Path logFile() {
        if (currentFile != null) return currentFile;
        return LOG_DIR.resolve("violations-" + LocalDateTime.now().format(FILE_FMT) + ".txt");
    }

    /**
     * Возвращает путь к папке с логами.
     */
    public static Path getLogDir() {
        return LOG_DIR;
    }

    /** Папка для кропов; создаётся при первом обращении. */
    public static Path getCropDir() {
        try {
            Files.createDirectories(CROP_DIR);
        } catch (Exception e) {
            System.err.println("[ClanCheck] Не создать папку кропов: " + e.getMessage());
        }
        return CROP_DIR;
    }

    /**
     * Удаляет кропы старше указанного числа дней. Ноль или меньше — не чистить.
     * Вызывается на старте скана, чтобы папка не росла бесконечно, но свежие
     * записи оставались проверяемыми.
     *
     * @return сколько файлов удалено
     */
    public static int pruneCrops(int keepDays) {
        if (keepDays <= 0 || !Files.isDirectory(CROP_DIR)) return 0;
        long cutoff = System.currentTimeMillis() - keepDays * 86_400_000L;
        int removed = 0;
        for (String pattern : new String[]{"cropped_clancheck-*.png", "clancheck-*.png"}) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(CROP_DIR, pattern)) {
                for (Path p : files) {
                    try {
                        if (Files.getLastModifiedTime(p).toMillis() < cutoff && Files.deleteIfExists(p)) removed++;
                    } catch (Exception ignored) { /* занят или уже нет — не мешает остальным */ }
                }
            } catch (Exception e) {
                System.err.println("[ClanCheck] Чистка кропов не удалась: " + e.getMessage());
            }
        }
        return removed;
    }
}
