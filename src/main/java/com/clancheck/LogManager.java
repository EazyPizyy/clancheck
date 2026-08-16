package com.clancheck;

import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class LogManager {

    private static final Path LOG_DIR = FabricLoader.getInstance()
            .getGameDir().resolve("clancheck-logs");
    private static final DateTimeFormatter FILE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /**
     * Записывает нарушение в лог файл.
     * Формат: Создатель_клана - https://imgur.com/...
     *
     * @param clanName    название клана
     * @param creatorNick ник создателя
     * @param screenshotUrl ссылка на скриншот (или путь к файлу если загрузка не удалась)
     * @param reason      причина нарушения от ИИ
     */
    public static void logViolation(String clanName, String creatorNick, String screenshotUrl, String reason) {
        try {
            Files.createDirectories(LOG_DIR);
            String fileName = "violations-" + LocalDateTime.now().format(FILE_FMT) + ".txt";
            Path logFile = LOG_DIR.resolve(fileName);

            String line = creatorNick + " - " + screenshotUrl
                    + " [Клан: " + clanName + "] [Причина: " + reason + "]"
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
}
