package com.clancheck.api;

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

public class ImgBBApi {

    private static final String UPLOAD_URL = "https://api.imgbb.com/1/upload";
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /**
     * Итог загрузки: {@code url} заполнен ровно тогда, когда всё получилось.
     *
     * <p>Вид отказа важен, потому что реакция разная. {@code BAD_KEY} — сдаваться
     * сразу, без ключа не заработает ничего. {@code REFUSED} — хостинг ответил «нет»
     * именно на этот файл: так ImgBB отвечает, например, на картинку из своего
     * чёрного списка, при этом соседние файлы грузятся нормально. {@code NO_ANSWER} —
     * ответа не было вовсе, это про сеть. Два последних сами по себе не повод
     * бросать скан: решает уже вызывающий, по серии подряд.
     */
    public record Result(String url, String reason, Kind kind) {
        public enum Kind { OK, BAD_KEY, REFUSED, NO_ANSWER }
        public boolean ok() { return url != null; }
    }

    private static Result ok(String url)          { return new Result(url, null, Result.Kind.OK); }
    private static Result badKey(String reason)   { return new Result(null, reason, Result.Kind.BAD_KEY); }
    private static Result refused(String reason)  { return new Result(null, reason, Result.Kind.REFUSED); }
    private static Result noAnswer(String reason) { return new Result(null, reason, Result.Kind.NO_ANSWER); }

    public static Result upload(File screenshotFile) {
        String apiKey = ClanCheckConfig.getInstance().imgbbApiKey;
        if (apiKey == null || apiKey.isBlank())
            return badKey("ключ не задан — /clancheck setkey imgbb <ключ>");
        apiKey = apiKey.trim();   // ключ вставляют копипастой, часто с пробелом на хвосте

        int code;
        String response;
        try {
            byte[] imageBytes = Files.readAllBytes(screenshotFile.toPath());
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);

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
            // Ответа не дождались — это про сеть, а не про хостинг.
            String reason = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            System.err.println("[ClanCheck] ImgBB: запрос не дошёл — " + reason);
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
            // Не JSON — значит отвечал не ImgBB, а что-то по пути. Разберём ниже как отказ.
        }

        // Хостинг ответил «нет». Показываем его же формулировку: она объясняет
        // причину куда лучше, чем наше «недоступен».
        System.err.println("[ClanCheck] ImgBB отказал (HTTP " + code + "): " + response);
        String message = extractMessage(response);
        String reason = "HTTP " + code + " — " + message;

        // Отдельно только негодный ключ: это единственный отказ, после которого
        // бессмысленно пробовать вообще. «Forbidden» и прочее относится к файлу —
        // проверено вручную: тот же ключ рядом грузит другие картинки нормально.
        if (message.toLowerCase().contains("api v1 key")) return badKey(reason);
        return refused(reason);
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
