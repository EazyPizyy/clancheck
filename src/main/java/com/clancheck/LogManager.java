package com.clancheck;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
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

    /**
     * Записывает нарушение в лог файл.
     * Формат: Создатель - ссылка [Клан: имя] [Причина: текст] [Файл: кроп.png]
     *
     * @param clanName    название клана — ровно то, что висело в слоте, а не то,
     *                    что вернул ИИ: иначе лог и скриншот описывают разное
     * @param creatorNick ник создателя
     * @param screenshotUrl ссылка на скриншот (или путь к файлу если загрузка не удалась)
     * @param reason      причина нарушения от ИИ
     * @param cropFileName имя локального кропа или null. Ссылки на хостинге
     *                    умирают, а файл на диске остаётся — по нему запись
     *                    можно перепроверить и через месяц
     */
    public static void logViolation(String clanName, String creatorNick, String screenshotUrl,
                                    String reason, String cropFileName) {
        try {
            Files.createDirectories(LOG_DIR);
            String fileName = "violations-" + LocalDateTime.now().format(FILE_FMT) + ".txt";
            Path logFile = LOG_DIR.resolve(fileName);

            String line = creatorNick + " - " + screenshotUrl
                    + " [Клан: " + clanName + "] [Причина: " + reason + "]"
                    + (cropFileName == null ? "" : " [Файл: " + cropFileName + "]")
                    + System.lineSeparator();

            Files.writeString(logFile, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            System.out.println("[ClanCheck] Записано нарушение: " + creatorNick + " - " + clanName);

        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка записи лога: " + e.getMessage());
        }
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
        try (DirectoryStream<Path> files = Files.newDirectoryStream(CROP_DIR, "cropped_clancheck-*.png")) {
            for (Path p : files) {
                try {
                    if (Files.getLastModifiedTime(p).toMillis() < cutoff && Files.deleteIfExists(p)) removed++;
                } catch (Exception ignored) { /* занят или уже нет — не мешает остальным */ }
            }
        } catch (Exception e) {
            System.err.println("[ClanCheck] Чистка кропов не удалась: " + e.getMessage());
        }
        return removed;
    }
}
