package milk.oculusvisuals.music.radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.music.api.Http;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Обложка трека из эфира по названию — iTunes Search API (без ключа). Один запрос на каждое новое название
 * (а не на кадр), ответы кэшируются (в т. ч. «не нашлось»), пока ответа нет — показывается логотип станции.
 */
public final class TrackCovers {
    private static final Map<String, String> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 160; }
    };
    private static final Set<String> PENDING = new HashSet<>();
    private static long lastRequest;

    private TrackCovers() {}

    /** Адрес обложки для «Исполнитель - Трек» или null (ещё ищем / не нашли / не похоже на песню). */
    public static String get(String streamTitle) {
        String term = term(streamTitle);
        if (term == null) return null;
        synchronized (CACHE) {
            String v = CACHE.get(term);
            if (v != null) return v.isEmpty() ? null : v;
            if (PENDING.contains(term)) return null;
            long now = System.currentTimeMillis();
            if (now - lastRequest < 1500) return null;   // названия сменились пачкой — спросим чуть позже
            lastRequest = now;
            PENDING.add(term);
        }
        String url = "https://itunes.apple.com/search?term=" + Http.enc(term) + "&entity=song&limit=1";
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).setHeader("User-Agent", RadioBrowser.userAgent()).GET().build();
        } catch (IllegalArgumentException e) {
            synchronized (CACHE) { PENDING.remove(term); CACHE.put(term, ""); }
            return null;
        }
        Http.CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).whenComplete((r, err) -> {
            String art = err == null && r.statusCode() == 200 ? artwork(r.body()) : null;
            synchronized (CACHE) {
                PENDING.remove(term);
                // ошибка сети / 403 (лимит iTunes) — не запоминаем навсегда, попробуем на следующем треке
                if (art != null || (err == null && r.statusCode() == 200)) CACHE.put(term, art == null ? "" : art);
            }
        });
        return null;
    }

    /** Строка поиска из названия: только «Исполнитель - Трек», без пометок в скобках; иначе null. */
    static String term(String title) {
        if (title == null) return null;
        String t = title.replaceAll("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]", " ").replaceAll("\\s+", " ").trim();
        if (!(t.contains(" - ") || t.contains(" – ") || t.contains(" — "))) return null;
        if (t.length() < 4 || t.length() > 160) return null;
        String low = t.toLowerCase();
        if (low.contains("реклама") || low.contains("advert") || low.contains("jingle") || low.contains("джингл")) return null;
        return t.replace(" – ", " ").replace(" — ", " ").replace(" - ", " ");
    }

    /** Ответ iTunes Search → обложка 600×600 (или null). */
    static String artwork(String json) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            JsonArray res = o.getAsJsonArray("results");
            if (res == null || res.isEmpty()) return null;
            JsonElement a = res.get(0).getAsJsonObject().get("artworkUrl100");
            if (a == null || a.isJsonNull()) return null;
            return a.getAsString().replace("100x100bb", "600x600bb");
        } catch (Exception e) {
            return null;
        }
    }
}
