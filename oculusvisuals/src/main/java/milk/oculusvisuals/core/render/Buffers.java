package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Замена MultiBufferSource для эффектов мира: модули пишут вершины (уже умноженные на свою матрицу) в запись по типу
 * отрисовки, а {@link #submit(SubmitNodeCollector)} отдаёт каждую запись игре через submitCustomGeometry.
 */
public final class Buffers {
    private final Map<RenderType, Recorder> recorders = new LinkedHashMap<>();

    public VertexConsumer getBuffer(RenderType type) {
        return recorders.computeIfAbsent(type, t -> new Recorder());
    }

    /** Отправить всё записанное и очистить записи. */
    public void submit(SubmitNodeCollector collector) {
        PoseStack identity = new PoseStack();
        for (Map.Entry<RenderType, Recorder> e : recorders.entrySet()) {
            Recorder r = e.getValue();
            if (r.count == 0) continue;
            Recorder copy = r.copy();
            collector.submitCustomGeometry(identity, e.getKey(), (pose, vc) -> copy.replay(vc));
        }
        recorders.clear();
    }

    /** Запись вершин: на вершину — позиция, цвет, UV, overlay, свет, нормаль, толщина линии и маска заданных полей. */
    static final class Recorder implements VertexConsumer {
        private static final int COLOR = 1, UV = 2, UV1 = 4, UV2 = 8, NORMAL = 16, WIDTH = 32, UV3 = 64;
        private static final int F = 11;   // float на вершину: xyz, uv, normal, width, uv3
        private float[] f = new float[F * 64];
        private int[] i = new int[4 * 64];  // цвет, uv1, uv2, маска
        int count;

        private int cur() { return count - 1; }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            if (count * F >= f.length) {
                f = Arrays.copyOf(f, f.length * 2);
                i = Arrays.copyOf(i, i.length * 2);
            }
            int k = count++;
            f[k * F] = x; f[k * F + 1] = y; f[k * F + 2] = z;
            i[k * 4 + 3] = 0;
            return this;
        }

        private void mark(int bit) { if (count > 0) i[cur() * 4 + 3] |= bit; }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor((a & 0xFF) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | (b & 0xFF));
        }

        @Override
        public VertexConsumer setColor(int color) {
            if (count == 0) return this;
            i[cur() * 4] = color; mark(COLOR);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            if (count == 0) return this;
            f[cur() * F + 3] = u; f[cur() * F + 4] = v; mark(UV);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            if (count == 0) return this;
            i[cur() * 4 + 1] = (u & 0xFFFF) | (v << 16); mark(UV1);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            if (count == 0) return this;
            i[cur() * 4 + 2] = (u & 0xFFFF) | (v << 16); mark(UV2);
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            if (count == 0) return this;
            f[cur() * F + 9] = u; f[cur() * F + 10] = v; mark(UV3);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            if (count == 0) return this;
            f[cur() * F + 5] = x; f[cur() * F + 6] = y; f[cur() * F + 7] = z; mark(NORMAL);
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            if (count == 0) return this;
            f[cur() * F + 8] = width; mark(WIDTH);
            return this;
        }

        Recorder copy() {
            Recorder r = new Recorder();
            r.f = Arrays.copyOf(f, count * F);
            r.i = Arrays.copyOf(i, count * 4);
            r.count = count;
            return r;
        }

        void replay(VertexConsumer vc) {
            for (int k = 0; k < count; k++) {
                int o = k * F, m = i[k * 4 + 3];
                vc.addVertex(f[o], f[o + 1], f[o + 2]);
                if ((m & COLOR) != 0) vc.setColor(i[k * 4]);
                if ((m & UV) != 0) vc.setUv(f[o + 3], f[o + 4]);
                if ((m & UV1) != 0) vc.setUv1(i[k * 4 + 1] & 0xFFFF, i[k * 4 + 1] >>> 16);
                if ((m & UV2) != 0) vc.setUv2(i[k * 4 + 2] & 0xFFFF, i[k * 4 + 2] >>> 16);
                if ((m & UV3) != 0) vc.setUv3(f[o + 9], f[o + 10]);
                if ((m & NORMAL) != 0) vc.setNormal(f[o + 5], f[o + 6], f[o + 7]);
                if ((m & WIDTH) != 0) vc.setLineWidth(f[o + 8]);
            }
        }
    }
}
