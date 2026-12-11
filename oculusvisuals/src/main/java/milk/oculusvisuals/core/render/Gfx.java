package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.mixin.BufferBuilderAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.lwjgl.system.MemoryUtil;

/**
 * Свой движок фигур интерфейса. Каждая фигура — один четырёхугольник, а форму считает шейдер ov_shape по формуле
 * расстояния до скруглённого прямоугольника: края сглажены ровно на пиксель экрана при любом масштабе GUI и меню,
 * у каждого угла свой радиус, цвет задаётся на углах (градиент), обводка любой толщины и мягкая тень — тем же шейдером.
 * Параметры фигуры записываются прямо в вершины (свои атрибуты OvRect / OvRadius), поэтому всё рисуется пачкой.
 */
public final class Gfx {
    private Gfx() {}

    private static int freeId(int from) {
        for (int i = from; i >= 7; i--) if (VertexFormatElement.byId(i) == null) return i;
        throw new IllegalStateException("нет свободного номера атрибута вершины");
    }

    static final VertexFormatElement RECT = VertexFormatElement.register(freeId(30), 3, VertexFormatElement.Type.FLOAT, VertexFormatElement.Usage.UV, 4);
    static final VertexFormatElement RADIUS = VertexFormatElement.register(freeId(29), 4, VertexFormatElement.Type.FLOAT, VertexFormatElement.Usage.UV, 4);

    static final VertexFormat FORMAT = VertexFormat.builder()
            .add("Position", VertexFormatElement.POSITION)
            .add("Color", VertexFormatElement.COLOR)
            .add("UV0", VertexFormatElement.UV0)
            .add("OvRect", RECT)
            .add("OvRadius", RADIUS)
            .build();

    static final RenderPipeline SHAPE = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/shape"))
            .withVertexShader(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "core/ov_shape"))
            .withFragmentShader(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "core/ov_shape"))
            .withBlend(BlendFunction.TRANSLUCENT)
            .withVertexFormat(FORMAT, VertexFormat.Mode.QUADS)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .build();

    /** Выключатель на случай, если видеокарта не собрала шейдер: тогда рисуем по-старому. */
    public static boolean enabled = true;

    private static float guiScale() { return (float) Minecraft.getInstance().getWindow().getGuiScale(); }

    // ------------------------------------------------------------------------------------------------ API
    public static void rect(GuiGraphics g, float x, float y, float w, float h, float radius, int color) {
        shape(g, x, y, w, h, radius, radius, radius, radius, color, color, color, color, 0, 0);
    }

    public static void outline(GuiGraphics g, float x, float y, float w, float h, float radius, float thickness, int color) {
        shape(g, x, y, w, h, radius, radius, radius, radius, color, color, color, color, thickness, 0);
    }

    /** Градиент по углам: левый верхний, правый верхний, правый нижний, левый нижний. */
    public static void gradient(GuiGraphics g, float x, float y, float w, float h, float radius, int tl, int tr, int br, int bl) {
        shape(g, x, y, w, h, radius, radius, radius, radius, tl, tr, br, bl, 0, 0);
    }

    public static void circle(GuiGraphics g, float cx, float cy, float r, int color) {
        shape(g, cx - r, cy - r, r * 2, r * 2, r, r, r, r, color, color, color, color, 0, 0);
    }

    public static void ring(GuiGraphics g, float cx, float cy, float r, float thickness, int color) {
        shape(g, cx - r, cy - r, r * 2, r * 2, r, r, r, r, color, color, color, color, thickness, 0);
    }

    /** Мягкая тень / свечение под фигурой: softness — радиус размытия края в единицах GUI. */
    public static void shadow(GuiGraphics g, float x, float y, float w, float h, float radius, float softness, int color) {
        shape(g, x, y, w, h, radius + softness * 0.5f, radius + softness * 0.5f, radius + softness * 0.5f, radius + softness * 0.5f,
                color, color, color, color, 0, softness);
    }

    public static void shape(GuiGraphics g, float x, float y, float w, float h, float rtl, float rtr, float rbr, float rbl,
                             int ctl, int ctr, int cbr, int cbl, float border, float softness) {
        if (w <= 0 || h <= 0 || ((ctl | ctr | cbr | cbl) >>> 24) == 0) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        float ppu = Math.max(0.05f, (float) Math.hypot(pose.m00(), pose.m01()) * guiScale());   // пикселей экрана на единицу
        float pad = softness + 2f / ppu;
        ScreenRectangle scissor = g.scissorStack.peek();
        int bx = (int) Math.floor(x - pad), by = (int) Math.floor(y - pad);
        ScreenRectangle bounds = new ScreenRectangle(bx, by, (int) Math.ceil(x + w + pad) - bx, (int) Math.ceil(y + h + pad) - by).transformMaxBounds(pose);
        if (scissor != null) bounds = scissor.intersection(bounds);
        if (bounds == null) return;
        g.guiRenderState.submitGuiElement(new ShapeState(pose, x, y, w, h, pad, new float[]{rtl, rtr, rbr, rbl},
                new int[]{ctl, ctr, cbr, cbl}, border, softness, scissor, bounds));
    }

    private record ShapeState(Matrix3x2f pose, float x, float y, float w, float h, float pad, float[] r, int[] c,
                              float border, float soft, ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vc) {
            float hx = w / 2, hy = h / 2, cx = x + hx, cy = y + hy, ex = hx + pad, ey = hy + pad;
            vertex(vc, cx, cy, -ex, -ey, c[0]);
            vertex(vc, cx, cy, -ex, ey, c[3]);
            vertex(vc, cx, cy, ex, ey, c[2]);
            vertex(vc, cx, cy, ex, -ey, c[1]);
        }

        private void vertex(VertexConsumer vc, float cx, float cy, float lx, float ly, int color) {
            vc.addVertexWith2DPose(pose, cx + lx, cy + ly).setColor(color).setUv(lx, ly);
            if (vc instanceof BufferBuilderAccessor a) {
                long p = a.oculus$beginElement(RECT);
                if (p != -1L) {
                    MemoryUtil.memPutFloat(p, w / 2);
                    MemoryUtil.memPutFloat(p + 4, h / 2);
                    MemoryUtil.memPutFloat(p + 8, border);
                    MemoryUtil.memPutFloat(p + 12, soft);
                }
                long q = a.oculus$beginElement(RADIUS);
                if (q != -1L) {
                    MemoryUtil.memPutFloat(q, r[0]);
                    MemoryUtil.memPutFloat(q + 4, r[1]);
                    MemoryUtil.memPutFloat(q + 8, r[2]);
                    MemoryUtil.memPutFloat(q + 12, r[3]);
                }
            }
        }

        @Override public RenderPipeline pipeline() { return SHAPE; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    }
}
