package milk.oculusvisuals.holyworld;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.holyworld.HwModel.Candidate;
import milk.oculusvisuals.holyworld.HwModel.Event;
import milk.oculusvisuals.holyworld.HwModel.PrimeEvent;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import milk.oculusvisuals.holyworld.HwModel.Voting;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Разбор ответов API HolyWorld. Всё терпимо к неожиданной форме: лишние поля игнорируются, кривые записи
 * пропускаются, вместо исключений — пустые коллекции.
 */
public final class HwParse {
    private HwParse() {}

    /** Коды цвета Minecraft: &a / §a, &#RRGGBB, &x&R&R&G&G&B&B. */
    private static final Pattern CODES = Pattern.compile("[&§]x(?:[&§][0-9a-fA-F]){6}|[&§]#[0-9a-fA-F]{6}|[&§][0-9a-fk-orA-FK-OR]");

    /** Убирает цветовые коды и лишние пробелы. */
    public static String clean(String s) {
        if (s == null) return "";
        return CODES.matcher(s).replaceAll("").replaceAll("\\s+", " ").trim();
    }

    /** /v1/servers: {id: имя} или (с ?id=) {id, display}. Имена очищены; порядок — как пришёл. */
    public static Map<String, String> servers(JsonElement e) {
        Map<String, String> out = new LinkedHashMap<>();
        if (e == null || !e.isJsonObject()) return out;
        JsonObject o = e.getAsJsonObject();
        if (o.has("id") && o.has("display") && str(o, "id") != null) {
            out.put(str(o, "id"), clean(str(o, "display")));
            return out;
        }
        for (var en : o.entrySet()) {
            JsonElement v = en.getValue();
            if (v.isJsonPrimitive()) out.put(en.getKey(), clean(v.getAsString()));
            else if (v.isJsonObject()) {
                String d = str(v.getAsJsonObject(), "display");
                if (d == null) d = str(v.getAsJsonObject(), "name");
                out.put(en.getKey(), clean(d == null ? en.getKey() : d));
            }
        }
        return out;
    }

    /** /v1/events: без server — {server: [события]}; массив (с ?server=) кладётся под ключ fallbackServer. */
    public static Map<String, List<Event>> events(JsonElement e, String fallbackServer) {
        return perServer(e, fallbackServer, HwParse::event);
    }

    /** /v1/votings — та же форма, что у событий. */
    public static Map<String, List<Voting>> votings(JsonElement e, String fallbackServer) {
        return perServer(e, fallbackServer, HwParse::voting);
    }

    /** /v1/coins-trades: [{rate, datetime}] → по возрастанию времени (последняя сделка — в конце). */
    public static List<Trade> trades(JsonElement e) {
        List<Trade> out = new ArrayList<>();
        if (e == null || !e.isJsonArray()) return out;
        for (JsonElement el : e.getAsJsonArray()) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            try {
                double rate = o.get("rate").getAsDouble();
                long time = o.get("datetime").getAsLong();
                if (Double.isFinite(rate)) out.add(new Trade(rate, time));
            } catch (Exception ignored) {}
        }
        out.sort(Comparator.comparingLong(Trade::time));
        return out;
    }

    /** Во сколько раз сделка может отличаться от скользящей медианы соседей, чтобы не считаться мусором. */
    public static final double OUTLIER_RATIO = 4;
    /** Соседей с каждой стороны для скользящей медианы. */
    private static final int OUTLIER_HALF = 5;

    /**
     * Убирает мусор из сделок: на Prime встречаются обмены по 1–100 монет при курсе ~12 000 и одиночные сделки ×10
     * (40 000 при обычных 4 000) — из-за них график превращается в пилу, а процент изменения теряет смысл.
     * Сделка выбрасывается, если она дешевле или дороже скользящей медианы соседей (окно из 11 сделок вокруг неё,
     * у краёв списка сдвинутое внутрь; сама сделка входит) больше чем в {@link #OUTLIER_RATIO} раза. Скользящая, а не общая медиана —
     * потому что курс Prime за несколько дней честно меняется в разы, и общая медиана выбросила бы целый период.
     * Порядок сохраняется. Меньше 3 сделок — как есть; если выброшено бы всё — тоже как есть.
     */
    public static List<Trade> withoutOutliers(List<Trade> trades) {
        if (trades == null || trades.size() < 3) return trades;
        int n = trades.size();
        double[] buf = new double[OUTLIER_HALF * 2 + 1];
        List<Trade> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            // окно соседей фиксированной ширины, у краёв сдвигается внутрь — иначе пара мусорных сделок в самом
            // конце (на Prime они идут подряд) сама задаёт медиану
            int win = Math.min(n, OUTLIER_HALF * 2 + 1);
            int a = Math.max(0, Math.min(i - OUTLIER_HALF, n - win)), b = a + win - 1, k = 0;
            for (int j = a; j <= b; j++) buf[k++] = trades.get(j).rate();
            java.util.Arrays.sort(buf, 0, k);
            double med = k % 2 == 1 ? buf[k / 2] : (buf[k / 2 - 1] + buf[k / 2]) / 2;
            double r = trades.get(i).rate();
            if (med <= 0 || (r >= med / OUTLIER_RATIO && r <= med * OUTLIER_RATIO)) out.add(trades.get(i));
        }
        return out.isEmpty() ? trades : out;
    }

    /**
     * Опорный курс для «изменения за окно»: медиана первых ~10 % сделок (не меньше 3, если столько есть), а не первая
     * сделка — чтобы одиночный выброс в начале окна не ломал процент.
     */
    public static double changeBase(List<Trade> trades) {
        if (trades == null || trades.isEmpty()) return 0;
        int n = trades.size(), k = Math.min(n, Math.max(3, (int) Math.ceil(n * 0.1)));
        double[] r = new double[k];
        for (int i = 0; i < k; i++) r[i] = trades.get(i).rate();
        java.util.Arrays.sort(r);
        return k % 2 == 1 ? r[k / 2] : (r[k / 2 - 1] + r[k / 2]) / 2;
    }

    /**
     * Направление изменения: +1 рост, −1 падение, 0 — без изменения (меньше 0,05 %). Стрелка и знак процента
     * берутся из одного этого сравнения, поэтому всегда совпадают.
     */
    public static int direction(double base, double last) {
        if (base <= 0) return 0;
        double pct = (last - base) / base * 100;
        return Math.abs(pct) < 0.05 ? 0 : pct > 0 ? 1 : -1;
    }

    // ---------------------------------------------------------------------------------------------------- Prime (v2)

    /**
     * /v2/prime/events/current: [{id:{uuid}, server, plugin, template, state, scheduledAt, startedAt}].
     * Не массив (например, problem+json об ошибке) — null: клиент считает это сбоем и оставляет прошлые данные.
     */
    public static List<PrimeEvent> primeCurrent(JsonElement e) {
        if (e == null || !e.isJsonArray()) return null;
        List<PrimeEvent> out = new ArrayList<>();
        for (JsonElement el : e.getAsJsonArray()) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            try {
                String uuid = o.has("id") && o.get("id").isJsonObject() ? str(o.getAsJsonObject("id"), "uuid") : str(o, "id");
                String template = firstNonBlank(str(o, "template"), str(o, "plugin"));
                if (template == null) continue;
                String server = clean(nz(str(o, "server")));
                long scheduled = time(o, "scheduledAt"), started = time(o, "startedAt");
                if (uuid == null) uuid = template + "@" + server + "@" + (started != 0 ? started : scheduled);
                out.add(new PrimeEvent(uuid, server, nz(str(o, "plugin")), template, nz(str(o, "state")).toUpperCase(java.util.Locale.ROOT), scheduled, started));
            } catch (Exception ignored) {}
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * /v2/prime/events/timetable: {eventId: "ISO-время следующего запуска"} → {id: мс с эпохи}, порядок как пришёл.
     * Кривые значения пропускаются; не объект — null.
     */
    public static Map<String, Long> timetable(JsonElement e) {
        if (e == null || !e.isJsonObject()) return null;
        JsonObject o = e.getAsJsonObject();
        if (o.has("type") && o.has("title") && (o.has("detail") || o.has("instance"))) return null;   // problem+json, пришедший с кодом 200
        Map<String, Long> out = new LinkedHashMap<>();
        for (var en : o.entrySet()) {
            long t = time(o, en.getKey());
            if (t != 0) out.put(en.getKey(), t);
        }
        return Collections.unmodifiableMap(out);
    }

    /** Время из поля: ISO 8601 («2026-12-29T08:00:00Z», со смещением или без) или число мс. 0 — нет / не разобрать. */
    static long time(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull() || !o.get(key).isJsonPrimitive()) return 0;
        var p = o.get(key).getAsJsonPrimitive();
        if (p.isNumber()) return p.getAsLong();
        return parseTime(p.getAsString());
    }

    /** ISO 8601 → мс с эпохи; 0 — не разобрать. Без зоны считается UTC. */
    public static long parseTime(String s) {
        if (s == null || s.isBlank()) return 0;
        s = s.trim();
        try { return Instant.parse(s).toEpochMilli(); } catch (Exception ignored) {}
        try { return OffsetDateTime.parse(s).toInstant().toEpochMilli(); } catch (Exception ignored) {}
        try { return java.time.LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(); }
        catch (Exception ignored) {}
        return 0;
    }

    /** /v1/health → true, если {status:"ok"}. */
    public static boolean healthy(JsonElement e) {
        return e != null && e.isJsonObject() && "ok".equalsIgnoreCase(str(e.getAsJsonObject(), "status"));
    }

    // ---------------------------------------------------------------------------------------------------- внутреннее

    private interface Item<T> { T parse(JsonObject o); }

    private static <T> Map<String, List<T>> perServer(JsonElement e, String fallbackServer, Item<T> item) {
        Map<String, List<T>> out = new LinkedHashMap<>();
        if (e == null) return out;
        if (e.isJsonArray()) {
            List<T> list = list(e.getAsJsonArray(), item);
            if (!list.isEmpty()) out.put(fallbackServer == null ? "" : fallbackServer, list);
            return out;
        }
        if (!e.isJsonObject()) return out;
        for (var en : e.getAsJsonObject().entrySet()) {
            if (!en.getValue().isJsonArray()) continue;
            List<T> list = list(en.getValue().getAsJsonArray(), item);
            if (!list.isEmpty()) out.put(en.getKey(), list);
        }
        return out;
    }

    private static <T> List<T> list(JsonArray a, Item<T> item) {
        List<T> out = new ArrayList<>();
        for (JsonElement el : a) {
            if (!el.isJsonObject()) continue;
            try {
                T t = item.parse(el.getAsJsonObject());
                if (t != null) out.add(t);
            } catch (Exception ignored) {}
        }
        return Collections.unmodifiableList(out);
    }

    private static Event event(JsonObject o) {
        String id = str(o, "id");
        JsonObject meta = obj(o, "metadata");
        String name = firstNonBlank(str(meta, "displayName"), str(meta, "name"), str(o, "displayName"), id);
        if (name == null) return null;
        String instance = firstNonBlank(str(o, "instanceId"), id + ":" + name);
        return new Event(instance, id == null ? "" : id, clean(name), nz(firstNonBlank(str(meta, "rare"), str(o, "rare"))));
    }

    private static Voting voting(JsonObject o) {
        String id = str(o, "id");
        JsonObject meta = obj(o, "metadata");
        String title = firstNonBlank(str(meta, "displayName"), str(meta, "name"), str(meta, "title"), str(o, "name"), id, "Голосование");
        List<Candidate> cands = new ArrayList<>();
        if (o.has("candidates") && o.get("candidates").isJsonArray()) {
            for (JsonElement el : o.getAsJsonArray("candidates")) {
                if (!el.isJsonObject()) continue;
                JsonObject c = el.getAsJsonObject();
                JsonObject cm = obj(c, "metadata");
                String cid = str(c, "id");
                String cname = firstNonBlank(str(c, "name"), str(cm, "displayName"), cid);
                if (cname == null) continue;
                long votes = 0;
                try { if (c.has("votes") && !c.get("votes").isJsonNull()) votes = c.get("votes").getAsLong(); } catch (Exception ignored) {}
                cands.add(new Candidate(cid == null ? cname : cid, clean(cname), votes, nz(str(cm, "rare"))));
            }
        }
        String instance = firstNonBlank(str(o, "instanceId"), id, title);
        return new Voting(instance, id == null ? "" : id, clean(title), List.copyOf(cands));
    }

    static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return null;
        JsonElement e = o.get(key);
        return e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static JsonObject obj(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String firstNonBlank(String... s) {
        for (String x : s) if (x != null && !x.isBlank()) return x;
        return null;
    }
}
