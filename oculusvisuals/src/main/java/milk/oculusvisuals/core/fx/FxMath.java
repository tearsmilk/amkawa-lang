package milk.oculusvisuals.core.fx;

/** Чистая математика эффектов мира (без классов Minecraft — покрыта тестами). */
public final class FxMath {
    private FxMath() {}

    public static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    public static float smoothstep(float a, float b, float v) {
        float t = clamp01((v - a) / (b - a));
        return t * t * (3 - 2 * t);
    }

    /** Плавное появление в начале жизни и угасание в конце: доли fadeIn и fadeOut от 0..1. */
    public static float fadeInOut(float t, float fadeIn, float fadeOut) {
        float a = fadeIn <= 0 ? 1 : clamp01(t / fadeIn);
        float b = fadeOut <= 0 ? 1 : clamp01((1 - t) / fadeOut);
        return Math.min(a, b);
    }

    public static float outCubic(float t) {
        float u = 1 - clamp01(t);
        return 1 - u * u * u;
    }

    public static float outBack(float t) {
        t = clamp01(t);
        float c1 = 1.70158f, c3 = c1 + 1, u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    public static float outBounce(float t) {
        t = clamp01(t);
        float n = 7.5625f, d = 2.75f;
        if (t < 1 / d) return n * t * t;
        if (t < 2 / d) { t -= 1.5f / d; return n * t * t + 0.75f; }
        if (t < 2.5f / d) { t -= 2.25f / d; return n * t * t + 0.9375f; }
        t -= 2.625f / d;
        return n * t * t + 0.984375f;
    }

    /** Кривая по имени (как в настройках). */
    public static float ease(String name, float t) {
        return switch (name) {
            case "Пружина" -> outBack(t);
            case "Отскок" -> outBounce(t);
            default -> outCubic(t);
        };
    }

    /** Детерминированный шум 0..1 по целому — для «звёзд» и раскладки, не меняющейся от кадра к кадру. */
    public static float hash01(int n) {
        n = (n << 13) ^ n;
        n = n * (n * n * 15731 + 789221) + 1376312589;
        return (n & 0x7fffffff) / (float) 0x7fffffff;
    }

    /**
     * Сдвиг секции чанка при появлении: сколько блоков ей осталось проехать.
     * elapsedMs — сколько прошло с первой загрузки, durationMs — длительность, distance — путь.
     */
    public static int chunkTravel(long elapsedMs, long durationMs, float distance, String easing) {
        if (durationMs <= 0 || elapsedMs < 0 || elapsedMs >= durationMs) return 0;
        float t = elapsedMs / (float) durationMs;
        return Math.round((1 - ease(easing, t)) * distance);
    }

    /**
     * Пресеты цветокоррекции: экспозиция, контраст, насыщенность, температура (−1 холод … +1 тепло),
     * оттенок (−1 зелёный … +1 пурпурный), виньетка, подъём теней.
     */
    public static float[] gradePreset(String name) {
        return switch (name) {
            case "Весна" -> new float[]{1.04f, 1.03f, 1.12f, 0.05f, 0.10f, 0.20f, 0.02f};
            case "Лето" -> new float[]{1.06f, 1.08f, 1.18f, 0.22f, -0.02f, 0.22f, 0.00f};
            case "Осень" -> new float[]{1.00f, 1.10f, 0.95f, 0.38f, 0.05f, 0.32f, 0.03f};
            case "Зима" -> new float[]{1.05f, 0.96f, 0.78f, -0.35f, 0.02f, 0.25f, 0.05f};
            case "Закат" -> new float[]{1.02f, 1.12f, 1.10f, 0.45f, 0.18f, 0.38f, 0.02f};
            case "Нуар" -> new float[]{1.00f, 1.25f, 0.00f, 0.00f, 0.00f, 0.50f, 0.00f};
            case "Кино" -> new float[]{0.98f, 1.15f, 0.90f, 0.10f, -0.05f, 0.40f, 0.04f};
            default -> new float[]{1.00f, 1.00f, 1.00f, 0.00f, 0.00f, 0.00f, 0.00f};
        };
    }

    /** Цветокоррекция одного пикселя — та же формула, что в шейдере ov_grade (для теста и превью). */
    public static float[] grade(float r, float g, float b, float[] p) {
        float[] c = {r * p[0], g * p[0], b * p[0]};
        // температура и оттенок — сдвиг каналов
        c[0] += p[3] * 0.08f + p[4] * 0.04f;
        c[1] -= p[4] * 0.06f;
        c[2] -= p[3] * 0.08f - p[4] * 0.04f;
        for (int i = 0; i < 3; i++) c[i] = (c[i] - 0.5f) * p[1] + 0.5f;
        float l = c[0] * 0.2126f + c[1] * 0.7152f + c[2] * 0.0722f;
        for (int i = 0; i < 3; i++) c[i] = clamp01(l + (c[i] - l) * p[2]);
        for (int i = 0; i < 3; i++) c[i] = clamp01(c[i] + p[6] * (1 - c[i]) * (1 - c[i]));
        return c;
    }
}
