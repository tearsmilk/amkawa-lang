package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.WorldParams;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;

/**
 * SSR — экранные отражения: вода с волнами (по карте воды вокруг игрока), гладкие поверхности и мокрая земля
 * в дождь. Чего нет в кадре, то отражается цветом неба.
 */
public class SsrModule extends WorldShaderModule {
    private final NumberSetting water = add(new NumberSetting("Вода", "Насколько отражает вода", 0.8, 0.0, 1.0, 0.05));
    private final NumberSetting waves = add(new NumberSetting("Волны", "Насколько волны искажают отражение", 1.0, 0.0, 3.0, 0.05));
    private final NumberSetting glossy = add(new NumberSetting("Гладкие поверхности", "Стекло, лёд, кварц, металл", 0.3, 0.0, 1.0, 0.05));
    private final NumberSetting wet = add(new NumberSetting("Мокрая земля", "Отражения на земле под дождём", 0.8, 0.0, 1.0, 0.05));
    private final NumberSetting distance = add(new NumberSetting("Дальность", "Как далеко прослеживается отражение", 40, 8, 128, 1, " бл."));
    private final SelectSetting quality = add(quality("Больше шагов — точнее отражения дальних предметов"));

    public SsrModule() {
        super("SSR", "Отражения (SSR)", "Отражения на воде, гладких поверхностях и мокрой земле", "ssr", 3);
    }

    @Override
    public void postPrepare() {
        if (water.get() > 0) WorldParams.requestWater();
    }

    @Override
    public void postParams(float[] out) {
        out[0] = water.getFloat();
        out[1] = glossy.getFloat();
        out[2] = waves.getFloat();
        out[3] = wet.getFloat();
        out[4] = distance.getFloat();
        out[5] = byQuality(quality, 16, 24, 36);
    }
}
