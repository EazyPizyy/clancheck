package com.clancheck.api;

import com.clancheck.config.ClanCheckConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.Base64;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class ImgBBApi {

    private static final String UPLOAD_URL = "https://api.imgbb.com/1/upload";

    public static String uploadScreenshot(File screenshotFile, String targetName) {
        String apiKey = ClanCheckConfig.getInstance().imgbbApiKey;
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("[ClanCheck] ImgBB API ключ не задан!");
            return null;
        }

        try {
            byte[] imageBytes = Files.readAllBytes(screenshotFile.toPath());
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);

            String body = "key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8)
                    + "&image=" + URLEncoder.encode(base64Image, StandardCharsets.UTF_8);

            HttpURLConnection conn = (HttpURLConnection) new URL(UPLOAD_URL).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
            String response = new String(is.readAllBytes());

            JsonObject json = JsonParser.parseString(response).getAsJsonObject();
            if (json.get("success").getAsBoolean()) {
                return json.getAsJsonObject("data").get("url").getAsString();
            } else {
                System.err.println("[ClanCheck] ImgBB ошибка: " + response);
                return null;
            }
        } catch (Exception e) {
            System.err.println("[ClanCheck] ImgBB upload failed: " + e.getMessage());
            return null;
        }
    }
}