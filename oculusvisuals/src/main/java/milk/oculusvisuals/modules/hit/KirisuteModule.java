package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.particle.ParticleSystem;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Crits;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Кирисутэ — «разрубить и бросить»: крит рассекает цель лезвием света. Наискось через цель мгновенно проводится белая
 * черта с красным ореолом, края разреза расходятся, из него брызжет тушь; по экрану пролетает тонкий штрих клинка.
 */
public class KirisuteModule extends Module {
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет ореола разреза", 0xFFE8343F));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 0.65, 0.3, 1.5, 0.05, " с"));
    private final BooleanSetting ink = add(new BooleanSetting("Тушь", "Из разреза брызжут капли туши", true));
    private final BooleanSetting screen = add(new BooleanSetting("Штрих по экрану", "Тонкий штрих клинка пролетает через экран", true));
    private final BooleanSetting sound = add(new BooleanSetting("Звук", "Звон клинка", true));
    private final BooleanSetting everyHit = add(new BooleanSetting("Каждый удар", "Разрез на каждом ударе, а не только на крите", false));

    private record Cut(Vec3 center, Vec3 along, Vec3 across, double length, long start) {}

    private final List<Cut> cuts = new ArrayList<>();
    private final Random rng = new Random();
    private long strokeAt;
    private float strokeAngle;

    public KirisuteModule() {
        super("Kirisute", "Кирисутэ", "Крит рассекает цель лезвием света: разрез, брызги туши и штрих по экрану", ModuleCategory.VISUALS);
    }

    @Override
    public void onAttack(Entity e) {
        var p = mc().player;
        if (p == null || !(e instanceof LivingEntity)) return;
        if (!everyHit.on() && !Crits.recent(e.getId())) return;
        Vec3 center = e.getBoundingBox().getCenter();
        Vec3 look = p.getLookAngle();
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        right = right.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(look).normalize();
        double tilt = Math.toRadians(20 + rng.nextDouble() * 35) * (rng.nextBoolean() ? 1 : -1);
        Vec3 along = right.scale(Math.cos(tilt)).add(up.scale(Math.sin(tilt)));
        Vec3 across = up.scale(Math.cos(tilt)).subtract(right.scale(Math.sin(tilt)));
        double length = Math.max(1.6, e.getBbHeight() * 1.9);
        if (cuts.size() > 4) cuts.remove(0);
        cuts.add(new Cut(center.subtract(look.scale(e.getBbWidth() * 0.55)), along, across, length, System.currentTimeMillis()));
        if (ink.on()) {
            burst(center, across, 22, 0xFF120A0A);
            burst(center, across, 8, ColorUtil.lerp(color.color(), 0xFF000000, 0.4f));
        }
        strokeAt = System.currentTimeMillis();
        strokeAngle = (float) -tilt;
        if (sound.on()) mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_ATTACK_SWEEP, 1.7f, 0.45f));
    }

    /** Капли летят в обе стороны поперёк разреза. */
    private void burst(Vec3 at, Vec3 across, int n, int c) {
        for (int i = 0; i < n; i++) {
            double side = rng.nextBoolean() ? 1 : -1, sp = 0.1 + rng.nextDouble() * 0.22;
            Vec3 v = across.scale(side * sp).add((rng.nextDouble() - 0.5) * 0.1, 0.05 + rng.nextDouble() * 0.1, (rng.nextDouble() - 0.5) * 0.1);
            var p = ParticleSystem.spawn(at.x, at.y, at.z, v.x, v.y, v.z, 0.04f + rng.nextFloat() * 0.07f, c, 20 + rng.nextInt(16), ParticleSystem.Shape.SQUARE);
            p.gravity = 0.04f; p.drag = 0.95f; p.collide = true;
        }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (cuts.isEmpty()) return;
        long now = System.currentTimeMillis();
        float life = duration.getFloat() * 1000;
        cuts.removeIf(c -> now - c.start() > life);
        if (cuts.isEmpty()) return;
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        var glow = Fx3D.glow(ctx);
        Vec3 cam = Render3D.cameraPos(ctx);
        int red = color.color();
        for (Cut c : cuts) {
            float t = (now - c.start()) / life;
            float drawn = Math.min(1, t / 0.1f);
            float fade = t < 0.25f ? 1 : 1 - (t - 0.25f) / 0.75f;
            Vec3 from = c.center().subtract(c.along().scale(c.length() / 2));
            Vec3 to = from.add(c.along().scale(c.length() * drawn));
            int halo = ColorUtil.withAlpha(red, 0.2f * fade);
            int body = ColorUtil.withAlpha(red, 0.85f * fade);
            int white = ColorUtil.withAlpha(0xFFFFFFFF, fade);
            Fx3D.streak(ps, glow, cam, from, to, 0.5 * fade, halo, halo);
            Fx3D.streak(ps, glow, cam, from, to, 0.14, body, body);
            Fx3D.streak(ps, glow, cam, from, to, 0.035 * (0.4 + fade), white, white);
            // края разреза расходятся
            double gap = 0.03 + 0.22 * Math.max(0, t - 0.1);
            int edge = ColorUtil.withAlpha(0xFFFFE0E6, 0.6f * fade * Math.min(1, t * 6));
            for (int side = -1; side <= 1; side += 2) {
                Vec3 off = c.across().scale(gap * side);
                Fx3D.streak(ps, glow, cam, from.add(off), to.add(off), 0.02, edge, edge);
            }
            Fx3D.glowDot(ps, glow, ctx, c.center().x, c.center().y, c.center().z, 0.9 * fade, ColorUtil.withAlpha(0xFFFFFFFF, 0.4f * fade * (1 - drawn * 0.5f)));
        }
        Render3D.end(ctx);
    }

    @Override
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!screen.on() || mc().gui.screen() != null) return;
        float t = (System.currentTimeMillis() - strokeAt) / 260f;
        if (t >= 1 || t < 0) return;
        float w = g.guiWidth(), h = g.guiHeight();
        float length = (float) Math.hypot(w, h);
        float head = Math.min(1, t * 2.2f), tail = Math.max(0, t * 1.6f - 0.6f);
        if (head <= tail) return;
        float alpha = 1 - t;
        float x0 = length * (tail - 0.5f), x1 = length * (head - 0.5f);
        g.pose().pushMatrix();
        g.pose().translate(w / 2, h / 2);
        g.pose().rotate(strokeAngle);
        float thick = 6 * alpha;
        Gfx.rect(g, x0, -thick / 2, x1 - x0, thick, thick / 2, ColorUtil.withAlpha(color.color(), 0.25f * alpha));
        float core = 1.6f * alpha + 0.4f;
        Gfx.rect(g, x0, -core / 2, x1 - x0, core, core / 2, ColorUtil.withAlpha(0xFFFFFFFF, 0.9f * alpha));
        g.pose().popMatrix();
    }

    @Override public void onDisable() { cuts.clear(); }
    @Override public void onDisconnect() { cuts.clear(); }
}
