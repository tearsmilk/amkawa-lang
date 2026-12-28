package milk.oculusvisuals.holyworld;

import com.google.gson.JsonParser;
import milk.oculusvisuals.holyworld.HwModel.PrimeEvent;
import milk.oculusvisuals.holyworld.HwModel.Scheduled;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static milk.oculusvisuals.holyworld.HolyWorldParseTest.sample;
import static org.junit.jupiter.api.Assertions.*;

/** Prime: разбор /v2/prime/*, расписание, обратный отсчёт, названия событий. */
class PrimeTest {
    private static final long T = HwParse.parseTime("2026-12-28T21:00:00Z");

    @Test
    void trades() throws Exception {
        List<Trade> t = HwParse.trades(sample("prime-coins-trades.json"));
        assertEquals(30, t.size());
        for (int i = 1; i < t.size(); i++) assertTrue(t.get(i - 1).time() <= t.get(i).time());
        List<Trade> clean = HwParse.withoutOutliers(t);
        assertTrue(clean.size() < t.size(), "сделки по 1–100 монет выброшены");
        assertTrue(clean.stream().allMatch(x -> x.rate() >= 1000), "остался только реальный курс");
        for (int i = 1; i < clean.size(); i++) assertTrue(clean.get(i - 1).time() <= clean.get(i).time(), "порядок сохранён");
        List<Trade> two = List.of(new Trade(1, 1), new Trade(12000, 2));
        assertSame(two, HwParse.withoutOutliers(two), "мало сделок — как есть");
    }

    @Test
    void current() throws Exception {
        List<PrimeEvent> l = HwParse.primeCurrent(sample("prime-events-current.json"));
        assertEquals(2, l.size(), "запись без template и не-объект пропущены");
        PrimeEvent a = l.get(0);
        assertEquals("6f1c2b9e-3d4a-4b7e-9a51-0c8e2f7d1a42", a.uuid());
        assertEquals("bosses", a.template());
        assertEquals("prime_1", a.server());
        assertTrue(a.running());
        assertEquals(HwParse.parseTime("2026-12-29T07:00:03.512Z"), a.startedAt());
        PrimeEvent b = l.get(1);
        assertEquals("prime_2", b.server(), "цветовой код убран");
        assertFalse(b.running());
        assertEquals(0, b.startedAt(), "startedAt: null → 0");
        assertEquals(HwParse.parseTime("2026-12-29T04:30:00Z"), b.scheduledAt(), "смещение +03:00 учтено");
        assertTrue(HwParse.primeCurrent(JsonParser.parseString("[]")).isEmpty(), "часто пусто — это не ошибка");
        assertNull(HwParse.primeCurrent(sample("prime-problem.json")), "problem+json — сбой, кэш не затирается");
    }

    @Test
    void timetable() throws Exception {
        Map<String, Long> tt = HwParse.timetable(sample("prime-timetable.json"));
        assertEquals(6, tt.size());
        assertEquals(HwParse.parseTime("2026-12-29T08:00:00Z"), tt.get("pandora_box"));
        assertNull(HwParse.timetable(sample("prime-problem.json")));
        assertNull(HwParse.timetable(JsonParser.parseString("[]")));
        Map<String, Long> bad = HwParse.timetable(JsonParser.parseString("{\"a\":\"не время\",\"b\":null,\"c\":\"2026-12-29T08:00:00\"}"));
        assertEquals(Map.of("c", HwParse.parseTime("2026-12-29T08:00:00Z")), bad, "без зоны — UTC, кривые пропущены");
        assertEquals(0, HwParse.parseTime("вчера"));
    }

    @Test
    void upcomingSorted() throws Exception {
        Map<String, Long> tt = HwParse.timetable(sample("prime-timetable.json"));
        List<Scheduled> u = Prime.upcoming(tt, T);
        assertEquals(List.of("new_year", "golden_bob", "bosses", "pandora_box", "test_chamber", "ancient_city"),
                u.stream().map(Scheduled::id).toList());
        // new_year в 22:30 — к 22:33 ещё «сейчас», к 22:40 уже убран
        long t2233 = HwParse.parseTime("2026-12-28T22:33:00Z");
        assertEquals("new_year", Prime.upcoming(tt, t2233).get(0).id());
        assertEquals("golden_bob", Prime.upcoming(tt, HwParse.parseTime("2026-12-28T22:40:00Z")).get(0).id());
        Map<String, Long> tie = new LinkedHashMap<>();
        tie.put("pandora_box", T + 1000);
        tie.put("bosses", T + 1000);
        assertEquals("bosses", Prime.upcoming(tie, T).get(0).id(), "одинаковое время — по названию («Боссы» < «Ящик…»)");
        assertTrue(Prime.upcoming(null, T).isEmpty());
    }

    @Test
    void countdown() {
        assertEquals("сейчас", Prime.countdown(0));
        assertEquals("сейчас", Prime.countdown(-5000));
        assertEquals("через 1 с", Prime.countdown(300));
        assertEquals("через 45 с", Prime.countdown(45_000));
        assertEquals("через 1 мин", Prime.countdown(60_000));
        assertEquals("через 4 мин 30 с", Prime.countdown(270_000));
        assertEquals("через 25 мин", Prime.countdown(25 * 60_000L + 40_000));
        assertEquals("через 2 ч 15 мин", Prime.countdown((2 * 3600 + 15 * 60 + 12) * 1000L));
        assertEquals("через 3 ч", Prime.countdown(3 * 3_600_000L));
        assertEquals("через 1 д 4 ч", Prime.countdown((28 * 3600 + 120) * 1000L));
        assertEquals("идёт 34 с", Prime.elapsed(34_900));
        assertEquals("идёт 12 мин", Prime.elapsed(12 * 60_000L + 59_000));
        assertEquals("идёт 1 ч 5 мин", Prime.elapsed(65 * 60_000L));
        assertEquals("идёт 0 с", Prime.elapsed(-1000), "часы клиента впереди — не уходим в минус");
    }

    @Test
    void stateLabel() {
        PrimeEvent run = new PrimeEvent("u", "s", "p", "bosses", "RUNNING", 0, T - 90_000);
        assertEquals("идёт 1 мин", Prime.state(run, T));
        PrimeEvent pend = new PrimeEvent("u", "s", "p", "bosses", "PENDING", T + 45_000, 0);
        assertEquals("старт через 45 с", Prime.state(pend, T));
        assertEquals("скоро старт", Prime.state(pend, T + 60_000));
    }

    @Test
    void names() {
        assertEquals("Ящик Пандоры", Prime.name("pandora_box"));
        assertEquals("Боссы", Prime.name("bosses"));
        assertEquals("Новый год", Prime.name("new_year"));
        assertEquals("Испытательная камера", Prime.name("test_chamber"));
        assertEquals("Золотой Боб", Prime.name("golden_bob"));
        assertEquals("Древний город", Prime.name("ancient_city"));
        assertEquals("Древний город", Prime.name("ANCIENT_CITY"), "без учёта регистра");
        assertEquals("Lava rise", Prime.name("lava_rise"));
        assertEquals("Событие", Prime.name(""));
    }
}
