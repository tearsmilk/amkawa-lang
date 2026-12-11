package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.minecraft.util.Mth;

/**
 * Своя погода только на клиенте: ясно, дождь или гроза независимо от сервера, с плавным переходом.
 * Меняет лишь то, что видно (небо, ванильные осадки, затемнение) — на игру и сервер не влияет.
 */
public class WeatherModule extends Module {
    private static WeatherModule instance;

    private final SelectSetting mode = add(new SelectSetting("Погода", "", "Ясно", "Как в мире", "Ясно", "Дождь", "Гроза"));
    private final NumberSetting strength = add(new NumberSetting("Сила", "Насколько сильный дождь", 1.0, 0.1, 1.0, 0.05)
            .visibleWhen(() -> mode.is("Дождь") || mode.is("Гроза")));
    private final NumberSetting transition = add(new NumberSetting("Переход", "Секунд на смену погоды", 3, 0, 15, 0.5, " с"));
    private final BooleanSetting hideVanilla = add(new BooleanSetting("Скрыть ванильные осадки", "Убрать полосы дождя и снега, брызги и звук", false));

    private float rain, prevRain, thunder, prevThunder;
    private boolean started;

    public WeatherModule() {
        super("CustomWeather", "Погода", "Своя погода на клиенте: ясно, дождь или гроза", ModuleCategory.WORLD);
        instance = this;
    }

    public static boolean overrides() {
        WeatherModule m = instance;
        return m != null && m.isEnabled() && m.started && !m.mode.is("Как в мире");
    }

    public static boolean hidesVanilla() {
        WeatherModule m = instance;
        return m != null && m.isEnabled() && m.hideVanilla.on();
    }

    public static float rain(float partial) {
        WeatherModule m = instance;
        return Mth.lerp(partial, m.prevRain, m.rain);
    }

    public static float thunder(float partial) {
        WeatherModule m = instance;
        // как в ванили: гроза умножается на силу дождя
        return Mth.lerp(partial, m.prevThunder, m.thunder) * rain(partial);
    }

    @Override
    public void onEnable() { started = false; }

    @Override
    public void onTick() {
        var level = mc().level;
        if (level == null) return;
        if (!started) {
            // стартуем с текущей погоды мира, чтобы не было рывка
            float r = level.getRainLevel(1f), t = r > 0 ? level.getThunderLevel(1f) / Math.max(0.001f, r) : 0f;
            rain = prevRain = r;
            thunder = prevThunder = Mth.clamp(t, 0f, 1f);
            started = true;
        }
        if (mode.is("Как в мире")) {
            // ничего не подменяем, только следим за миром — чтобы переключение на свою погоду было плавным
            float r = level.getRainLevel(1f);
            prevRain = rain = r;
            prevThunder = thunder = r > 0 ? Mth.clamp(level.getThunderLevel(1f) / Math.max(0.001f, r), 0f, 1f) : 0f;
            return;
        }
        float targetRain = mode.is("Ясно") ? 0f : strength.getFloat();
        float targetThunder = mode.is("Гроза") ? 1f : 0f;
        float step = transition.get() <= 0 ? 1f : (float) (1.0 / (transition.get() * 20.0));
        prevRain = rain;
        prevThunder = thunder;
        rain = approach(rain, targetRain, step);
        thunder = approach(thunder, targetThunder, step);
    }

    private static float approach(float v, float target, float step) {
        if (v < target) return Math.min(target, v + step);
        return Math.max(target, v - step);
    }

    @Override public void onDisconnect() { started = false; }
}
