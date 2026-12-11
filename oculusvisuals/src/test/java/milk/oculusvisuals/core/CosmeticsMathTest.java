package milk.oculusvisuals.core;

import milk.oculusvisuals.core.util.Spring;
import milk.oculusvisuals.core.util.ZoomMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Пружинная физика косметики и математика приближения. */
class CosmeticsMathTest {
    @Test
    void springSettlesOnTargetAndOvershootsWhenUnderdamped() {
        Spring s = new Spring(0f);
        float max = 0f;
        for (int i = 0; i < 240; i++) {
            s.step(10f, 90f, Spring.criticalDamping(90f) * 0.4f, 1f / 60f);
            max = Math.max(max, s.value);
        }
        assertEquals(10f, s.value, 0.05f);
        assertTrue(max > 10.5f, "недодемпфированная пружина должна перелетать цель");
    }

    @Test
    void criticallyDampedSpringDoesNotOvershoot() {
        Spring s = new Spring(0f);
        for (int i = 0; i < 300; i++) {
            s.step(1f, 40f, Spring.criticalDamping(40f), 1f / 60f);
            assertTrue(s.value <= 1.0001f);
        }
        assertEquals(1f, s.value, 0.01f);
    }

    @Test
    void springIsStableWithHugeFrameTimeAndIgnoresBadDt() {
        Spring s = new Spring(0f);
        for (int i = 0; i < 50; i++) s.step(5f, 400f, 2f, 5f); // шаг режется до 0.1 с и делится на подшаги
        assertTrue(Float.isFinite(s.value));
        assertTrue(Math.abs(s.value - 5f) < 1f);
        float before = s.value;
        s.step(100f, 400f, 2f, Float.NaN);
        s.step(100f, 400f, 2f, -1f);
        assertEquals(before, s.value);
    }

    @Test
    void approachIsFrameRateIndependent() {
        float a = 0f, b = 0f;
        for (int i = 0; i < 60; i++) a = Spring.approach(a, 1f, 5f, 1f / 60f);
        for (int i = 0; i < 30; i++) b = Spring.approach(b, 1f, 5f, 1f / 30f);
        assertEquals(a, b, 1e-4f);
    }

    @Test
    void zoomStepsInLogSpaceAndSnapsToOne() {
        float z = 1f;
        for (int i = 0; i < 120; i++) z = ZoomMath.step(z, 4f, 12f, 1f / 60f);
        assertEquals(4f, z, 0.01f);
        for (int i = 0; i < 240; i++) z = ZoomMath.step(z, 1f, 12f, 1f / 60f);
        assertEquals(1f, z);
        assertEquals(70f, ZoomMath.fov(70f, 1f));
        assertEquals(17.5f, ZoomMath.fov(70f, 4f), 1e-4f);
    }

    @Test
    void zoomScrollClampsAndKeepsLevelOnZeroWheel() {
        assertEquals(5f, ZoomMath.scroll(4f, 1), 1e-4f);
        assertEquals(3.2f, ZoomMath.scroll(4f, -1), 1e-4f);
        assertEquals(4f, ZoomMath.scroll(4f, 0));
        assertEquals(ZoomMath.MAX, ZoomMath.scroll(49f, 5));
        assertEquals(ZoomMath.MIN, ZoomMath.scroll(1.2f, -1));
        assertTrue(ZoomMath.sensitivity(4f) < 1.0);
        assertEquals(1.0, ZoomMath.sensitivity(1f));
    }
}
