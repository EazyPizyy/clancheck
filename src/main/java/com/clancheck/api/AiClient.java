package com.clancheck.api;

import com.clancheck.config.ClanCheckConfig;
import com.google.gson.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class AiClient {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** Попытки на одну пачку: первая + две повторные с нарастающей паузой. */
    private static final int MAX_ATTEMPTS = 3;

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
        "Получишь пронумерованный список названий. Верни ТОЛЬКО JSON объект без markdown и пояснений:\n" +
        "{\"violations\": [{\"name\": \"точное_название\", \"index\": <номер из списка, начиная с 1>, \"reason\": \"причина кратко на русском\"}]}\n" +
        "Если нарушений нет — верни: {\"violations\": []}";

    /**
     * @return нарушители в пачке; пустой список означает именно «нарушений нет»
     * @throws AiException проверка не состоялась после всех повторов — результат неизвестен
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

        StringBuilder numbered = new StringBuilder("Проверь эти названия кланов:");
        for (int i = 0; i < clanNames.size(); i++) {
            numbered.append("\n").append(i + 1).append(". ").append(clanNames.get(i));
        }
        String userMessage = numbered.toString();

        AiException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String rawResponse;
            try {
                rawResponse = switch (provider.toLowerCase()) {
                    case "gemini"     -> callGemini(userMessage, apiKey);
                    case "openai"     -> callOpenAiCompat(userMessage, apiKey,
                            "https://api.openai.com/v1/chat/completions", "gpt-4o-mini", true);
                    case "deepseek"   -> callOpenAiCompat(userMessage, apiKey,
                            "https://api.deepseek.com/chat/completions", "deepseek-chat", true);
                    case "openrouter" -> callOpenAiCompat(userMessage, apiKey,
                            "https://openrouter.ai/api/v1/chat/completions",
                            "meta-llama/llama-3.3-70b-instruct:free", false);
                    case "ollama"     -> callOpenAiCompat(userMessage, "",
                            "http://localhost:11434/v1/chat/completions",
                            cfg.ollamaModel.isBlank() ? "qwen2.5:7b" : cfg.ollamaModel, false);
                    default -> throw new IllegalArgumentException("Неизвестный провайдер: " + provider);
                };
            } catch (Exception e) {
                System.err.println("[ClanCheck] Попытка " + attempt + "/" + MAX_ATTEMPTS
                        + " не удалась: " + e.getMessage());
                last = new AiException(e.getMessage() == null ? e.toString() : e.getMessage(), e);
                if (attempt < MAX_ATTEMPTS) {
                    sleep(1000L * attempt);
                    continue;
                }
                break;
            }

            try {
                List<ViolationResult> parsed = parseViolations(rawResponse);
                if (attempt > 1) {
                    System.out.println("[ClanCheck] Ответ получен с попытки " + attempt);
                }
                return parsed;
            } catch (AiException e) {
                // Нечитаемый ответ — тоже повод повторить: модель могла оборвать JSON
                System.err.println("[ClanCheck] Попытка " + attempt + "/" + MAX_ATTEMPTS
                        + ": ответ не разобран — " + e.getMessage());
                last = e;
                if (attempt < MAX_ATTEMPTS) {
                    sleep(1000L * attempt);
                    continue;
                }
                break;
            }
        }
        throw last != null ? last : new AiException("неизвестная ошибка");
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
        genConfig.addProperty("maxOutputTokens", 1024);
        genConfig.addProperty("temperature", 0.0);
        genConfig.addProperty("responseMimeType", "application/json");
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
                                            String endpoint, String model,
                                            boolean jsonMode) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", model);
        requestBody.addProperty("max_tokens", 1024);
        requestBody.addProperty("temperature", 0.0);
        if (jsonMode) {
            JsonObject responseFormat = new JsonObject();
            responseFormat.addProperty("type", "json_object");
            requestBody.add("response_format", responseFormat);
        }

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
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(urlStr))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));

        if (extraHeader != null && extraValue != null && !extraValue.isBlank()) {
            builder.header(extraHeader, extraValue);
        }

        HttpResponse<String> response = HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int code = response.statusCode();
        String responseBody = response.body();
        if (code != 200) {
            throw new IOException("HTTP " + code + ": " + responseBody);
        }
        return responseBody;
    }

    private static List<ViolationResult> parseViolations(String text) throws AiException {
        String cleaned = text.replace("```json", "").replace("```", "").trim();

        // Основной формат — объект {"violations": [...]}. Массив без обёртки
        // тоже принимаем: модели его иногда возвращают вопреки инструкции.
        List<JsonElement> items = null;
        int objStart = cleaned.indexOf('{');
        int objEnd   = cleaned.lastIndexOf('}');
        if (objStart != -1 && objEnd > objStart) {
            try {
                JsonObject obj = JsonParser.parseString(cleaned.substring(objStart, objEnd + 1))
                        .getAsJsonObject();
                if (obj.has("violations") && obj.get("violations").isJsonArray()) {
                    items = new ArrayList<>();
                    for (JsonElement el : obj.getAsJsonArray("violations")) items.add(el);
                }
            } catch (Exception ignored) {
                // Попробуем массив ниже
            }
        }
        if (items == null) {
            int arrStart = cleaned.indexOf('[');
            int arrEnd   = cleaned.lastIndexOf(']');
            if (arrStart != -1 && arrEnd > arrStart) {
                try {
                    items = new ArrayList<>();
                    for (JsonElement el : JsonParser.parseString(cleaned.substring(arrStart, arrEnd + 1))
                            .getAsJsonArray()) items.add(el);
                } catch (Exception e) {
                    items = null;
                }
            }
        }

        // Нечитаемый ответ — это не «нарушений нет», иначе пачка уйдёт в проверенные зря
        if (items == null) {
            throw new AiException("в ответе ИИ нет JSON: " + preview(text));
        }

        List<ViolationResult> results = new ArrayList<>();
        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String name   = obj.has("name")   && obj.get("name").isJsonPrimitive()
                    ? obj.get("name").getAsString() : "";
            String reason = obj.has("reason") && obj.get("reason").isJsonPrimitive()
                    ? obj.get("reason").getAsString() : "";
            int index = -1;
            if (obj.has("index") && obj.get("index").isJsonPrimitive()) {
                try { index = obj.get("index").getAsInt() - 1; } catch (Exception ignored) {}
            }
            if (!name.isEmpty() || index >= 0) {
                results.add(new ViolationResult(name, reason, index));
            }
        }
        return results;
    }

    private static String preview(String s) {
        String flat = s.replaceAll("\\s+", " ").trim();
        return flat.length() > 120 ? flat.substring(0, 120) + "…" : flat;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Проверка не состоялась: сеть, ключ, лимит или нечитаемый ответ модели. */
    public static class AiException extends Exception {
        public AiException(String message) { super(message); }
        public AiException(String message, Throwable cause) { super(message, cause); }
    }

    public static class ViolationResult {
        public final String name;
        public final String reason;
        /** Позиция в отправленном списке (0-based) или -1, если ИИ её не назвал. */
        public final int index;

        public ViolationResult(String name, String reason, int index) {
            this.name   = name;
            this.reason = reason;
            this.index  = index;
        }

        public String name() { return name; }
        public String reason() { return reason; }
        public int index() { return index; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ViolationResult that)) return false;
            return index == that.index && Objects.equals(name, that.name) && Objects.equals(reason, that.reason);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, reason, index);
        }

        @Override
        public String toString() {
            return "ViolationResult[name=" + name + ", reason=" + reason + ", index=" + index + "]";
        }
    }
}
