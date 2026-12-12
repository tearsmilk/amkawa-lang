package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.TerrainFx;
import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.hud.Notifications;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;

/**
 * Снежный покров: верхние грани блоков под открытым небом (и листва) белеют, на боковых гранях — снежная
 * кромка, на свету вспыхивают блёстки. Рисуется в шейдере ландшафта ({@code ov_terrain.fsh}), поэтому
 * покрывает все загруженные чанки без своей геометрии. Снег копится и тает плавно.
 * С Sodium недоступно.
 */
public class SnowCoverModule extends Module {
    private final SelectSetting mode = add(new SelectSetting("Когда", "Когда лежит снег", "Холод и зима",
            "Всегда", "Холод и зима", "В снегопад"));
    private final NumberSetting amount = add(new NumberSetting("Покров", "Меньше — пятнами, больше — сплошь", 0.9, 0.2, 1.0, 0.05));
    private final NumberSetting edge = add(new NumberSetting("Кромка", "Снег на верхнем краю боковых граней", 0.6, 0.0, 1.0, 0.05));
    private final NumberSetting sparkle = add(new NumberSetting("Блеск", "Искорки на снегу", 0.4, 0.0, 1.0, 0.05));
    private final NumberSetting buildUp = add(new NumberSetting("Накопление", "За сколько секунд снег ложится полностью", 30, 3, 120, 1, " с"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFF4F8FF, false));

    private float level;

    public SnowCoverModule() {
        super("SnowCover", "Снежный покров", "Снег ложится на блоки под открытым небом, копится и тает", ModuleCategory.WORLD);
    }

    @Override
    public void onEnable() {
        level = mode.is("Всегда") ? 1f : 0f;
        if (!TerrainFx.supported()) {
            Notifications.push("Снежный покров", "С Sodium / Iris недоступно: у них свои шейдеры чанков", Notifications.Type.WARNING);
        }
    }

    @Override
    public void onDisable() {
        level = 0f;
        TerrainFx.PARAMS.snow = 0f;
    }

    @Override public void onDisconnect() { level = 0f; }

    @Override
    public void onTick() {
        var p = mc().player;
        var world = mc().level;
        if (p == null || world == null) { TerrainFx.PARAMS.snow = 0f; return; }
        float target = target(world, p.blockPosition()) ? 1f : 0f;
        // ложится за «Накопление», тает втрое медленнее
        float step = 1f / (buildUp.getFloat() * 20f) * (target > level ? 1f : 0.33f);
        level = target > level ? Math.min(target, level + step) : Math.max(target, level - step);
        TerrainFx.PARAMS.snow = TerrainFx.supported() ? FxMath.smoothstep(0f, 1f, level) * amount.getFloat() : 0f;
        TerrainFx.PARAMS.snowEdge = edge.getFloat();
        TerrainFx.PARAMS.snowSparkle = sparkle.getFloat();
        TerrainFx.PARAMS.snowColor = color.color();
    }

    private boolean target(net.minecraft.world.level.Level world, BlockPos pos) {
        return switch (mode.get()) {
            case "Всегда" -> true;
            case "В снегопад" -> snowing(world, pos);
            default -> AmbientSeasonsModule.current() == AmbientSeasonsModule.Season.WINTER
                    || world.getBiome(pos).value().coldEnoughToSnow(pos, world.getSeaLevel()) || snowing(world, pos);
        };
    }

    private static boolean snowing(net.minecraft.world.level.Level world, BlockPos pos) {
        if (ModuleRegistry.enabled(SnowModule.class)) return true;
        return WorldFx.weather(1f) > 0.2f && WorldFx.precipitation(world, pos) == Biome.Precipitation.SNOW;
    }
}
