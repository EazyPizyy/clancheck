package com.clancheck.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;

public class ClanCheckConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance()
            .getConfigDir().resolve("clancheck.json");

    private static ClanCheckConfig instance;

    // AI
    public String aiProvider  = "";   // gemini | openai | deepseek | openrouter | ollama
    public String aiApiKey    = "";   // пусто для ollama
    public String ollamaModel = "qwen2.5:7b"; // модель для ollama

    /** Сколько названий уходит в ИИ одним запросом. На странице 21 клан —
     *  дефолт тоже 21, чтобы страница уходила целиком. */
    public int batchSize = 21;

    /** Отладочные сообщения в чате: /clancheck debug */
    public boolean debug = false;

    // ImgBB
    public String imgbbApiKey = "";

    /**
     * Сколько дней держать кропы в clancheck-logs/crops. Кроп — единственный способ
     * перепроверить запись, когда ссылка на хостинге умрёт, поэтому сразу их не
     * удаляем. 0 или меньше — не чистить вообще.
     */
    public int cropKeepDays = 14;

    /** Помнить результаты ИИ между сканами: повторный прогон по тому же
     *  списку не тратит запросы. */
    public boolean useCache = true;

    /** Сколько дней жить записям кэша. */
    public int cacheKeepDays = 7;

    public static ClanCheckConfig getInstance() {
        if (instance == null) load();
        return instance;
    }

    public static synchronized void load() {
        if (Files.exists(CONFIG_PATH)) {
            try (Reader reader = Files.newBufferedReader(CONFIG_PATH, java.nio.charset.StandardCharsets.UTF_8)) {
                instance = GSON.fromJson(reader, ClanCheckConfig.class);
                if (instance == null) instance = new ClanCheckConfig();
                // Дефолты для полей, которых не было в старом конфиге
                if (instance.ollamaModel == null || instance.ollamaModel.isBlank())
                    instance.ollamaModel = "qwen2.5:7b";
                if (instance.batchSize <= 0) instance.batchSize = 21;
                if (instance.cacheKeepDays <= 0) instance.cacheKeepDays = 7;
            } catch (Exception e) {
                instance = new ClanCheckConfig();
            }
        } else {
            instance = new ClanCheckConfig();
            save();
        }
    }

    public static synchronized void save() {
        try {
            if (CONFIG_PATH.getParent() != null) {
                Files.createDirectories(CONFIG_PATH.getParent());
            }
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH, java.nio.charset.StandardCharsets.UTF_8)) {
                GSON.toJson(instance, writer);
            }
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка сохранения конфига: " + e.getMessage());
        }
    }
}
