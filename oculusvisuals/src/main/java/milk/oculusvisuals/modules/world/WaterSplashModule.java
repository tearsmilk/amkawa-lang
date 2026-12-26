package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxPool;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Брызги воды: «корона» из капель и расходящиеся кольца, когда сущность падает в воду,
 * пенный след и круги при плавании у поверхности, капли, стекающие при выходе из воды.
 * Состояния «в воде» хранятся в Int2ByteMap по id, без объектов на сущность.
 */
public class WaterSplashModule extends Module {
    private static final int RINGS = 0, DROP = 1, FOAM = 2;

    private final NumberSetting strength = add(new NumberSetting("Сила", "Сколько капель в короне", 1.0, 0.3, 3.0, 0.05));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "Для каких сущностей вокруг", 24, 6, 64, 1, " бл"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xD8DDEFFF));
    private final BooleanSetting others = add(new BooleanSetting("Другие сущности", "Мобы, игроки и лодки рядом", true));
    private final BooleanSetting wake = add(new BooleanSetting("Пенный след", "Круги и пена при плавании", true));
    private final BooleanSetting drips = add(new BooleanSetting("Стекающие капли", "Капли при выходе из воды", true));

    private final FxPool pool = new FxPool(1600);
    private final Int2ByteOpenHashMap wasIn = new Int2ByteOpenHashMap();
    private final Int2ByteOpenHashMap dripTicks = new Int2ByteOpenHashMap();
    private final Random rng = new Random();
    private int ticks;

    public WaterSplashModule() {
        super("WaterSplash", "Брызги", "Корона брызг, кольца и пена при входе в воду и плавании", ModuleCategory.WORLD);
    }

    @Override public void onDisable() { pool.clear(); wasIn.clear(); dripTicks.clear(); }
    @Override public void onDisconnect() { onDisable(); }

    @Override
    public void onTick() {
        var level = mc().level;
        var self = mc().player;
        if (level == null || self == null) return;
        ticks++;
        for (int i = pool.count() - 1; i >= 0; i--) {
            if (pool.state[i] == DROP) {
                pool.vy[i] -= 0.035f;
                pool.vx[i] *= 0.97f; pool.vz[i] *= 0.97f;
                pool.step(i);
                // капля вернулась в воду — маленький кружок
                if (pool.vy[i] < 0 && pool.y[i] < pool.extra[i]) {
                    double x = pool.x[i], y = pool.extra[i], z = pool.z[i];
                    pool.remove(i);
                    if (rng.nextFloat() < 0.35f) ring(x, y, z, 0.25f, 10);
                    continue;
                }
            } else pool.step(i);
            if (++pool.age[i] >= pool.life[i]) pool.remove(i);
        }
        double r = radius.get();
        if (others.on()) {
            for (Entity e : level.getEntities((Entity) null, new AABB(self.getX() - r, self.getY() - r, self.getZ() - r, self.getX() + r, self.getY() + r, self.getZ() + r),
                    e -> (e instanceof LivingEntity || e instanceof AbstractBoat) && !milk.oculusvisuals.core.util.Visibility.hidden(e))) track(e);
        } else track(self);
        if (ticks % 100 == 0) { // забываем исчезнувших
            wasIn.keySet().removeIf(id -> level.getEntity(id) == null);
            dripTicks.keySet().removeIf(id -> level.getEntity(id) == null);
        }
    }

    private void track(Entity e) {
        if (e.isSpectator()) return;
        boolean in = e.isInWater();
        boolean before = wasIn.get(e.getId()) == 1;
        wasIn.put(e.getId(), (byte) (in ? 1 : 0));
        Vec3 v = e.getDeltaMovement();
        float w = e.getBbWidth();
        if (in && !before) {
            double surface = surfaceY(e);
            if (Double.isNaN(surface)) return;
            float impact = (float) Math.min(1.5, Math.max(0.15, -v.y * 2 + v.horizontalDistance()));
            splash(e.getX(), surface, e.getZ(), w, impact);
        } else if (in && wake.on() && !e.isUnderWater() && v.horizontalDistanceSqr() > 0.002 && (ticks + e.getId()) % 4 == 0) {
            double surface = surfaceY(e);
            if (Double.isNaN(surface)) return;
            ring(e.getX(), surface, e.getZ(), w * 1.4f, 26);
            for (int k = 0; k < 2; k++) {
                int i = pool.spawn(e.getX() + (rng.nextDouble() - 0.5) * w, surface + 0.02, e.getZ() + (rng.nextDouble() - 0.5) * w, 20 + rng.nextInt(15));
                if (i < 0) return;
                pool.state[i] = FOAM;
                pool.size[i] = 0.08f + rng.nextFloat() * 0.1f;
                pool.rot[i] = rng.nextFloat() * 6.28f;
            }
        } else if (!in && before && drips.on()) {
            dripTicks.put(e.getId(), (byte) 25);
        }
        byte d = dripTicks.get(e.getId());
        if (d > 0 && !in) {
            dripTicks.put(e.getId(), (byte) (d - 1));
            if (rng.nextFloat() < 0.5f) {
                int i = pool.spawn(e.getX() + (rng.nextDouble() - 0.5) * w, e.getY() + rng.nextDouble() * e.getBbHeight(), e.getZ() + (rng.nextDouble() - 0.5) * w, 25);
                if (i >= 0) { pool.state[i] = DROP; pool.size[i] = 0.035f; pool.extra[i] = -1e9f; }
            }
        } else if (d > 0) dripTicks.remove(e.getId());
    }

    /** Верх воды над сущностью (с учётом высоты жидкости в блоке), NaN — если не нашли. */
    private double surfaceY(Entity e) {
        var level = mc().level;
        BlockPos.MutableBlockPos pos = BlockPos.containing(e.getX(), e.getY() + 0.1, e.getZ()).mutable();
        if (!level.getFluidState(pos).is(FluidTags.WATER)) pos.move(0, -1, 0);
        if (!level.getFluidState(pos).is(FluidTags.WATER)) return Double.NaN;
        for (int k = 0; k < 4 && level.getFluidState(pos.above()).is(FluidTags.WATER); k++) pos.move(0, 1, 0);
        return pos.getY() + level.getFluidState(pos).getHeight(level, pos) + 0.015;
    }

    private void splash(double x, double y, double z, float width, float impact) {
        ring(x, y, z, width * (1.2f + impact * 1.5f), 22);
        ring(x, y + 0.002, z, width * (0.8f + impact), 14);
        int drops = Math.round((10 + impact * 26) * strength.getFloat());
        for (int k = 0; k < drops; k++) {
            double a = rng.nextDouble() * Math.PI * 2;
            double rr = width * 0.5 * (0.6 + rng.nextDouble() * 0.5);
            int i = pool.spawn(x + Math.cos(a) * rr, y + 0.05, z + Math.sin(a) * rr, 40);
            if (i < 0) return;
            pool.state[i] = DROP;
            float out = 0.04f + rng.nextFloat() * 0.07f * (0.5f + impact);
            pool.vx[i] = (float) Math.cos(a) * out;
            pool.vz[i] = (float) Math.sin(a) * out;
            pool.vy[i] = 0.15f + rng.nextFloat() * 0.25f * impact;
            pool.size[i] = 0.035f + rng.nextFloat() * 0.05f;
            pool.extra[i] = (float) y;
        }
    }

    private void ring(double x, double y, double z, float size, int life) {
        int i = pool.spawn(x, y, z, life);
        if (i < 0) return;
        pool.state[i] = RINGS;
        pool.size[i] = size;
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        float light = FxRender.ambient();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        int base = FxRender.lit(color.color(), light);
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
            float t = pool.t(i, pt);
            switch (pool.state[i]) {
                case RINGS -> {
                    float rr = pool.size[i] * (0.2f + 0.8f * FxMath.outCubic(t));
                    int c = ColorUtil.fade(base, (1f - t) * 0.85f);
                    FxRender.ring(pose, vc, x, y, z, FxRender.AXIS_X, FxRender.AXIS_Z, rr * 0.86f, rr, 28, ColorUtil.fade(c, 0.25f), c);
                }
                case FOAM -> {
                    float s = pool.size[i] * (1f + t * 0.8f);
                    float ca = (float) Math.cos(pool.rot[i]) * s, sa = (float) Math.sin(pool.rot[i]) * s;
                    FxRender.plane(pose, vc, x, y, z, ca, 0, sa, -sa, 0, ca, ColorUtil.fade(base, (1f - t) * 0.6f));
                }
                default -> {
                    float s = pool.size[i];
                    FxRender.billboard(pose, vc, left, up, x, y, z, s, s * 1.5f, 0, ColorUtil.fade(base, 1f - t * t));
                }
            }
        }
        Render3D.end(ctx);
    }
}
