package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import milk.oculusvisuals.mixin.BufferBuilderAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Свой движок фигур интерфейса. Каждая фигура — один четырёхугольник, а форму считает шейдер ov_shape по формуле
 * расстояния до скруглённого прямоугольника: края сглажены ровно на пиксель экрана при любом масштабе GUI и меню,
 * у каждого угла свой радиус, цвет задаётся на углах (градиент), обводка любой толщины и мягкая тень — тем же шейдером.
 * Кроме прямоугольников шейдер умеет дугу, отрезок, треугольник и сердце (из них собраны векторные значки core/ui/Icons),
 * а всё нарисованное можно обрезать по скруглённой панели с мягким затуханием краёв (pushClip).
 * Параметры фигуры записываются прямо в вершины (свои атрибуты OvRect / OvRadius / OvExtra / OvClip), поэтому всё рисуется пачкой.
 */
public final class Gfx {
    private Gfx() {}

    static final RenderPipeline SHAPE = OvPipelines.SHAPE;

    // виды фигур (OvExtra.x в шейдере)
    private static final int BOX = 0, ARC = 1, TRIANGLE = 2, SEGMENT = 3, HEART = 4;

    // ------------------------------------------------------------------------------- обрезка и прозрачность
    /** Обрезка «нет»: огромный прямоугольник (шейдер узнаёт его по ширине и пропускает расчёт). */
    static final float[] NO_CLIP = {-1e6f, -1e6f, 1e6f, 1e6f, 0, 0, 0};
    private static final Deque<float[]> CLIPS = new ArrayDeque<>();
    private static float[] clip = NO_CLIP;
    private static final Deque<Float> ALPHAS = new ArrayDeque<>();
    private static float alpha = 1f;

    /**
     * Обрезать всё, что рисуется дальше (фигуры и текст SdfFont), по скруглённому прямоугольнику текущей матрицы с
     * мягким затуханием к верхнему и нижнему краю: прокручиваемый список «растворяется» у краёв панели, а не режется.
     */
    public static void pushClip(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float fadeTop, float fadeBottom) {
        Matrix3x2f m = g.pose();
        Vector2f a = m.transformPosition(new Vector2f(x, y)), b = m.transformPosition(new Vector2f(x + w, y + h));
        float k = (float) Math.hypot(m.m00(), m.m01());
        float[] c = {Math.min(a.x, b.x), Math.min(a.y, b.y), Math.max(a.x, b.x), Math.max(a.y, b.y), Math.max(0, radius) * k, Math.max(0, fadeTop) * k, Math.max(0, fadeBottom) * k};
        if (clip != NO_CLIP) {
            c[0] = Math.max(c[0], clip[0]); c[1] = Math.max(c[1], clip[1]);
            c[2] = Math.min(c[2], clip[2]); c[3] = Math.min(c[3], clip[3]);
            if (c[2] < c[0]) c[2] = c[0];
            if (c[3] < c[1]) c[3] = c[1];
        }
        CLIPS.push(clip);
        clip = c;
    }

    public static void popClip() { clip = CLIPS.isEmpty() ? NO_CLIP : CLIPS.pop(); }

    /** Общая прозрачность всего, что рисуется дальше (появление всплывающих окон). Вложенные вызовы перемножаются. */
    public static void pushAlpha(float a) { ALPHAS.push(alpha); alpha *= Math.max(0f, Math.min(1f, a)); }

    public static void popAlpha() { alpha = ALPHAS.isEmpty() ? 1f : ALPHAS.pop(); }

    /** Сбросить обрезку и прозрачность (в начале кадра меню — на случай, если кто-то не закрыл свою). */
    public static void reset() { CLIPS.clear(); clip = NO_CLIP; ALPHAS.clear(); alpha = 1f; }

    static float[] currentClip() { return clip; }

    static int applyAlpha(int color) {
        if (alpha >= 0.999f) return color;
        return Math.round((color >>> 24) * alpha) << 24 | (color & 0xFFFFFF);
    }

    /** Записать свой атрибут (четыре float) в текущую вершину, если он есть в формате. */
    static void putVec4(VertexConsumer vc, String name, float a, float b, float c, float d) {
        if (!(vc instanceof BufferBuilderAccessor acc)) return;
        long base = acc.oculus$vertexPointer();
        if (base == -1L) return;
        VertexFormatElement e = acc.oculus$format().getElement(name);
        if (e == null) return;
        long p = base + e.offset();
        MemoryUtil.memPutFloat(p, a);
        MemoryUtil.memPutFloat(p + 4, b);
        MemoryUtil.memPutFloat(p + 8, c);
        MemoryUtil.memPutFloat(p + 12, d);
    }

    static void putClip(VertexConsumer vc, float[] c) {
        putVec4(vc, "OvClip", c[0], c[1], c[2], c[3]);
        putVec4(vc, "OvClipStyle", c[4], c[5], c[6], 0f);
    }

    /** Выключатель на случай, если видеокарта не собрала шейдер: тогда рисуем по-старому. */
    public static boolean enabled = true;

    /** Свой шейдер фигур собран (иначе Render2D рисует по-старому). */
    public static boolean active() { return enabled && OvPipelines.ready(SHAPE); }

    private static float guiScale() { return (float) Minecraft.getInstance().getWindow().getGuiScale(); }

    // ------------------------------------------------------------------------------------------------ API
    public static void rect(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int color) {
        shape(g, x, y, w, h, radius, radius, radius, radius, color, color, color, color, 0, 0);
    }

    public static void outline(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float thickness, int color) {
        shape(g, x, y, w, h, radius, radius, radius, radius, color, color, color, color, thickness, 0);
    }

    /** Градиент по углам: левый верхний, правый верхний, правый нижний, левый нижний. */
    public static void gradient(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int tl, int tr, int br, int bl) {
        shape(g, x, y, w, h, radius, radius, radius, radius, tl, tr, br, bl, 0, 0);
    }

    public static void circle(GuiGraphicsExtractor g, float cx, float cy, float r, int color) {
        shape(g, cx - r, cy - r, r * 2, r * 2, r, r, r, r, color, color, color, color, 0, 0);
    }

    public static void ring(GuiGraphicsExtractor g, float cx, float cy, float r, float thickness, int color) {
        shape(g, cx - r, cy - r, r * 2, r * 2, r, r, r, r, color, color, color, color, thickness, 0);
    }

    /** Мягкая тень / свечение под фигурой: softness — радиус размытия края в единицах GUI. */
    public static void shadow(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float softness, int color) {
        shape(g, x, y, w, h, radius + softness * 0.5f, radius + softness * 0.5f, radius + softness * 0.5f, radius + softness * 0.5f,
                color, color, color, color, 0, softness);
    }

    /** Дуга окружности (центр, радиус по оси линии, толщина): от угла startDeg по часовой на sweepDeg, концы скруглены. */
    public static void arc(GuiGraphicsExtractor g, float cx, float cy, float r, float thickness, float startDeg, float sweepDeg, int color) {
        if (sweepDeg <= 0.01f) return;
        float e = r + thickness / 2;
        float a0 = (float) Math.toRadians(startDeg), sw = (float) Math.toRadians(Math.min(360f, sweepDeg));
        submit(g, cx - e, cy - e, e * 2, e * 2, new float[]{r, thickness, a0, sw}, new float[]{ARC, 0, 0, 0}, solid(color), 0, 0);
    }

    /** Отрезок заданной толщины со скруглёнными концами. */
    public static void line(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float thickness, int color) {
        capsule(g, x1, y1, x2, y2, thickness, 0, color);
    }

    /** «Капсула» — отрезок толщины thickness; border > 0 — только её контур такой толщины. */
    public static void capsule(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float thickness, float border, int color) {
        float h = thickness / 2, x = Math.min(x1, x2) - h, y = Math.min(y1, y2) - h, w = Math.abs(x2 - x1) + thickness, hh = Math.abs(y2 - y1) + thickness;
        float cx = x + w / 2, cy = y + hh / 2;
        submit(g, x, y, w, hh, new float[]{x1 - cx, y1 - cy, x2 - cx, y2 - cy}, new float[]{SEGMENT, thickness, 0, 0}, solid(color), border, 0);
    }

    /** Ломаная из отрезков (x0, y0, x1, y1, …) — стыки скруглены, поэтому выглядит как одна линия. */
    public static void polyline(GuiGraphicsExtractor g, float thickness, int color, float... pts) {
        for (int i = 0; i + 3 < pts.length; i += 2) line(g, pts[i], pts[i + 1], pts[i + 2], pts[i + 3], thickness, color);
    }

    /** Треугольник по трём точкам; round — скругление углов (фигура раздувается на round наружу). */
    public static void triangle(GuiGraphicsExtractor g, float ax, float ay, float bx, float by, float qx, float qy, float round, int color) {
        triangle(g, ax, ay, bx, by, qx, qy, round, 0, color);
    }

    /** Треугольник; border > 0 — только контур такой толщины. */
    public static void triangle(GuiGraphicsExtractor g, float ax, float ay, float bx, float by, float qx, float qy, float round, float border, int color) {
        float x0 = Math.min(ax, Math.min(bx, qx)) - round, y0 = Math.min(ay, Math.min(by, qy)) - round;
        float x1 = Math.max(ax, Math.max(bx, qx)) + round, y1 = Math.max(ay, Math.max(by, qy)) + round;
        float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
        submit(g, x0, y0, x1 - x0, y1 - y0, new float[]{ax - cx, ay - cy, bx - cx, by - cy}, new float[]{TRIANGLE, qx - cx, qy - cy, round}, solid(color), border, 0);
    }

    /** Сердце: (cx, cy) — центр, size — ширина; border > 0 — контур такой толщины, иначе заливка. */
    public static void heart(GuiGraphicsExtractor g, float cx, float cy, float size, float border, int color) {
        float s = size / 1.2072f, hw = 0.6036f * s, hh = 0.5518f * s;
        submit(g, cx - hw, cy - hh, hw * 2, hh * 2, new float[]{s, 0, 0, 0}, new float[]{HEART, 0, 0, 0}, solid(color), border, 0);
    }

    private static int[] solid(int c) { return new int[]{c, c, c, c}; }

    public static void shape(GuiGraphicsExtractor g, float x, float y, float w, float h, float rtl, float rtr, float rbr, float rbl,
                             int ctl, int ctr, int cbr, int cbl, float border, float softness) {
        submit(g, x, y, w, h, new float[]{Math.max(0, rtl), Math.max(0, rtr), Math.max(0, rbr), Math.max(0, rbl)}, new float[]{BOX, 0, 0, 0}, new int[]{ctl, ctr, cbr, cbl}, border, softness);
    }

    /** Общая отправка фигуры: (x, y, w, h) — рамка фигуры, params / extra — параметры вида (см. ov_shape.fsh). */
    private static void submit(GuiGraphicsExtractor g, float x, float y, float w, float h, float[] params, float[] extra, int[] c, float border, float softness) {
        if (w <= 0 || h <= 0) return;
        for (int i = 0; i < 4; i++) c[i] = applyAlpha(c[i]);
        if (((c[0] | c[1] | c[2] | c[3]) >>> 24) == 0) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        float ppu = Math.max(0.05f, (float) Math.hypot(pose.m00(), pose.m01()) * guiScale());   // пикселей экрана на единицу
        float pad = softness + 2f / ppu;
        ScreenRectangle scissor = g.scissorStack.peek();
        int bx = (int) Math.floor(x - pad), by = (int) Math.floor(y - pad);
        ScreenRectangle bounds = new ScreenRectangle(bx, by, (int) Math.ceil(x + w + pad) - bx, (int) Math.ceil(y + h + pad) - by).transformMaxBounds(pose);
        if (scissor != null) bounds = scissor.intersection(bounds);
        if (bounds == null) return;
        g.guiRenderState.addGuiElement(new ShapeState(pose, x, y, w, h, pad, params, extra, c, border, softness, clip, scissor, bounds));
    }

    private record ShapeState(Matrix3x2f pose, float x, float y, float w, float h, float pad, float[] r, float[] e, int[] c,
                              float border, float soft, float[] clip, ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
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
            putVec4(vc, "OvRect", w / 2, h / 2, border, soft);
            putVec4(vc, "OvRadius", r[0], r[1], r[2], r[3]);
            putVec4(vc, "OvExtra", e[0], e[1], e[2], e[3]);
            putClip(vc, clip);
        }

        @Override public RenderPipeline pipeline() { return SHAPE; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    }
}
