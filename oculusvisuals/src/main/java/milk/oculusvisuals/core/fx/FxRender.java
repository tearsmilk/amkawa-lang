package milk.oculusvisuals.core.fx;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Общие приёмы отрисовки эффектов мира: аддитивное «свечение», освещённость вокруг камеры,
 * отсечение за спиной, диски / кольца / повёрнутые билборды из квадов (формат POSITION_COLOR).
 */
public final class FxRender {
    private FxRender() {}

    /** Аддитивное смешивание (как у молнии): светящиеся точки, ореолы, лучи. Глубину не пишет. */
    private static final RenderPipeline GLOW_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/world_glow"))
            .withBlend(BlendFunction.LIGHTNING)
            .withCull(false)
            .build();
    private static final RenderType GLOW = RenderType.create("oculusvisuals_world_glow",
            RenderSetup.builder(GLOW_PIPELINE).createRenderSetup());

    /** Буфер аддитивных квадов. Внимание: запрос другого буфера закрывает предыдущий — рисуйте пачками. */
    public static VertexConsumer glow(WorldRenderContext ctx) { return ctx.consumers().getBuffer(GLOW); }

    // ------------------------------------------------------------------------------------------ освещение
    private static long lightFrame = -1;
    private static float lightCache = 1f;

    /**
     * Насколько светло вокруг камеры (0.2..1): небо с учётом времени суток и блоки-источники.
     * Считается раз за кадр — частицам не нужно спрашивать свет каждого блока.
     */
    public static float ambient() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return 1f;
        long frame = mc.getFrameTimeNs();
        if (frame == lightFrame) return lightCache;
        lightFrame = frame;
        var cam = mc.gameRenderer.getMainCamera();
        BlockPos pos = BlockPos.containing(cam.position());
        float block = mc.level.getBrightness(LightLayer.BLOCK, pos) / 15f;
        float sky = mc.level.getBrightness(LightLayer.SKY, pos) / 15f;
        float day = cam.attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, Render3D.partial());
        float rain = 1f - mc.level.getRainLevel(Render3D.partial()) * 0.35f;
        float l = Math.max(block * 0.9f, sky * day * rain);
        lightCache = 0.22f + 0.78f * FxMath.clamp01(l);
        return lightCache;
    }

    /** Цвет, притушенный освещённостью (альфа не меняется). */
    public static int lit(int argb, float light) {
        int a = ColorUtil.alpha(argb);
        return ColorUtil.argb(a, Math.round(ColorUtil.red(argb) * light), Math.round(ColorUtil.green(argb) * light), Math.round(ColorUtil.blue(argb) * light));
    }

    // ------------------------------------------------------------------------------------------ камера
    public static Vector3f forward(WorldRenderContext ctx) {
        return new Vector3f(0, 0, -1).rotate(ctx.worldState().cameraRenderState.orientation);
    }

    /** Грубое отсечение: точка не за спиной камеры (с запасом r). */
    public static boolean visible(Vec3 cam, Vector3fc fwd, double x, double y, double z, double r) {
        double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
        return dx * fwd.x() + dy * fwd.y() + dz * fwd.z() > -r;
    }

    // ------------------------------------------------------------------------------------------ фигуры
    /** Квад-плоскость с центром c и полуосями a и b. */
    public static void plane(PoseStack.Pose p, VertexConsumer vc, double cx, double cy, double cz,
                             float ax, float ay, float az, float bx, float by, float bz, int color) {
        vc.addVertex(p, (float) (cx - ax - bx), (float) (cy - ay - by), (float) (cz - az - bz)).setColor(color);
        vc.addVertex(p, (float) (cx - ax + bx), (float) (cy - ay + by), (float) (cz - az + bz)).setColor(color);
        vc.addVertex(p, (float) (cx + ax + bx), (float) (cy + ay + by), (float) (cz + az + bz)).setColor(color);
        vc.addVertex(p, (float) (cx + ax - bx), (float) (cy + ay - by), (float) (cz + az - bz)).setColor(color);
    }

    /** Билборд, повёрнутый на угол в плоскости экрана, с размерами w×h. */
    public static void billboard(PoseStack.Pose p, VertexConsumer vc, Vector3fc left, Vector3fc up,
                                 double x, double y, double z, float w, float h, float angle, int color) {
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float hw = w * 0.5f, hh = h * 0.5f;
        float ax = (left.x() * c + up.x() * s) * hw, ay = (left.y() * c + up.y() * s) * hw, az = (left.z() * c + up.z() * s) * hw;
        float bx = (up.x() * c - left.x() * s) * hh, by = (up.y() * c - left.y() * s) * hh, bz = (up.z() * c - left.z() * s) * hh;
        plane(p, vc, x, y, z, ax, ay, az, bx, by, bz, color);
    }

    /** Диск в плоскости осей a/b (единичные векторы) с градиентом от центра к краю. */
    public static void disc(PoseStack.Pose p, VertexConsumer vc, double cx, double cy, double cz,
                            Vector3fc a, Vector3fc b, float radius, int segments, int center, int edge) {
        for (int i = 0; i < segments; i += 2) {
            double a0 = i * Math.PI * 2 / segments, a1 = (i + 1) * Math.PI * 2 / segments, a2 = (i + 2) * Math.PI * 2 / segments;
            vc.addVertex(p, (float) cx, (float) cy, (float) cz).setColor(center);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, radius, a0, edge);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, radius, a1, edge);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, radius, a2, edge);
        }
    }

    /** Кольцо между радиусами в плоскости осей a/b. */
    public static void ring(PoseStack.Pose p, VertexConsumer vc, double cx, double cy, double cz,
                            Vector3fc a, Vector3fc b, float inner, float outer, int segments, int cInner, int cOuter) {
        for (int i = 0; i < segments; i++) {
            double a0 = i * Math.PI * 2 / segments, a1 = (i + 1) * Math.PI * 2 / segments;
            vertexOnCircle(p, vc, cx, cy, cz, a, b, inner, a0, cInner);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, outer, a0, cOuter);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, outer, a1, cOuter);
            vertexOnCircle(p, vc, cx, cy, cz, a, b, inner, a1, cInner);
        }
    }

    private static void vertexOnCircle(PoseStack.Pose p, VertexConsumer vc, double cx, double cy, double cz,
                                       Vector3fc a, Vector3fc b, float r, double ang, int color) {
        float c = (float) Math.cos(ang) * r, s = (float) Math.sin(ang) * r;
        vc.addVertex(p, (float) (cx + a.x() * c + b.x() * s), (float) (cy + a.y() * c + b.y() * s), (float) (cz + a.z() * c + b.z() * s)).setColor(color);
    }

    public static final Vector3fc AXIS_X = new Vector3f(1, 0, 0);
    public static final Vector3fc AXIS_Y = new Vector3f(0, 1, 0);
    public static final Vector3fc AXIS_Z = new Vector3f(0, 0, 1);
}
