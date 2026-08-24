package com.clancheck.api;

import com.clancheck.config.ClanCheckConfig;
import com.google.gson.*;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class AiClient {

    private static final String PROMPT =
        "Ты модератор Minecraft сервера. Проверяй названия кланов ТОЛЬКО на явные нарушения.\n\n" +
        "НАРУШЕНИЕ — только если название ЯВНО содержит:\n" +
        "1. Русский мат: хуй, пизда, блядь, ебать, пиздец, сука (в любом написании, транслите, leetspeak)\n" +
        "   Примеры нарушений: писюн, piska, pizduk, huy, blyad, ebat\n" +
        "2. Нацизм: Гитлер, Hitler, SS, 1488, свастика, нацист, фашист\n" +
        "   Примеры нарушений: 67ГИТЛЕР67, SS_clan, 1488, nацысты\n" +
        "3. Явные читы (точное название): xray, killaura, wurst, impact, liquidbounce, blatant\n" +
        "4. Реальные политики: Путин, Putin, Байден, Biden, Зеленский\n" +
        "5. Явный 18+ контент: porn, xxx, секс, порно\n\n" +
        "НЕ НАРУШЕНИЕ — никогда не помечай как нарушение:\n" +
        "- Обычные слова: суслики, жирный, хз, красавчики, brothers, metro, revenge, kill, fight, dark, shadow\n" +
        "- Игровые термины: пвп, pvp, gg, op, clan, crew\n" +
        "- Иностранные слова без явного мата\n" +
        "- Любое слово если ты не уверен на 100% — пиши false\n" +
        "- Агрессивные но не матерные слова\n" +
        "- Числа, символы, аббревиатуры\n\n" +
        "ИСКЛЮЧЕНИЯ — эти названия РАЗРЕШЕНЫ, никогда не помечай их как нарушение\n" +
        "(включая любой регистр, транслит и написание с цифрами/символами):\n" +
        "СССР, пипидастр, фрик, узбеки, евреи, казаки, ансофт, коммунисты, цыгани,\n" +
        "пей_горно, альтушки, пикми, партизаны, сатурн, Arbuz, балбесы\n\n" +
        "ПРАВИЛО: если сомневаешься — НЕ помечай как нарушение.\n\n" +
        "Получишь JSON массив названий. Верни ТОЛЬКО JSON массив нарушителей без лишнего текста:\n" +
        "[{\"name\": \"точное_название\", \"reason\": \"причина кратко на русском\"}]\n" +
        "Если нарушений нет — верни: []";

    /**
     * @return нарушители в пачке; пустой список означает именно «нарушений нет»
     * @throws AiException проверка не состоялась — результат неизвестен
     */
    public static List<ViolationResult> checkBatch(List<String> clanNames) throws AiException {
        ClanCheckConfig cfg = ClanCheckConfig.getInstance();
        String provider = cfg.aiProvider;
        String apiKey   = cfg.aiApiKey;

        if (provider == null || provider.isBlank()) {
            throw new AiException("AI провайдер не задан");
        }
        if (!provider.equalsIgnoreCase("ollama") && (apiKey == null || apiKey.isBlank())) {
            throw new AiException("AI ключ не задан");
        }

        JsonArray namesArray = new JsonArray();
        for (String name : clanNames) namesArray.add(name);
        String userMessage = "Проверь эти названия кланов:\n" + namesArray;

        String rawResponse;
        try {
            rawResponse = switch (provider.toLowerCase()) {
                case "gemini"     -> callGemini(userMessage, apiKey);
                case "openai"     -> callOpenAiCompat(userMessage, apiKey,
                        "https://api.openai.com/v1/chat/completions", "gpt-4o-mini");
                case "deepseek"   -> callOpenAiCompat(userMessage, apiKey,
                        "https://api.deepseek.com/chat/completions", "deepseek-chat");
                case "openrouter" -> callOpenAiCompat(userMessage, apiKey,
                        "https://openrouter.ai/api/v1/chat/completions",
                        "meta-llama/llama-3.3-70b-instruct:free");
                case "ollama"     -> callOpenAiCompat(userMessage, "",
                        "http://localhost:11434/v1/chat/completions",
                        cfg.ollamaModel.isBlank() ? "qwen2.5:7b" : cfg.ollamaModel);
                default -> throw new IllegalArgumentException("Неизвестный провайдер: " + provider);
            };
        } catch (Exception e) {
            System.err.println("[ClanCheck] Ошибка пакетного запроса: " + e.getMessage());
            e.printStackTrace();
            throw new AiException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
        }

        System.out.println("[ClanCheck] Ответ ИИ: " + rawResponse);
        return parseViolations(rawResponse);
    }

    private static String callGemini(String userMessage, String apiKey) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" +
                     "gemini-1.5-flash:generateContent?key=" + apiKey;

        JsonObject requestBody = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject contentItem = new JsonObject();
        JsonArray parts = new JsonArray();
        JsonObject sysPart = new JsonObject();
        sysPart.addProperty("text", PROMPT + "\n\n" + userMessage);
        parts.add(sysPart);
        contentItem.addProperty("role", "user");
        contentItem.add("parts", parts);
        contents.add(contentItem);
        requestBody.add("contents", contents);
        JsonObject genConfig = new JsonObject();
        genConfig.addProperty("maxOutputTokens", 512);
        genConfig.addProperty("temperature", 0.0);
        requestBody.add("generationConfig", genConfig);

        String response = post(url, requestBody.toString(), null, null);
        JsonObject resp = JsonParser.parseString(response).getAsJsonObject();
        return resp.getAsJsonArray("candidates")
                .get(0).getAsJsonObject()
                .getAsJsonObject("content")
                .getAsJsonArray("parts")
                .get(0).getAsJsonObject()
                .get("text").getAsString().trim();
    }

    private static String callOpenAiCompat(String userMessage, String apiKey,
                                            String endpoint, String model) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("max_tokens", 512);
        requestBody.addProperty("temperature", 0.0);

        JsonArray messages = new JsonArray();
        JsonObject systemMsg = new JsonObject();
        systemMsg.addProperty("role", "system");
        systemMsg.addProperty("content", PROMPT);
        messages.add(systemMsg);
        JsonObject userMsg = new JsonObject();
        userMsg.addProperty("role", "user");
        userMsg.addProperty("content", userMessage);
        messages.add(userMsg);
        requestBody.add("messages", messages);

        String authHeader = apiKey.isBlank() ? null : "Authorization";
        String authValue  = apiKey.isBlank() ? null : "Bearer " + apiKey;

        String response = post(endpoint, requestBody.toString(), authHeader, authValue);
        JsonObject resp = JsonParser.parseString(response).getAsJsonObject();
        return resp.getAsJsonArray("choices")
                .get(0).getAsJsonObject()
                .getAsJsonObject("message")
                .get("content").getAsString().trim();
    }

    private static String post(String urlStr, String body,
                                String extraHeader, String extraValue) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(120000);
        if (extraHeader != null) conn.setRequestProperty(extraHeader, extraValue);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
        String response = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        if (code != 200) throw new IOException("HTTP " + code + ": " + response);
        return response;
    }

    private static List<ViolationResult> parseViolations(String text) throws AiException {
        String cleaned = text.replace("```json", "").replace("```", "").trim();
        int start = cleaned.indexOf('[');
        int end   = cleaned.lastIndexOf(']');

        // Нечитаемый ответ — это не «нарушений нет», иначе пачка уйдёт в проверенные зря
        if (start == -1 || end == -1 || end <= start) {
            throw new AiException("в ответе ИИ нет JSON-массива: " + preview(text));
        }

        try {
            JsonArray arr = JsonParser.parseString(cleaned.substring(start, end + 1)).getAsJsonArray();
            List<ViolationResult> results = new ArrayList<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                String name   = obj.has("name")   ? obj.get("name").getAsString()   : "";
                String reason = obj.has("reason") ? obj.get("reason").getAsString() : "";
                if (!name.isEmpty()) results.add(new ViolationResult(name, reason));
            }
            return results;
        } catch (Exception e) {
            throw new AiException("не удалось разобрать ответ ИИ: " + preview(text), e);
        }
    }

    private static String preview(String s) {
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.length() > 120 ? flat.substring(0, 120) + "…" : flat;
    }

    /** Проверка не состоялась: сеть, ключ, лимит или нечитаемый ответ модели. */
    public static class AiException extends Exception {
        public AiException(String message) { super(message); }
        public AiException(String message, Throwable cause) { super(message, cause); }
    }

    public static class ViolationResult {
        public final String name;
        public final String reason;
        public ViolationResult(String name, String reason) {
            this.name   = name;
            this.reason = reason;
        }
    }
}
