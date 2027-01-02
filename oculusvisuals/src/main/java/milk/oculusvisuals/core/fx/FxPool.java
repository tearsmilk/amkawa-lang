package milk.oculusvisuals.core.fx;

/**
 * Пул частиц без аллокаций: структура массивов фиксированной ёмкости.
 * Удаление — перестановкой последнего элемента на место удалённого, поэтому при обходе
 * с удалением идём с конца ({@code for (int i = n - 1; i >= 0; i--)}).
 * Используется только из клиентского потока (тик и отрисовка в одном потоке).
 */
public final class FxPool {
    public final int capacity;
    public final double[] x, y, z, px, py, pz;
    public final float[] vx, vy, vz;
    public final float[] age, life, size, seed, rot, rotSpeed, extra;
    public final int[] color, state;
    private int count;

    public FxPool(int capacity) {
        this.capacity = capacity;
        x = new double[capacity]; y = new double[capacity]; z = new double[capacity];
        px = new double[capacity]; py = new double[capacity]; pz = new double[capacity];
        vx = new float[capacity]; vy = new float[capacity]; vz = new float[capacity];
        age = new float[capacity]; life = new float[capacity]; size = new float[capacity];
        seed = new float[capacity]; rot = new float[capacity]; rotSpeed = new float[capacity];
        extra = new float[capacity];
        color = new int[capacity]; state = new int[capacity];
    }

    public int count() { return count; }
    public boolean full() { return count >= capacity; }
    public void clear() { count = 0; }

    /** Новая частица в точке; возвращает индекс или -1, если пул полон. */
    public int spawn(double sx, double sy, double sz, float life) {
        if (count >= capacity) return -1;
        int i = count++;
        x[i] = px[i] = sx; y[i] = py[i] = sy; z[i] = pz[i] = sz;
        vx[i] = vy[i] = vz[i] = 0;
        age[i] = 0; this.life[i] = Math.max(1, life);
        size[i] = 1; seed[i] = 0; rot[i] = 0; rotSpeed[i] = 0; extra[i] = 0;
        color[i] = 0xFFFFFFFF; state[i] = 0;
        return i;
    }

    /** Запоминает прошлую позицию (для интерполяции) и делает шаг скорости. */
    public void step(int i) {
        px[i] = x[i]; py[i] = y[i]; pz[i] = z[i];
        x[i] += vx[i]; y[i] += vy[i]; z[i] += vz[i];
        rot[i] += rotSpeed[i];
    }

    public double ix(int i, float pt) { return px[i] + (x[i] - px[i]) * pt; }
    public double iy(int i, float pt) { return py[i] + (y[i] - py[i]) * pt; }
    public double iz(int i, float pt) { return pz[i] + (z[i] - pz[i]) * pt; }

    /** Доля прожитой жизни 0..1 с учётом доли тика. */
    public float t(int i, float pt) { return Math.min(1f, (age[i] + pt) / life[i]); }

    public void remove(int i) {
        int last = --count;
        if (i == last) return;
        x[i] = x[last]; y[i] = y[last]; z[i] = z[last];
        px[i] = px[last]; py[i] = py[last]; pz[i] = pz[last];
        vx[i] = vx[last]; vy[i] = vy[last]; vz[i] = vz[last];
        age[i] = age[last]; life[i] = life[last]; size[i] = size[last]; seed[i] = seed[last];
        rot[i] = rot[last]; rotSpeed[i] = rotSpeed[last]; extra[i] = extra[last];
        color[i] = color[last]; state[i] = state[last];
    }
}
