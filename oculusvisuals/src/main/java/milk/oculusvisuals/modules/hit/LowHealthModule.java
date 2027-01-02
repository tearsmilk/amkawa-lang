package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * Мало здоровья: края экрана пульсируют в ритме сердца («тук-тук» — сильный удар и слабый следом), картинка темнеет,
 * по желанию слышно сердцебиение. Чем меньше сердец, тем чаще пульс и сильнее эффект.
 */
public class LowHealthModule extends Module {
    private final NumberSetting threshold = add(new NumberSetting("Порог", "Эффект начинается ниже стольких сердец", 5.0, 1.0, 10.0, 0.5, " ♥"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет пульса", 0xFFC8102E));
    private final NumberSetting strength = add(new NumberSetting("Сила", "", 1.0, 0.2, 2.0, 0.05));
    private final NumberSetting dim = add(new NumberSetting("Затемнение", "Насколько темнеет картинка", 0.4, 0.0, 1.0, 0.05));
    private final BooleanSetting sound = add(new BooleanSetting("Сердцебиение", "Слышно, как бьётся сердце", true));
    private final NumberSetting volume = add(new NumberSetting("Громкость", "", 0.7, 0.05, 1.0, 0.05).visibleWhen(sound::on));

    private float low;
    private double phase;
    private long lastFrame;

    public LowHealthModule() {
        super("LowHP", "Мало здоровья", "При малом здоровье края экрана пульсируют в ритме сердца", ModuleCategory.VISUALS);
    }

    private float target() {
        LocalPlayer p = mc().player;
        if (p == null || p.isDeadOrDying() || p.isCreative() || p.isSpectator()) return 0;
        float hearts = (p.getHealth() + p.getAbsorptionAmount()) / 2f;
        float limit = threshold.getFloat();
        if (hearts >= limit) return 0;
        return Math.max(0, Math.min(1, (limit - hearts) / limit + 0.25f));
    }

    /** «Тук» и «тук» потише следом, потом пауза. */
    static float beat(double phase) {
        double lub = Math.exp(-Math.pow((phase - 0.06) / 0.05, 2));
        double dub = 0.65 * Math.exp(-Math.pow((phase - 0.28) / 0.06, 2));
        return (float) Math.min(1, lub + dub);
    }

    @Override
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1.0e9f);
        lastFrame = now;
        low += (target() - low) * Math.min(1, dt * 3);
        if (low < 0.005f) { phase = 0; return; }
        double before = phase;
        phase = (phase + dt * (70 + 70 * low) / 60.0) % 1.0;
        if (sound.on() && phase < before && mc().player != null)
            mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_HEARTBEAT, 1.0f, volume.getFloat() * low));
        float b = beat(phase);
        float w = g.guiWidth(), h = g.guiHeight();
        if (dim.get() > 0) Gfx.rect(g, 0, 0, w, h, 0, ColorUtil.withAlpha(0xFF000000, (float) (dim.get() * low * 0.35)));
        float depth = Math.min(w, h) * (0.16f + 0.12f * b) * strength.getFloat() * (0.6f + 0.4f * low);
        DamageVignetteModule.vignette(g, w, h, color.color(), low * (0.45f + 0.5f * b), depth);
    }

    @Override public void onDisable() { low = 0; phase = 0; lastFrame = 0; }
}
