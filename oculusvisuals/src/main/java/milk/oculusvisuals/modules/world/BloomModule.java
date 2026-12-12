package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.resources.Identifier;

/**
 * Свечение (bloom): яркие участки кадра мира (солнце, лава, факелы, светящиеся частицы) мягко
 * светятся. Пост-эффект: выделение ярких мест с мягким порогом → два прохода раздельного
 * гауссова размытия → сложение с кадром и сжатие пересветов.
 */
public class BloomModule extends Module implements PostFx.Effect {
    private static final Identifier CHAIN = PostFx.id("bloom");

    private final NumberSetting intensity = add(new NumberSetting("Сила", "", 0.5, 0.0, 2.0, 0.02));
    private final NumberSetting threshold = add(new NumberSetting("Порог", "Насколько ярким должно быть место, чтобы светиться", 0.7, 0.0, 1.0, 0.01));
    private final NumberSetting knee = add(new NumberSetting("Мягкость", "Плавность порога", 0.5, 0.05, 1.0, 0.01));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 0.5, 0.0, 1.0, 0.02));
    private final ColorSetting tint = add(new ColorSetting("Оттенок", "", 0xFFFFFFFF, false));

    public BloomModule() {
        super("Bloom", "Свечение", "Мягкое свечение вокруг ярких мест кадра", ModuleCategory.WORLD);
        PostFx.register(this);
    }

    @Override public boolean postActive() { return isEnabled() && intensity.get() > 0; }
    @Override public Identifier postChain() { return CHAIN; }
    @Override public int postOrder() { return 10; }

    @Override
    public void postParams(float[] out) {
        out[0] = threshold.getFloat();
        out[1] = knee.getFloat();
        out[2] = intensity.getFloat();
        out[3] = radius.getFloat();
        int c = tint.color();
        out[4] = ColorUtil.red(c) / 255f;
        out[5] = ColorUtil.green(c) / 255f;
        out[6] = ColorUtil.blue(c) / 255f;
    }
}
