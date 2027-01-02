package milk.oculusvisuals.core;

import milk.oculusvisuals.core.util.Kanji;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KanjiTest {
    @Test
    void numbers() {
        assertEquals("零", Kanji.number(0));
        assertEquals("一", Kanji.number(1));
        assertEquals("九", Kanji.number(9));
        assertEquals("十", Kanji.number(10));
        assertEquals("十四", Kanji.number(14));
        assertEquals("二十", Kanji.number(20));
        assertEquals("三十七", Kanji.number(37));
        assertEquals("九十九", Kanji.number(99));
        assertEquals("100", Kanji.number(100));
    }
}
