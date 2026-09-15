package com.clancheck.api;

import com.clancheck.ChatUtil;
import com.clancheck.config.ClanCheckConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Клиент API ImgBB с поддержкой пула ключей и автоматической ротацией при исчерпании лимитов.
 */
public class ImgBBApi {

    private static final String UPLOAD_URL = "https://api.imgbb.com/1/upload";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private static final AtomicInteger currentKeyIndex = new AtomicInteger(0);

    /**
     * Итог загрузки: {@code url} заполнен ровно тогда, когда всё получилось.
     */
    public record Result(String url, String reason, Kind kind) {
        public enum Kind { OK, BAD_KEY, REFUSED, NO_ANSWER }
        public boolean ok() { return url != null; }
    }

    private static Result ok(String url)          { return new Result(url, null, Result.Kind.OK); }
    private static Result badKey(String reason)   { return new Result(null, reason, Result.Kind.BAD_KEY); }
    private static Result refused(String reason)  { return new Result(null, reason, Result.Kind.REFUSED); }
    private static Result noAnswer(String reason) { return new Result(null, reason, Result.Kind.NO_ANSWER); }

    public static void resetRotation() {
        currentKeyIndex.set(0);
    }

    public static int getCurrentKeyIndex() {
        return currentKeyIndex.get();
    }

    public static int getActiveKeyIndex(int totalKeys) {
        if (totalKeys <= 0) return 0;
        return (currentKeyIndex.get() % totalKeys + totalKeys) % totalKeys;
    }

    public static String maskKey(String key) {
        if (key == null || key.isBlank()) return "не задан";
        String clean = key.trim();
        if (clean.length() <= 8) {
            return clean.substring(0, Math.min(2, clean.length())) + "***"
                    + clean.substring(Math.max(0, clean.length() - 2));
        }
        return clean.substring(0, 4) + "..." + clean.substring(clean.length() - 4);
    }

    /**
     * Загружает скриншот на ImgBB. При превышении rate limit или недействительном ключе
     * автоматически переключается на следующий ключ из пула и повторяет попытку.
     */
    public static Result upload(File screenshotFile) {
        List<String> keys = ClanCheckConfig.getInstance().getImgbbKeys();
        if (keys.isEmpty()) {
            return badKey("ключ ImgBB не задан — /clancheck addkey imgbb <ключ>");
        }

        byte[] imageBytes;
        String base64Image;
        try {
            imageBytes = Files.readAllBytes(screenshotFile.toPath());
            base64Image = Base64.getEncoder().encodeToString(imageBytes);
        } catch (Exception e) {
            return noAnswer("Ошибка чтения файла: " + e.getMessage());
        }

        int totalKeys = keys.size();
        int startIndex = getActiveKeyIndex(totalKeys);
        Result lastResult = null;

        for (int attempt = 0; attempt < totalKeys; attempt++) {
            int keyIdx = (startIndex + attempt) % totalKeys;
            String apiKey = keys.get(keyIdx);

            Result res = tryUploadWithKey(apiKey, keyIdx, totalKeys, base64Image);
            if (res.ok()) {
                currentKeyIndex.set(keyIdx);
                return res;
            }

            if (res.kind() == Result.Kind.BAD_KEY) {
                // Данный ключ исчерпан по лимиту или недействителен
                if (attempt < totalKeys - 1) {
                    int nextIdx = (keyIdx + 1) % totalKeys;
                    String msg = "§e[ImgBB] Ключ #" + (keyIdx + 1) + " (" + maskKey(apiKey)
                            + ") исчерпан/ошибка (" + res.reason() + "). Переключаюсь на ключ #"
                            + (nextIdx + 1) + " (" + maskKey(keys.get(nextIdx)) + ")...";
                    System.out.println("[ClanCheck] " + msg);
                    ChatUtil.send(msg);
                    currentKeyIndex.set(nextIdx);
                }
                lastResult = res;
                continue;
            }

            // Ошибки сети или отказ сервера по файлу — отдаём вызывающему
            return res;
        }

        return badKey("Все ключи ImgBB (" + totalKeys + " шт.) исчерпаны или недействительны: "
                + (lastResult != null ? lastResult.reason() : "неизвестная ошибка"));
    }

    private static Result tryUploadWithKey(String apiKey, int keyIdx, int totalKeys, String base64Image) {
        int code;
        String response;
        try {
            String body = "key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8)
                    + "&image=" + URLEncoder.encode(base64Image, StandardCharsets.UTF_8);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(UPLOAD_URL))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> httpResponse = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            code = httpResponse.statusCode();
            response = httpResponse.body() != null ? httpResponse.body() : "";
        } catch (Exception e) {
            String reason = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            System.err.println("[ClanCheck] ImgBB (ключ #" + (keyIdx + 1) + "): запрос не дошёл — " + reason);
            return noAnswer(reason);
        }

        try {
            JsonObject json = JsonParser.parseString(response).getAsJsonObject();
            JsonElement success = json.get("success");
            if (success != null && success.isJsonPrimitive() && success.getAsBoolean()) {
                JsonObject data = json.getAsJsonObject("data");
                JsonElement urlEl = (data == null) ? null : data.get("url");
                if (urlEl != null && urlEl.isJsonPrimitive()) return ok(urlEl.getAsString());
            }
        } catch (Exception ignored) {
        }

        System.err.println("[ClanCheck] ImgBB отказал (ключ #" + (keyIdx + 1) + "/" + totalKeys + ", HTTP " + code + "): " + response);
        String message = extractMessage(response);
        String reason = "HTTP " + code + " — " + message;

        if (isKeyExhaustedOrInvalid(code, message)) {
            return badKey(reason);
        }
        return refused(reason);
    }

    private static boolean isKeyExhaustedOrInvalid(int code, String message) {
        if (code == 429) return true;
        if (message == null) return false;
        String lower = message.toLowerCase();
        return lower.contains("api v1 key")
                || lower.contains("limit")
                || lower.contains("rate")
                || lower.contains("quota")
                || lower.contains("exceeded")
                || lower.contains("action not allowed")
                || lower.contains("suspended")
                || lower.contains("blocked")
                || lower.contains("banned")
                || lower.contains("invalid key");
    }

    /** Достаёт error.message из ответа ImgBB; если не вышло — сам ответ, обрезанный. */
    private static String extractMessage(String response) {
        try {
            JsonObject err = JsonParser.parseString(response).getAsJsonObject()
                    .getAsJsonObject("error");
            JsonElement msg = (err == null) ? null : err.get("message");
            if (msg != null && msg.isJsonPrimitive()) return msg.getAsString();
        } catch (Exception ignored) { }
        String flat = response.replaceAll("\\s+", " ").trim();
        if (flat.isEmpty()) return "пустой ответ";
        return flat.length() > 160 ? flat.substring(0, 160) + "…" : flat;
    }
}
