package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.particle.ParticleSystem;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Projection;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Crits;
import milk.oculusvisuals.core.util.Targets;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Урон, написанный тушью на мазке рисовой бумаги: мазок «проводится» кистью за доли секунды, поверх — число, на крите —
 * красная печать-ханко. С кисти слетают капли туши (частицы с физикой).
 */
public class DamageInkModule extends Module {
    private static final float LIFE = 1.3f;

    private final ColorSetting paper = add(new ColorSetting("Бумага", "Цвет мазка", 0xEBF1E7D0));
    private final ColorSetting ink = add(new ColorSetting("Тушь", "Цвет числа и капель", 0xFF140C0C));
    private final ColorSetting seal = add(new ColorSetting("Печать", "Цвет печати и числа на крите", 0xFFD8323C));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.5, 2.0, 0.05));
    private final BooleanSetting drops = add(new BooleanSetting("Капли туши", "С кисти слетают капли", true));
    private final BooleanSetting all = add(new BooleanSetting("Весь урон", "И урон, который нанесли не вы", false));

    private record Stroke(Vec3 at, String text, boolean crit, long start, long seed, int side) {}

    private final List<Stroke> strokes = new ArrayList<>();
    private final Map<Integer, Float> health = new HashMap<>();
    private final Random rng = new Random();

    public DamageInkModule() {
        super("DamageInk", "Чернила урона", "Урон тушью на мазке бумаги, печать на крите и капли туши", ModuleCategory.VISUALS);
    }

    @Override
    public void onTick() {
        if (mc().level == null || mc().player == null) return;
        Map<Integer, Float> seen = new HashMap<>();
        for (Entity e : mc().level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity le) || e == mc().player || milk.oculusvisuals.core.util.Visibility.hidden(e) || e.distanceToSqr(mc().player) > 48 * 48) continue;
            float h = le.getHealth();
            seen.put(e.getId(), h);
            Float before = health.get(e.getId());
            if (before == null || h >= before - 0.05f) continue;
            if (!all.on() && !Targets.hitRecently(e.getId(), 1500)) continue;
            spawn(le, before - h, Crits.recent(e.getId()));
        }
        health.clear();
        health.putAll(seen);
    }

    private void spawn(LivingEntity le, float damage, boolean crit) {
        int side = rng.nextBoolean() ? 1 : -1;
        Vec3 at = le.position().add(0, le.getBbHeight() * (0.65 + rng.nextDouble() * 0.3), 0);
        String text = damage >= 10 ? String.format(Locale.ROOT, "%.0f", damage) : String.format(Locale.ROOT, "%.1f", damage);
        strokes.add(new Stroke(at, text, crit, System.currentTimeMillis(), rng.nextLong(), side));
        if (strokes.size() > 24) strokes.remove(0);
        if (drops.on() && mc().player != null) {
            Vec3 look = mc().player.getLookAngle();
            Vec3 right = look.cross(new Vec3(0, 1, 0));
            right = right.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : right.normalize().scale(side);
            int n = crit ? 16 : 9;
            int c = crit ? ColorUtil.lerp(seal.color(), ink.color(), 0.45f) : ink.color();
            for (int i = 0; i < n; i++) {
                double sp = 0.12 + rng.nextDouble() * (crit ? 0.2 : 0.14);
                var p = ParticleSystem.spawn(at.x, at.y, at.z,
                        right.x * sp + (rng.nextDouble() - 0.5) * 0.08, 0.08 + rng.nextDouble() * 0.12, right.z * sp + (rng.nextDouble() - 0.5) * 0.08,
                        0.05f + rng.nextFloat() * 0.06f, c, 22 + rng.nextInt(14), ParticleSystem.Shape.SQUARE);
                p.gravity = 0.04f; p.drag = 0.96f; p.collide = true;
            }
        }
    }

    @Override
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (strokes.isEmpty()) return;
        long now = System.currentTimeMillis();
        strokes.removeIf(s -> (now - s.start()) / 1000f > LIFE);
        Vec3 cam = mc().gameRenderer.mainCamera().position();
        for (Stroke s : strokes) {
            float t = (now - s.start()) / 1000f;
            float rise = (float) (1 - Math.pow(1 - Math.min(1, t / LIFE), 3)) * 0.45f;
            Vec3 p = s.at().add(0, rise, 0);
            float[] sc = Projection.toScreen(p);
            if (sc == null) continue;
            double dist = Math.max(1, p.distanceTo(cam));
            float k = (float) Math.max(0.5, Math.min(2.4, 7.0 / dist)) * size.getFloat() * (s.crit() ? 1.25f : 1f);
            float alpha = t < 0.95f ? 1f : 1f - (t - 0.95f) / (LIFE - 0.95f);
            float cx = sc[0] + s.side() * 14 * k, cy = sc[1];
            float sweep = 1 - (1 - Math.min(1, t / 0.16f)) * (1 - Math.min(1, t / 0.16f));
            drawStroke(g, cx, cy, 38 * k * sweep, 11 * k, ColorUtil.fade(paper.color(), alpha), s.seed(), s.side());
            if (s.crit()) {
                float h = 4.2f * k * Math.min(1, t / 0.25f);
                float sx = cx + s.side() * 14 * k, sy = cy - 3 * k;
                Gfx.rect(g, sx - h, sy - h, h * 2, h * 2, h * 0.3f, ColorUtil.fade(seal.color(), alpha));
            }
            if (t < 0.08f) continue; // число появляется, когда кисть уже прошла
            float pop = t < 0.2f ? 1.35f - 0.35f * (t - 0.08f) / 0.12f : 1f;
            float ts = k * pop * 1.05f;
            int col = ColorUtil.fade(s.crit() ? ColorUtil.lerp(seal.color(), 0xFF000000, 0.15f) : ink.color(), alpha);
            float w = Render2D.widthF(s.text()) * ts;
            Render2D.textScaled(g, s.text(), cx - w / 2f, cy - 4.5f * ts, ts, col, false);
        }
    }

    /** Мазок кисти: нажим растёт и спадает, края неровные, к концу мазок светлеет. */
    private static void drawStroke(GuiGraphicsExtractor g, float cx, float cy, float length, float height, int color, long seed, int side) {
        if (length < 1) return;
        Random r = new Random(seed);
        int steps = 14;
        float startX = cx - length / 2 * side;
        float stepW = length / steps;
        for (int i = 0; i <= steps; i++) {
            float s = i / (float) steps;
            double press = Math.pow(Math.sin(Math.PI * Math.min(1, 0.15 + s * 0.9)), 0.6) * (1 - 0.4 * s);
            float h = (float) (height * press * (0.85 + r.nextDouble() * 0.3));
            float bend = (float) (-Math.sin(s * Math.PI) * height * 0.22);
            float x = startX + length * s * side;
            float y = cy + bend + (float) (r.nextDouble() - 0.5) * height * 0.08f;
            int c = ColorUtil.fade(color, 1f - 0.35f * s);
            float w = stepW * 1.6f;
            Gfx.rect(g, x - w / 2, y - h / 2, w, h, Math.min(h, w) * 0.45f, c);
        }
    }

    @Override public void onDisable() { strokes.clear(); health.clear(); }
    @Override public void onDisconnect() { onDisable(); }
}
