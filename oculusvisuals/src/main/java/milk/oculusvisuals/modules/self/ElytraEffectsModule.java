package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Эффекты полёта на элитрах: инверсионные следы с концов крыльев, полосы набегающего воздуха (только у себя)
 * и кольца сжатого воздуха на большой скорости. Точки следа копятся раз в тик, всё гаснет по времени.
 */
public class ElytraEffectsModule extends Module {
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFEAF4FF));
    private final BooleanSetting contrails = add(new BooleanSetting("Следы", "Белые следы с концов крыльев", true));
    private final NumberSetting trailLength = add(new NumberSetting("Длина следа", "Сколько секунд живёт след", 1.2, 0.3, 3, 0.1, " с").visibleWhen(contrails::on));
    private final BooleanSetting wind = add(new BooleanSetting("Ветер", "Полосы набегающего воздуха (только у себя)", true));
    private final BooleanSetting rings = add(new BooleanSetting("Кольца", "Кольца воздуха на большой скорости", true));
    private final NumberSetting ringSpeed = add(new NumberSetting("Скорость колец", "С какой скорости появляются кольца", 28, 10, 60, 1, " б/с").visibleWhen(rings::on));
    private final BooleanSetting others = add(new BooleanSetting("Другим игрокам", "Следы и кольца у всех летящих игроков", false));

    private final Map<UUID, ArrayDeque<TrailPoint>> trails = new HashMap<>();
    private final List<Ring> ringList = new ArrayList<>();
    private final List<Streak> streaks = new ArrayList<>();
    private final Map<UUID, Long> lastRing = new HashMap<>();
    private final Random random = new Random();
    private final Mesh mesh = new Mesh();

    public ElytraEffectsModule() {
        super("ElytraEffects", "Эффекты элитр", "Следы с крыльев, ветер и кольца воздуха в полёте", ModuleCategory.VISUALS);
    }

    private boolean affects(Player p) {
        return p == mc().player || others.on() && !milk.oculusvisuals.core.util.Visibility.bodyHidden(p);
    }

    @Override
    public void onTick() {
        if (mc().level == null) return;
        long now = System.currentTimeMillis();
        long life = Math.round(trailLength.get() * 1000);
        List<UUID> seen = new ArrayList<>();
        for (Player p : mc().level.players()) {
            if (!affects(p)) continue;
            UUID id = p.getUUID();
            ArrayDeque<TrailPoint> q = trails.get(id);
            if (p.isFallFlying()) {
                seen.add(id);
                if (contrails.on()) {
                    if (q == null) trails.put(id, q = new ArrayDeque<>());
                    Vec3[] tips = wingTips(p, p.position(), p.getViewVector(1f));
                    q.addLast(new TrailPoint(tips[0], tips[1], now));
                }
                Vec3 vel = p.position().subtract(p.xo, p.yo, p.zo);
                double speed = vel.length() * 20.0;
                if (rings.on() && speed >= ringSpeed.get() && now - lastRing.getOrDefault(id, 0L) > 380) {
                    lastRing.put(id, now);
                    ringList.add(new Ring(p.position().add(0, 0.3, 0), vel.normalize(), now));
                }
                if (wind.on() && p == mc().player && speed > 12) {
                    for (int i = 0; i < 2; i++) spawnStreak(p, vel.normalize(), speed, now);
                }
            } else if (q != null && !q.isEmpty()) {
                seen.add(id); // догорающий след после приземления
            }
            if (q != null) q.removeIf(t -> now - t.born > life);
        }
        trails.keySet().retainAll(seen);
        lastRing.keySet().retainAll(seen);
        ringList.removeIf(r -> now - r.born > 700);
        streaks.removeIf(s -> now - s.born > 450);
        if (streaks.size() > 80) streaks.subList(0, streaks.size() - 80).clear();
    }

    private void spawnStreak(Player p, Vec3 dir, double speed, long now) {
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1e-6) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 up = side.cross(dir).normalize();
        double ang = random.nextDouble() * Math.PI * 2, dist = 1.2 + random.nextDouble() * 2.5;
        Vec3 off = side.scale(Math.cos(ang) * dist).add(up.scale(Math.sin(ang) * dist));
        Vec3 start = p.position().add(0, 0.6, 0).add(dir.scale(4 + random.nextDouble() * 6)).add(off);
        double len = 1.2 + speed / 30.0 * (0.8 + random.nextDouble());
        streaks.add(new Streak(start, start.subtract(dir.scale(len)), now));
    }

    /** Концы крыльев: от центра тела вбок (перпендикулярно взгляду) и чуть назад. */
    private static Vec3[] wingTips(Player p, Vec3 pos, Vec3 look) {
        Vec3 center = pos.add(0, 0.3, 0);
        Vec3 right = look.cross(new Vec3(0, 1, 0));
        if (right.lengthSqr() < 1e-6) right = new Vec3(1, 0, 0);
        right = right.normalize();
        Vec3 back = look.scale(-0.35);
        return new Vec3[]{center.add(right.scale(0.95)).add(back), center.add(right.scale(-0.95)).add(back)};
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (trails.isEmpty() && ringList.isEmpty() && streaks.isEmpty()) return;
        long now = System.currentTimeMillis();
        Vec3 cam = Render3D.cameraPos(ctx);
        int c = color.color();
        float life = (float) (trailLength.get() * 1000);
        float partial = Render3D.partial();
        mesh.reset();
        for (Map.Entry<UUID, ArrayDeque<TrailPoint>> e : trails.entrySet()) {
            List<TrailPoint> pts = new ArrayList<>(e.getValue());
            Player p = mc().level == null ? null : mc().level.getPlayerByUUID(e.getKey());
            if (p != null && p.isFallFlying()) {
                Vec3[] tips = wingTips(p, Render3D.lerpPos(p, partial), p.getViewVector(partial));
                pts.add(new TrailPoint(tips[0], tips[1], now));
            }
            for (int side = 0; side < 2; side++) {
                for (int i = 0; i + 1 < pts.size(); i++) {
                    TrailPoint a = pts.get(i), b = pts.get(i + 1);
                    float fa = 1f - Math.min(1f, (now - a.born) / life), fb = 1f - Math.min(1f, (now - b.born) / life);
                    Vec3 pa = side == 0 ? a.left : a.right, pb = side == 0 ? b.left : b.right;
                    Vector3f va = v(pa), vb = v(pb);
                    Vector3f toCam = v(cam.subtract(pa.add(pb).scale(0.5)));
                    mesh.beam(va, vb, toCam, 0.07f + 0.05f * (1f - fa), ColorUtil.withAlpha(c, Math.round(160 * fa * fa)), ColorUtil.withAlpha(c, Math.round(160 * fb * fb)));
                }
            }
        }
        for (Ring r : ringList) {
            float age = Math.min(1f, (now - r.born) / 700f);
            float rad = 0.6f + 2.4f * age, band = 0.14f * (1f - age * 0.5f);
            int col = ColorUtil.withAlpha(c, Math.round(130 * (1f - age) * (1f - age)));
            ring(r.pos, r.dir, rad, band, col);
        }
        for (Streak s : streaks) {
            float age = Math.min(1f, (now - s.born) / 450f);
            float a = (float) Math.sin(age * Math.PI);
            Vector3f va = v(s.a), vb = v(s.b);
            Vector3f toCam = v(cam.subtract(s.a));
            mesh.beam(va, vb, toCam, 0.025f, ColorUtil.withAlpha(c, Math.round(110 * a)), ColorUtil.withAlpha(c, 0));
        }
        if (mesh.isEmpty()) return;
        Render3D.begin(ctx);
        mesh.emit(ctx.matrices().last(), ctx.consumers().getBuffer(CosmeticTypes.glow()));
        Render3D.end(ctx);
    }

    private void ring(Vec3 center, Vec3 dir, float radius, float band, int color) {
        Vec3 u = dir.cross(new Vec3(0, 1, 0));
        if (u.lengthSqr() < 1e-6) u = new Vec3(1, 0, 0);
        u = u.normalize();
        Vec3 w = u.cross(dir).normalize();
        int segs = 28, edge = color & 0x00FFFFFF;
        Vector3f pIn = null, pMid = null, pOut = null;
        for (int i = 0; i <= segs; i++) {
            double a = i * Math.PI * 2 / segs;
            Vec3 d = u.scale(Math.cos(a)).add(w.scale(Math.sin(a)));
            Vector3f in = v(center.add(d.scale(radius - band))), mid = v(center.add(d.scale(radius))), out = v(center.add(d.scale(radius + band)));
            if (pIn != null) {
                mesh.quad2(pIn, in, mid, pMid, edge, edge, color, color);
                mesh.quad2(pMid, mid, out, pOut, color, color, edge, edge);
            }
            pIn = in; pMid = mid; pOut = out;
        }
    }

    private static Vector3f v(Vec3 p) { return new Vector3f((float) p.x, (float) p.y, (float) p.z); }

    @Override public void onDisable() { clear(); }
    @Override public void onDisconnect() { clear(); }

    private void clear() {
        trails.clear();
        ringList.clear();
        streaks.clear();
        lastRing.clear();
    }

    private record TrailPoint(Vec3 left, Vec3 right, long born) {}
    private record Ring(Vec3 pos, Vec3 dir, long born) {}
    private record Streak(Vec3 a, Vec3 b, long born) {}
}
