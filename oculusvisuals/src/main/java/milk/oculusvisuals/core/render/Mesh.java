package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;

/**
 * Накопитель квадов «позиция + цвет». Геометрию сначала собираем в массив, потом либо сразу пишем в буфер мира
 * ({@link #emit}), либо отдаём в очередь отрисовки сущностей ({@link #submit}) — там лямбда выполняется позже,
 * поэтому данные копируются.
 */
public final class Mesh {
    private float[] pos = new float[3 * 512];
    private int[] col = new int[512];
    private int count;

    public Mesh reset() {
        count = 0;
        return this;
    }

    public boolean isEmpty() { return count == 0; }
    public int vertexCount() { return count; }

    public void vertex(float x, float y, float z, int color) {
        if (count == col.length) {
            col = Arrays.copyOf(col, count * 2);
            pos = Arrays.copyOf(pos, count * 6);
        }
        int i = count * 3;
        pos[i] = x; pos[i + 1] = y; pos[i + 2] = z;
        col[count++] = color;
    }

    public void vertex(Vector3f v, int color) { vertex(v.x, v.y, v.z, color); }

    public void quad(Vector3f a, Vector3f b, Vector3f c, Vector3f d, int ca, int cb, int cc, int cd) {
        vertex(a, ca); vertex(b, cb); vertex(c, cc); vertex(d, cd);
    }

    public void quad(Vector3f a, Vector3f b, Vector3f c, Vector3f d, int color) { quad(a, b, c, d, color, color, color, color); }

    /** Треугольник как вырожденный квад. */
    public void tri(Vector3f a, Vector3f b, Vector3f c, int ca, int cb, int cc) {
        vertex(a, ca); vertex(b, cb); vertex(c, cc); vertex(c, cc);
    }

    /** Двусторонний квад — для конвейеров с отсечением задних граней (свечение). */
    public void quad2(Vector3f a, Vector3f b, Vector3f c, Vector3f d, int ca, int cb, int cc, int cd) {
        quad(a, b, c, d, ca, cb, cc, cd);
        quad(d, c, b, a, cd, cc, cb, ca);
    }

    /** Параллелепипед, заданный в локальных координатах матрицы m. */
    public void box(Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2, int color) {
        box(m, x1, y1, z1, x2, y2, z2, color, false);
    }

    /** twoSided — грани в обе стороны (для конвейеров с отсечением, порядок обхода тогда не важен). */
    public void box(Matrix4f m, float x1, float y1, float z1, float x2, float y2, float z2, int color, boolean twoSided) {
        Vector3f[] v = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            v[i] = m.transformPosition(new Vector3f((i & 1) == 0 ? x1 : x2, (i & 2) == 0 ? y1 : y2, (i & 4) == 0 ? z1 : z2));
        }
        int top = color, side = Shade.mul(color, 0.82f), bottom = Shade.mul(color, 0.6f), side2 = Shade.mul(color, 0.72f);
        face(v[0], v[1], v[5], v[4], bottom, twoSided);
        face(v[2], v[6], v[7], v[3], top, twoSided);
        face(v[0], v[2], v[3], v[1], side, twoSided);
        face(v[4], v[5], v[7], v[6], side, twoSided);
        face(v[0], v[4], v[6], v[2], side2, twoSided);
        face(v[1], v[3], v[7], v[5], side2, twoSided);
    }

    private void face(Vector3f a, Vector3f b, Vector3f c, Vector3f d, int color, boolean twoSided) {
        if (twoSided) quad2(a, b, c, d, color, color, color, color);
        else quad(a, b, c, d, color);
    }

    /**
     * Светящийся шар без привязки к камере: три перпендикулярных диска с яркой серединой и прозрачным краем.
     * Для аддитивного конвейера (молния) — диски двусторонние.
     */
    public void orb(float x, float y, float z, float r, int color, int segments) {
        int edge = color & 0x00FFFFFF;
        Vector3f c = new Vector3f(x, y, z);
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 0; i < segments; i++) {
                double a1 = i * Math.PI * 2 / segments, a2 = (i + 1) * Math.PI * 2 / segments;
                Vector3f p1 = disc(axis, x, y, z, r, a1), p2 = disc(axis, x, y, z, r, a2);
                quad2(c, c, p1, p2, color, color, edge, edge);
            }
        }
    }

    /** Круглое свечение, повёрнутое к камере (left / up — оси экрана в мире). Двустороннее. */
    public void glow(float x, float y, float z, org.joml.Vector3fc left, org.joml.Vector3fc up, float r, int color, int segments) {
        int edge = color & 0x00FFFFFF;
        Vector3f c = new Vector3f(x, y, z);
        Vector3f prev = null;
        for (int i = 0; i <= segments; i++) {
            double a = i * Math.PI * 2 / segments;
            float cu = (float) Math.cos(a) * r, sv = (float) Math.sin(a) * r;
            Vector3f p = new Vector3f(x + left.x() * cu + up.x() * sv, y + left.y() * cu + up.y() * sv, z + left.z() * cu + up.z() * sv);
            if (prev != null) quad2(c, c, prev, p, color, color, edge, edge);
            prev = p;
        }
    }

    /** Отрезок-лента шириной w, повёрнутая к камере (dirToCam — направление на камеру). Цвета по концам. */
    public void beam(Vector3f a, Vector3f b, Vector3f toCam, float w, int ca, int cb) {
        Vector3f d = new Vector3f(b).sub(a);
        Vector3f side = d.cross(toCam, new Vector3f());
        if (side.lengthSquared() < 1e-10f) return;
        side.normalize(w * 0.5f);
        quad2(new Vector3f(a).sub(side), new Vector3f(a).add(side), new Vector3f(b).add(side), new Vector3f(b).sub(side), ca, ca, cb, cb);
    }

    private static Vector3f disc(int axis, float x, float y, float z, float r, double a) {
        float u = (float) Math.cos(a) * r, v = (float) Math.sin(a) * r;
        return switch (axis) {
            case 0 -> new Vector3f(x + u, y + v, z);
            case 1 -> new Vector3f(x + u, y, z + v);
            default -> new Vector3f(x, y + u, z + v);
        };
    }

    /** Сразу в буфер (рендер мира). */
    public void emit(PoseStack.Pose pose, VertexConsumer vc) {
        for (int i = 0; i < count; i++) {
            vc.addVertex(pose, pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]).setColor(col[i]);
        }
    }

    /** В очередь отрисовки сущностей; поза снимается с текущей вершины стека. */
    public void submit(SubmitNodeCollector collector, PoseStack ps, RenderType type) {
        if (count == 0) return;
        final float[] p = Arrays.copyOf(pos, count * 3);
        final int[] c = Arrays.copyOf(col, count);
        final int n = count;
        collector.submitCustomGeometry(ps, type, (pose, vc) -> {
            for (int i = 0; i < n; i++) vc.addVertex(pose, p[i * 3], p[i * 3 + 1], p[i * 3 + 2]).setColor(c[i]);
        });
    }
}
