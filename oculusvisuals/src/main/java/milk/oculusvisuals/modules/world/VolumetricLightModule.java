package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;

/** Объёмный свет: лучи солнца и луны сквозь листву, из-за холмов и в пещеры, с пылью в лучах. */
public class VolumetricLightModule extends WorldShaderModule {
    private final NumberSetting strength = add(new NumberSetting("Сила", "Яркость лучей", 0.6, 0.0, 3.0, 0.05));
    private final NumberSetting length = add(new NumberSetting("Длина", "Длина лучей", 0.6, 0.2, 1.0, 0.05));
    private final NumberSetting dust = add(new NumberSetting("Пыль", "Пылинки, плывущие в лучах", 0.4, 0.0, 1.0, 0.05));
    private final ColorSetting tint = add(new ColorSetting("Цвет", "Свой цвет света (можно цвет темы)", 0xFFFFE0B0, false));
    private final NumberSetting tintAmount = add(new NumberSetting("Доля цвета", "Насколько свой цвет заменяет цвет солнца", 0.0, 0.0, 1.0, 0.05));
    private final SelectSetting quality = add(quality("Больше шагов — мягче лучи"));

    public VolumetricLightModule() {
        super("VolumetricLight", "Объёмный свет", "Лучи солнца и луны сквозь листву, холмы и пещеры", "volumetric_light", 5);
    }

    @Override
    public void postParams(float[] out) {
        out[0] = strength.getFloat();
        out[1] = length.getFloat();
        out[2] = dust.getFloat();
        out[3] = tintAmount.getFloat();
        putRgb(out, 4, tint.color());
        out[7] = byQuality(quality, 24, 36, 56);
    }
}
