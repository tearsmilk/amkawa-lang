package milk.oculusvisuals.holyworld;

import milk.oculusvisuals.holyworld.HwModel.Trade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoinHistoryTest {
    private static final long MIN = 60_000L, H = 3_600_000L, T0 = 1_800_000_000_000L;

    @Test
    void dedupAndCoverage() {
        CoinHistory h = new CoinHistory();
        assertTrue(h.add(List.of(new Trade(100, T0), new Trade(101, T0 + MIN), new Trade(102, T0 + 2 * MIN)), T0 + 3 * MIN));
        // тот же ответ ещё раз (опрос раньше новой сделки) — ничего не меняется
        long v = h.version();
        assertFalse(h.add(List.of(new Trade(101, T0 + MIN), new Trade(102, T0 + 2 * MIN), new Trade(100, T0)), T0 + 3 * MIN));
        assertEquals(v, h.version());
        // пересекающийся ответ: одна новая сделка, покрытие продлевается
        assertTrue(h.add(List.of(new Trade(102, T0 + 2 * MIN), new Trade(103, T0 + 4 * MIN)), T0 + 5 * MIN));
        assertEquals(4, h.size());
        // то же время, другой курс — это другая сделка
        h.add(List.of(new Trade(104, T0 + 4 * MIN)), T0 + 5 * MIN);
        assertEquals(5, h.size());
        List<long[]> sp = h.spans(0, Long.MAX_VALUE);
        assertEquals(1, sp.size(), "ответы перекрываются — один отрезок покрытия");
        assertArrayEquals(new long[]{T0, T0 + 5 * MIN}, sp.getFirst());
        assertEquals(T0, h.since());
        assertEquals(T0 + 4 * MIN, h.last().time());
        assertFalse(h.add(List.of(), T0 + 6 * MIN), "пустой ответ ничего не покрывает");
    }

    @Test
    void gapBetweenSessions() {
        CoinHistory h = new CoinHistory();
        h.add(List.of(new Trade(100, T0), new Trade(101, T0 + MIN)), T0 + 2 * MIN);
        // игра была выключена час: следующий ответ начинается позже конца покрытия
        h.add(List.of(new Trade(110, T0 + H), new Trade(111, T0 + H + MIN)), T0 + H + 2 * MIN);
        assertEquals(2, h.spans(0, Long.MAX_VALUE).size());
        List<List<Trade>> segs = CoinChart.segments(h.window(0, Long.MAX_VALUE), h.spans(0, Long.MAX_VALUE));
        assertEquals(2, segs.size(), "через пропуск линия рвётся");
        assertEquals(2, segs.get(0).size());
        assertEquals(2, segs.get(1).size());
    }

    @Test
    void prune() {
        CoinHistory h = new CoinHistory();
        h.add(List.of(new Trade(1, T0), new Trade(2, T0 + H), new Trade(3, T0 + 30 * H)), T0 + 30 * H + MIN);
        assertTrue(h.prune(T0 + 30 * H + MIN, CoinHistory.KEEP_MS));
        assertEquals(1, h.size(), "старше 26 ч — обрезано");
        assertTrue(h.since() >= T0 + 30 * H + MIN - CoinHistory.KEEP_MS);
        assertFalse(h.prune(T0 + 30 * H + MIN, CoinHistory.KEEP_MS));
    }

    @Test
    void windowSelection() {
        CoinHistory h = new CoinHistory();
        List<Trade> l = new ArrayList<>();
        for (int i = 0; i < 100; i++) l.add(new Trade(100 + i, T0 + i * MIN));
        h.add(l, T0 + 100 * MIN);
        List<Trade> w = h.window(T0 + 10 * MIN, T0 + 19 * MIN);
        assertEquals(10, w.size(), "границы включительно");
        assertEquals(T0 + 10 * MIN, w.getFirst().time());
        assertEquals(T0 + 19 * MIN, w.getLast().time());
        assertTrue(h.window(T0 + 5, T0 + 1).isEmpty());
        assertEquals(1, h.spans(T0 + 10 * MIN, T0 + 20 * MIN).size());
        assertTrue(h.spans(T0 + 200 * MIN, T0 + 300 * MIN).isEmpty());
    }

    @Test
    void serialization(@TempDir Path dir) throws Exception {
        CoinHistory h = new CoinHistory();
        h.add(List.of(new Trade(162_400, T0), new Trade(162_500.5, T0 + MIN)), T0 + 2 * MIN);
        h.add(List.of(new Trade(163_000, T0 + H)), T0 + H + MIN);
        assertTrue(h.dirty());
        Path f = dir.resolve("holyworld").resolve("coins_lite.json");
        h.save(f);
        assertFalse(h.dirty());
        CoinHistory r = new CoinHistory();
        r.load(f);
        assertEquals(h.all(), r.all());
        assertEquals(2, r.spans(0, Long.MAX_VALUE).size());
        assertArrayEquals(h.spans(0, Long.MAX_VALUE).get(1), r.spans(0, Long.MAX_VALUE).get(1));
        assertFalse(r.dirty());
        // битый или отсутствующий файл — пустая история
        CoinHistory e = new CoinHistory();
        e.load(dir.resolve("nope.json"));
        assertEquals(0, e.size());
        e.fromJson(com.google.gson.JsonParser.parseString("{\"trades\":[[1,2],\"x\",[3]],\"spans\":[[5,1]]}"));
        assertEquals(1, e.size(), "кривые элементы пропущены");
        assertTrue(e.spans(0, Long.MAX_VALUE).isEmpty());
    }
}
