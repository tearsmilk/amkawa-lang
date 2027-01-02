package milk.oculusvisuals.holyworld;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServerMatcherTest {
    static Map<String, String> servers() throws Exception {
        return HwParse.servers(HolyWorldParseTest.sample("servers.json"));
    }

    @Test
    void exactNameInScoreboard() throws Exception {
        var s = servers();
        assertEquals("LITE_ANARCHY_17", ServerMatcher.match(s, "§6§lHOLYWORLD\nСервер: §eДуоЛайт #17\nОнлайн: 312"));
        assertEquals("LITE_ANARCHY_17", ServerMatcher.match(s, "дуолайт #17"), "без учёта регистра");
        assertEquals("LITE_ANARCHY_17", ServerMatcher.match(s, "Режим: ДуоЛайт 17"), "без #");
    }

    @Test
    void numberIsWholeWord() throws Exception {
        var s = servers();
        assertEquals("LITE_ANARCHY_1", ServerMatcher.match(s, "СолоЛайт #1"));
        assertNotEquals("LITE_ANARCHY_1", ServerMatcher.match(s, "СолоЛайт #17"));
        assertNull(ServerMatcher.match(s, "СолоЛайт #17"), "такого сервера нет — и #1 внутри не найден");
    }

    @Test
    void versionedNamesDoNotCollide() throws Exception {
        var s = servers();
        assertEquals("LITE_NEW_ANARCHY_1", ServerMatcher.match(s, "Анархия СолоЛайт 1.21 #1"));
        assertEquals("LITE_ANARCHY_1", ServerMatcher.match(s, "Анархия СолоЛайт #1"));
        assertEquals("LITE_NEW_ANARCHY_11", ServerMatcher.match(s, "Лайт 1.21 #11"));
        assertNotEquals("LITE_NEW_ANARCHY_11", ServerMatcher.match(s, "КланЛайт 1.21 #11"), "«Лайт» не ищется внутри «КланЛайт»");
    }

    @Test
    void partsAndRepeatedNumber() throws Exception {
        var s = servers();
        assertEquals("alpha_msk", ServerMatcher.match(s, "Остров #3 · Москва #3"));
        assertEquals("alpha_msk", ServerMatcher.match(s, "Вы на сервере Москва #3"));
        String island1 = s.entrySet().stream().filter(e -> e.getValue().equals("Остров #1 #1")).findFirst().orElseThrow().getKey();
        assertEquals(island1, ServerMatcher.match(s, "§bОстров #1"));
    }

    @Test
    void priorityAndFallback() throws Exception {
        var s = servers();
        assertEquals("LITE_ANARCHY_9", ServerMatcher.match(s, List.of("нет ничего", "ДуоЛайт #9", "ДуоЛайт #17")));
        assertNull(ServerMatcher.match(s, List.of("", "Добро пожаловать!", "mc.holyworld.ru")));
        assertNull(ServerMatcher.match(Map.of(), "ДуоЛайт #17"));
        assertEquals("LITE_ANARCHY_17", ServerMatcher.match(s, "connected to lite_anarchy_17"), "по id тоже");
    }
}
