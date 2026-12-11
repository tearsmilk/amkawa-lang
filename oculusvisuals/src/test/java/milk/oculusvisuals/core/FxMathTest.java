package milk.oculusvisuals.core;

import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxPool;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FxMathTest {
    @Test
    void easingsStartAtZeroAndEndAtOne() {
        for (String e : new String[]{"Плавно", "Пружина", "Отскок"}) {
            assertEquals(0f, FxMath.ease(e, 0f), 1e-4, e);
            assertEquals(1f, FxMath.ease(e, 1f), 1e-4, e);
        }
        assertTrue(FxMath.outBack(0.6f) > 1f, "пружина перелетает цель");
    }

    @Test
    void chunkTravelShrinksToZero() {
        assertEquals(16, FxMath.chunkTravel(0, 1000, 16, "Плавно"));
        assertTrue(FxMath.chunkTravel(500, 1000, 16, "Плавно") < 16);
        assertEquals(0, FxMath.chunkTravel(1000, 1000, 16, "Плавно"));
        assertEquals(0, FxMath.chunkTravel(-5, 1000, 16, "Плавно"));
        assertEquals(0, FxMath.chunkTravel(10, 0, 16, "Плавно"));
    }

    @Test
    void fadeInOutAndSmoothstep() {
        assertEquals(0f, FxMath.fadeInOut(0f, 0.2f, 0.2f), 1e-6);
        assertEquals(1f, FxMath.fadeInOut(0.5f, 0.2f, 0.2f), 1e-6);
        assertEquals(0f, FxMath.fadeInOut(1f, 0.2f, 0.2f), 1e-6);
        assertEquals(0.5f, FxMath.smoothstep(0f, 1f, 0.5f), 1e-6);
    }

    @Test
    void neutralGradeKeepsColor() {
        float[] c = FxMath.grade(0.3f, 0.5f, 0.7f, FxMath.gradePreset("Нейтрально"));
        assertArrayEquals(new float[]{0.3f, 0.5f, 0.7f}, c, 1e-5f);
    }

    @Test
    void noirIsGrayAndWinterIsCold() {
        float[] n = FxMath.grade(0.8f, 0.3f, 0.2f, FxMath.gradePreset("Нуар"));
        assertEquals(n[0], n[1], 1e-5);
        assertEquals(n[1], n[2], 1e-5);
        float[] w = FxMath.grade(0.5f, 0.5f, 0.5f, FxMath.gradePreset("Зима"));
        assertTrue(w[2] > w[0], "зима холоднее: синего больше, чем красного");
    }

    @Test
    void hashIsStableAndInRange() {
        for (int i = -50; i < 50; i++) {
            float h = FxMath.hash01(i);
            assertTrue(h >= 0 && h <= 1);
            assertEquals(h, FxMath.hash01(i));
        }
    }

    @Test
    void poolSpawnsRemovesBySwapAndRespectsCapacity() {
        FxPool p = new FxPool(3);
        int a = p.spawn(1, 0, 0, 10), b = p.spawn(2, 0, 0, 10), c = p.spawn(3, 0, 0, 10);
        assertEquals(0, a); assertEquals(1, b); assertEquals(2, c);
        assertEquals(-1, p.spawn(4, 0, 0, 10));
        p.remove(0);
        assertEquals(2, p.count());
        assertEquals(3.0, p.x[0], 1e-9, "последняя встала на место удалённой");
        p.vx[1] = 0.5f;
        p.step(1);
        assertEquals(2.5, p.x[1], 1e-6);
        assertEquals(2.25, p.ix(1, 0.5f), 1e-6);
    }
}
