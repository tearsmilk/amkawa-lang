package milk.oculusvisuals.core;

import milk.oculusvisuals.core.ui.Spring;
import milk.oculusvisuals.core.ui.TextEdit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Пружины и строка ввода интерфейса меню (без Minecraft). */
class UiKitTest {
    private static float run(Spring s, float seconds, float frame, float[] maxOut) {
        float v = s.peek();
        for (float t = 0; t < seconds; t += frame) {
            v = s.step(frame);
            if (maxOut != null) maxOut[0] = Math.max(maxOut[0], v);
        }
        return v;
    }

    @Test
    void springSettlesOnTarget() {
        Spring s = Spring.snappy(0);
        s.to(1);
        assertEquals(1f, run(s, 1.5f, 1 / 60f, null), 1e-4);
        assertTrue(s.done());
    }

    @Test
    void bouncySpringOvershootsALittle() {
        Spring s = Spring.bouncy(0);
        s.to(1);
        float[] max = {0};
        assertEquals(1f, run(s, 2f, 1 / 60f, max), 1e-3);
        assertTrue(max[0] > 1.01f, "пружина с перелётом должна чуть перелететь цель");
        assertTrue(max[0] < 1.25f, "но не сильно");
    }

    @Test
    void springDoesNotDependOnFrameRate() {
        Spring a = Spring.bouncy(0), b = Spring.bouncy(0);
        a.to(1);
        b.to(1);
        float va = run(a, 0.25f, 1 / 30f, null), vb = run(b, 0.25f, 1 / 240f, null);
        assertEquals(va, vb, 0.03f);
    }

    @Test
    void springIgnoresHugePauses() {
        Spring s = Spring.snappy(0);
        s.to(1);
        float v = s.step(5f);   // окно было свёрнуто — шаг ограничен 0,1 с
        assertTrue(v > 0f && v <= 1.2f);
    }

    @Test
    void textEditInsertsAtCursor() {
        TextEdit e = new TextEdit(10);
        e.insert("мир");
        e.home();
        e.insert("привет ");
        assertEquals("привет мир", e.text());
        assertEquals(7, e.cursor());
        assertFalse(e.insert("!"), "больше max не влезает");
        e.end();
        e.backspace(false);
        assertEquals("привет ми", e.text());
    }

    @Test
    void textEditWordsAndDelete() {
        TextEdit e = new TextEdit(64);
        e.set("один два три");
        e.backspace(true);
        assertEquals("один два ", e.text());
        e.left(true);
        assertEquals(5, e.cursor());
        e.delete(true);
        assertEquals("один  ", e.text());
        e.home();
        e.delete(false);
        assertEquals("дин  ", e.text());
        e.setCursor(100);
        assertEquals(e.text().length(), e.cursor());
    }

    @Test
    void textEditStripsNewlinesAndTrimsToMax() {
        TextEdit e = new TextEdit(5);
        e.insert("ab\ncd\tefgh");
        assertEquals("abcde", e.text());
        e.set("0123456789");
        assertEquals("01234", e.text());
        assertEquals(5, e.cursor());
    }
}
