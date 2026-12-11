package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Crits;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Ветвистая молния в цель при критическом ударе. Ствол строится делением отрезка пополам со случайным сдвигом середины
 * (каждый уровень — вдвое меньше), от ствола отходят короткие ветви. Рисуется светящимися лентами: ореол, цветное тело,
 * белая сердцевина; разряд мерцает и гаснет, из точки удара летят искры.
 */
public class CritLightningModule extends Module {
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет свечения вокруг разряда", 0xFF8AB8FF));
    private final NumberSetting height = add(new NumberSetting("Высота", "С какой высоты над целью бьёт молния", 4.0, 1.5, 10.0, 0.5, " бл"));
    private final NumberSetting branches = add(new NumberSetting("Ветви", "Сколько ответвлений у разряда", 3, 0, 8, 1));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 0.35, 0.1, 1.0, 0.05, " с"));
    private final NumberSetting thickness = add(new NumberSetting("Толщина", "", 1.0, 0.3, 3.0, 0.05));
    private final BooleanSetting sparks = add(new BooleanSetting("Искры", "Искры разлетаются из точки удара", true));
    private final BooleanSetting sound = add(new BooleanSetting("Звук", "Тихий треск разряда", true));
    private final BooleanSetting everyHit = add(new BooleanSetting("Каждый удар", "Молния на каждом ударе, а не только на крите", false));

    private record Segment(Vec3 a, Vec3 b, float width) {}
    private record Spark(Vec3 velocity) {}
    private record Strike(List<Segment> segments, List<Spark> sparks, Vec3 end, long start, long seed) {}

    private final List<Strike> strikes = new ArrayList<>();
    private final Random rng = new Random();

    public CritLightningModule() {
        super("CritLightning", "Молния крита", "Ветвистая светящаяся молния бьёт в цель при критическом ударе", ModuleCategory.VISUALS);
    }

    @Override
    public void onAttack(Entity e) {
        if (!(e instanceof LivingEntity)) return;
        if (!everyHit.on() && !Crits.recent(e.getId())) return;
        Vec3 end = e.getBoundingBox().getCenter().add(0, e.getBbHeight() * 0.2, 0);
        Vec3 start = end.add((rng.nextDouble() - 0.5) * 2.5, height.get(), (rng.nextDouble() - 0.5) * 2.5);
        List<Segment> segs = new ArrayList<>();
        bolt(segs, start, end, 1f, branches.getInt());
        List<Spark> sp = new ArrayList<>();
        if (sparks.on()) for (int i = 0; i < 14; i++) {
            Vec3 v = new Vec3(rng.nextGaussian(), Math.abs(rng.nextGaussian()) * 0.8 + 0.3, rng.nextGaussian()).normalize().scale(2 + rng.nextDouble() * 4);
            sp.add(new Spark(v));
        }
        if (strikes.size() > 6) strikes.remove(0);
        strikes.add(new Strike(segs, sp, end, System.currentTimeMillis(), rng.nextLong()));
        if (sound.on()) mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.LIGHTNING_BOLT_IMPACT, 1.6f + rng.nextFloat() * 0.3f, 0.25f));
    }

    private void bolt(List<Segment> out, Vec3 from, Vec3 to, float width, int branchCount) {
        List<Vec3> pts = new ArrayList<>(List.of(from, to));
        double offset = from.distanceTo(to) * 0.22;
        for (int level = 0; level < 5; level++) {
            List<Vec3> next = new ArrayList<>(pts.size() * 2);
            for (int i = 0; i < pts.size() - 1; i++) {
                Vec3 a = pts.get(i), b = pts.get(i + 1);
                Vec3 along = b.subtract(a).normalize();
                Vec3 side = along.cross(new Vec3(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian()));
                side = side.lengthSqr() < 1e-8 ? Vec3.ZERO : side.normalize();
                next.add(a);
                next.add(a.add(b).scale(0.5).add(side.scale((rng.nextDouble() - 0.5) * 2 * offset)));
            }
            next.add(pts.get(pts.size() - 1));
            pts = next;
            offset *= 0.5;
        }
        for (int i = 0; i < pts.size() - 1; i++)
            out.add(new Segment(pts.get(i), pts.get(i + 1), width * (1 - i / (float) pts.size() * 0.4f)));
        for (int b = 0; b < branchCount; b++) {
            Vec3 origin = pts.get(Math.min(4 + rng.nextInt(Math.max(1, pts.size() - 10)), pts.size() - 1));
            Vec3 dir = new Vec3(rng.nextGaussian(), -0.6 - rng.nextDouble(), rng.nextGaussian()).normalize();
            double length = from.distanceTo(to) * (0.2 + rng.nextDouble() * 0.3);
            bolt(out, origin, origin.add(dir.scale(length)), width * 0.45f, 0);
        }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (strikes.isEmpty()) return;
        long now = System.currentTimeMillis();
        float life = duration.getFloat() * 1000;
        strikes.removeIf(s -> now - s.start() > life + 450);
        if (strikes.isEmpty()) return;
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        var glow = Fx3D.glow(ctx);
        Vec3 cam = Render3D.cameraPos(ctx);
        int base = ColorUtil.withAlpha(color.color(), 255);
        double th = thickness.get();
        for (Strike s : strikes) {
            float t = (now - s.start()) / life;
            if (t < 1) {
                float flicker = (float) (0.55 + 0.45 * Math.abs(Math.sin((now - s.start()) * 0.06 + s.seed() % 7)));
                float fade = (1 - t) * (1 - t) * flicker;
                for (Segment seg : s.segments()) Fx3D.beam(ps, glow, cam, seg.a(), seg.b(), 0.05 * seg.width() * th, base, fade);
                Fx3D.glowDot(ps, glow, ctx, s.end().x, s.end().y, s.end().z, 0.9, ColorUtil.withAlpha(base, 0.5f * fade));
                Fx3D.glowDot(ps, glow, ctx, s.end().x, s.end().y, s.end().z, 0.3, ColorUtil.withAlpha(0xFFFFFFFF, 0.8f * fade));
            }
            float st = (now - s.start()) / 1000f;
            float sparkFade = Math.max(0, 1 - st / ((life + 450) / 1000f));
            for (Spark sp : s.sparks()) {
                Vec3 v = sp.velocity();
                Vec3 p = s.end().add(v.scale(st)).add(0, -4.5 * st * st, 0);
                Vec3 dir = v.add(0, -9.0 * st, 0).normalize().scale(0.18);
                Fx3D.streak(ps, glow, cam, p.subtract(dir), p, 0.025, ColorUtil.withAlpha(base, 0.1f * sparkFade), ColorUtil.withAlpha(0xFFFFFFFF, sparkFade));
            }
        }
        Render3D.end(ctx);
    }

    @Override public void onDisable() { strikes.clear(); }
    @Override public void onDisconnect() { strikes.clear(); }
}
