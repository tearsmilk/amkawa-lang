package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.TerrainFx;
import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.hud.Notifications;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.world.level.biome.Biome;

/**
 * Мокрый мир: в дождь земля под открытым небом темнеет и блестит, на ровных верхних гранях собираются
 * лужи с отражением неба, по ним бегут круги от капель. После дождя мир медленно высыхает.
 * Рисуется в шейдере ландшафта ({@code ov_terrain.fsh}). С Sodium недоступно.
 */
public class WetWorldModule extends Module {
    private final NumberSetting strength = add(new NumberSetting("Сила", "Насколько темнеет и блестит мокрое", 1.0, 0.1, 1.5, 0.05));
    private final BooleanSetting always = add(new BooleanSetting("Всегда мокро", "Мокро и без дождя", false));
    private final NumberSetting puddles = add(new NumberSetting("Лужи", "Сколько земли заливают лужи", 1.0, 0.0, 2.0, 0.05));
    private final NumberSetting reflection = add(new NumberSetting("Отражения", "Насколько лужи отражают небо", 1.0, 0.0, 1.5, 0.05));
    private final NumberSetting ripples = add(new NumberSetting("Круги от капель", "", 1.0, 0.0, 2.0, 0.05));
    private final NumberSetting dry = add(new NumberSetting("Высыхание", "За сколько секунд мир высыхает после дождя", 90, 10, 600, 5, " с"));

    private float wet;

    public WetWorldModule() {
        super("WetWorld", "Мокрый мир", "В дождь земля блестит, собираются лужи с кругами от капель", ModuleCategory.WORLD);
    }

    @Override
    public void onEnable() {
        if (!TerrainFx.supported()) {
            Notifications.push("Мокрый мир", "С Sodium / Iris недоступно: у них свои шейдеры чанков", Notifications.Type.WARNING);
        }
    }

    @Override
    public void onDisable() {
        wet = 0f;
        TerrainFx.PARAMS.wet = 0f;
        TerrainFx.PARAMS.rain = 0f;
    }

    @Override public void onDisconnect() { wet = 0f; }

    @Override
    public void onTick() {
        var p = mc().player;
        var world = mc().level;
        if (p == null || world == null) { TerrainFx.PARAMS.wet = 0f; return; }
        float rain = WorldFx.weather(1f);
        if (ModuleRegistry.enabled(RainModule.class)) rain = Math.max(rain, 0.6f);
        // в холодном биоме идёт снег — там не мокнет
        if (WorldFx.precipitation(world, p.blockPosition()) != Biome.Precipitation.RAIN) rain = 0f;
        float target = always.on() ? 1f : FxMath.clamp01(rain * 1.5f);
        // намокает за ~15 секунд, сохнет за «Высыхание»
        float step = target > wet ? 1f / (15f * 20f) : 1f / (dry.getFloat() * 20f);
        wet = target > wet ? Math.min(target, wet + step) : Math.max(target, wet - step);
        TerrainFx.Params t = TerrainFx.PARAMS;
        t.wet = TerrainFx.supported() ? FxMath.smoothstep(0f, 1f, wet) * strength.getFloat() : 0f;
        t.puddles = puddles.getFloat();
        t.reflections = reflection.getFloat();
        t.ripples = ripples.getFloat();
        t.rain = always.on() ? Math.max(rain, 0f) : rain;
    }
}
