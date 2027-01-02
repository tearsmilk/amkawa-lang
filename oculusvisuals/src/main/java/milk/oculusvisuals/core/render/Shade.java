package milk.oculusvisuals.core.render;

import milk.oculusvisuals.core.util.ColorUtil;

/** Простое затенение для «самодельной» геометрии без освещения: множитель от света мира и от нормали. */
public final class Shade {
    private Shade() {}

    /** Умножает RGB на коэффициент, альфа не меняется. */
    public static int mul(int c, float k) {
        if (k >= 0.999f && k <= 1.001f) return c;
        k = Math.max(0f, k);
        return ColorUtil.argb(ColorUtil.alpha(c),
                Math.min(255, Math.round(ColorUtil.red(c) * k)),
                Math.min(255, Math.round(ColorUtil.green(c) * k)),
                Math.min(255, Math.round(ColorUtil.blue(c) * k)));
    }

    /** Яркость 0.25..1 по упакованному свету (блок << 4 | небо << 20) и затемнению неба в мире. */
    public static float light(int packed, int skyDarken) {
        int block = (packed >> 4) & 0xF, sky = (packed >> 20) & 0xF;
        int level = Math.max(block, Math.max(0, sky - skyDarken));
        return 0.25f + 0.75f * level / 15f;
    }

    /** Ламбертово затенение: направление «света» сверху-сбоку, ny/nx/nz — нормаль (не обязательно единичная). */
    public static float lambert(float nx, float ny, float nz) {
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-6f) return 1f;
        float d = (nx * 0.32f + ny * 0.9f + nz * 0.28f) / len;
        return 0.62f + 0.38f * Math.max(-0.4f, d);
    }
}
