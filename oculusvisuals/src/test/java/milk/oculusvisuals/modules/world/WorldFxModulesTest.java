package milk.oculusvisuals.modules.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Чистая логика модулей ландшафта и звука (без запуска игры). */
class WorldFxModulesTest {
    @Test
    void seasonsFollowCalendar() {
        assertEquals(AmbientSeasonsModule.Season.WINTER, AmbientSeasonsModule.seasonOfMonth(12));
        assertEquals(AmbientSeasonsModule.Season.WINTER, AmbientSeasonsModule.seasonOfMonth(2));
        assertEquals(AmbientSeasonsModule.Season.SPRING, AmbientSeasonsModule.seasonOfMonth(3));
        assertEquals(AmbientSeasonsModule.Season.SUMMER, AmbientSeasonsModule.seasonOfMonth(7));
        assertEquals(AmbientSeasonsModule.Season.AUTUMN, AmbientSeasonsModule.seasonOfMonth(10));
    }

    @Test
    void seasonTintsAreOpaqueAndMixIsBounded() {
        for (AmbientSeasonsModule.Season s : AmbientSeasonsModule.Season.values()) {
            for (int c : AmbientSeasonsModule.seasonTint(s)) assertEquals(0xFF, c >>> 24, s.name());
            for (float m : AmbientSeasonsModule.seasonMix(s)) assertTrue(m > 0f && m <= 1f, s.name());
        }
    }

    @Test
    void openPathIsUntouchedAndWallsMuffle() {
        var open = RtxSoundsModule.treatment(true, 0, 0f, 1f, 0.3f);
        assertEquals(1f, open.directGain(), 1e-6);
        assertEquals(1f, open.directHigh(), 1e-6);
        var wall = RtxSoundsModule.treatment(false, 3, 0f, 1f, 0.3f);
        assertTrue(wall.directHigh() < 0.1f, "толстая стена срезает высокие");
        assertTrue(wall.directGain() >= 0.15f, "но звук не пропадает совсем");
        var around = RtxSoundsModule.treatment(false, 3, 0.5f, 1f, 0.3f);
        assertTrue(around.directGain() > wall.directGain(), "обходной путь возвращает громкость");
        assertEquals(0f, RtxSoundsModule.treatment(false, 3, 0f, 0f, 0f).send(), 1e-6);
    }

    @Test
    void biggerClosedRoomsEchoLonger() {
        float[] open = RtxSoundsModule.room(0f, 48f);
        float[] hall = RtxSoundsModule.room(1f, 30f);
        float[] closet = RtxSoundsModule.room(1f, 2f);
        assertEquals(0f, open[0], 1e-6, "под открытым небом эха нет");
        assertTrue(hall[0] > 0.5f);
        assertTrue(hall[1] > closet[1], "в большом зале эхо длиннее");
        assertTrue(hall[1] <= 6f);
    }

    @Test
    void soundKeysMatchNearbyPositionsOnly() {
        assertEquals(RtxSoundsModule.key(10.1, 64.0, -5.2), RtxSoundsModule.key(10.1, 64.0, -5.2));
        assertNotEquals(RtxSoundsModule.key(10, 64, -5), RtxSoundsModule.key(11, 64, -5));
    }
}
