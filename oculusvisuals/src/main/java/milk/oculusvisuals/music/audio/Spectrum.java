package milk.oculusvisuals.music.audio;

/** Последние сэмплы (моно) → полосы частот для визуализатора. Пишет аудиопоток, читает рендер — под замком, без аллокаций. */
public final class Spectrum {
    private static final int N = 1024;
    private final float[] ring = new float[N];
    private int head;
    private final float[] re = new float[N], im = new float[N];
    private volatile long lastWrite;

    synchronized void push(short[] pcm, int len, int channels) {
        for (int i = 0; i + channels - 1 < len; i += channels) {
            float s = 0;
            for (int c = 0; c < channels; c++) s += pcm[i + c];
            ring[head] = s / (channels * 32768f);
            head = (head + 1) & (N - 1);
        }
        lastWrite = System.nanoTime();
    }

    /** Есть ли свежие аудиоданные (звук идёт через встроенный движок). */
    public boolean live() { return System.nanoTime() - lastWrite < 250_000_000L; }

    /** Амплитуды bands логарифмических полос в 0..1. */
    public synchronized void bands(float[] out) {
        if (!live()) { java.util.Arrays.fill(out, 0); return; }
        for (int i = 0; i < N; i++) {
            float w = 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * i / (N - 1));   // окно Ханна
            re[i] = ring[(head + i) & (N - 1)] * w;
            im[i] = 0;
        }
        fft(re, im);
        int bands = out.length;
        double lo = 2, hi = N / 2.0;
        for (int b = 0; b < bands; b++) {
            int from = (int) (lo * Math.pow(hi / lo, b / (double) bands));
            int to = Math.max(from + 1, (int) (lo * Math.pow(hi / lo, (b + 1) / (double) bands)));
            float m = 0;
            for (int k = from; k < to && k < N / 2; k++) m = Math.max(m, (float) Math.hypot(re[k], im[k]));
            out[b] = Math.min(1f, (float) (Math.log10(1 + m * 2.2) / 1.6));
        }
    }

    private static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wr = (float) Math.cos(ang), wi = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = a + len / 2;
                    float xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
                    re[b] = re[a] - xr; im[b] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    float t = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = t;
                }
            }
        }
    }
}
