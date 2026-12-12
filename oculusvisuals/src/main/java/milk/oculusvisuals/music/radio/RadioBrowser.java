package milk.oculusvisuals.music.radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.music.api.Http;
import milk.oculusvisuals.music.model.MusicError;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Каталог Radio Browser (radio-browser.info): открытый API без ключа. Сервер выбирается из списка
 * {@code all.api.radio-browser.info/json/servers} (запасной — de1), каждый запрос несёт User-Agent
 * «OculusVisuals/версия», в выдаче только рабочие станции (hidebroken), сортировка по популярности.
 * Ответы кэшируются на 5 минут, при включении станции отправляется «клик» — так просит каталог.
 */
public final class RadioBrowser {
    public enum Order {
        POPULAR("clickcount"), VOTES("votes");
        final String key;
        Order(String key) { this.key = key; }
    }

    /**
     * Запрос каталога: часть названия, тег (жанр), код страны (ISO 3166-1 alpha-2). Пустые поля не учитываются.
     * tagExact — тег целиком (иначе «rap» находит и «discography»).
     */
    public record Query(String name, String tag, boolean tagExact, String countryCode, Order order) {
        public Query(String name, String tag, String countryCode, Order order) { this(name, tag, false, countryCode, order); }

        public Query {
            name = name == null ? "" : name.trim();
            tag = tag == null ? "" : tag.trim();
            countryCode = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
            order = order == null ? Order.POPULAR : order;
        }
    }

    public static final int PAGE = 40;
    static final String FALLBACK = "de1.api.radio-browser.info";
    private static final long CACHE_MS = 5 * 60_000L;

    private record Cached(long at, List<RadioStation> list) {}

    private final Map<String, Cached> cache = new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Cached> e) { return size() > 48; }
    };
    private volatile String server;
    private volatile CompletableFuture<String> serverLookup;

    private static RadioBrowser instance;

    public static synchronized RadioBrowser get() {
        if (instance == null) instance = new RadioBrowser();
        return instance;
    }

    // ------------------------------------------------------------------ запросы
    /** Страница выдачи (offset — с какой станции). Дубли одной станции схлопнуты, лучший поток — первым. */
    public CompletableFuture<List<RadioStation>> search(Query q, int offset) {
        String path = searchPath(q, offset, PAGE);
        synchronized (cache) {
            Cached c = cache.get(path);
            if (c != null && System.currentTimeMillis() - c.at < CACHE_MS) return CompletableFuture.completedFuture(c.list);
        }
        return fetch(path, true).thenApply(body -> {
            List<RadioStation> list = Collections.unmodifiableList(parse(body));
            synchronized (cache) { cache.put(path, new Cached(System.currentTimeMillis(), list)); }
            return list;
        });
    }

    /** Сообщить каталогу, что станцию включили (счётчик популярности). Ошибки не важны. */
    public void click(String uuid) {
        if (uuid == null || uuid.isBlank()) return;
        fetch("/json/url/" + Http.enc(uuid), false).exceptionally(t -> null);
    }

    /** Свежие данные станции по uuid (например, если поток сменился). */
    public CompletableFuture<RadioStation> byUuid(String uuid) {
        return fetch("/json/stations/byuuid?uuids=" + Http.enc(uuid), true).thenApply(body -> {
            List<RadioStation> l = parse(body);
            return l.isEmpty() ? null : l.get(0);
        });
    }

    /** Путь запроса поиска (без сервера). Порядок параметров постоянный — он же ключ кэша. */
    static String searchPath(Query q, int offset, int limit) {
        StringBuilder sb = new StringBuilder("/json/stations/search?hidebroken=true");
        if (!q.name().isEmpty()) sb.append("&name=").append(Http.enc(q.name()));
        if (!q.tag().isEmpty()) sb.append("&tag=").append(Http.enc(q.tag())).append(q.tagExact() ? "&tagExact=true" : "");
        if (!q.countryCode().isEmpty()) sb.append("&countrycode=").append(Http.enc(q.countryCode()));
        sb.append("&order=").append(q.order().key).append("&reverse=true");
        sb.append("&limit=").append(limit).append("&offset=").append(Math.max(0, offset));
        return sb.toString();
    }

    // ------------------------------------------------------------------ разбор
    /** Ответ /json/stations/* → станции (дубли схлопнуты, см. {@link #dedupe}). */
    public static List<RadioStation> parse(String json) {
        List<RadioStation> out = new ArrayList<>();
        JsonElement root;
        try { root = JsonParser.parseString(json); } catch (Exception e) { return out; }
        if (root == null || !root.isJsonArray()) return out;
        for (JsonElement e : root.getAsJsonArray()) {
            if (!e.isJsonObject()) continue;
            RadioStation s = station(e.getAsJsonObject());
            if (s != null) out.add(s);
        }
        return dedupe(out);
    }

    static RadioStation station(JsonObject o) {
        String uuid = str(o, "stationuuid");
        String url = str(o, "url_resolved");
        if (url == null || url.isBlank()) url = str(o, "url");
        if (uuid == null || url == null || url.isBlank()) return null;
        String name = str(o, "name");
        return new RadioStation(uuid, name == null ? "" : name.trim(), url.trim(), str(o, "homepage"), str(o, "favicon"),
                str(o, "tags"), str(o, "country"), str(o, "countrycode"), str(o, "codec"), (int) num(o, "bitrate"),
                num(o, "hls") == 1, (int) num(o, "votes"), (int) num(o, "clickcount"));
    }

    /**
     * В каталоге одна станция часто записана несколько раз (разные потоки: AAC 64, MP3 128, OGG…). Схлопываем по
     * названию и стране и оставляем поток, который мод сыграет лучше: поддерживаемый → MP3 → AAC → битрейт → популярность.
     * Порядок выдачи (популярность) сохраняется по первому вхождению.
     */
    public static List<RadioStation> dedupe(List<RadioStation> list) {
        Map<String, RadioStation> best = new LinkedHashMap<>();
        for (RadioStation s : list) {
            String key = normalize(s.name()) + "|" + (s.countryCode() == null ? "" : s.countryCode().toUpperCase(Locale.ROOT));
            if (normalize(s.name()).isEmpty()) key = "#" + s.uuid();
            RadioStation cur = best.get(key);
            if (cur == null || score(s) > score(cur)) best.put(key, s);   // замена не меняет место в выдаче
        }
        return new ArrayList<>(best.values());
    }

    /** Лучший поток из вариантов одной станции (или null). */
    public static RadioStation pick(List<RadioStation> variants) {
        RadioStation b = null;
        for (RadioStation s : variants) if (b == null || score(s) > score(b)) b = s;
        return b;
    }

    static long score(RadioStation s) {
        long sc = s.supported() ? 1_000_000 : 0;
        String c = s.codecLabel();
        if (c.startsWith("MP3")) sc += 300_000;
        else if (c.startsWith("AAC")) sc += 200_000;
        else if (c.equals("?")) sc += 100_000;
        sc += Math.min(Math.max(0, s.bitrate()), 320) * 100L;
        sc += Math.min(Math.max(0, s.clicks()), 99);
        return sc;
    }

    static String normalize(String name) {
        if (name == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char ch = Character.toLowerCase(name.charAt(i));
            if (Character.isLetterOrDigit(ch)) sb.append(ch == 'ё' ? 'е' : ch);
        }
        return sb.toString();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    private static long num(JsonObject o, String k) {
        try { JsonElement e = o.get(k); return e == null || e.isJsonNull() ? 0 : e.getAsLong(); } catch (Exception ex) { return 0; }
    }

    // ------------------------------------------------------------------ сеть
    static String userAgent() {
        String v;
        try { v = milk.oculusvisuals.OculusVisuals.version(); } catch (Throwable t) { v = "dev"; }
        return "OculusVisuals/" + v;
    }

    /** Живой сервер каталога: случайный из /json/servers, при ошибке — запасной. */
    private CompletableFuture<String> server() {
        String s = server;
        if (s != null) return CompletableFuture.completedFuture(s);
        CompletableFuture<String> f = serverLookup;
        if (f != null) return f;
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://all.api.radio-browser.info/json/servers"))
                .timeout(Duration.ofSeconds(8)).setHeader("User-Agent", userAgent()).GET().build();
        f = Http.CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).handle((r, err) -> {
            String pick = null;
            if (err == null && r.statusCode() == 200) pick = pickServer(r.body());
            pick = pick == null ? FALLBACK : pick;
            server = pick;
            serverLookup = null;
            return pick;
        });
        serverLookup = f;
        return f;
    }

    /** Случайное имя сервера из ответа /json/servers (без повторов имён), null — список пуст. */
    static String pickServer(String json) {
        List<String> names = new ArrayList<>();
        try {
            JsonArray a = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement e : a) {
                String n = e.isJsonObject() ? str(e.getAsJsonObject(), "name") : null;
                if (n != null && n.endsWith(".radio-browser.info") && !names.contains(n)) names.add(n);
            }
        } catch (Exception ignored) {}
        return names.isEmpty() ? null : names.get(ThreadLocalRandom.current().nextInt(names.size()));
    }

    /** GET пути на текущем сервере; при сетевой ошибке — один повтор на запасном. */
    private CompletableFuture<String> fetch(String path, boolean retry) {
        return server().thenCompose(host -> get("https://" + host + path).handle((body, err) -> {
            if (err == null) return CompletableFuture.completedFuture(body);
            if (!retry) return CompletableFuture.<String>failedFuture(err);
            server = null;   // в следующий раз выберем заново
            String alt = FALLBACK.equals(host) ? null : FALLBACK;
            if (alt == null) return CompletableFuture.<String>failedFuture(MusicError.RADIO_CATALOG.fail(String.valueOf(err)));
            return get("https://" + alt + path).exceptionally(t -> { throw MusicError.RADIO_CATALOG.fail(String.valueOf(t)); });
        }).thenCompose(f -> f));
    }

    private CompletableFuture<String> get(String url) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                .setHeader("User-Agent", userAgent()).setHeader("Accept", "application/json").GET().build();
        return Http.CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(r -> {
            if (r.statusCode() != 200) throw MusicError.RADIO_CATALOG.fail("HTTP " + r.statusCode());
            return r.body();
        });
    }
}
