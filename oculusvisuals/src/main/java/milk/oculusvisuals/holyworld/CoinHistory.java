package milk.oculusvisuals.holyworld;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.holyworld.HwModel.Trade;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

/**
 * Локальная история курса монет. API HolyWorld отдаёт не больше 100 последних сделок (Lite — это ~6 минут), поэтому
 * мод сам копит сделки: каждый удачный ответ API складывается сюда без дублей (ключ — время сделки + курс).
 * <p>
 * Кроме сделок хранится «покрытие» — отрезки времени, за которые история точно полная: ответ из последних N сделок
 * покрывает время от самой старой из них до момента запроса. Между отрезками покрытия (игра была выключена, нет связи)
 * график рисует честный разрыв, а не прямую через пропуск. Хранится не меньше {@link #KEEP_MS}, старое обрезается.
 * Потокобезопасно: пишет сетевой поток, читает клиентский.
 */
public final class CoinHistory {
    /** Сколько истории держим (минимум сутки, с запасом). */
    public static final long KEEP_MS = 26 * 3_600_000L;
    private static final int FORMAT = 1;

    /** Сделки по ключу (время, курс) — упорядочены по времени, дубли отбрасываются сами. */
    private final TreeMap<Key, Trade> trades = new TreeMap<>();
    /** Отрезки покрытия [from, to], не пересекаются, по возрастанию. */
    private final List<long[]> spans = new ArrayList<>();
    private long version;
    private long savedVersion;

    private record Key(long time, long rateBits) implements Comparable<Key> {
        static Key of(Trade t) { return new Key(t.time(), Double.doubleToLongBits(t.rate())); }
        @Override public int compareTo(Key o) {
            int c = Long.compare(time, o.time);
            return c != 0 ? c : Long.compare(rateBits, o.rateBits);
        }
    }

    /** Меняется при каждом изменении — для кэша графика. */
    public synchronized long version() { return version; }

    public synchronized int size() { return trades.size(); }

    /** Есть несохранённые изменения. */
    public synchronized boolean dirty() { return version != savedVersion; }

    /**
     * Ответ API: сделки (в любом порядке) и время запроса. Добавляет новые сделки и отрезок покрытия
     * [самая старая сделка ответа, fetchedAt]. Пустой ответ ничего не покрывает. true — что-то изменилось.
     */
    public synchronized boolean add(List<Trade> batch, long fetchedAt) {
        if (batch == null || batch.isEmpty()) return false;
        boolean changed = false;
        long oldest = Long.MAX_VALUE;
        for (Trade t : batch) {
            if (t == null || !Double.isFinite(t.rate()) || t.time() <= 0) continue;
            oldest = Math.min(oldest, t.time());
            if (trades.putIfAbsent(Key.of(t), t) == null) changed = true;
        }
        if (oldest == Long.MAX_VALUE) return false;
        if (cover(oldest, Math.max(oldest, fetchedAt))) changed = true;
        if (changed) version++;
        return changed;
    }

    /** Добавить отрезок покрытия, слив с пересекающимися / смежными. true — покрытие изменилось. */
    private boolean cover(long from, long to) {
        for (long[] s : spans) if (s[0] <= from && s[1] >= to) return false;
        List<long[]> out = new ArrayList<>();
        long a = from, b = to;
        int i = 0;
        while (i < spans.size() && spans.get(i)[1] < a) out.add(spans.get(i++));
        while (i < spans.size() && spans.get(i)[0] <= b) {
            a = Math.min(a, spans.get(i)[0]);
            b = Math.max(b, spans.get(i)[1]);
            i++;
        }
        out.add(new long[]{a, b});
        while (i < spans.size()) out.add(spans.get(i++));
        spans.clear();
        spans.addAll(out);
        return true;
    }

    /** Обрезать всё старше now - keepMs. true — что-то удалили. */
    public synchronized boolean prune(long now, long keepMs) {
        long cut = now - keepMs;
        boolean changed = false;
        while (!trades.isEmpty() && trades.firstKey().time() < cut) { trades.pollFirstEntry(); changed = true; }
        for (int i = spans.size() - 1; i >= 0; i--) {
            long[] s = spans.get(i);
            if (s[1] < cut) { spans.remove(i); changed = true; }
            else if (s[0] < cut) { s[0] = cut; changed = true; }
        }
        if (changed) version++;
        return changed;
    }

    /** Сделки в окне [from, to] по возрастанию времени. */
    public synchronized List<Trade> window(long from, long to) {
        if (from > to) return List.of();
        return new ArrayList<>(trades.subMap(new Key(from, Long.MIN_VALUE), true, new Key(to, Long.MAX_VALUE), true).values());
    }

    /**
     * Сделки окна [from, to] и до context сделок перед ним — чтобы фильтр мусора видел соседей и в начале окна
     * (на Prime в окне бывает всего пара сделок, и обе — обмены по 1 монете).
     */
    public synchronized List<Trade> windowWithContext(long from, long to, int context) {
        if (from > to) return List.of();
        List<Trade> out = new ArrayList<>();
        var before = trades.headMap(new Key(from, Long.MIN_VALUE), false).descendingMap().values().iterator();
        for (int i = 0; i < context && before.hasNext(); i++) out.add(before.next());
        java.util.Collections.reverse(out);
        out.addAll(trades.subMap(new Key(from, Long.MIN_VALUE), true, new Key(to, Long.MAX_VALUE), true).values());
        return out;
    }

    /** Последняя сделка без мусора (по последним 11) или null. */
    public synchronized Trade lastClean() {
        if (trades.isEmpty()) return null;
        List<Trade> tail = new ArrayList<>();
        var it = trades.descendingMap().values().iterator();
        for (int i = 0; i < 11 && it.hasNext(); i++) tail.add(it.next());
        java.util.Collections.reverse(tail);
        List<Trade> clean = HwParse.withoutOutliers(tail);
        return clean.getLast();
    }

    /** Отрезки покрытия, пересекающие [from, to] (копия). */
    public synchronized List<long[]> spans(long from, long to) {
        List<long[]> out = new ArrayList<>();
        for (long[] s : spans) if (s[1] >= from && s[0] <= to) out.add(new long[]{s[0], s[1]});
        return out;
    }

    /** С какого времени копится история (0 — данных нет). */
    public synchronized long since() { return spans.isEmpty() ? 0 : spans.getFirst()[0]; }

    /** Последняя сделка или null. */
    public synchronized Trade last() { return trades.isEmpty() ? null : trades.lastEntry().getValue(); }

    // ------------------------------------------------------------------------------------------------ JSON

    /** {"format":1,"trades":[[время, курс], …],"spans":[[from, to], …]} */
    public synchronized JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("format", FORMAT);
        JsonArray ts = new JsonArray();
        for (Trade t : trades.values()) {
            JsonArray a = new JsonArray();
            a.add(t.time());
            a.add(t.rate());
            ts.add(a);
        }
        o.add("trades", ts);
        JsonArray ss = new JsonArray();
        for (long[] s : spans) {
            JsonArray a = new JsonArray();
            a.add(s[0]);
            a.add(s[1]);
            ss.add(a);
        }
        o.add("spans", ss);
        return o;
    }

    /** Загрузить из JSON (заменяет содержимое). Кривые элементы пропускаются, чужой формат — пустая история. */
    public synchronized void fromJson(JsonElement e) {
        trades.clear();
        spans.clear();
        if (e != null && e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("trades") && o.get("trades").isJsonArray()) {
                for (JsonElement el : o.getAsJsonArray("trades")) {
                    try {
                        JsonArray a = el.getAsJsonArray();
                        Trade t = new Trade(a.get(1).getAsDouble(), a.get(0).getAsLong());
                        if (Double.isFinite(t.rate()) && t.time() > 0) trades.putIfAbsent(Key.of(t), t);
                    } catch (Exception ignored) {}
                }
            }
            if (o.has("spans") && o.get("spans").isJsonArray()) {
                List<long[]> raw = new ArrayList<>();
                for (JsonElement el : o.getAsJsonArray("spans")) {
                    try {
                        JsonArray a = el.getAsJsonArray();
                        long from = a.get(0).getAsLong(), to = a.get(1).getAsLong();
                        if (from > 0 && to >= from) raw.add(new long[]{from, to});
                    } catch (Exception ignored) {}
                }
                raw.sort((x, y) -> Long.compare(x[0], y[0]));
                for (long[] s : raw) cover(s[0], s[1]);
            }
        }
        version++;
        savedVersion = version;
    }

    /** Прочитать файл; нет файла или он битый — пустая история. */
    public void load(Path file) {
        try {
            if (Files.isRegularFile(file)) {
                fromJson(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)));
                return;
            }
        } catch (Exception ignored) {}
        fromJson(null);
    }

    /** Записать в файл атомарно (через временный). */
    public void save(Path file) throws IOException {
        String json;
        long v;
        synchronized (this) { json = toJson().toString(); v = version; }
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, json, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        synchronized (this) { savedVersion = Math.max(savedVersion, v); }
    }

    /** Все сделки (для тестов). */
    public synchronized List<Trade> all() { return Collections.unmodifiableList(new ArrayList<>(trades.values())); }
}
