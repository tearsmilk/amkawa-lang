package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * Светящиеся эффекты в мире: свой слой со сложением цветов (как у ванильной молнии — тёмное не рисуется, яркое
 * складывается и «светится»), без отсечения граней и без записи глубины. Поверх него — ленты, повёрнутые к камере,
 * мягкие пятна света, кольца и оболочка-сфера с подсветкой по краю. Координаты абсолютные, вызывать между
 * {@link Render3D#begin} и {@link Render3D#end}.
 */
public final class Fx3D {
    private Fx3D() {}

    static final RenderPipeline GLOW_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/glow"))
            .withBlend(BlendFunction.LIGHTNING)
            .withCull(false)
            .build();

    static final RenderType GLOW = RenderType.create("oculusvisuals_glow", RenderSetup.builder(GLOW_PIPELINE).createRenderSetup());

    /** Буфер светящегося слоя. */
    public static VertexConsumer glow(WorldRenderContext ctx) { return ctx.consumers().getBuffer(GLOW); }

    /** Буфер обычного полупрозрачного слоя (бумага, чернила, дым). */
    public static VertexConsumer fill(WorldRenderContext ctx) { return Render3D.quads(ctx); }

    // ------------------------------------------------------------------------------------------------ ленты
    /** Лента от a до b шириной width, всегда развёрнутая плоскостью к камере; цвет плавно меняется от ca к cb. */
    public static void streak(PoseStack ps, VertexConsumer vc, Vec3 cam, Vec3 a, Vec3 b, double width, int ca, int cb) {
        streak(ps, vc, cam, a.x, a.y, a.z, b.x, b.y, b.z, width, ca, cb);
    }

    public static void streak(PoseStack ps, VertexConsumer vc, Vec3 cam, double ax, double ay, double az,
                              double bx, double by, double bz, double width, int ca, int cb) {
        if (((ca | cb) >>> 24) == 0) return;
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double mx = (ax + bx) * 0.5 - cam.x, my = (ay + by) * 0.5 - cam.y, mz = (az + bz) * 0.5 - cam.z;
        // сторона ленты = направление × взгляд
        double sx = dy * mz - dz * my, sy = dz * mx - dx * mz, sz = dx * my - dy * mx;
        double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (len < 1e-9) return;
        double k = width * 0.5 / len;
        sx *= k; sy *= k; sz *= k;
        PoseStack.Pose p = ps.last();
        vc.addVertex(p, (float) (ax - sx), (float) (ay - sy), (float) (az - sz)).setColor(ca);
        vc.addVertex(p, (float) (ax + sx), (float) (ay + sy), (float) (az + sz)).setColor(ca);
        vc.addVertex(p, (float) (bx + sx), (float) (by + sy), (float) (bz + sz)).setColor(cb);
        vc.addVertex(p, (float) (bx - sx), (float) (by - sy), (float) (bz - sz)).setColor(cb);
    }

    /** Светящаяся линия: широкий слабый ореол + яркая сердцевина. */
    public static void beam(PoseStack ps, VertexConsumer glow, Vec3 cam, Vec3 a, Vec3 b, double width, int color, float alpha) {
        int halo = ColorUtil.withAlpha(color, 0.3f * alpha);
        int mid = ColorUtil.withAlpha(color, 0.75f * alpha);
        int core = ColorUtil.withAlpha(ColorUtil.lerp(color, 0xFFFFFFFF, 0.7f), 0.95f * alpha);
        streak(ps, glow, cam, a, b, width * 3.2, halo, halo);
        streak(ps, glow, cam, a, b, width, mid, mid);
        streak(ps, glow, cam, a, b, width * 0.35, core, core);
    }

    // ------------------------------------------------------------------------------------------------ пятна
    /** Мягкое круглое пятно света, повёрнутое к камере: в центре color, к краю прозрачно. */
    public static void glowDot(PoseStack ps, VertexConsumer vc, WorldRenderContext ctx, double x, double y, double z, double radius, int color) {
        glowDot(ps, vc, Render3D.left(ctx), Render3D.up(ctx), x, y, z, radius, color, 12);
    }

    public static void glowDot(PoseStack ps, VertexConsumer vc, Vector3fc left, Vector3fc up, double x, double y, double z,
                               double radius, int color, int segments) {
        if ((color >>> 24) == 0 || radius <= 0) return;
        int clear = ColorUtil.withAlpha(color, 0);
        PoseStack.Pose p = ps.last();
        double px = x + left.x() * radius, py = y + left.y() * radius, pz = z + left.z() * radius;
        for (int i = 1; i <= segments; i++) {
            double a = Math.PI * 2 * i / segments, c = Math.cos(a) * radius, s = Math.sin(a) * radius;
            double qx = x + left.x() * c + up.x() * s, qy = y + left.y() * c + up.y() * s, qz = z + left.z() * c + up.z() * s;
            // треугольник «центр — край — край» как вырожденный четырёхугольник
            vc.addVertex(p, (float) x, (float) y, (float) z).setColor(color);
            vc.addVertex(p, (float) px, (float) py, (float) pz).setColor(clear);
            vc.addVertex(p, (float) qx, (float) qy, (float) qz).setColor(clear);
            vc.addVertex(p, (float) x, (float) y, (float) z).setColor(color);
            px = qx; py = qy; pz = qz;
        }
    }

    // ------------------------------------------------------------------------------------------------ кольца
    /** Кольцо, повёрнутое к камере, с мягкими краями: ярко на радиусе r, прозрачно на r ± thickness. */
    public static void ringFacing(PoseStack ps, VertexConsumer vc, Vector3fc left, Vector3fc up, Vec3 c, double r, double thickness, int color, int segments) {
        if ((color >>> 24) == 0) return;
        int clear = ColorUtil.withAlpha(color, 0);
        double inner = Math.max(0, r - thickness), outer = r + thickness;
        PoseStack.Pose p = ps.last();
        for (int i = 0; i < segments; i++) {
            double a1 = Math.PI * 2 * i / segments, a2 = Math.PI * 2 * (i + 1) / segments;
            double c1 = Math.cos(a1), s1 = Math.sin(a1), c2 = Math.cos(a2), s2 = Math.sin(a2);
            band(p, vc, left, up, c, c1, s1, c2, s2, inner, r, clear, color);
            band(p, vc, left, up, c, c1, s1, c2, s2, r, outer, color, clear);
        }
    }

    private static void band(PoseStack.Pose p, VertexConsumer vc, Vector3fc l, Vector3fc u, Vec3 c,
                             double c1, double s1, double c2, double s2, double r1, double r2, int col1, int col2) {
        vertex(p, vc, l, u, c, c1 * r1, s1 * r1, col1);
        vertex(p, vc, l, u, c, c1 * r2, s1 * r2, col2);
        vertex(p, vc, l, u, c, c2 * r2, s2 * r2, col2);
        vertex(p, vc, l, u, c, c2 * r1, s2 * r1, col1);
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer vc, Vector3fc l, Vector3fc u, Vec3 c, double a, double b, int color) {
        vc.addVertex(p, (float) (c.x + l.x() * a + u.x() * b), (float) (c.y + l.y() * a + u.y() * b), (float) (c.z + l.z() * a + u.z() * b)).setColor(color);
    }

    /** Горизонтальное кольцо на земле с мягкими краями. */
    public static void ringFlat(PoseStack ps, VertexConsumer vc, double x, double y, double z, double r, double thickness, int color, int segments) {
        if ((color >>> 24) == 0) return;
        int clear = ColorUtil.withAlpha(color, 0);
        Render3D.filledRing(ps, vc, x, y, z, Math.max(0, r - thickness), r, segments, clear, color);
        Render3D.filledRing(ps, vc, x, y, z, r, r + thickness, segments, color, clear);
    }

    // ------------------------------------------------------------------------------------------------ сфера
    /**
     * Оболочка сферы, у которой светится только край (как у ударной волны): прозрачность каждой вершины зависит от
     * угла между нормалью и направлением на камеру.
     */
    public static void shell(PoseStack ps, VertexConsumer vc, Vec3 cam, Vec3 c, double r, int color, int lat, int lon) {
        if ((color >>> 24) == 0 || r <= 0) return;
        PoseStack.Pose p = ps.last();
        for (int i = 0; i < lat; i++) {
            double t1 = Math.PI * i / lat, t2 = Math.PI * (i + 1) / lat;
            for (int j = 0; j < lon; j++) {
                double f1 = Math.PI * 2 * j / lon, f2 = Math.PI * 2 * (j + 1) / lon;
                shellVertex(p, vc, cam, c, r, t1, f1, color);
                shellVertex(p, vc, cam, c, r, t2, f1, color);
                shellVertex(p, vc, cam, c, r, t2, f2, color);
                shellVertex(p, vc, cam, c, r, t1, f2, color);
            }
        }
    }

    private static void shellVertex(PoseStack.Pose p, VertexConsumer vc, Vec3 cam, Vec3 c, double r, double theta, double phi, int color) {
        double nx = Math.sin(theta) * Math.cos(phi), ny = Math.cos(theta), nz = Math.sin(theta) * Math.sin(phi);
        double x = c.x + nx * r, y = c.y + ny * r, z = c.z + nz * r;
        double vx = cam.x - x, vy = cam.y - y, vz = cam.z - z;
        double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
        double facing = vl < 1e-6 ? 0 : Math.abs((nx * vx + ny * vy + nz * vz) / vl);
        double rim = 1 - facing;
        vc.addVertex(p, (float) x, (float) y, (float) z).setColor(ColorUtil.withAlpha(color, (float) (rim * rim * 0.9 + 0.05)));
    }
}
