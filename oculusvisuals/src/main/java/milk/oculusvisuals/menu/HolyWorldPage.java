package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.ui.Icons;
import milk.oculusvisuals.core.ui.Icons.Icon;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.holyworld.CoinChart;
import milk.oculusvisuals.holyworld.CoinChart.Series;
import milk.oculusvisuals.holyworld.CoinChart.Stats;
import milk.oculusvisuals.holyworld.CoinChart.Window;
import milk.oculusvisuals.holyworld.CoinHistory;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import milk.oculusvisuals.modules.hud.HolyWorldModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Страница «HolyWorld» в меню: вкладки «Сделки по API» (большой график по локальной истории, см. holyworld/CoinHistory)
 * и «Настройки модуля». График: окно 10 мин / 1 ч / 3 ч / 6 ч, Lite / Prime, линия с мягкой заливкой, сетка и подписи,
 * пульсирующая текущая точка, курсор с тултипом; где истории нет (игра была выключена) — честный разрыв.
 * Это курс совершённых сделок из API, а не курс биржи на сервере — так и подписано.
 */
final class HolyWorldPage {
    private static final int UP = 0xFF5FD38A, DOWN = 0xFFE86A5F;
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter HMS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

    private final OculusMenuScreen screen;
    private final Widgets ui;

    // кэш ряда: пересчитывается раз в секунду или при новых данных
    private Series series;
    private List<long[]> spans = List.of();
    private long cacheVersion = -1, cacheSecond, cacheFrom, cacheTo;
    private int cacheWindow = -1, cacheBuckets;
    private boolean cachePrime;

    HolyWorldPage(OculusMenuScreen screen) { this.screen = screen; this.ui = screen.ui; }

    private static String hm(long t) { return HM.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())); }
    private static String hms(long t) { return HMS.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())); }

    void draw(GuiGraphicsExtractor g, Theme t, int px, int py, int pw, int ph) {
        HolyWorldModule mod = ModuleRegistry.get(HolyWorldModule.class);
        screen.glassPanel(g, t, px, py, pw, ph, 22, 0);
        // заголовок: значок, название, вкладки, «‹ Назад»
        int hx = px + 18, hy = py + 18, hs = 46;
        boolean coins = MenuState.hwTab == 0;
        screen.glassPanel(g, t, hx, hy, hs, hs, 14, 0.6f);
        Icons.draw(g, coins ? Icon.CHART : Icon.CROWN, hx + hs / 2f, hy + hs / 2f, 22, t.text);
        Render2D.textCrisp(g, coins ? "Сделки по API" : "HolyWorld", hx + hs + 14, hy + 5, screen.HEAD * 0.95f, t.text, false);
        String sub = coins ? "Курс совершённых сделок из API HolyWorld — не курс биржи на сервере" : "Настройки панели HolyWorld";
        float bw = screen.backChipWidth();
        int tabsW = 300;
        float tabsX = px + pw - 18 - bw - 14 - tabsW;
        Render2D.textCrisp(g, Render2D.trim(sub, (int) ((tabsX - hx - hs - 28) / screen.SMALL)), hx + hs + 14, hy + 28, screen.SMALL, t.textMuted, false);
        ui.segmented(g, t, "hwtabs", tabsX, hy + 9, tabsW, 28, List.of("Сделки по API", "Настройки модуля"), MenuState.hwTab,
                k -> MenuState.hwTab = k);
        screen.backChip(g, t, "hwback", px + pw - 18, hy + 10, screen::goHome);

        int top = hy + hs + 16;
        if (!coins) {
            screen.drawSettings(g, t, mod, px + 4, pw - 8, top, py + ph - 10, null, false);
            return;
        }
        coins(g, t, mod, px + 18, top, pw - 36, py + ph - 16 - top);
    }

    // ================================================================================================ сделки по API

    private void coins(GuiGraphicsExtractor g, Theme t, HolyWorldModule mod, int x, int y, int w, int h) {
        boolean prime = MenuState.coinsPrime != null ? MenuState.coinsPrime : mod.primeNow();
        Window win = Window.byIndex(MenuState.coinsWindow);
        CoinHistory hist = mod.archive().of(prime);
        long now = System.currentTimeMillis();

        // справа сверху — Lite / Prime и окно
        int winW = 280, modeW = 150;
        float wx = x + w - winW, mx = wx - 12 - modeW;
        List<String> wins = new ArrayList<>();
        for (Window v : Window.values()) wins.add(v.label);
        ui.segmented(g, t, "hwwin", wx, y + 4, winW, 28, wins, win.ordinal(), k -> MenuState.coinsWindow = k);
        ui.segmented(g, t, "hwmode", mx, y + 4, modeW, 28, List.of("Lite", "Prime"), prime ? 1 : 0, k -> MenuState.coinsPrime = k == 1);

        // ряд по окну
        int chartBuckets = Math.max(40, (w - 94) / 2);
        Series s = series(hist, prime, win, now, chartBuckets);
        Stats st = s.stats();

        // большая цифра — последняя сделка в окне (без мусора), иначе последняя чистая вообще
        Trade last = !s.trades().isEmpty() ? s.trades().getLast() : hist.lastClean();
        String big = last == null ? "—" : CoinChart.rate(last.rate());
        float bs = screen.HEAD * 1.25f;
        Render2D.textCrisp(g, big, x, y, bs, t.text, false);
        String cap = (prime ? "Prime" : "Lite") + (last == null ? " · сделок пока нет" : " · последняя сделка " + agoText(now - last.time()));
        Render2D.textCrisp(g, Render2D.trim(cap, (int) ((mx - x - 16) / screen.SMALL)), x, y + 26, screen.SMALL, t.textMuted, false);

        int ty = y + 46, th = 50, gap = 10, n = 5, tw = (w - gap * (n - 1)) / n;
        String chg = "—", chgSub = "";
        int chgCol = t.text;
        if (st != null && st.count() >= 2) {
            int dir = st.direction();
            chg = (dir > 0 ? "+" : dir < 0 ? "−" : "") + CoinChart.rate(Math.round(Math.abs(st.change())));
            String pct = String.format(Locale.ROOT, "%.2f", Math.abs(st.changePct())).replace('.', ',');
            chgSub = (dir > 0 ? "+" : dir < 0 ? "−" : "") + pct + " %";
            chgCol = dir > 0 ? UP : dir < 0 ? DOWN : t.textMuted;
        }
        tile(g, t, x, ty, tw, th, "Изменение за " + win.label, chg, chgSub, chgCol);
        tile(g, t, x + (tw + gap), ty, tw, th, "Минимум", st == null ? "—" : CoinChart.rate(st.min()), "", t.text);
        tile(g, t, x + 2 * (tw + gap), ty, tw, th, "Максимум", st == null ? "—" : CoinChart.rate(st.max()), "", t.text);
        tile(g, t, x + 3 * (tw + gap), ty, tw, th, "Среднее", st == null ? "—" : CoinChart.rate(Math.round(st.avg())), "", t.text);
        tile(g, t, x + 4 * (tw + gap), ty, tw, th, "Сделок", st == null ? "0" : String.valueOf(st.count()), "", t.text);

        int cy = ty + th + 12;
        chart(g, t, mod, hist, s, win, x, cy, w, y + h - cy);
    }

    private static String agoText(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " с назад";
        if (s < 3600) return s / 60 + " мин назад";
        if (s < 86400) return s / 3600 + " ч назад";
        return s / 86400 + " д назад";
    }

    private void tile(GuiGraphicsExtractor g, Theme t, float x, float y, float w, float h, String label, String value, String sub, int col) {
        screen.glassPanel(g, t, x, y, w, h, 14, 0.2f);
        Render2D.textCrisp(g, Render2D.trim(label, (int) ((w - 24) / screen.SMALL)), x + 12, y + 10, screen.SMALL * 0.95f, t.textMuted, false);
        float vs = screen.TXT * 1.15f;
        Render2D.textCrisp(g, value, x + 12, y + 26, vs, col, false);
        if (!sub.isEmpty()) {
            float sx = x + 12 + Render2D.widthF(value) * vs + 8;
            if (sx + Render2D.widthF(sub) * screen.SMALL < x + w - 8)
                Render2D.textCrisp(g, sub, sx, y + 28.5f, screen.SMALL, ColorUtil.withAlpha(col, 200), false);
        }
    }

    private Series series(CoinHistory hist, boolean prime, Window win, long now, int buckets) {
        long sec = now / 1000;
        long ver = hist.version();
        if (series == null || ver != cacheVersion || sec != cacheSecond || prime != cachePrime || win.ordinal() != cacheWindow || buckets != cacheBuckets) {
            cacheTo = now;
            cacheFrom = now - win.ms;
            spans = hist.spans(cacheFrom, cacheTo);
            series = CoinChart.series(hist.windowWithContext(cacheFrom, cacheTo, 10), spans, cacheFrom, cacheTo, buckets);
            cacheVersion = ver; cacheSecond = sec; cachePrime = prime; cacheWindow = win.ordinal(); cacheBuckets = buckets;
        }
        return series;
    }

    // ------------------------------------------------------------------------------------------------ график

    private void chart(GuiGraphicsExtractor g, Theme t, HolyWorldModule mod, CoinHistory hist, Series s, Window win,
                       int x, int y, int w, int h) {
        screen.glassPanel(g, t, x, y, w, h, 18, 0.1f);
        float lx = x + 16, rx = x + w - 80, ty = y + 18, by = y + h - 28;
        long from = cacheFrom, to = cacheTo;
        float pw = rx - lx, phh = by - ty;
        float sm = screen.SMALL * 0.95f;
        int gridCol = t.glass() ? 0xFFFFFFFF : t.border;

        if (s.empty()) {
            float ccx = x + w / 2f, ccy = y + h / 2f;
            Icons.draw(g, Icon.CHART, ccx, ccy - 26, 30, ColorUtil.withAlpha(t.textMuted, 150));
            Trade lastClean = hist.lastClean();
            boolean has = lastClean != null;
            String e = has ? "За " + win.label + " сделок не было" : "Пока нет данных — история записывается, пока игра запущена";
            Render2D.textCrisp(g, e, ccx - Render2D.widthF(e) * screen.TXT / 2f, ccy + 2, screen.TXT, t.textMuted, false);
            String e2 = !mod.isEnabled() ? "Модуль HolyWorld выключен — включите его во вкладке «Настройки модуля»"
                    : !mod.recording() ? "Запись выключена — «Записывать историю сделок» во вкладке «Настройки модуля»"
                    : has ? "Последняя сделка — " + agoText(System.currentTimeMillis() - lastClean.time()) + (win != Window.HOUR6 ? ", попробуйте окно побольше" : "")
                    : "Первые сделки появятся через несколько секунд";
            Render2D.textCrisp(g, e2, ccx - Render2D.widthF(e2) * screen.SMALL / 2f, ccy + 20, screen.SMALL, ColorUtil.withAlpha(t.textMuted, 170), false);
            return;
        }
        Stats st = s.stats();
        // ось — по нарисованным (усреднённым) точкам: одиночная сделка в длинном окне не сжимает весь график
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (List<Trade> seg : s.segments()) for (Trade p : seg) { lo = Math.min(lo, p.rate()); hi = Math.max(hi, p.rate()); }
        double span = hi - lo;
        if (span <= 0) span = Math.max(1, Math.abs(hi) * 0.01);
        lo -= span * 0.12;
        hi += span * 0.12;
        final double fLo = lo, fHi = hi;

        // сетка по курсу: «круглые» деления, подписи справа
        double step = CoinChart.niceStep(hi - lo, 4);
        for (double v = Math.ceil(lo / step) * step; v <= hi; v += step) {
            float yy = (float) (by - (v - lo) / (hi - lo) * phh);
            Gfx.rect(g, lx, yy, pw, 1, 0, ColorUtil.withAlpha(gridCol, t.glass() ? 16 : 120));
            Render2D.textCrisp(g, CoinChart.rate(v), rx + 10, yy - 4.5f * sm, sm, t.textMuted, false);
        }
        // сетка по времени: ЧЧ:ММ по местному времени
        long tstep = CoinChart.timeStep(win.ms, 6);
        long off = java.util.TimeZone.getDefault().getOffset(to);
        for (long tt = Math.floorDiv(from + off, tstep) * tstep + tstep - off; tt <= to; tt += tstep) {
            float xx = (float) (lx + (tt - from) / (double) (to - from) * pw);
            if (xx < lx + 2 || xx > rx - 2) continue;
            Gfx.rect(g, xx, ty, 1, phh, 0, ColorUtil.withAlpha(gridCol, t.glass() ? 10 : 80));
            String lab = hm(tt);
            Render2D.textCrisp(g, lab, xx - Render2D.widthF(lab) * sm / 2f, by + 10, sm, t.textMuted, false);
        }
        Gfx.rect(g, lx, by, pw, 1, 0, ColorUtil.withAlpha(gridCol, t.glass() ? 30 : 160));

        // где истории нет (игра была выключена, нет связи) — едва заметная подложка «нет данных»
        long cursor = from;
        for (long[] sp : spans) {
            if (sp[0] > cursor) gapRect(g, lx, ty, pw, phh, from, to, cursor, sp[0]);
            cursor = Math.max(cursor, sp[1]);
        }
        if (cursor < to - 2 * 60_000L) gapRect(g, lx, ty, pw, phh, from, to, cursor, to);

        int dir = st.direction();
        int col = dir < 0 ? DOWN : dir > 0 ? UP : (t.glass() ? 0xFFE8E8F0 : t.accent);
        Render2D.scissor(g, Math.round(lx) - 4, Math.round(ty) - 6, Math.round(pw) + 8, Math.round(phh) + 8);
        boolean any = false;
        float lastX = 0, lastY = 0;
        for (List<Trade> seg : s.segments()) {
            int n = seg.size();
            if (n == 0) continue;
            float[] pts = new float[n * 2];
            for (int i = 0; i < n; i++) {
                pts[i * 2] = (float) (lx + (seg.get(i).time() - from) / (double) (to - from) * pw);
                pts[i * 2 + 1] = (float) (by - (seg.get(i).rate() - fLo) / (fHi - fLo) * phh);
            }
            if (n == 1) {
                Gfx.circle(g, pts[0], pts[1], 2.2f, col);
            } else {
                fill(g, pts, ty, by, col);
                Gfx.polyline(g, 5f, ColorUtil.withAlpha(col, 34), pts);      // мягкое свечение
                Gfx.polyline(g, 1.8f, col, pts);
            }
            any = true;
            lastX = pts[n * 2 - 2];
            lastY = pts[n * 2 - 1];
        }
        Render2D.unscissor(g);

        // текущая точка с пульсом
        if (any) {
            float ph = (System.currentTimeMillis() % 1600) / 1600f;
            Gfx.ring(g, lastX, lastY, 3.5f + 9 * ph, 1.4f, ColorUtil.withAlpha(col, Math.round(170 * (1 - ph))));
            Gfx.circle(g, lastX, lastY, 6f, ColorUtil.withAlpha(col, 50));
            Gfx.circle(g, lastX, lastY, 3.4f, col);
            Gfx.circle(g, lastX, lastY, 1.4f, 0xFFFFFFFF);
        }

        // история короче окна — плашка «история копится с ЧЧ:ММ»
        long since = hist.since();
        if (since > from + 30_000L) {
            String chip = "история копится с " + hm(since);
            float cw = Render2D.widthF(chip) * sm + 26, chx = lx + 6, chy = ty + 4;
            Gfx.rect(g, chx, chy, cw, 20, 10, t.glass() ? 0x2A1C1C22 : t.panelAlt);
            Gfx.outline(g, chx, chy, cw, 20, 10, 1f, t.glass() ? 0x30FFFFFF : t.border);
            Gfx.circle(g, chx + 10, chy + 10, 2.6f, 0xFFF5B84A);
            Render2D.textCrisp(g, chip, chx + 18, chy + 10 - 4.5f * sm, sm, t.text, false);
        }

        // наведение: вертикальный курсор и тултип ближайшей сделки
        double mxd = screen.mouseX, myd = screen.mouseY;
        if (mxd >= lx && mxd <= rx && myd >= ty && myd <= by) {
            long at = from + Math.round((mxd - lx) / pw * (to - from));
            Trade near = CoinChart.nearest(s.trades(), at);
            if (near != null) {
                float nx = (float) (lx + (near.time() - from) / (double) (to - from) * pw);
                float ny = Math.max(ty, Math.min(by, (float) (by - (near.rate() - fLo) / (fHi - fLo) * phh)));
                Gfx.rect(g, nx - 0.5f, ty, 1, phh, 0, 0x55FFFFFF);
                Gfx.rect(g, lx, ny - 0.5f, pw, 1, 0, 0x22FFFFFF);
                Gfx.circle(g, nx, ny, 4.5f, 0xFFFFFFFF);
                Gfx.circle(g, nx, ny, 3f, col);
                String l1 = CoinChart.rate(near.rate()), l2 = hms(near.time());
                float s1 = screen.TXT * 1.1f, tw = Math.max(Render2D.widthF(l1) * s1, Render2D.widthF(l2) * screen.SMALL) + 24, thh = 42;
                float tx = nx + 12 + tw > rx ? nx - 12 - tw : nx + 12, tyy = Math.max(ty, Math.min(by - thh, ny - thh - 8));
                Gfx.shadow(g, tx, tyy + 3, tw, thh, 12, 10, 0x60000000);
                Gfx.rect(g, tx, tyy, tw, thh, 12, t.glass() ? 0xE6262630 : t.panel);
                Gfx.outline(g, tx, tyy, tw, thh, 12, 1f, t.glass() ? 0x40FFFFFF : t.border);
                Render2D.textCrisp(g, l1, tx + 12, tyy + 8, s1, t.text, false);
                Render2D.textCrisp(g, l2, tx + 12, tyy + 26, screen.SMALL, t.textMuted, false);
            }
        }
    }

    /** Отрезок без истории [a, b] — лёгкая подложка и подпись «нет данных», если влезает. */
    private void gapRect(GuiGraphicsExtractor g, float lx, float ty, float pw, float ph, long from, long to, long a, long b) {
        float x0 = (float) (lx + (Math.max(a, from) - from) / (double) (to - from) * pw);
        float x1 = (float) (lx + (Math.min(b, to) - from) / (double) (to - from) * pw);
        if (x1 - x0 < 2) return;
        Gfx.rect(g, x0, ty, x1 - x0, ph, 0, 0x0AFFFFFF);
        String lab = "нет данных";
        float sm = screen.SMALL * 0.9f;
        if (Render2D.widthF(lab) * sm < x1 - x0 - 10)
            Render2D.textCrisp(g, lab, (x0 + x1) / 2f - Render2D.widthF(lab) * sm / 2f, ty + ph / 2f - 4.5f * sm, sm, 0x50FFFFFF, false);
    }

    /**
     * Заливка под линией градиентом: вертикальные полосы по 2 единицы, прозрачность верха — по высоте над осью
     * (одна шкала на весь график, поэтому полосы сливаются в единую мягкую заливку).
     */
    private static void fill(GuiGraphicsExtractor g, float[] pts, float ty, float by, int col) {
        float h = by - ty;
        int maxA = 70, last = pts.length / 2 - 1, seg = 0;
        float x0 = pts[0], x1 = pts[pts.length - 2];
        for (float x = x0; x < x1; x += 2f) {
            float w = Math.min(2f, x1 - x), cx = x + w / 2f;
            while (seg + 1 < last && pts[(seg + 1) * 2] < cx) seg++;
            float ax = pts[seg * 2], ay = pts[seg * 2 + 1], bx = pts[seg * 2 + 2], byy = pts[seg * 2 + 3];
            float k = bx - ax <= 0 ? 0 : Math.max(0, Math.min(1, (cx - ax) / (bx - ax)));
            float yy = ay + (byy - ay) * k;
            int topA = Math.round(maxA * Math.max(0, Math.min(1, (by - yy) / h)));
            int top = ColorUtil.withAlpha(col, topA), bottom = ColorUtil.withAlpha(col, 0);
            Gfx.gradient(g, x, yy, w, by - yy, 0, top, top, bottom, bottom);
        }
    }
}
