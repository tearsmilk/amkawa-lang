package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxPool;
import milk.oculusvisuals.core.fx.FxRender;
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
import org.joml.Vector3f;

import java.util.Random;

/**
 * Небесные фонарики: бумажные фонари поднимаются в небо, покачиваясь на ветру; внутри
 * мерцает огонёк, вокруг — тёплый ореол. Корпус — усечённая четырёхгранная «бумага» с градиентом,
 * ореол и пламя — аддитивные билборды. Количество ограничено, далёкие рисуются проще.
 */
public class LanternsModule extends Module {
    private static final int MAX = 120;

    private final NumberSetting count = add(new NumberSetting("Количество", "Фонариков одновременно", 24, 2, MAX, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 28, 8, 64, 1, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.4, 2.5, 0.05));
    private final NumberSetting rise = add(new NumberSetting("Скорость подъёма", "", 1.0, 0.2, 3.0, 0.05));
    private final SelectSetting style = add(new SelectSetting("Стиль", "", "Бумажные", "Бумажные", "Цвет", "Радуга"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFFFB35C).visibleWhen(() -> style.is("Цвет")));
    private final BooleanSetting glow = add(new BooleanSetting("Ореол", "", true));
    private final BooleanSetting nightOnly = add(new BooleanSetting("Только ночью", "", true));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private int ticks;

    public LanternsModule() {
        super("Lanterns", "Фонарики", "Небесные фонарики поднимаются в небо вокруг игрока", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisable() { pool.clear(); }
    @Override public void onDisconnect() { pool.clear(); }

    @Override
    public void onTick() {
        var p = mc().player;
        if (p == null) return;
        ticks++;
        for (int i = pool.count() - 1; i >= 0; i--) {
            float s = pool.seed[i];
            pool.vx[i] = (float) Math.sin((ticks + s * 300) * 0.021) * 0.012f + 0.006f;
            pool.vz[i] = (float) Math.cos((ticks + s * 250) * 0.017) * 0.012f + 0.003f;
            pool.step(i);
            double dx = pool.x[i] - p.getX(), dz = pool.z[i] - p.getZ();
            double r = radius.get() * 1.6;
            if (++pool.age[i] >= pool.life[i] || dx * dx + dz * dz > r * r) pool.remove(i);
        }
        boolean allowed = !nightOnly.on() || isNight();
        if (allowed && pool.count() < count.getInt() && rng.nextFloat() < 0.25f) spawn(p.getX(), p.getY(), p.getZ());
    }

    private boolean isNight() {
        var level = mc().level;
        if (level == null) return false;
        long t = level.getDayTime() % 24000;
        return t > 12500 && t < 23500;
    }

    private void spawn(double px, double py, double pz) {
        double ang = rng.nextDouble() * Math.PI * 2, d = 5 + rng.nextDouble() * (radius.get() - 5);
        double x = px + Math.cos(ang) * d, z = pz + Math.sin(ang) * d;
        double y = py - 2 + rng.nextDouble() * 10;
        int i = pool.spawn(x, y, z, 600 + rng.nextInt(500));
        if (i < 0) return;
        pool.seed[i] = rng.nextFloat();
        pool.vy[i] = (0.025f + rng.nextFloat() * 0.025f) * rise.getFloat();
        pool.size[i] = size.getFloat() * (0.75f + rng.nextFloat() * 0.5f);
        pool.rot[i] = rng.nextFloat() * 6.28f;
        pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.01f;
        pool.color[i] = switch (style.get()) {
            case "Радуга" -> ColorUtil.hsv(rng.nextFloat(), 0.55f, 1f);
            case "Цвет" -> 0;
            default -> ColorUtil.lerp(0xFFFFC46B, 0xFFFF8A4C, rng.nextFloat() * 0.6f);
        };
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        long time = mc().level == null ? 0 : mc().level.getGameTime();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
            float a = alpha(i, pt);
            if (a <= 0.02f) continue;
            int paper = paperColor(i);
            float s = pool.size[i];
            float flick = flicker(i, time, pt);
            int bottom = ColorUtil.fade(ColorUtil.brighter(paper, 0.3f * flick), a * 0.95f);
            int top = ColorUtil.fade(ColorUtil.darker(paper, 0.72f), a * 0.9f);
            body(pose, vc, x, y, z, s * 0.18f, s * 0.24f, s * 0.55f, pool.rot[i] + pool.rotSpeed[i] * (pool.age[i] + pt), bottom, top);
        }
        if (glow.on()) {
            VertexConsumer g = FxRender.glow(ctx);
            for (int i = 0; i < pool.count(); i++) {
                double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
                if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
                float a = alpha(i, pt);
                if (a <= 0.02f) continue;
                float s = pool.size[i], flick = flicker(i, time, pt);
                int paper = paperColor(i);
                double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
                boolean near = dx * dx + dy * dy + dz * dz < 40 * 40;
                FxRender.billboard(pose, g, left, up, x, y + s * 0.05, z, s * 1.9f, s * 1.9f, 0.785f, ColorUtil.fade(paper, a * 0.10f * flick));
                if (near) FxRender.billboard(pose, g, left, up, x, y + s * 0.1, z, s * 1.0f, s * 1.0f, 0f, ColorUtil.fade(paper, a * 0.16f * flick));
                FxRender.billboard(pose, g, left, up, x, y - s * 0.2, z, s * 0.12f, s * 0.2f, 0f, ColorUtil.fade(0xFFFFF1B0, a * flick));
            }
        }
        Render3D.end(ctx);
    }

    private float alpha(int i, float pt) {
        return FxMath.fadeInOut(pool.t(i, pt), 0.06f, 0.15f);
    }

    private float flicker(int i, long time, float pt) {
        float s = pool.seed[i];
        double tt = time + pt;
        return 0.8f + 0.12f * (float) Math.sin(tt * 0.9 + s * 40) + 0.08f * (float) Math.sin(tt * 2.3 + s * 13);
    }

    private int paperColor(int i) {
        return pool.color[i] != 0 ? pool.color[i] : ColorUtil.withAlpha(color.color(), 255);
    }

    /** Корпус: четыре боковые грани от широкого верха к узкому низу, с градиентом; верх закрыт. */
    private static void body(PoseStack.Pose p, VertexConsumer vc, double x, double y, double z, float rBottom, float rTop, float h,
                             float yaw, int cBottom, int cTop) {
        float y0 = (float) (y - h * 0.5), y1 = (float) (y + h * 0.5);
        float[] bx = new float[4], bz = new float[4], tx = new float[4], tz = new float[4];
        for (int k = 0; k < 4; k++) {
            double a = yaw + k * Math.PI / 2;
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            bx[k] = (float) x + c * rBottom; bz[k] = (float) z + s * rBottom;
            tx[k] = (float) x + c * rTop; tz[k] = (float) z + s * rTop;
        }
        for (int k = 0; k < 4; k++) {
            int n = (k + 1) & 3;
            vc.addVertex(p, bx[k], y0, bz[k]).setColor(cBottom);
            vc.addVertex(p, bx[n], y0, bz[n]).setColor(cBottom);
            vc.addVertex(p, tx[n], y1, tz[n]).setColor(cTop);
            vc.addVertex(p, tx[k], y1, tz[k]).setColor(cTop);
        }
        vc.addVertex(p, tx[0], y1, tz[0]).setColor(cTop);
        vc.addVertex(p, tx[1], y1, tz[1]).setColor(cTop);
        vc.addVertex(p, tx[2], y1, tz[2]).setColor(cTop);
        vc.addVertex(p, tx[3], y1, tz[3]).setColor(cTop);
    }
}
