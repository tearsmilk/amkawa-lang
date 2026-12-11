package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxPool;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Лепестки сакуры (или ромашек, осенних листьев): объёмные лепестки-«воздушные змеи» падают,
 * переворачиваясь в воздухе, их подхватывают порывы ветра; упав, лежат на земле и тают.
 * В отличие от «Атмосферы → Лепестки» (плоские ромбики) здесь настоящий 3D-кувырок, палитры и порывы.
 */
public class FlowerModule extends Module {
    private static final int MAX = 1500;

    private final SelectSetting palette = add(new SelectSetting("Палитра", "", "Сакура", "Сакура", "Ромашки", "Осень", "Цвет"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xF0FFB0CB).visibleWhen(() -> palette.is("Цвет")));
    private final NumberSetting amount = add(new NumberSetting("Количество", "Лепестков в секунду", 25, 2, 150, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 14, 4, 40, 1, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 0.16, 0.05, 0.5, 0.01));
    private final NumberSetting wind = add(new NumberSetting("Ветер", "", 0.6, 0.0, 2.5, 0.05));
    private final BooleanSetting settle = add(new BooleanSetting("Ложиться на землю", "", true));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private double acc;
    private int ticks;

    public FlowerModule() {
        super("Flower", "Сакура", "Лепестки сакуры кружатся и падают вокруг игрока", ModuleCategory.WORLD);
    }

    @Override public void onDisable() { pool.clear(); }
    @Override public void onDisconnect() { pool.clear(); }

    private int pick() {
        return switch (palette.get()) {
            case "Ромашки" -> rng.nextFloat() < 0.85f ? ColorUtil.lerp(0xF5FFFFFF, 0xF5F4F1E6, rng.nextFloat()) : 0xF5FFE36B;
            case "Осень" -> ColorUtil.lerp(rng.nextBoolean() ? 0xF5E8742C : 0xF5C63A2A, 0xF5F2C14E, rng.nextFloat());
            case "Цвет" -> color.color();
            default -> ColorUtil.lerp(0xF5FFB7CE, 0xF5FFE6EE, rng.nextFloat());
        };
    }

    @Override
    public void onTick() {
        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return;
        ticks++;
        float gust = (float) Math.max(0, Math.sin(ticks * 0.011) * Math.sin(ticks * 0.0047 + 2)) * 2f;
        float w = wind.getFloat() * (0.4f + gust);
        for (int i = pool.count() - 1; i >= 0; i--) {
            if (pool.state[i] == 1) {
                pool.px[i] = pool.x[i]; pool.py[i] = pool.y[i]; pool.pz[i] = pool.z[i];
                if (++pool.age[i] >= pool.life[i]) pool.remove(i);
                continue;
            }
            float s = pool.seed[i];
            // лепесток «планирует»: снос по ветру и боковое скольжение в такт кувырку
            float glide = (float) Math.sin((ticks + s * 100) * 0.12) * 0.03f;
            pool.vx[i] = 0.02f * w + glide;
            pool.vz[i] = 0.012f * w + (float) Math.cos((ticks + s * 80) * 0.1) * 0.02f;
            pool.vy[i] = -0.022f - s * 0.012f + (float) Math.abs(glide) * 0.3f;
            pool.step(i);
            pool.age[i]++;
            if ((i + ticks) % 6 == 0) pool.extra[i] = WorldFx.groundY(level, pool.x[i], pool.z[i]);
            double dx = pool.x[i] - p.getX(), dz = pool.z[i] - p.getZ();
            double r = radius.get() * 1.5;
            if (pool.y[i] <= pool.extra[i] + 0.01) {
                if (settle.on()) {
                    pool.state[i] = 1; pool.age[i] = 0; pool.life[i] = 80 + rng.nextInt(100);
                    pool.y[i] = pool.py[i] = pool.extra[i] + 0.012 + rng.nextFloat() * 0.003;
                } else pool.remove(i);
            } else if (pool.age[i] > 1200 || dx * dx + dz * dz > r * r || pool.y[i] < p.getY() - 40) pool.remove(i);
        }
        acc += amount.get() / 20.0;
        while (acc >= 1) {
            acc -= 1;
            double r = radius.get();
            double x = p.getX() + (rng.nextDouble() * 2 - 1) * r - 4 * wind.get(), z = p.getZ() + (rng.nextDouble() * 2 - 1) * r - 2 * wind.get();
            double y = p.getY() + 6 + rng.nextDouble() * 8;
            int ground = WorldFx.groundY(level, x, z);
            if (y <= ground) continue;
            int i = pool.spawn(x, y, z, 100000);
            if (i < 0) break;
            pool.seed[i] = rng.nextFloat();
            pool.size[i] = size.getFloat() * (0.7f + rng.nextFloat() * 0.6f);
            pool.rot[i] = rng.nextFloat() * 6.28f;
            pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.15f;
            pool.color[i] = pick();
            pool.extra[i] = ground;
        }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        float light = FxRender.ambient();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx);
        Quaternionf q = new Quaternionf();
        Vector3f u = new Vector3f(), v = new Vector3f();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
            if (dx * dx + dy * dy + dz * dz < 0.09) continue;
            boolean lying = pool.state[i] == 1;
            float a = lying ? 1f - FxMath.smoothstep(0.6f, 1f, pool.t(i, pt)) : FxMath.clamp01((pool.age[i] + pt) / 20f);
            if (a <= 0.02f) continue;
            float s = pool.size[i];
            float time = pool.age[i] + pt;
            float yaw = pool.rot[i] + (lying ? 0 : pool.rotSpeed[i] * time);
            float tilt = lying ? 1.5708f : 1.5708f + (float) Math.sin(time * 0.15f + pool.seed[i] * 9) * 1.3f;
            q.identity().rotateY(yaw).rotateX(tilt);
            u.set(1, 0, 0).rotate(q).mul(s * 0.32f);
            v.set(0, 1, 0).rotate(q).mul(s * 0.5f);
            int c = FxRender.lit(ColorUtil.fade(pool.color[i], a), light);
            int tip = ColorUtil.lerp(c, ColorUtil.withAlpha(0xFFFFFFFF, ColorUtil.alpha(c)), 0.25f);
            // «змей»: кончик, правый край, основание, левый край
            vc.addVertex(pose, (float) x + v.x, (float) y + v.y, (float) z + v.z).setColor(tip);
            vc.addVertex(pose, (float) x + u.x + v.x * 0.15f, (float) y + u.y + v.y * 0.15f, (float) z + u.z + v.z * 0.15f).setColor(c);
            vc.addVertex(pose, (float) x - v.x * 0.8f, (float) y - v.y * 0.8f, (float) z - v.z * 0.8f).setColor(ColorUtil.darker(c, 0.9f));
            vc.addVertex(pose, (float) x - u.x + v.x * 0.15f, (float) y - u.y + v.y * 0.15f, (float) z - u.z + v.z * 0.15f).setColor(c);
        }
        Render3D.end(ctx);
    }
}
