package milk.oculusvisuals.core.util;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * Движение игрока в осях его тела (сглаженное): вперёд / вправо / вверх в блоках в секунду и скорость поворота
 * корпуса в градусах в секунду. Плюс собственный шаг времени между кадрами — для пружинной физики косметики.
 */
public final class BodyMotion {
    public float forward, side, vertical, yawRate;
    private long lastNanos;

    /** Обновляет значения и возвращает шаг времени в секундах (0 при первом вызове или повторе в том же кадре). */
    public float update(Player p, float partial) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min((now - lastNanos) / 1.0e9f, 0.1f);
        lastNanos = now;
        double vx = (p.getX() - p.xo) * 20.0, vy = (p.getY() - p.yo) * 20.0, vz = (p.getZ() - p.zo) * 20.0;
        float yaw = (float) Math.toRadians(Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot));
        float sin = (float) Math.sin(yaw), cos = (float) Math.cos(yaw);
        float f = (float) (vx * -sin + vz * cos);
        float s = (float) (vx * -cos + vz * -sin);
        float yr = Mth.wrapDegrees(p.yBodyRot - p.yBodyRotO) * 20f;
        float k = 1f - (float) Math.exp(-10f * dt);
        if (dt == 0f && forward == 0f && side == 0f) k = 1f;
        forward += (clamp(f, 40f) - forward) * k;
        side += (clamp(s, 40f) - side) * k;
        vertical += (clamp((float) vy, 60f) - vertical) * k;
        yawRate += (clamp(yr, 900f) - yawRate) * k;
        return dt;
    }

    private static float clamp(float v, float lim) {
        return Float.isFinite(v) ? Math.max(-lim, Math.min(lim, v)) : 0f;
    }
}
