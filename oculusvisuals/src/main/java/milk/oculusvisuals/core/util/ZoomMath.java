package milk.oculusvisuals.core.util;

/** Математика плавного приближения: интерполяция в логарифме кратности (равномерно на глаз) и шаг колеса. */
public final class ZoomMath {
    public static final float MIN = 1.1f, MAX = 50f;

    private ZoomMath() {}

    /** Сдвигает текущую кратность к цели; speed — 1/сек, dt — секунды. Возвращает ровно 1, когда почти не приближено. */
    public static float step(float current, float target, float speed, float dt) {
        double from = Math.log(Math.max(1f, current)), to = Math.log(Math.max(1f, target));
        float next = (float) Math.exp(from + (to - from) * (1 - Math.exp(-Math.max(0f, dt) * speed)));
        return Math.abs(next - 1f) < 0.002f ? 1f : next;
    }

    /** Колесо: каждый щелчок умножает или делит кратность на 1.25. */
    public static float scroll(float level, double wheel) {
        if (wheel == 0) return level;
        float next = (float) (level * Math.pow(1.25, Math.signum(wheel)));
        return Math.max(MIN, Math.min(MAX, next));
    }

    /** Поле зрения с учётом кратности. */
    public static float fov(float fov, float factor) { return factor <= 1f ? fov : fov / factor; }

    /** Множитель чувствительности мыши при приближении (как у подзорной трубы — медленнее с ростом кратности). */
    public static double sensitivity(float factor) { return factor <= 1f ? 1.0 : 1.0 / Math.pow(factor, 0.85); }
}
