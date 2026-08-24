package com.clancheck.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.*;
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

    // ImgBB
    public String imgbbApiKey = "";

    /**
     * Сколько дней держать кропы в clancheck-logs/crops. Кроп — единственный способ
     * перепроверить запись, когда ссылка на хостинге умрёт, поэтому сразу их не
     * удаляем. 0 или меньше — не чистить вообще.
     */
    public int cropKeepDays = 14;

    public static ClanCheckConfig getInstance() {
        if (instance == null) load();
        return instance;
    }

    public static void load() {
        if (CONFIG_PATH.toFile().exists()) {
            try (Reader reader = new FileReader(CONFIG_PATH.toFile())) {
                instance = GSON.fromJson(reader, ClanCheckConfig.class);
                if (instance == null) instance = new ClanCheckConfig();
                // Дефолт для ollamaModel если null
                if (instance.ollamaModel == null || instance.ollamaModel.isBlank())
                    instance.ollamaModel = "qwen2.5:7b";
            } catch (Exception e) {
                instance = new ClanCheckConfig();
            }
        } else {
            instance = new ClanCheckConfig();
            save();
        }
    }

    public static void save() {
        try (Writer writer = new FileWriter(CONFIG_PATH.toFile())) {
            GSON.toJson(instance, writer);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
