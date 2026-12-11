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
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Дождь своими частицами: капли-штрихи вдоль скорости (с ветром), кольца и капельки брызг там, где
 * капля встретила землю или воду, под крышей не льёт. По желанию — вспышки молний в грозу.
 */
public class RainModule extends Module {
    private static final int MAX = 4000;
    private static RainModule instance;

    private final NumberSetting density = add(new NumberSetting("Плотность", "Капель вокруг игрока", 1000, 100, MAX, 50));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 20, 6, 40, 1, " бл"));
    private final NumberSetting height = add(new NumberSetting("Высота", "С какой высоты над головой падают капли", 18, 8, 32, 1, " бл"));
    private final NumberSetting length = add(new NumberSetting("Длина капли", "", 1.0, 0.3, 2.5, 0.05));
    private final NumberSetting width = add(new NumberSetting("Толщина", "", 0.025, 0.01, 0.08, 0.005));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "", 1.0, 0.4, 2.5, 0.05));
    private final NumberSetting wind = add(new NumberSetting("Ветер", "", 0.4, 0.0, 2.0, 0.05));
    private final NumberSetting windDir = add(new NumberSetting("Направление ветра", "", 30, 0, 360, 5, "°"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0x99C4DCEA));
    private final BooleanSetting splashes = add(new BooleanSetting("Брызги", "Кольца и капельки там, где падают капли", true));
    private final BooleanSetting lightning = add(new BooleanSetting("Вспышки молний", "Небо вспыхивает в грозу", false));
    private final BooleanSetting onlyWeather = add(new BooleanSetting("Только в дождь", "Лить, лишь когда в мире дождь", true));
    private final BooleanSetting replace = add(new BooleanSetting("Заменить ванильный дождь", "Прятать ванильные полосы осадков", true));

    private final FxPool drops = new FxPool(MAX);
    private final FxPool splash = new FxPool(1500);
    private final Random rng = new Random();
    private int ticks;
    private float intensity;
    private float flash, prevFlash;

    public RainModule() {
        super("Rain", "Дождь", "Свой дождь: косые капли, брызги на земле и воде, молнии", ModuleCategory.WORLD);
        instance = this;
    }

    public static boolean replacesVanilla() {
        RainModule m = instance;
        return m != null && m.isEnabled() && m.replace.on();
    }

    @Override public void onDisable() { drops.clear(); splash.clear(); flash = prevFlash = 0; }
    @Override public void onDisconnect() { onDisable(); }

    private float targetIntensity() {
        if (!onlyWeather.on()) return 1f;
        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return 0f;
        if (WorldFx.precipitation(level, p.blockPosition()) != Biome.Precipitation.RAIN) return 0f;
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
        float gust = 0.7f + 0.3f * (float) Math.sin(ticks * 0.02);
        float wx = (float) (Math.cos(ang) * wind.get() * 0.25 * gust), wz = (float) (Math.sin(ang) * wind.get() * 0.25 * gust);
        double splashR2 = (r * 0.75) * (r * 0.75);

        for (int i = drops.count() - 1; i >= 0; i--) {
            drops.vx[i] = wx * (0.85f + drops.seed[i] * 0.3f);
            drops.vz[i] = wz * (0.85f + drops.seed[i] * 0.3f);
            drops.step(i);
            if (wrap(i, cx, cz, r) || ((i + ticks) & 3) == 0) drops.extra[i] = WorldFx.groundY(level, drops.x[i], drops.z[i]);
            if (drops.y[i] <= drops.extra[i]) {
                double gx = drops.x[i], gz = drops.z[i], gy = drops.extra[i];
                double ddx = gx - cx, ddz = gz - cz;
                if (splashes.on() && ddx * ddx + ddz * ddz < splashR2 && rng.nextFloat() < 0.6f) spawnSplash(gx, gy, gz);
                if (!respawnTop(i, cx, cy, cz, r, top)) drops.remove(i);
            } else if (drops.y[i] < cy - 30) {
                if (!respawnTop(i, cx, cy, cz, r, top)) drops.remove(i);
            }
        }

        for (int i = splash.count() - 1; i >= 0; i--) {
            if (splash.state[i] == 1) { splash.vy[i] -= 0.04f; splash.vx[i] *= 0.92f; splash.vz[i] *= 0.92f; }
            splash.step(i);
            if (++splash.age[i] >= splash.life[i]) splash.remove(i);
        }

        int target = (int) (density.get() * intensity);
        if (drops.count() > target + 20) {
            int drop = Math.max(1, (drops.count() - target) / 15);
            for (int k = 0; k < drop && drops.count() > 0; k++) drops.remove(rng.nextInt(drops.count()));
        } else if (drops.count() < target) {
            boolean fresh = drops.count() < target / 3;
            int spawn = Math.min(target - drops.count(), Math.max(10, target / 10));
            for (int k = 0; k < spawn; k++) {
                double x = cx + (rng.nextDouble() * 2 - 1) * r, z = cz + (rng.nextDouble() * 2 - 1) * r;
                double y = fresh ? cy - 4 + rng.nextDouble() * (top + 4) : cy + top + rng.nextDouble() * 6;
                int ground = WorldFx.groundY(level, x, z);
                if (y <= ground) continue;
                init(drops.spawn(x, y, z, 1_000_000), ground);
            }
        }

        prevFlash = flash;
        flash *= 0.72f;
        if (lightning.on() && level.getThunderLevel(1f) > 0.4f && rng.nextFloat() < 0.0035f * intensity) flash = 1f;
    }

    private void spawnSplash(double x, double y, double z) {
        int ring = splash.spawn(x, y + 0.03, z, 7 + rng.nextInt(4));
        if (ring >= 0) splash.size[ring] = 0.18f + rng.nextFloat() * 0.18f;
        int n = rng.nextInt(3);
        for (int k = 0; k < n; k++) {
            int d = splash.spawn(x, y + 0.05, z, 8 + rng.nextInt(6));
            if (d < 0) return;
            splash.state[d] = 1;
            float a = rng.nextFloat() * 6.283f, v = 0.03f + rng.nextFloat() * 0.05f;
            splash.vx[d] = (float) Math.cos(a) * v;
            splash.vz[d] = (float) Math.sin(a) * v;
            splash.vy[d] = 0.12f + rng.nextFloat() * 0.12f;
            splash.size[d] = 0.025f + rng.nextFloat() * 0.025f;
        }
    }

    private void init(int i, int ground) {
        if (i < 0) return;
        float s = rng.nextFloat();
        drops.seed[i] = s;
        drops.vy[i] = -(0.85f + s * 0.35f) * speed.getFloat();
        drops.size[i] = 0.7f + rng.nextFloat() * 0.6f;
        drops.extra[i] = ground;
    }

    private boolean respawnTop(int i, double cx, double cy, double cz, double r, double top) {
        double x = cx + (rng.nextDouble() * 2 - 1) * r, z = cz + (rng.nextDouble() * 2 - 1) * r;
        double y = cy + top + rng.nextDouble() * 6;
        int ground = WorldFx.groundY(mc().level, x, z);
        if (y <= ground) return false;
        drops.x[i] = drops.px[i] = x; drops.y[i] = drops.py[i] = y; drops.z[i] = drops.pz[i] = z;
        init(i, ground);
        return true;
    }

    private boolean wrap(int i, double cx, double cz, double r) {
        boolean moved = false;
        double dx = drops.x[i] - cx, dz = drops.z[i] - cz;
        if (dx > r) { drops.x[i] -= 2 * r; drops.px[i] -= 2 * r; moved = true; }
        else if (dx < -r) { drops.x[i] += 2 * r; drops.px[i] += 2 * r; moved = true; }
        if (dz > r) { drops.z[i] -= 2 * r; drops.pz[i] -= 2 * r; moved = true; }
        else if (dz < -r) { drops.z[i] += 2 * r; drops.pz[i] += 2 * r; moved = true; }
        return moved;
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (drops.count() == 0 && splash.count() == 0) return;
        float pt = Render3D.partial();
        float light = FxRender.ambient();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        double r = radius.get();
        int base = FxRender.lit(color.color(), light);
        float alphaK = onlyWeather.on() ? FxMath.clamp01(intensity * 1.4f) : 1f;
        float len = length.getFloat(), w = width.getFloat() * 0.5f;
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        Vector3f dir = new Vector3f(), side = new Vector3f(), toCam = new Vector3f();
        for (int i = 0; i < drops.count(); i++) {
            double x = drops.ix(i, pt), y = drops.iy(i, pt), z = drops.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
            double dx = x - cam.x, dz = z - cam.z;
            double hd = Math.sqrt(dx * dx + dz * dz);
            if (hd < 0.6 && Math.abs(y - cam.y) < 1.5) continue;
            float a = alphaK * (1f - FxMath.smoothstep(0.7f, 1f, (float) (hd / r)));
            if (a <= 0.02f) continue;
            dir.set(drops.vx[i], drops.vy[i], drops.vz[i]);
            float speedLen = dir.length();
            if (speedLen < 1e-4f) continue;
            dir.div(speedLen);
            toCam.set((float) (cam.x - x), (float) (cam.y - y), (float) (cam.z - z));
            dir.cross(toCam, side);
            if (side.lengthSquared() < 1e-8f) continue;
            side.normalize().mul(w * drops.size[i]);
            float l = speedLen * len * 0.9f * drops.size[i];
            float tx = (float) x - dir.x * l, ty = (float) y - dir.y * l, tz = (float) z - dir.z * l;
            int head = ColorUtil.fade(base, a), tail = ColorUtil.fade(base, 0f);
            vc.addVertex(pose, tx - side.x, ty - side.y, tz - side.z).setColor(tail);
            vc.addVertex(pose, tx + side.x, ty + side.y, tz + side.z).setColor(tail);
            vc.addVertex(pose, (float) x + side.x, (float) y + side.y, (float) z + side.z).setColor(head);
            vc.addVertex(pose, (float) x - side.x, (float) y - side.y, (float) z - side.z).setColor(head);
        }
        for (int i = 0; i < splash.count(); i++) {
            double x = splash.ix(i, pt), y = splash.iy(i, pt), z = splash.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            float t = splash.t(i, pt);
            if (splash.state[i] == 1) {
                FxRender.billboard(pose, vc, left, up, x, y, z, splash.size[i], splash.size[i] * 1.6f, 0, ColorUtil.fade(base, alphaK * (1f - t)));
            } else {
                float rad = splash.size[i] * (0.25f + FxMath.outCubic(t) * 0.75f);
                int c = ColorUtil.fade(base, alphaK * (1f - t) * 0.9f);
                FxRender.ring(pose, vc, x, y, z, FxRender.AXIS_X, FxRender.AXIS_Z, rad * 0.78f, rad, 10, c, ColorUtil.fade(c, 0.3f));
            }
        }
        Render3D.end(ctx);
    }

    @Override
    public void onRenderOverlay(GuiGraphics g, DeltaTracker delta) {
        float f = prevFlash + (flash - prevFlash) * delta.getGameTimeDeltaPartialTick(false);
        if (f < 0.02f) return;
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), ColorUtil.withAlpha(0xFFEFF4FF, Math.round(f * 90)));
    }
}
