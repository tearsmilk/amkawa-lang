package milk.oculusvisuals.modules.hit;

import com.mojang.blaze3d.vertex.PoseStack;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Targets;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Искры удара с физикой: вылетают конусом из точки попадания (отражение взгляда от грани хитбокса), остывают от белого к
 * красному, тянут за собой светящийся след, отскакивают от блоков и дробятся. Вспышка, дымок и тлеющие угольки; при
 * убийстве — фонтан искр. Отличие от «Частиц удара»: там плоские фигурки, здесь — раскалённые искры со следом.
 */
public class ImpactFxModule extends Module {
    private static final int CAP = 3000;

    private final NumberSetting count = add(new NumberSetting("Искр за удар", "", 40, 5, 150, 5));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "Скорость вылета, блоков в секунду", 7.0, 1.0, 20.0, 0.5));
    private final NumberSetting life = add(new NumberSetting("Время жизни", "", 0.9, 0.2, 3.0, 0.05, " с"));
    private final NumberSetting size = add(new NumberSetting("Толщина", "", 1.0, 0.3, 3.0, 0.05));
    private final NumberSetting trail = add(new NumberSetting("След", "Длина светящегося следа", 1.0, 0.2, 3.0, 0.1));
    private final NumberSetting gravity = add(new NumberSetting("Тяжесть", "", 1.0, 0.2, 2.0, 0.05));
    private final SelectSetting palette = add(new SelectSetting("Цвет", "Металл — остывают от белого к красному", "Металл", "Металл", "Свой"));
    private final ColorSetting color = add(new ColorSetting("Свой цвет", "", 0xFFB9D7FF).visibleWhen(() -> palette.is("Свой")));
    private final BooleanSetting bounce = add(new BooleanSetting("Отскок", "Искры отскакивают от блоков", true));
    private final BooleanSetting flash = add(new BooleanSetting("Вспышка", "Короткая вспышка в точке удара", true));
    private final BooleanSetting smoke = add(new BooleanSetting("Дымок", "Немного дыма из точки удара", true));
    private final BooleanSetting kill = add(new BooleanSetting("Фонтан при убийстве", "Фонтан искр, когда погибает ваша цель", true));

    private static final int SPARK = 0, SMOKE = 1, FLASH = 2;

    private static final class Fx {
        int type, color, bounces;
        double x, y, z, px, py, pz, vx, vy, vz;
        float age, life, size, temp, grav;
    }

    private final List<Fx> fx = new ArrayList<>();
    private final Random rng = new Random();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    public ImpactFxModule() {
        super("ImpactFx", "Искры удара", "Раскалённые искры с физикой и следом из точки удара, фонтан при убийстве", ModuleCategory.PARTICLES);
    }

    @Override
    public void onAttack(Entity target) {
        var p = mc().player;
        if (p == null) return;
        Vec3 eye = p.getEyePosition(), look = p.getViewVector(1f);
        AABB box = target.getBoundingBox().inflate(0.1);
        Vec3 hit = box.clip(eye, eye.add(look.scale(8))).orElse(target.position().add(0, target.getBbHeight() * 0.55, 0));
        Vec3 normal = faceNormal(box, hit, look);
        Vec3 reflected = look.subtract(normal.scale(2 * look.dot(normal))).normalize();
        Vec3 base = normal.scale(0.8).add(reflected.scale(0.55)).normalize();
        int n = count.getInt();
        double v0 = speed.get() / 20.0;
        for (int i = 0; i < n && fx.size() < CAP; i++) {
            Vec3 dir = cone(base, 0.95);
            if (dir.dot(normal) < 0.05) dir = dir.add(normal.scale(0.3 - dir.dot(normal))).normalize();
            double v = v0 * (0.25 + 1.05 * Math.pow(rng.nextDouble(), 0.65)) * (rng.nextFloat() < 0.08f ? 1.5 : 1);
            spark(hit, dir.scale(v), life.getFloat() * (0.55f + rng.nextFloat() * 0.7f), 0.6f + rng.nextFloat() * 0.7f);
        }
        if (flash.on()) add(FLASH, hit, Vec3.ZERO, 0.12f, 1f, 0xFFFFFFFF);
        if (smoke.on()) for (int i = 0; i < 4; i++)
            add(SMOKE, hit, new Vec3((rng.nextDouble() - 0.5) * 0.03, 0.01 + rng.nextDouble() * 0.02, (rng.nextDouble() - 0.5) * 0.03), 0.9f + rng.nextFloat() * 0.5f, 0.25f + rng.nextFloat() * 0.15f, 0xFF8A8A8A);
    }

    @Override
    public void onEntityDeath(LivingEntity e) {
        if (!kill.on() || !Targets.hitRecently(e.getId(), 3000)) return;
        Vec3 at = e.position().add(0, e.getBbHeight() * 0.5, 0);
        for (int i = 0; i < 160 && fx.size() < CAP; i++) {
            double a = rng.nextDouble() * Math.PI * 2, out = 0.03 + rng.nextDouble() * 0.12, up = 0.25 + rng.nextDouble() * 0.3;
            spark(at, new Vec3(Math.cos(a) * out, up, Math.sin(a) * out), life.getFloat() * (1.0f + rng.nextFloat()), 0.7f + rng.nextFloat() * 0.6f);
        }
        if (flash.on()) add(FLASH, at, Vec3.ZERO, 0.25f, 2.2f, 0xFFFFFFFF);
    }

    private void spark(Vec3 at, Vec3 v, float lifeSec, float sz) {
        Fx f = add(SPARK, at, v, lifeSec, sz, 0);
        f.grav = (float) (0.035 * gravity.get());
        f.temp = 0.9f + rng.nextFloat() * 0.1f;
    }

    private Fx add(int type, Vec3 at, Vec3 v, float lifeSec, float sz, int color) {
        Fx f = new Fx();
        f.type = type; f.color = color;
        f.x = f.px = at.x; f.y = f.py = at.y; f.z = f.pz = at.z;
        f.vx = v.x; f.vy = v.y; f.vz = v.z;
        f.life = Math.max(1, lifeSec * 20); f.size = sz;
        fx.add(f);
        return f;
    }

    private Vec3 cone(Vec3 axis, double spread) {
        Vec3 r = new Vec3(rng.nextGaussian(), rng.nextGaussian(), rng.nextGaussian()).normalize().scale(spread * rng.nextDouble());
        Vec3 d = axis.add(r);
        return d.lengthSqr() < 1e-6 ? axis : d.normalize();
    }

    private static Vec3 faceNormal(AABB b, Vec3 p, Vec3 look) {
        double[] d = {p.x - b.minX, b.maxX - p.x, p.y - b.minY, b.maxY - p.y, p.z - b.minZ, b.maxZ - p.z};
        int best = 0;
        for (int i = 1; i < 6; i++) if (d[i] < d[best]) best = i;
        if (d[best] > 0.05) return look.reverse();
        return switch (best) {
            case 0 -> new Vec3(-1, 0, 0);
            case 1 -> new Vec3(1, 0, 0);
            case 2 -> new Vec3(0, -1, 0);
            case 3 -> new Vec3(0, 1, 0);
            case 4 -> new Vec3(0, 0, -1);
            default -> new Vec3(0, 0, 1);
        };
    }

    @Override
    public void onTick() {
        if (fx.isEmpty()) return;
        ClientLevel level = mc().level;
        List<Fx> born = null;
        for (int i = fx.size() - 1; i >= 0; i--) {
            Fx f = fx.get(i);
            f.px = f.x; f.py = f.y; f.pz = f.z;
            if (++f.age >= f.life) { fx.remove(i); continue; }
            switch (f.type) {
                case SPARK -> {
                    f.vy -= f.grav;
                    f.vx *= 0.97; f.vy *= 0.97; f.vz *= 0.97;
                    f.temp = Math.max(0, f.temp - 1.2f / f.life);
                    double nx = f.x + f.vx, ny = f.y + f.vy, nz = f.z + f.vz;
                    if (level != null && solid(level, nx, ny, nz)) {
                        if (!bounce.on() || ++f.bounces > 3) { fx.remove(i); continue; }
                        double speed2 = f.vx * f.vx + f.vy * f.vy + f.vz * f.vz;
                        // какая ось упёрлась в блок — ту и отражаем
                        if (solid(level, f.x, ny, f.z)) { f.vy = -f.vy * 0.35; f.vx *= 0.6; f.vz *= 0.6; ny = f.y; }
                        if (solid(level, nx, f.y, f.z)) { f.vx = -f.vx * 0.35; nx = f.x; }
                        if (solid(level, f.x, f.y, nz)) { f.vz = -f.vz * 0.35; nz = f.z; }
                        // сильный удар о блок дробит искру на мелкие
                        if (speed2 > 0.04 && f.size > 0.5f && fx.size() < CAP) {
                            if (born == null) born = new ArrayList<>();
                            for (int k = 0; k < 3; k++) {
                                Fx c = new Fx();
                                c.type = SPARK; c.x = c.px = f.x; c.y = c.py = f.y; c.z = c.pz = f.z;
                                c.vx = f.vx + (rng.nextDouble() - 0.5) * 0.12; c.vy = Math.abs(f.vy) * 0.6 + rng.nextDouble() * 0.05; c.vz = f.vz + (rng.nextDouble() - 0.5) * 0.12;
                                c.life = Math.max(2, (f.life - f.age) * 0.5f); c.size = f.size * 0.5f; c.temp = f.temp; c.grav = f.grav; c.bounces = 3;
                                born.add(c);
                            }
                        }
                    }
                    f.x = nx; f.y = ny; f.z = nz;
                }
                case SMOKE -> { f.x += f.vx; f.y += f.vy; f.z += f.vz; f.vx *= 0.95; f.vz *= 0.95; }
                default -> {}
            }
        }
        if (born != null) fx.addAll(born);
    }

    private boolean solid(ClientLevel level, double x, double y, double z) {
        pos.set(x, y, z);
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** Цвет раскалённого металла: белый → жёлтый → оранжевый → тёмно-красный. */
    static int molten(float temp) {
        if (temp > 0.75f) return ColorUtil.lerp(0xFFFFD27A, 0xFFFFFFFF, (temp - 0.75f) / 0.25f);
        if (temp > 0.4f) return ColorUtil.lerp(0xFFFF8A2A, 0xFFFFD27A, (temp - 0.4f) / 0.35f);
        return ColorUtil.lerp(0xFF8A1A0A, 0xFFFF8A2A, temp / 0.4f);
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (fx.isEmpty()) return;
        float partial = Render3D.partial();
        Render3D.begin(ctx);
        PoseStack ps = ctx.matrices();
        Vec3 cam = Render3D.cameraPos(ctx);
        boolean custom = palette.is("Свой");
        int own = color.color();
        double width = 0.022 * size.get(), tr = trail.get();
        boolean anySmoke = false;
        // буферы разных слоёв нельзя держать одновременно: сначала всё светящееся, потом дым
        var glow = Fx3D.glow(ctx);
        for (Fx f : fx) {
            if (f.type == SMOKE) { anySmoke = true; continue; }
            double x = f.px + (f.x - f.px) * partial, y = f.py + (f.y - f.py) * partial, z = f.pz + (f.z - f.pz) * partial;
            float t = Math.min(1, (f.age + partial) / f.life);
            if (f.type == SPARK) {
                int c = custom ? ColorUtil.lerp(own, 0xFFFFFFFF, f.temp * 0.6f) : molten(f.temp);
                float a = Math.min(1, (1 - t) * 1.5f);
                double tx = x - f.vx * 1.2 * tr, ty = y - f.vy * 1.2 * tr, tz = z - f.vz * 1.2 * tr;
                Fx3D.streak(ps, glow, cam, tx, ty, tz, x, y, z, width * f.size, ColorUtil.withAlpha(c, 0), ColorUtil.withAlpha(c, a));
            } else {
                float a = (1 - t) * (1 - t);
                Fx3D.glowDot(ps, glow, ctx, x, y, z, 0.6 * f.size * (0.6 + t), ColorUtil.withAlpha(custom ? own : 0xFFFFE6B0, a * 0.9f));
            }
        }
        if (anySmoke) {
            var fill = Fx3D.fill(ctx);
            for (Fx f : fx) {
                if (f.type != SMOKE) continue;
                double x = f.px + (f.x - f.px) * partial, y = f.py + (f.y - f.py) * partial, z = f.pz + (f.z - f.pz) * partial;
                float t = Math.min(1, (f.age + partial) / f.life);
                float a = t < 0.2f ? t / 0.2f : 1 - (t - 0.2f) / 0.8f;
                Render3D.billboard(ps, fill, ctx, x, y, z, f.size * (0.6f + t), ColorUtil.withAlpha(f.color, a * 0.25f));
            }
        }
        Render3D.end(ctx);
    }

    @Override public void onDisable() { fx.clear(); }
    @Override public void onDisconnect() { fx.clear(); }
}
