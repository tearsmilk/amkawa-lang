package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Экран смерти в стиле туши: вместо красной заливки — тёмная бумага, растекающееся пятно киновари, иероглиф 死,
 * который «пишется» сверху вниз, и падающие лепестки. Кнопки и надписи остаются ванильными и рисуются поверх.
 */
public class DeathScreenModule extends Module {
    private static DeathScreenModule INSTANCE;

    private final ColorSetting paper = add(new ColorSetting("Фон", "Цвет фона", 0xE6120D0D));
    private final ColorSetting accent = add(new ColorSetting("Акцент", "Цвет пятна и иероглифа", 0xFFD8323C));
    private final BooleanSetting kanji = add(new BooleanSetting("Иероглиф", "Большой иероглиф 死 за кнопками", true));
    private final BooleanSetting petals = add(new BooleanSetting("Лепестки", "По экрану падают лепестки", true));
    private final BooleanSetting bell = add(new BooleanSetting("Колокол", "Удар колокола в момент смерти", true));

    private Screen shownFor;
    private long shownAt;
    private long lastFrame;
    private final List<float[]> drift = new ArrayList<>(); // x, y, скорость, фаза, размер, угол
    private final Random rng = new Random();

    public DeathScreenModule() {
        super("DeathScreen", "Экран смерти", "Экран смерти в стиле туши: пятно киновари, иероглиф 死 и лепестки", ModuleCategory.VISUALS);
        INSTANCE = this;
    }

    /** Вызывается из миксина вместо фона DeathScreen. @return true, если фон нарисован модулем. */
    public static boolean renderBackground(GuiGraphicsExtractor g, int w, int h) {
        DeathScreenModule m = INSTANCE;
        if (m == null || !m.isEnabled()) return false;
        m.draw(g, w, h);
        return true;
    }

    private static float stage(float t, float from, float len) { return Anim.clamp01((t - from) / len); }

    private void draw(GuiGraphicsExtractor g, int w, int h) {
        Screen screen = mc().gui.screen();
        long nowMs = System.currentTimeMillis();
        if (screen != shownFor) {
            shownFor = screen;
            shownAt = nowMs;
            drift.clear();
            if (bell.on()) mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BELL_BLOCK, 0.6f, 0.8f));
        }
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min((now - lastFrame) / 1.0e9f, 0.1f);
        lastFrame = now;
        float t = (nowMs - shownAt) / 1000f;
        float cx = w / 2f, cy = h / 2f;

        float bg = Anim.easeOut(stage(t, 0, 0.8f));
        Gfx.rect(g, 0, 0, w, h, 0, ColorUtil.fade(paper.color(), bg));
        DamageVignetteModule.vignette(g, w, h, 0xFF000000, 0.7f * bg, Math.min(w, h) * 0.3f);

        int acc = accent.color();
        // пятно киновари растекается за иероглифом
        float splat = Anim.easeOut(stage(t, 0.2f, 0.5f));
        if (splat > 0) {
            Random r = new Random(7);
            float base = Math.min(w, h) * 0.26f * splat;
            Gfx.shadow(g, cx - base, cy - base, base * 2, base * 2, base, base * 0.6f, ColorUtil.fade(acc, 0.22f));
            for (int i = 0; i < 9; i++) {
                double a = r.nextDouble() * Math.PI * 2;
                float d = base * (0.7f + r.nextFloat() * 0.6f), rr = base * (0.06f + r.nextFloat() * 0.12f);
                Gfx.circle(g, cx + (float) Math.cos(a) * d, cy + (float) Math.sin(a) * d, rr, ColorUtil.fade(acc, 0.28f));
            }
        }
        if (kanji.on()) {
            float write = Anim.easeInOut(stage(t, 0.4f, 0.9f));
            if (write > 0) {
                var font = mc().font;
                float size = Math.min(w, h) * 0.55f;
                float sc = size / font.lineHeight;
                float tw = font.width("死") * sc;
                int left = (int) (cx - tw / 2), top = (int) (cy - size / 2);
                g.enableScissor(left - 8, top - 8, left + (int) tw + 8, top - 8 + (int) ((size + 16) * write));
                g.pose().pushMatrix();
                g.pose().translate(cx - tw / 2, cy - size / 2);
                g.pose().scale(sc, sc);
                g.text(font, "死", 0, 0, ColorUtil.fade(acc, 0.55f * bg), false);
                g.pose().popMatrix();
                g.disableScissor();
            }
        }
        // тонкая линия-подчёркивание под заголовком
        float line = Anim.easeOut(stage(t, 1.0f, 0.6f));
        if (line > 0) Gfx.gradient(g, cx - 90 * line, 82, 180 * line, 1.2f, 0.6f,
                ColorUtil.withAlpha(acc, 0), ColorUtil.fade(acc, 0.8f), ColorUtil.fade(acc, 0.8f), ColorUtil.withAlpha(acc, 0));
        if (petals.on()) drawPetals(g, w, h, dt, bg);
    }

    private void drawPetals(GuiGraphicsExtractor g, int w, int h, float dt, float alpha) {
        while (drift.size() < 26)
            drift.add(new float[]{rng.nextFloat() * w, -rng.nextFloat() * h, 14 + rng.nextFloat() * 20, rng.nextFloat() * 6.28f, 2 + rng.nextFloat() * 2.2f, rng.nextFloat() * 360});
        int c = ColorUtil.withAlpha(0xFFF4A3BC, 0.7f * alpha);
        for (float[] p : drift) {
            p[1] += p[2] * dt;
            p[3] += dt * 1.4f;
            p[5] += dt * 60;
            if (p[1] > h + 10) { p[1] = -10; p[0] = rng.nextFloat() * w; }
            float x = p[0] + (float) Math.sin(p[3]) * 12;
            g.pose().pushMatrix();
            g.pose().translate(x, p[1]);
            g.pose().rotate((float) Math.toRadians(p[5]));
            Gfx.rect(g, -p[4], -p[4] * 0.55f, p[4] * 2, p[4] * 1.1f, p[4] * 0.55f, c);
            g.pose().popMatrix();
        }
    }

    @Override public void onDisable() { shownFor = null; drift.clear(); }
}
