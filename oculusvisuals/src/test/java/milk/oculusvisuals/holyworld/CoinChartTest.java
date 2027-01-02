package milk.oculusvisuals.holyworld;

import milk.oculusvisuals.holyworld.HwModel.Trade;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoinChartTest {
    private static final long S = 1000L, T0 = 1_800_000_000_000L;

    @Test
    void binningAveragesAndKeepsSmallSeries() {
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < 6 * 3600; i++) l.add(new Trade(100 + (i % 2) * 2, T0 + i * S));   // сделка в секунду, 6 ч
        List<Trade> b = CoinChart.bin(l, T0, T0 + 6 * 3600 * S, 300);
        assertTrue(b.size() <= 300 && b.size() >= 299, "не больше одной точки на корзину: " + b.size());
        for (Trade t : b) assertEquals(101, t.rate(), 0.1, "в корзине — среднее");
        for (int i = 1; i < b.size(); i++) assertTrue(b.get(i - 1).time() < b.get(i).time());
        List<Trade> small = l.subList(0, 50);
        assertEquals(small, CoinChart.bin(small, T0, T0 + 6 * 3600 * S, 300), "мало сделок — как есть");
    }

    @Test
    void seriesKeepsGapsWhenBinning() {
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < 1000; i++) l.add(new Trade(100, T0 + i * S));
        for (int i = 0; i < 1000; i++) l.add(new Trade(100, T0 + 3_600_000L + i * S));
        List<long[]> spans = List.of(new long[]{T0, T0 + 1000 * S}, new long[]{T0 + 3_600_000L, T0 + 3_600_000L + 1000 * S});
        CoinChart.Series s = CoinChart.series(l, spans, T0, T0 + 2 * 3_600_000L, 100);
        assertEquals(2, s.segments().size(), "прореживание не склеивает куски через разрыв");
        assertEquals(2000, s.trades().size());
        assertTrue(s.segments().get(0).size() <= 15);
        assertEquals(2000, s.stats().count());
    }

    @Test
    void tradeOutsideCoverageIsItsOwnSegment() {
        List<Trade> l = List.of(new Trade(1, 10), new Trade(1, 20), new Trade(1, 30));
        List<List<Trade>> segs = CoinChart.segments(l, List.of(new long[]{0, 20}));
        assertEquals(2, segs.size());
        assertEquals(1, segs.get(1).size());
    }

    @Test
    void outlierAtWindowStartDoesNotBreakChange() {
        // случай со скрина: на Prime одна сделка ~40 000 при обычных ~4 000 в начале окна
        List<Trade> l = new ArrayList<>();
        l.add(new Trade(40_000, T0));
        for (int i = 1; i < 30; i++) l.add(new Trade(4_000 + i, T0 + i * 60 * S));
        List<Trade> clean = HwParse.withoutOutliers(l);
        assertEquals(29, clean.size(), "выброс ×10 убран");
        CoinChart.Stats st = CoinChart.stats(clean);
        assertTrue(st.max() < 5_000, "выброс не тянет ось");
        assertTrue(Math.abs(st.changePct()) < 5, "процент в разумных пределах: " + st.changePct());
        assertEquals(1, st.direction(), "курс подрос — стрелка вверх");
        assertTrue(st.changePct() > 0, "знак процента совпадает со стрелкой");
        // даже без фильтра одиночный выброс в начале не делает −90 %: опора — медиана начала окна
        CoinChart.Stats raw = CoinChart.stats(l);
        assertTrue(Math.abs(raw.changePct()) < 5, "опора — медиана: " + raw.changePct());
        assertEquals(1, raw.direction());
    }

    @Test
    void directionIsZeroForNoChange() {
        assertEquals(0, HwParse.direction(4000, 4000));
        assertEquals(0, HwParse.direction(4000, 4001), "меньше 0,05 % — без изменения");
        assertEquals(1, HwParse.direction(4000, 4100));
        assertEquals(-1, HwParse.direction(4000, 3900));
        CoinChart.Stats st = CoinChart.stats(List.of(new Trade(5, 1), new Trade(5, 2)));
        assertEquals(0, st.change());
        assertEquals(0, st.changePct());
    }

    @Test
    void junkClusterAtTheEnd() {
        // хвост реальных сделок Prime: мусор (1, 100) идёт подряд в самом конце
        double[] r = {12004, 12004, 13000, 12002, 12002, 1, 4002, 4004, 1, 100, 1};
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < r.length; i++) l.add(new Trade(r[i], T0 + i * S));
        List<Trade> clean = HwParse.withoutOutliers(l);
        assertTrue(clean.stream().allMatch(t -> t.rate() >= 1000), "мусор в конце отброшен: " + clean);
        assertEquals(4004, clean.getLast().rate());
    }

    @Test
    void regimeChangeIsNotOutlier() {
        // курс Prime за дни честно меняется в разы — целый период не выбрасывается
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < 15; i++) l.add(new Trade(4_000, T0 + i * S));
        for (int i = 15; i < 30; i++) l.add(new Trade(50_000, T0 + i * S));
        assertEquals(30, HwParse.withoutOutliers(l).size());
    }

    @Test
    void junkInSparseWindowIsFilteredWithContext() {
        // Prime: в окне всего две сделки, обе — обмены по 1 монете; соседи до окна показывают настоящий курс
        CoinHistory h = new CoinHistory();
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < 12; i++) l.add(new Trade(4_000 + i, T0 + i * 3_600 * S));
        l.add(new Trade(1, T0 + 20 * 3_600 * S));
        l.add(new Trade(1, T0 + 21 * 3_600 * S));
        h.add(l, T0 + 22 * 3_600 * S);
        long from = T0 + 16 * 3_600 * S, to = T0 + 22 * 3_600 * S;
        List<Trade> ctx = h.windowWithContext(from, to, 10);
        assertEquals(12, ctx.size(), "10 соседей + 2 сделки окна");
        CoinChart.Series s = CoinChart.series(ctx, h.spans(from, to), from, to, 100);
        assertTrue(s.empty(), "мусор отброшен, соседи до окна в ряд не попали");
        assertEquals(4_011, h.lastClean().rate());
        assertEquals(1, h.last().rate());
    }

    @Test
    void nearestAndTicks() {
        List<Trade> l = List.of(new Trade(1, 100), new Trade(2, 200), new Trade(3, 300));
        assertEquals(200, CoinChart.nearest(l, 240).time());
        assertEquals(300, CoinChart.nearest(l, 260).time());
        assertEquals(100, CoinChart.nearest(l, -5).time());
        assertEquals(300, CoinChart.nearest(l, 9999).time());
        assertNull(CoinChart.nearest(List.of(), 1));
        assertEquals(1000, CoinChart.niceStep(3600, 4), 1e-9);
        assertEquals(2.5, CoinChart.niceStep(9, 4), 1e-9);
        assertEquals(2 * 60_000L, CoinChart.timeStep(10 * 60_000L, 6));
        assertEquals(10 * 60_000L, CoinChart.timeStep(3_600_000L, 6));
        assertEquals(3_600_000L, CoinChart.timeStep(6 * 3_600_000L, 6));
        assertEquals("162 400", CoinChart.rate(162_400));
    }
}
