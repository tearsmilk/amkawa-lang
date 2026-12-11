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
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Когда вас ранят, с краёв экрана набегает тушь: мягкая виньетка, сильнее со стороны, откуда пришёл удар, и стекающие
 * сверху потёки. Сила зависит от урона и плавно спадает. Рисуется полноэкранным 2D-слоем (SDF-фигуры), без пост-шейдера.
 */
public class DamageVignetteModule extends Module {
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет туши", 0xFFB01024));
    private final NumberSetting strength = add(new NumberSetting("Сила", "Как далеко тушь заходит на экран", 1.0, 0.2, 2.0, 0.05));
    private final NumberSetting fadeTime = add(new NumberSetting("Затухание", "За сколько секунд виньетка почти исчезает", 1.2, 0.3, 4.0, 0.1, " с"));
    private final BooleanSetting direction = add(new BooleanSetting("Направление", "Край со стороны удара темнее", true));
    private final BooleanSetting drips = add(new BooleanSetting("Потёки", "Капли туши стекают с верхнего края", true));

    private record Drip(float x, float width, float speed, long start) {}

    private float amount;
    private float lastHealth = -1;
    private float dirX, dirY; // вправо / вперёд относительно взгляда в момент удара
    private long lastFrame;
    private final List<Drip> dripList = new ArrayList<>();
    private final Random rng = new Random();

    public DamageVignetteModule() {
        super("DamageVignette", "Виньетка урона", "Когда вас ранят, с краёв экрана набегает тушь — со стороны удара сильнее", ModuleCategory.VISUALS);
    }

    @Override
    public void onTick() {
        LocalPlayer p = mc().player;
        if (p == null) return;
        float h = p.getHealth() + p.getAbsorptionAmount();
        if (lastHealth >= 0 && h < lastHealth - 0.01f && !p.isCreative() && !p.isSpectator()) hit(p, lastHealth - h);
        lastHealth = h;
    }

    private void hit(LocalPlayer p, float damage) {
        amount = Math.min(1.2f, amount + 0.45f + damage / 8f);
        dirX = 0; dirY = 0;
        DamageSource src = p.getLastDamageSource();
        Vec3 from = src == null ? null : src.getSourcePosition();
        if (from != null) {
            Vec3 rel = from.subtract(p.getEyePosition());
            double yaw = Math.toRadians(p.getYRot());
            double forward = -Math.sin(yaw) * rel.x + Math.cos(yaw) * rel.z;
            double right = -Math.cos(yaw) * rel.x - Math.sin(yaw) * rel.z;
            double len = Math.hypot(forward, right);
            if (len > 0.01) { dirX = (float) (right / len); dirY = (float) (forward / len); }
        }
        if (drips.on()) {
            long now = System.currentTimeMillis();
            int n = 2 + Math.min(4, Math.round(damage / 2f));
            for (int i = 0; i < n; i++) dripList.add(new Drip(rng.nextFloat(), 2f + rng.nextFloat() * 3f, 25f + rng.nextFloat() * 50f, now + rng.nextInt(150)));
            while (dripList.size() > 16) dripList.remove(0);
        }
    }

    @Override
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        // экспонента: за «Затухание» секунд остаётся ~5 %
        amount *= (float) Math.exp(-dt * 3.0 / fadeTime.get());
        if (amount < 0.01f) { amount = 0; dripList.clear(); return; }
        float w = g.guiWidth(), h = g.guiHeight();
        float a = Math.min(1f, amount);
        vignette(g, w, h, color.color(), a * 0.8f, Math.min(w, h) * 0.22f * strength.getFloat() * (0.6f + 0.4f * a));
        if (direction.on() && (dirX != 0 || dirY != 0)) {
            float depth = Math.min(w, h) * 0.35f * strength.getFloat();
            int c = ColorUtil.fade(color.color(), a * 0.7f);
            int clear = ColorUtil.withAlpha(c, 0);
            if (dirX > 0.2f) Gfx.gradient(g, w - depth * dirX, 0, depth * dirX, h, 0, clear, c, c, clear);
            if (dirX < -0.2f) Gfx.gradient(g, 0, 0, -depth * dirX, h, 0, c, clear, clear, c);
            if (dirY > 0.2f) Gfx.gradient(g, 0, 0, w, depth * dirY, 0, c, c, clear, clear);
            if (dirY < -0.2f) Gfx.gradient(g, 0, h + depth * dirY, w, -depth * dirY, 0, clear, clear, c, c);
        }
        if (drips.on()) {
            int c = ColorUtil.fade(ColorUtil.darker(color.color(), 0.25f), a * 0.85f);
            for (Drip d : dripList) {
                float t = (now - d.start()) / 1000f;
                if (t <= 0) continue;
                float len = d.speed() * t * strength.getFloat() + 6;
                float x = d.x() * w;
                Gfx.rect(g, x - d.width() / 2, -4, d.width(), len, d.width() / 2, c);
                Gfx.circle(g, x, len - 4, d.width() * 0.85f, c);
            }
        }
    }

    /** Мягкая полоса по краям экрана: внешний край полосы за экраном, внутрь она растворяется. */
    static void vignette(GuiGraphicsExtractor g, float w, float h, int color, float alpha, float depth) {
        if (alpha <= 0.005f || depth <= 1) return;
        int c = ColorUtil.fade(color, alpha);
        Gfx.shape(g, -depth * 0.5f, -depth * 0.5f, w + depth, h + depth, depth, depth, depth, depth, c, c, c, c, depth, depth * 0.9f);
    }

    @Override public void onDisable() { amount = 0; lastHealth = -1; dripList.clear(); }
    @Override public void onDisconnect() { onDisable(); }
}
