package milk.oculusvisuals.holyworld;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import milk.oculusvisuals.holyworld.HwModel.Event;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import milk.oculusvisuals.holyworld.HwModel.Voting;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Разбор ответов api.holyworld.me на сохранённых образцах (src/test/resources/holyworld). */
class HolyWorldParseTest {
    static JsonElement sample(String name) throws Exception {
        try (InputStream in = HolyWorldParseTest.class.getResourceAsStream("/holyworld/" + name)) {
            assertNotNull(in, name);
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void servers() throws Exception {
        Map<String, String> s = HwParse.servers(sample("servers.json"));
        assertEquals(50, s.size());
        assertEquals("ДуоЛайт #17", s.get("LITE_ANARCHY_17"));
        assertEquals("Остров #3 · Москва #3", s.get("alpha_msk"), "код &f убран");
        // ?id= отдаёт {id, display}
        Map<String, String> one = HwParse.servers(JsonParser.parseString("{\"id\":\"alpha_msk\",\"display\":\"Остров #3 &f· Москва #3\"}"));
        assertEquals(Map.of("alpha_msk", "Остров #3 · Москва #3"), one);
        assertDoesNotThrow(() -> HwParse.servers(JsonParser.parseString("{\"error\":\"Server not found\"}")), "ошибка не роняет разбор");
        assertTrue(HwParse.servers(JsonParser.parseString("[]")).isEmpty());
    }

    @Test
    void events() throws Exception {
        Map<String, List<Event>> all = HwParse.events(sample("events.json"), null);
        assertEquals(8, all.size());
        Event e = all.get("LITE_NEW_ANARCHY_8").get(0);
        assertEquals("Опытный Тыпо", e.name());
        assertEquals("JAYCOB", e.id());
        assertEquals("4caa9624-d336-4291-9c9b-53e74777552d", e.instanceId());
        assertEquals(Rarity.LEGENDARY, Rarity.of(e.rare()));
        // с ?server= приходит массив
        JsonElement arr = JsonParser.parseString("[{\"instanceId\":\"x\",\"id\":\"PARCELS\",\"metadata\":{\"displayName\":\"Посылка\",\"rare\":\"normal_plains\"}},42,{}]");
        Map<String, List<Event>> one = HwParse.events(arr, "LITE_ANARCHY_9");
        assertEquals(1, one.get("LITE_ANARCHY_9").size(), "кривые записи пропущены");
        assertTrue(HwParse.events(JsonParser.parseString("{}"), null).isEmpty());
        assertTrue(HwParse.events(JsonParser.parseString("{\"A\":[]}"), null).isEmpty(), "пустые списки не хранятся");
    }

    @Test
    void votings() throws Exception {
        Map<String, List<Voting>> all = HwParse.votings(sample("votings.json"), null);
        assertEquals(1, all.size());
        Voting v = all.get("LITE_ANARCHY_17").get(0);
        assertEquals("Выборы мэра", v.title());
        assertEquals(3, v.candidates().size());
        assertEquals("Steve", v.candidates().get(0).name(), "цвет убран");
        assertEquals(43, v.total());
        assertEquals(1, v.leader());
        assertEquals(-1, new Voting("i", "x", "t", List.of(new HwModel.Candidate("a", "A", 0, ""))).leader(), "без голосов лидера нет");
    }

    @Test
    void trades() throws Exception {
        List<Trade> t = HwParse.trades(sample("coins-trades.json"));
        assertEquals(30, t.size());
        for (int i = 1; i < t.size(); i++) assertTrue(t.get(i - 1).time() <= t.get(i).time(), "по возрастанию времени");
        assertTrue(t.get(t.size() - 1).rate() > 0);
        assertTrue(HwParse.trades(JsonParser.parseString("[{\"rate\":\"x\"},{\"datetime\":1}]")).isEmpty());
    }

    @Test
    void health() {
        assertTrue(HwParse.healthy(JsonParser.parseString("{\"status\":\"ok\"}")));
        assertFalse(HwParse.healthy(JsonParser.parseString("{\"status\":\"down\"}")));
    }

    @Test
    void rarity() {
        assertEquals(Rarity.COMMON, Rarity.of("default"));
        assertEquals(Rarity.COMMON, Rarity.of("ship_default"));
        assertEquals(Rarity.COMMON, Rarity.of("Обычный"));
        assertEquals(Rarity.LEGENDARY, Rarity.of("legendary_desert"));
        assertEquals("Легендарное · пустыня", Rarity.label("legendary_desert"));
        assertEquals("Обычное · равнины", Rarity.label("normal_plains"));
        assertEquals(Rarity.UNKNOWN, Rarity.of("???"));
        assertEquals("???", Rarity.label("???"));
        assertEquals("", Rarity.label(""));
    }

    @Test
    void cleanCodes() {
        assertEquals("Остров #3 · Москва #3", HwParse.clean("§lОстров #3 &f· &#FFAA00Москва #3"));
        assertEquals("abc", HwParse.clean("&x&f&f&0&0&0&0abc"));
    }
}
