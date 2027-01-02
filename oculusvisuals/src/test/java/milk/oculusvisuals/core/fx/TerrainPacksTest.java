package milk.oculusvisuals.core.fx;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TerrainPacksTest {
    @Test
    void windSettingsArePatchedIntoPackShaderOnly() {
        TerrainPacks.wind(false, 1.75f, 0.5f);
        String src = "#version 330\n#define OV_WIND_PACK_STRENGTH 1.0\n#define OV_WIND_PACK_SPEED 1.0\nvoid main() {}";
        String patched = TerrainPacks.patch(Identifier.fromNamespaceAndPath("minecraft", "shaders/core/terrain.vsh"), src);
        assertTrue(patched.contains("#define OV_WIND_PACK_STRENGTH 1.750"), patched);
        assertTrue(patched.contains("#define OV_WIND_PACK_SPEED 0.500"), patched);
        assertTrue(TerrainPacks.windLoaded());
        // чужие шейдеры и ванильный terrain.vsh без маркера не трогаем
        assertSame(src, TerrainPacks.patch(Identifier.fromNamespaceAndPath("minecraft", "shaders/core/terrain.fsh"), src));
        String vanilla = "#version 330\nvoid main() {}";
        assertSame(vanilla, TerrainPacks.patch(Identifier.fromNamespaceAndPath("minecraft", "shaders/core/terrain.vsh"), vanilla));
    }

    @Test
    void glslNumbersUseDotAndSurviveNaN() {
        assertEquals("0.250", TerrainPacks.glsl(0.25f));
        assertEquals("0.000", TerrainPacks.glsl(Float.NaN));
    }
}
