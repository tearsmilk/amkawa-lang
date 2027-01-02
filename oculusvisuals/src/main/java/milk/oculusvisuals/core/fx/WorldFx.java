package milk.oculusvisuals.core.fx;

import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.modules.world.NightSkyModule;
import milk.oculusvisuals.modules.world.WorldColorModule;
import net.minecraft.client.Minecraft;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

/** Общие точки входа эффектов мира: вызовы из миксинов и мелкие запросы к миру. */
public final class WorldFx {
    private WorldFx() {}

    /** Верх «неба» над колонкой: первый блок, задерживающий движение или жидкость. */
    public static int groundY(Level level, double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
    }

    /** Какие осадки у биома в точке (снег в холодных биомах, дождь в остальных, нет — в пустыне). */
    public static Biome.Precipitation precipitation(Level level, BlockPos pos) {
        return level.getBiome(pos).value().getPrecipitationAt(pos, level.getSeaLevel());
    }

    /** Сила осадков в мире (с учётом модуля «Погода»), 0..1. */
    public static float weather(float partial) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.canHaveWeather()) return 0f;
        return level.getRainLevel(partial);
    }

    /** Подмена значений атрибутов окружения камеры (цвет неба, тумана, облаков, яркость звёзд). */
    public static Object attribute(EnvironmentAttribute<?> attribute, Object value) {
        if (!Minecraft.getInstance().isSameThread()) return value;
        Object v = NightSkyModule.attribute(attribute, value);
        return WorldColorModule.attribute(attribute, v);
    }

    /** Смешивает RGB целого цвета с целевым, сохраняя альфу исходного. */
    public static int mixRgb(int from, int to, float t) {
        t = FxMath.clamp01(t);
        return ColorUtil.argb(ColorUtil.alpha(from),
                Math.round(ColorUtil.red(from) + (ColorUtil.red(to) - ColorUtil.red(from)) * t),
                Math.round(ColorUtil.green(from) + (ColorUtil.green(to) - ColorUtil.green(from)) * t),
                Math.round(ColorUtil.blue(from) + (ColorUtil.blue(to) - ColorUtil.blue(from)) * t));
    }
}
