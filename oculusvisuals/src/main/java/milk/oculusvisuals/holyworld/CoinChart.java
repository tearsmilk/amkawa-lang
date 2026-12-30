package milk.oculusvisuals.holyworld;

import milk.oculusvisuals.holyworld.HwModel.Trade;

import java.util.ArrayList;
import java.util.List;

/**
 * Математика графика курса без отрисовки: выборка окна, разбиение на непрерывные куски по покрытию истории (разрывы),
 * прореживание (усреднение по корзинам по ширине графика), сводка, ближайшая сделка и «круглые» деления осей.
 */
public final class CoinChart {
    private CoinChart() {}

    /** Окна графика: подпись и длина. */
    public enum Window {
        MIN10("10 мин", 10 * 60_000L), HOUR1("1 ч", 3_600_000L), HOUR3("3 ч", 3 * 3_600_000L), HOUR6("6 ч", 6 * 3_600_000L);

        public final String label;
        public final long ms;

        Window(String label, long ms) { this.label = label; this.ms = ms; }

        public static Window byIndex(int i) { return values()[Math.max(0, Math.min(values().length - 1, i))]; }
    }

    /**
     * Сводка за окно. base — опорный курс начала окна ({@link HwParse#changeBase}), change — последняя сделка минус base,
     * changePct — в процентах, direction — знак изменения (0 — меньше 0,05 %).
     */
    public record Stats(int count, double base, double last, double min, double max, double avg, long firstTime, long lastTime) {
        public int direction() { return HwParse.direction(base, last); }
        public double change() { return direction() == 0 ? 0 : last - base; }
        public double changePct() { return direction() == 0 || base == 0 ? 0 : (last - base) / base * 100; }
    }

    /** Готовый к отрисовке ряд: непрерывные куски (каждый — точки по времени), сделки окна без мусора и сводка (null — пусто). */
    public record Series(List<List<Trade>> segments, List<Trade> trades, Stats stats) {
        public boolean empty() { return trades.isEmpty(); }
    }

    /**
     * Всё для окна [from, to]: сделки → без выбросов → куски по покрытию → не больше buckets точек на всё окно.
     * windowTrades может начинаться раньше from (соседи для фильтра) — такие сделки в ряд не попадают.
     * spans — отрезки покрытия истории (см. {@link CoinHistory}).
     */
    public static Series series(List<Trade> windowTrades, List<long[]> spans, long from, long to, int buckets) {
        List<Trade> filtered = HwParse.withoutOutliers(windowTrades);
        List<Trade> clean = new ArrayList<>();
        // сделки до окна (контекст для фильтра, см. CoinHistory.windowWithContext) в ряд не входят
        if (filtered != null) for (Trade t : filtered) if (t.time() >= from && t.time() <= to) clean.add(t);
        List<List<Trade>> out = new ArrayList<>();
        for (List<Trade> seg : segments(clean, spans)) out.add(bin(seg, from, to, buckets));
        return new Series(out, clean, stats(clean));
    }

    /**
     * Разбивает сделки (по возрастанию времени) на непрерывные куски: соседние сделки соединяются, только если обе
     * лежат в одном отрезке покрытия — иначе между ними пропуск (игра была выключена), и линия рвётся.
     */
    public static List<List<Trade>> segments(List<Trade> trades, List<long[]> spans) {
        List<List<Trade>> out = new ArrayList<>();
        List<Trade> cur = null;
        int curSpan = -2;
        for (Trade t : trades) {
            int s = spanOf(spans, t.time());
            if (cur == null || s < 0 || s != curSpan) {
                cur = new ArrayList<>();
                out.add(cur);
            }
            cur.add(t);
            curSpan = s;
        }
        return out;
    }

    private static int spanOf(List<long[]> spans, long time) {
        for (int i = 0; i < spans.size(); i++) if (time >= spans.get(i)[0] && time <= spans.get(i)[1]) return i;
        return -1;
    }

    /**
     * Прореживание: окно [from, to] делится на buckets корзин, сделки одной корзины усредняются (и курс, и время).
     * Если сделок не больше, чем корзин, — как есть.
     */
    public static List<Trade> bin(List<Trade> seg, long from, long to, int buckets) {
        if (buckets <= 0 || seg.size() <= buckets || to <= from) return new ArrayList<>(seg);
        List<Trade> out = new ArrayList<>();
        double span = to - from;
        int curB = Integer.MIN_VALUE, n = 0;
        double sumR = 0, sumT = 0;
        for (Trade t : seg) {
            int b = (int) Math.floor((t.time() - from) / span * buckets);
            if (b != curB && n > 0) {
                out.add(new Trade(sumR / n, Math.round(sumT / n)));
                n = 0; sumR = 0; sumT = 0;
            }
            curB = b;
            n++;
            sumR += t.rate();
            sumT += t.time();
        }
        if (n > 0) out.add(new Trade(sumR / n, Math.round(sumT / n)));
        return out;
    }

    /** Сводка по сделкам (по возрастанию времени); пусто — null. */
    public static Stats stats(List<Trade> trades) {
        if (trades == null || trades.isEmpty()) return null;
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE, sum = 0;
        for (Trade t : trades) { min = Math.min(min, t.rate()); max = Math.max(max, t.rate()); sum += t.rate(); }
        Trade f = trades.getFirst(), l = trades.getLast();
        return new Stats(trades.size(), HwParse.changeBase(trades), l.rate(), min, max, sum / trades.size(), f.time(), l.time());
    }

    /** Ближайшая по времени сделка (trades по возрастанию времени) или null. */
    public static Trade nearest(List<Trade> trades, long time) {
        if (trades == null || trades.isEmpty()) return null;
        int lo = 0, hi = trades.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (trades.get(mid).time() < time) lo = mid + 1; else hi = mid;
        }
        Trade a = trades.get(lo);
        if (lo > 0) {
            Trade b = trades.get(lo - 1);
            if (Math.abs(b.time() - time) <= Math.abs(a.time() - time)) return b;
        }
        return a;
    }

    /** «Круглый» шаг делений (1, 2, 2,5, 5 × 10^k), чтобы на диапазоне вышло около target делений. */
    public static double niceStep(double range, int target) {
        if (!(range > 0) || target <= 0) return 1;
        double raw = range / target, mag = Math.pow(10, Math.floor(Math.log10(raw))), f = raw / mag;
        double nice = f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10;
        return nice * mag;
    }

    /** Курс с разделителями тысяч (пробел): «162 400», дробный ниже тысячи — «12,50» → «12.50». */
    public static String rate(double r) {
        String s = r >= 1000 || r == Math.rint(r) ? String.format(java.util.Locale.ROOT, "%,.0f", r) : String.format(java.util.Locale.ROOT, "%,.2f", r);
        return s.replace(',', ' ');
    }

    private static final long[] TIME_STEPS = {60_000L, 2 * 60_000L, 5 * 60_000L, 10 * 60_000L, 15 * 60_000L, 30 * 60_000L,
            3_600_000L, 2 * 3_600_000L, 3 * 3_600_000L};

    /** Шаг подписей времени: наименьший из «человеческих», при котором подписей не больше maxLabels. */
    public static long timeStep(long windowMs, int maxLabels) {
        for (long s : TIME_STEPS) if (windowMs / s <= maxLabels) return s;
        return TIME_STEPS[TIME_STEPS.length - 1];
    }
}
