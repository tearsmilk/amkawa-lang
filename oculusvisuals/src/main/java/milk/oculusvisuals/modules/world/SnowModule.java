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
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Снегопад своими частицами: хлопья кружатся, их сносит ветер с порывами, под крышей снега нет
 * (карта высот), упавшие снежинки ещё немного лежат и тают. Частицы не умирают при движении игрока —
 * колонна вокруг камеры «заворачивается», поэтому плотность ровная и без всплесков аллокаций.
 */
public class SnowModule extends Module {
    private static final int MAX = 5000;
    private static SnowModule instance;

    private final NumberSetting density = add(new NumberSetting("Плотность", "Снежинок вокруг игрока", 1400, 100, MAX, 50));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 22, 6, 48, 1, " бл"));
    private final NumberSetting height = add(new NumberSetting("Высота", "С какой высоты над головой падает снег", 16, 6, 32, 1, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 0.09, 0.03, 0.3, 0.01));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "Скорость падения", 1.0, 0.2, 3.0, 0.05));
    private final NumberSetting wind = add(new NumberSetting("Ветер", "", 0.5, 0.0, 3.0, 0.05));
    private final NumberSetting windDir = add(new NumberSetting("Направление ветра", "", 45, 0, 360, 5, "°"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xE6FFFFFF));
    private final BooleanSetting settle = add(new BooleanSetting("Оседать", "Упавшие хлопья немного лежат и тают", true));
    private final BooleanSetting onlyWeather = add(new BooleanSetting("Только в снегопад", "Идти, лишь когда в мире осадки и биом холодный", false));
    private final BooleanSetting replace = add(new BooleanSetting("Заменить ванильный снег", "Прятать ванильные полосы осадков", true));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private int ticks;
    private float intensity;

    public SnowModule() {
        super("Snow", "Снегопад", "Свой снег: хлопья, ветер с порывами, сугробы не под крышей", ModuleCategory.WORLD);
        instance = this;
    }

    public static boolean replacesVanilla() {
        SnowModule m = instance;
        return m != null && m.isEnabled() && m.replace.on();
    }

    @Override public void onDisable() { pool.clear(); }
    @Override public void onDisconnect() { pool.clear(); }

    private float targetIntensity() {
        if (!onlyWeather.on()) return 1f;
        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return 0f;
        if (WorldFx.precipitation(level, p.blockPosition()) != Biome.Precipitation.SNOW) return 0f;
        return WorldFx.weather(1f);
    }

    @Override
    public void onTick() {
        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return;
        ticks++;
        intensity += (targetIntensity() - intensity) * 0.05f;
        double cx = p.getX(), cy = p.getEyeY(), cz = p.getZ();
        double r = radius.get(), top = height.get();
        double ang = Math.toRadians(windDir.get());
        float gust = 0.55f + 0.45f * (float) Math.sin(ticks * 0.013) * (float) Math.sin(ticks * 0.0071 + 1.3);
        float wx = (float) (Math.cos(ang) * wind.get() * 0.035 * gust), wz = (float) (Math.sin(ang) * wind.get() * 0.035 * gust);

        for (int i = pool.count() - 1; i >= 0; i--) {
            if (pool.state[i] == 1) { // лежит и тает
                pool.px[i] = pool.x[i]; pool.py[i] = pool.y[i]; pool.pz[i] = pool.z[i];
                if (++pool.age[i] >= pool.life[i]) pool.remove(i);
                continue;
            }
            float s = pool.seed[i];
            float sway = (float) Math.sin((ticks + s * 200) * 0.07) * 0.018f;
            float swayZ = (float) Math.cos((ticks + s * 170) * 0.06) * 0.018f;
            pool.vx[i] = wx * (0.7f + s * 0.6f) + sway;
            pool.vz[i] = wz * (0.7f + s * 0.6f) + swayZ;
            pool.step(i);
            if (wrap(i, cx, cz, r) || ((i + ticks) & 7) == 0) pool.extra[i] = WorldFx.groundY(level, pool.x[i], pool.z[i]);
            if (pool.y[i] < cy - 30 || pool.y[i] > cy + top + 12) { respawnTop(i, cx, cy, cz, r, top); continue; }
            if (pool.y[i] <= pool.extra[i]) {
                if (settle.on()) {
                    pool.state[i] = 1; pool.age[i] = 0; pool.life[i] = 25 + rng.nextInt(30);
                    pool.y[i] = pool.py[i] = pool.extra[i] + 0.02;
                } else respawnTop(i, cx, cy, cz, r, top);
            }
        }

        int target = (int) (density.get() * intensity);
        int falling = pool.count();
        if (falling > target + 20) {
            // ослабли осадки или уменьшили плотность: убираем лишнее постепенно
            int drop = Math.max(1, (falling - target) / 20);
            for (int k = 0; k < drop && pool.count() > 0; k++) pool.remove(rng.nextInt(pool.count()));
        } else if (falling < target) {
            boolean fresh = falling < target / 3; // первое заполнение — по всей высоте колонны
            int spawn = Math.min(target - falling, Math.max(8, target / 25));
            for (int k = 0; k < spawn; k++) {
                double x = cx + (rng.nextDouble() * 2 - 1) * r, z = cz + (rng.nextDouble() * 2 - 1) * r;
                double y = fresh ? cy - 6 + rng.nextDouble() * (top + 6) : cy + top - rng.nextDouble() * 4;
                int ground = WorldFx.groundY(level, x, z);
                if (y <= ground) continue; // под крышей не идёт
                init(pool.spawn(x, y, z, 1_000_000), ground);
            }
        }
    }

    private void init(int i, int ground) {
        if (i < 0) return;
        float s = rng.nextFloat();
        pool.seed[i] = s;
        pool.vy[i] = -(0.03f + s * 0.035f) * speed.getFloat();
        pool.size[i] = size.getFloat() * (0.55f + rng.nextFloat() * 0.9f);
        pool.rot[i] = rng.nextFloat() * 6.28f;
        pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.12f;
        pool.extra[i] = ground;
    }

    private void respawnTop(int i, double cx, double cy, double cz, double r, double top) {
        var level = mc().level;
        double x = cx + (rng.nextDouble() * 2 - 1) * r, z = cz + (rng.nextDouble() * 2 - 1) * r;
        double y = cy + top - rng.nextDouble() * 3;
        int ground = WorldFx.groundY(level, x, z);
        if (y <= ground) { pool.remove(i); return; }
        pool.x[i] = pool.px[i] = x; pool.y[i] = pool.py[i] = y; pool.z[i] = pool.pz[i] = z;
        pool.state[i] = 0; pool.age[i] = 0; pool.life[i] = 1_000_000;
        init(i, ground);
    }

    /** Переносит хлопья, вышедшие за квадрат вокруг игрока, на противоположную сторону. */
    private boolean wrap(int i, double cx, double cz, double r) {
        boolean moved = false;
        double dx = pool.x[i] - cx, dz = pool.z[i] - cz;
        if (dx > r) { pool.x[i] -= 2 * r; pool.px[i] -= 2 * r; moved = true; }
        else if (dx < -r) { pool.x[i] += 2 * r; pool.px[i] += 2 * r; moved = true; }
        if (dz > r) { pool.z[i] -= 2 * r; pool.pz[i] -= 2 * r; moved = true; }
        else if (dz < -r) { pool.z[i] += 2 * r; pool.pz[i] += 2 * r; moved = true; }
        return moved;
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        float light = FxRender.ambient();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        double r = radius.get();
        int base = color.color();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 < 0.25) continue;
            float edge = 1f - FxMath.smoothstep(0.7f, 1f, (float) (Math.sqrt(dx * dx + dz * dz) / r));
            float a = edge * intensityAlpha();
            if (pool.state[i] == 1) a *= 1f - pool.t(i, pt);
            if (a <= 0.02f) continue;
            int c = FxRender.lit(ColorUtil.fade(base, a), light);
            float s = pool.size[i];
            float rot = pool.rot[i] + pool.rotSpeed[i] * pt;
            FxRender.billboard(pose, vc, left, up, x, y, z, s, s, rot, c);
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.7f, s * 0.7f, rot + 0.785f, ColorUtil.fade(c, 0.6f));
        }
        Render3D.end(ctx);
    }

    private float intensityAlpha() { return onlyWeather.on() ? FxMath.clamp01(intensity * 1.5f) : 1f; }
}
