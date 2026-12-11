package milk.oculusvisuals.modules.hit;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.MultiSelectSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Погибшая сущность рассыпается на светящиеся частицы. Точки берутся на поверхности грубой модели тела (у игрока —
 * ноги, туловище, руки, голова; у остальных — их рамка), повёрнутой по корпусу, и разлетаются по выбранному закону.
 * Само тело можно спрятать (миксин на EntityRenderDispatcher.shouldRender), тогда остаются только частицы.
 */
public class DeathAnimationModule extends Module {
    private static final int MAX_DOTS = 5000;

    private final MultiSelectSetting who = add(new MultiSelectSetting("Чья смерть", "", List.of("Игроки", "Мобы", "Я"), "Игроки", "Мобы"));
    private final SelectSetting mode = add(new SelectSetting("Режим",
            "Распад — разлетается; растворение — снизу вверх; взрыв — во все стороны; душа — спиралью в небо; пепел — осыпается",
            "Распад", "Распад", "Растворение", "Взрыв", "Душа", "Пепел"));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 2.2, 0.6, 6.0, 0.1, " с"));
    private final NumberSetting density = add(new NumberSetting("Плотность", "Сколько частиц", 1.0, 0.3, 3.0, 0.05));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.4, 3.0, 0.05));
    private final NumberSetting hold = add(new NumberSetting("Задержка", "Сколько форма тела держится, прежде чем рассыпаться (доля времени)", 0.15, 0.0, 0.6, 0.01));
    private final NumberSetting power = add(new NumberSetting("Сила", "Как далеко летят частицы", 1.0, 0.2, 3.0, 0.05));
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет внизу тела", 0xFFFF5AA8));
    private final ColorSetting color2 = add(new ColorSetting("Второй цвет", "Цвет вверху тела", 0xFF7A5CFF));
    private final BooleanSetting glow = add(new BooleanSetting("Свечение", "Частицы светятся (выкл — матовые, для тёмных цветов)", true));
    private final BooleanSetting hideBody = add(new BooleanSetting("Прятать тело", "Падающее тело не рисуется — только частицы", true));

    private record Dot(Vector3f pos, Vector3f vel, float heightFrac, float phase, float size) {}
    private record Death(List<Dot> dots, Vec3 origin, float height, long born, int id) {}
    private record Box(float x1, float y1, float z1, float x2, float y2, float z2) {
        float faces() { float dx = x2 - x1, dy = y2 - y1, dz = z2 - z1; return dx * dy + dy * dz + dx * dz; }
        Vector3f point(float a, float b, float c) { return new Vector3f(x1 + (x2 - x1) * a, y1 + (y2 - y1) * b, z1 + (z2 - z1) * c); }
    }

    private final List<Death> deaths = new ArrayList<>();
    private final Set<Integer> hiddenIds = new HashSet<>();
    private final Random rng = new Random();

    public DeathAnimationModule() {
        super("DeathAnimation", "Распад при смерти", "Погибшие рассыпаются на светящиеся частицы — пять режимов распада", ModuleCategory.VISUALS);
        INSTANCE = this;
    }

    /** Прятать ли тело сущности (вызывается из миксина на каждую сущность каждый кадр — дёшево). */
    public static boolean hidden(Entity e) {
        DeathAnimationModule m = INSTANCE;
        return m != null && m.isEnabled() && !m.hiddenIds.isEmpty() && m.hideBody.on()
                && m.hiddenIds.contains(e.getId()) && e instanceof LivingEntity le && le.isDeadOrDying();
    }

    private static DeathAnimationModule INSTANCE;

    private boolean wanted(LivingEntity e) {
        if (e instanceof ArmorStand) return false;
        if (e == mc().player) return who.has("Я");
        return e instanceof Player ? who.has("Игроки") : who.has("Мобы");
    }

    @Override
    public void onEntityDeath(LivingEntity e) {
        if (!wanted(e) || mc().player == null || e.distanceToSqr(mc().player) > 96 * 96) return;
        spawn(e);
        hiddenIds.add(e.getId());
    }

    private static List<Box> body(LivingEntity e) {
        float w = Math.max(0.2f, e.getBbWidth()), h = Math.max(0.3f, e.getBbHeight());
        List<Box> boxes = new ArrayList<>();
        if (e instanceof Player || h > w * 1.6f) {
            float half = w / 2, depth = w / 4, legs = h * 0.375f, shoulders = h * 0.75f, arm = w * 0.42f;
            float head = Math.min(h * 0.14f, w * 0.45f);
            boxes.add(new Box(-half, 0, -depth, 0, legs, depth));
            boxes.add(new Box(0, 0, -depth, half, legs, depth));
            boxes.add(new Box(-half, legs, -depth, half, shoulders, depth));
            boxes.add(new Box(-half - arm, legs, -depth, -half, shoulders, depth));
            boxes.add(new Box(half, legs, -depth, half + arm, shoulders, depth));
            boxes.add(new Box(-head, shoulders, -head, head, Math.min(h, shoulders + head * 2), head));
        } else {
            boxes.add(new Box(-w / 2, 0, -w / 2, w / 2, h, w / 2));
        }
        return boxes;
    }

    private void spawn(LivingEntity e) {
        Vec3 origin = e.position();
        float height = Math.max(0.3f, e.getBbHeight());
        float yaw = (float) Math.toRadians(-e.yBodyRot), cos = (float) Math.cos(yaw), sin = (float) Math.sin(yaw);
        Vector3f center = new Vector3f(0, height * 0.5f, 0);
        float perArea = 60f * density.getFloat();
        List<Box> boxes = body(e);
        float planned = 0;
        for (Box b : boxes) planned += Math.max(3, 2 * b.faces() * perArea);
        float scale = Math.min(1, 1500f / Math.max(1, planned)); // одна смерть — не больше 1500 точек
        List<Dot> dots = new ArrayList<>();
        for (Box b : boxes) {
            float dx = b.x2() - b.x1(), dy = b.y2() - b.y1(), dz = b.z2() - b.z1(), faces = b.faces();
            int n = Math.max(1, Math.round(Math.max(3, 2 * faces * perArea) * scale));
            for (int i = 0; i < n; i++) {
                float a = rng.nextFloat(), c = rng.nextFloat(), r = rng.nextFloat() * faces, side = rng.nextBoolean() ? 1 : 0;
                Vector3f pos = r < dx * dy ? b.point(a, c, side) : r < dx * dy + dy * dz ? b.point(side, a, c) : b.point(a, side, c);
                pos.set(pos.x * cos + pos.z * sin, pos.y, -pos.x * sin + pos.z * cos);
                Vector3f out = new Vector3f(pos).sub(center);
                if (out.lengthSquared() < 1e-4f) out.set(rng.nextFloat() - 0.5f, 0.2f, rng.nextFloat() - 0.5f);
                out.normalize().add((rng.nextFloat() - 0.5f) * 0.6f, (rng.nextFloat() - 0.5f) * 0.6f, (rng.nextFloat() - 0.5f) * 0.6f);
                dots.add(new Dot(pos, out, Math.max(0, Math.min(1, pos.y / height)), rng.nextFloat(), 0.7f + rng.nextFloat() * 0.6f));
            }
        }
        deaths.add(new Death(dots, origin, height, System.currentTimeMillis(), e.getId()));
        int total = 0;
        for (Death d : deaths) total += d.dots().size();
        while (total > MAX_DOTS && deaths.size() > 1) total -= deaths.remove(0).dots().size();
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (deaths.isEmpty()) return;
        long now = System.currentTimeMillis();
        float dur = duration.getFloat() * 1000;
        deaths.removeIf(d -> {
            boolean done = now - d.born() > dur;
            if (done) hiddenIds.remove(d.id());
            return done;
        });
        if (deaths.isEmpty()) { hiddenIds.clear(); return; }
        Render3D.begin(ctx);
        PoseStack ps = ctx.matrices();
        VertexConsumer vc = glow.on() ? Fx3D.glow(ctx) : Fx3D.fill(ctx);
        Vector3fc left = Render3D.left(ctx), up = Render3D.up(ctx);
        String m = mode.get();
        float k = power.getFloat(), holdFrac = hold.getFloat(), baseSize = 0.03f * size.getFloat(), totalSec = dur / 1000f;
        int c1 = color.color(), c2 = color2.color();
        Vector3f p = new Vector3f();
        for (Death d : deaths) {
            float t = Math.min(1, (now - d.born()) / dur);
            for (Dot dot : d.dots()) {
                float startAt = m.equals("Растворение")
                        ? holdFrac + (1 - holdFrac) * (dot.heightFrac() * 0.45f + dot.phase() * 0.08f)
                        : holdFrac * (0.6f + dot.phase() * 0.4f);
                float lt = Math.max(0, (t - startAt) / Math.max(0.05f, 1 - startAt));
                float sec = lt * totalSec * (1 - startAt);
                position(m, dot, d, sec, lt, k, p);
                float alpha = t < startAt ? 1 : (float) Math.pow(1 - lt, 1.3);
                if (alpha <= 0.01f) continue;
                float twinkle = 0.75f + 0.25f * (float) Math.sin(now * 0.012 + dot.phase() * 40);
                int c = ColorUtil.lerp(c1, c2, Math.min(1, dot.heightFrac() * 0.85f + dot.phase() * 0.15f));
                float sz = baseSize * dot.size() * (m.equals("Пепел") ? 1 : 1 + lt * 0.4f);
                double x = d.origin().x + p.x, y = d.origin().y + p.y, z = d.origin().z + p.z;
                if (glow.on()) Fx3D.glowDot(ps, vc, left, up, x, y, z, sz * 3.2, ColorUtil.fade(c, alpha * 0.25f * twinkle), 6);
                Render3D.billboard(ps, vc, ctx, x, y, z, sz * 1.6f, ColorUtil.fade(glow.on() ? ColorUtil.lerp(c, 0xFFFFFFFF, 0.35f) : c, alpha * twinkle));
            }
        }
        Render3D.end(ctx);
    }

    private static void position(String m, Dot dot, Death d, float sec, float lt, float k, Vector3f out) {
        Vector3f b = dot.pos(), v = dot.vel();
        switch (m) {
            case "Растворение" -> {
                float drift = sec * sec * 0.9f, wob = (float) Math.sin(sec * 3 + dot.phase() * 12) * 0.25f * lt;
                out.set(b.x + v.x * sec * 0.25f * k + wob, b.y + drift * k + sec * 0.4f, b.z + v.z * sec * 0.25f * k + wob * 0.6f);
            }
            case "Взрыв" -> {
                float speed = 4.5f * k, y = b.y + (v.y * speed + 2.5f) * sec - 4.9f * sec * sec;
                out.set(b.x + v.x * speed * sec, Math.max(0.02f, y), b.z + v.z * speed * sec);
            }
            case "Душа" -> {
                float eased = 1 - (1 - lt) * (1 - lt), ang = eased * 6.5f + dot.phase() * 6.283f;
                float r = (0.15f + 0.35f * (1 - dot.heightFrac())) * (1 - eased * 0.6f) * k;
                float cx = b.x * (1 - eased), cz = b.z * (1 - eased);
                out.set(cx + (float) Math.cos(ang) * r * eased, b.y + eased * 2.8f * k + dot.heightFrac() * eased, cz + (float) Math.sin(ang) * r * eased);
            }
            case "Пепел" -> {
                float fall = Math.min(b.y, 4.9f * sec * sec * (0.4f + dot.phase() * 0.6f));
                float spread = Math.min(1, fall / Math.max(0.1f, d.height())) * 0.5f;
                out.set(b.x + v.x * spread, Math.max(0.02f, b.y - fall), b.z + v.z * spread);
            }
            default -> {
                float travel = (1 - (float) Math.exp(-sec * 1.6f)) * 1.4f * k;
                float swirl = (float) Math.sin(sec * 2.5f + dot.phase() * 9) * 0.12f * lt;
                out.set(b.x + v.x * travel + swirl, b.y + v.y * travel * 0.6f + sec * 0.35f, b.z + v.z * travel - swirl);
            }
        }
    }

    @Override public void onDisable() { deaths.clear(); hiddenIds.clear(); }
    @Override public void onDisconnect() { onDisable(); }
}
