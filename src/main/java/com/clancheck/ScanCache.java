package com.clancheck;

import com.clancheck.config.ClanCheckConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Кэш результатов проверки между сканами + быстрый локальный pre-filter.
 *
 * <p>Зачем: повторный скан по тому же списку не должен снова платить за
 * сетевые запросы к ИИ — названия те же, ответы те же. Кэш живёт в файле
 * рядом с логами и переживает перезапуск игры.
 *
 * <p>Pre-filter ловит только очевидное (мат, 1488, названия читов) регулярками
 * без похода в сеть. Всё, что не совпало точно, всё равно уходит в ИИ —
 * фильтр ускоряет и не заменяет.
 */
public class ScanCache {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CACHE_FILE = FabricLoader.getInstance()
            .getGameDir().resolve("clancheck-logs").resolve("scan-cache.json");
    private static final Type CACHE_TYPE = new TypeToken<Map<String, CachedEntry>>() {}.getType();

    /** Запись кэша: вердикт и время, когда он был получен. */
    public record CachedEntry(boolean violation, String reason, long timestamp) {}

    /** Результат локальной проверки. */
    public enum LocalVerdict { VIOLATION, CLEAN, UNKNOWN }

    private static Map<String, CachedEntry> cache = new HashMap<>();
    private static volatile boolean dirty = false;

    private ScanCache() {}

    public static synchronized void load() {
        if (!Files.exists(CACHE_FILE)) {
            cache = new HashMap<>();
            dirty = false;
            return;
        }
        try (Reader r = Files.newBufferedReader(CACHE_FILE, java.nio.charset.StandardCharsets.UTF_8)) {
            Map<String, CachedEntry> loaded = GSON.fromJson(r, CACHE_TYPE);
            cache = loaded != null ? loaded : new HashMap<>();
            dirty = false;
        } catch (Exception e) {
            cache = new HashMap<>();
            dirty = false;
            System.err.println("[ClanCheck] Кэш не читается, начинаю пустым: " + e.getMessage());
        }
    }

    public static synchronized void save() {
        try {
            if (CACHE_FILE.getParent() != null) {
                Files.createDirectories(CACHE_FILE.getParent());
            }
            try (Writer w = Files.newBufferedWriter(CACHE_FILE, java.nio.charset.StandardCharsets.UTF_8)) {
                GSON.toJson(cache, w);
            }
            dirty = false;
        } catch (Exception e) {
            System.err.println("[ClanCheck] Кэш не сохранён: " + e.getMessage());
        }
    }

    public static synchronized void saveIfDirty() {
        if (dirty) {
            save();
        }
    }

    /**
     * Ищет название в кэше.
     *
     * @return вердикт или {@code null}, если названия в кэше нет
     */
    public static synchronized CachedEntry get(String clanName) {
        return cache.get(key(clanName));
    }

    /** Запоминает вердикт ИИ (нарушение или чистое название — оба случая). */
    public static synchronized void put(String clanName, boolean violation, String reason) {
        String k = key(clanName);
        CachedEntry prev = cache.put(k, new CachedEntry(violation, reason == null ? "" : reason, System.currentTimeMillis()));
        if (prev == null || prev.violation() != violation) {
            dirty = true;
        }
    }

    /** Выкидывает слишком старые записи, чтобы файл не рос бесконечно. */
    public static synchronized int pruneOlderThanDays(int days) {
        if (days <= 0) return 0;
        long cutoff = System.currentTimeMillis() - days * 86_400_000L;
        int before = cache.size();
        cache.values().removeIf(e -> e.timestamp() < cutoff);
        int removed = before - cache.size();
        if (removed > 0) {
            dirty = true;
            save();
        }
        return removed;
    }

    public static synchronized int size() {
        return cache.size();
    }

    /** Полностью выкидывает кэш — например, если ИИ массово наврал. */
    public static synchronized void clear() {
        cache = new HashMap<>();
        dirty = false;
        save();
    }

    private static String key(String name) {
        return name.trim().toLowerCase();
    }

    // ── Локальный pre-filter ─────────────────────────────────────────────────

    /**
     * Названия, которые нельзя помечать, даже если регулярка совпала случайно.
     * Синхронизировано с исключениемми промпта в AiClient.
     */
    private static final Pattern ALLOW_LIST = Pattern.compile(
            "^(ссср|пипидастр|фрик|узбеки|евреи|казаки|ансофт|коммунисты|цыгани|цыгане|пей_горно|пейгорно|"
                    + "альтушки|пикми|партизаны|сатурн|arbuz|балбесы|brothers|metro|revenge|суслики)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * Явные нарушения, которые нет смысла нести в ИИ. Ищем по «сквошнутому»
     * названию — только буквы и цифры, без регистра и разделителей, поэтому
     * транслит с разделителями (h-u-y) всё равно ловится.
     */
    private static final String[] BAD_SUBSTRINGS = {
            // русский мат и транслит
            "хуй", "хуе", "хуё", "хуя", "пизд", "бляд", "ебан", "ёбан", "ебат", "эбат", "ахуе", "охуе",
            "хуес", "пидор", "пидар", "блът", "blя", "ляb", "бля", "сука", "suka", "huy", "huи",
            "pizd", "blyad", "ebat", "ebal", "ahuе", "pidor",
            // нацизм
            "гитлер", "gitler", "hitler", "хитлер", "1488", "свастик", "swastik", "нацис", "nacis", "фашис", "fashis",
            // читы
            "xray", "killaura", "wurst", "liquidbounce", "blatant",
            // 18+
            "porn", "xxx", "порно", "секс", "seks"
    };

    /**
     * Быстрая локальная проверка названия.
     *
     * @return VIOLATION — явное нарушение, CLEAN — точно чистое (allow-list),
     *         UNKNOWN — нужен ИИ
     */
    public static LocalVerdict quickCheck(String clanName) {
        if (clanName == null || clanName.isBlank()) return LocalVerdict.UNKNOWN;

        if (ALLOW_LIST.matcher(clanName.trim()).matches()) return LocalVerdict.CLEAN;

        String squashed = squash(clanName);
        for (String bad : BAD_SUBSTRINGS) {
            if (squashed.contains(bad)) return LocalVerdict.VIOLATION;
        }
        return LocalVerdict.UNKNOWN;
    }

    /** Название -> только буквы/цифры в нижнем регистре, для сравнения. */
    private static String squash(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toLowerCase().toCharArray()) {
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    /** Локальное «объяснение» нарушения — используется, когда ИИ не нужен. */
    public static String localReason(String clanName) {
        String squashed = squash(clanName);
        for (String bad : BAD_SUBSTRINGS) {
            if (squashed.contains(bad)) {
                return "локальный фильтр: содержит «" + bad + "»";
            }
        }
        return "локальный фильтр";
    }
}
