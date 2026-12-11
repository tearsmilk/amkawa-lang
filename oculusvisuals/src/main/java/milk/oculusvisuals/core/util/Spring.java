package milk.oculusvisuals.core.util;

/**
 * Затухающая пружина (масса 1): x'' = k·(цель − x) − d·x'. Шаг полу-неявным Эйлером с подшагами, чтобы
 * не разносило при просадке FPS. Используется для хвостов, плаща, шапки.
 */
public final class Spring {
    private static final float MAX_STEP = 1f / 120f;
    public float value;
    public float velocity;

    public Spring() {}
    public Spring(float value) { this.value = value; }

    public float step(float target, float stiffness, float damping, float dt) {
        if (!(dt > 0)) return value;
        dt = Math.min(dt, 0.1f);
        int n = Math.max(1, (int) Math.ceil(dt / MAX_STEP));
        float h = dt / n;
        for (int i = 0; i < n; i++) {
            float a = stiffness * (target - value) - damping * velocity;
            velocity += a * h;
            value += velocity * h;
        }
        if (!Float.isFinite(value) || !Float.isFinite(velocity)) { value = target; velocity = 0; }
        return value;
    }

    public void snap(float v) { value = v; velocity = 0; }

    /** Критическое затухание для жёсткости k: без перелёта. */
    public static float criticalDamping(float stiffness) { return 2f * (float) Math.sqrt(Math.max(0f, stiffness)); }

    /** Плавное приближение к цели (экспоненциальное), не зависящее от FPS. speed — 1/сек. */
    public static float approach(float current, float target, float speed, float dt) {
        return current + (target - current) * (1f - (float) Math.exp(-speed * Math.max(0f, dt)));
    }
}
