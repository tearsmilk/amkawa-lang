package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * Размытие движения: прошлые кадры мира накапливаются в постоянной цели и подмешиваются к новому.
 * Доля прошлого кадра пересчитывается от реального времени кадра, поэтому сила не зависит от FPS.
 * После паузы, смены размера окна или включения первый кадр не смешивается (нет «чёрного шлейфа»).
 */
public class MotionBlurModule extends Module implements PostFx.Effect {
    private static final Identifier CHAIN = PostFx.id("motion_blur");

    private final NumberSetting strength = add(new NumberSetting("Сила", "", 0.5, 0.05, 0.9, 0.05));

    private long lastFrame;
    private int lastW, lastH;

    public MotionBlurModule() {
        super("MotionBlur", "Размытие движения", "Шлейф от движения камеры", ModuleCategory.WORLD);
        PostFx.register(this);
    }

    @Override public void onEnable() { lastFrame = 0; }
    @Override public boolean postActive() { return isEnabled(); }
    @Override public Identifier postChain() { return CHAIN; }
    @Override public int postOrder() { return 30; }

    @Override
    public void postParams(float[] out) {
        long now = Util.getMillis();
        var window = mc().getWindow();
        boolean reset = lastFrame == 0 || now - lastFrame > 250 || window.getWidth() != lastW || window.getHeight() != lastH;
        float dt = reset ? 0 : (now - lastFrame) / 1000f;
        lastFrame = now;
        lastW = window.getWidth();
        lastH = window.getHeight();
        // сила задана для 60 FPS: k^(dt·60)
        out[0] = reset ? 0f : (float) Math.pow(strength.get(), Math.max(0.25, dt * 60.0));
    }
}
