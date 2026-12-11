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
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/** Летающие кубики: маленькие полупрозрачные кубы всплывают вокруг игрока, кувыркаясь, со светящимися рёбрами. */
public class CubesModule extends Module {
    private static final int MAX = 300;
    private static final int[][] FACES = {{0, 1, 2, 3}, {7, 6, 5, 4}, {0, 4, 5, 1}, {1, 5, 6, 2}, {2, 6, 7, 3}, {3, 7, 4, 0}};
    private static final int[][] EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    private final NumberSetting amount = add(new NumberSetting("Количество", "Кубиков в секунду", 5, 1, 30, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 3.5, 1, 10, 0.25, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 0.18, 0.05, 0.6, 0.01));
    private final NumberSetting opacity = add(new NumberSetting("Прозрачность", "Непрозрачность граней", 0.35, 0.05, 1.0, 0.05));
    private final NumberSetting lifetime = add(new NumberSetting("Время жизни", "", 3.0, 1.0, 10.0, 0.5, " с"));
    private final SelectSetting style = add(new SelectSetting("Цвета", "", "Два цвета", "Один цвет", "Два цвета", "Радуга"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFD97757));
    private final ColorSetting color2 = add(new ColorSetting("Цвет 2", "", 0xFF8FD3FF).visibleWhen(() -> style.is("Два цвета")));
    private final BooleanSetting edges = add(new BooleanSetting("Рёбра", "Светящиеся рёбра", true));
    private final BooleanSetting onlyMoving = add(new BooleanSetting("Только в движении", "", false));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private final float[] axes = new float[MAX * 3];
    private double acc;

    public CubesModule() {
        super("Cubes", "Кубики", "Светящиеся кубики всплывают и кувыркаются вокруг игрока", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisable() { pool.clear(); }
    @Override public void onDisconnect() { pool.clear(); }

    @Override
    public void onTick() {
        var p = mc().player;
        if (p == null) return;
        for (int i = pool.count() - 1; i >= 0; i--) {
            pool.vx[i] *= 0.97f; pool.vz[i] *= 0.97f;
            pool.step(i);
            if (++pool.age[i] >= pool.life[i]) {
                int last = pool.count() - 1;
                System.arraycopy(axes, last * 3, axes, i * 3, 3);
                pool.remove(i);
            }
        }
        boolean moving = p.position().distanceToSqr(p.xo, p.yo, p.zo) > 1e-3;
        if (onlyMoving.on() && !moving) return;
        acc += amount.get() / 20.0;
        while (acc >= 1) {
            acc -= 1;
            double a = rng.nextDouble() * Math.PI * 2, d = rng.nextDouble() * radius.get();
            int i = pool.spawn(p.getX() + Math.cos(a) * d, p.getY() + rng.nextDouble() * 1.2, p.getZ() + Math.sin(a) * d, (float) (lifetime.get() * 20 * (0.7 + rng.nextDouble() * 0.6)));
            if (i < 0) break;
            pool.vy[i] = 0.012f + rng.nextFloat() * 0.02f;
            pool.vx[i] = (rng.nextFloat() - 0.5f) * 0.02f;
            pool.vz[i] = (rng.nextFloat() - 0.5f) * 0.02f;
            pool.size[i] = size.getFloat() * (0.6f + rng.nextFloat() * 0.8f);
            pool.rot[i] = rng.nextFloat() * 6.28f;
            pool.rotSpeed[i] = 0.03f + rng.nextFloat() * 0.07f;
            pool.seed[i] = rng.nextFloat();
            Vector3f ax = new Vector3f(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f);
            if (ax.lengthSquared() < 1e-4f) ax.set(0, 1, 0);
            ax.normalize();
            axes[i * 3] = ax.x; axes[i * 3 + 1] = ax.y; axes[i * 3 + 2] = ax.z;
        }
    }

    private int colorOf(int i) {
        return switch (style.get()) {
            case "Радуга" -> ColorUtil.hsv((pool.seed[i] + (pool.age[i] / 200f)) % 1f, 0.55f, 1f);
            case "Два цвета" -> ColorUtil.lerp(color.color(), color2.color(), pool.seed[i]);
            default -> color.color();
        };
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx);
        int n = pool.count();
        Vector3f[][] corners = new Vector3f[n][];
        float[] alphas = new float[n];
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < n; i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            float t = pool.t(i, pt);
            alphas[i] = FxMath.fadeInOut(t, 0.15f, 0.35f);
            float s = pool.size[i] * (0.6f + 0.4f * FxMath.outBack(Math.min(1f, t * 5f))) * 0.5f;
            q.fromAxisAngleRad(axes[i * 3], axes[i * 3 + 1], axes[i * 3 + 2], pool.rot[i] + pool.rotSpeed[i] * pt);
            Vector3f[] c = new Vector3f[8];
            for (int k = 0; k < 8; k++) {
                float cx = (k == 1 || k == 2 || k == 5 || k == 6) ? s : -s;
                float cy = k >= 4 ? s : -s;
                float cz = (k == 2 || k == 3 || k == 6 || k == 7) ? s : -s;
                c[k] = new Vector3f(cx, cy, cz).rotate(q).add((float) x, (float) y, (float) z);
            }
            corners[i] = c;
        }
        Render3D.begin(ctx);
        PoseStack ps = ctx.matrices();
        PoseStack.Pose pose = ps.last();
        VertexConsumer vc = Render3D.quads(ctx);
        float op = opacity.getFloat();
        for (int i = 0; i < n; i++) {
            Vector3f[] c = corners[i];
            if (c == null) continue;
            int col = ColorUtil.fade(ColorUtil.withAlpha(colorOf(i), 255), alphas[i] * op);
            int dark = ColorUtil.darker(col, 0.75f);
            for (int f = 0; f < 6; f++) {
                int fc = f == 1 ? col : f == 0 ? dark : ColorUtil.lerp(dark, col, 0.5f);
                for (int k = 0; k < 4; k++) {
                    Vector3f v = c[FACES[f][k]];
                    vc.addVertex(pose, v.x, v.y, v.z).setColor(fc);
                }
            }
        }
        if (edges.on()) {
            VertexConsumer lines = Render3D.lines(ctx);
            for (int i = 0; i < n; i++) {
                Vector3f[] c = corners[i];
                if (c == null) continue;
                int col = ColorUtil.fade(ColorUtil.brighter(ColorUtil.withAlpha(colorOf(i), 255), 0.35f), alphas[i]);
                for (int[] e : EDGES) {
                    Vector3f a = c[e[0]], b = c[e[1]];
                    Render3D.line(ps, lines, a.x, a.y, a.z, b.x, b.y, b.z, col);
                }
            }
        }
        Render3D.end(ctx);
    }
}
