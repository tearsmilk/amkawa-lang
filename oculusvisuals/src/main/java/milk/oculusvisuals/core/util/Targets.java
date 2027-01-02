package milk.oculusvisuals.core.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Текущая цель: последняя атакованная сущность, пока она жива и рядом; иначе — сущность под прицелом. */
public final class Targets {
    private static LivingEntity last;
    private static long lastAttackAt;
    private static LivingEntity lastKilled;
    private static long lastKillAt;
    /** Кого и когда бил свой игрок — для эффектов «только свои удары». */
    private static final java.util.Map<Integer, Long> HITS = new java.util.HashMap<>();

    private Targets() {}

    public static void onAttack(Entity e) {
        if (HITS.size() > 128) HITS.values().removeIf(t -> System.currentTimeMillis() - t > 10_000);
        HITS.put(e.getId(), System.currentTimeMillis());
        if (e instanceof LivingEntity le && e != Minecraft.getInstance().player) {
            last = le;
            lastAttackAt = System.currentTimeMillis();
        }
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (last != null) {
            if (!last.isAlive() || last.isRemoved()) {
                if (last.getHealth() <= 0 || last.isDeadOrDying()) { lastKilled = last; lastKillAt = System.currentTimeMillis(); }
                last = null;
            } else if (mc.player == null || mc.player.distanceTo(last) > 32 || System.currentTimeMillis() - lastAttackAt > 6000) {
                last = null;
            }
        }
    }

    /** Цель для HUD/рендера или null. */
    public static LivingEntity current() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        if (last != null && last.isAlive() && !Visibility.hidden(last)) return last;
        if (mc.crosshairPickEntity instanceof LivingEntity le && le != mc.player && le.isAlive() && !Visibility.hidden(le)) return le;
        return null;
    }

    public static LivingEntity lastAttacked() { return last; }
    public static long lastAttackAt() { return lastAttackAt; }

    /** Убитая цель за последние ms миллисекунд. */
    public static LivingEntity recentKill(long ms) {
        return lastKilled != null && System.currentTimeMillis() - lastKillAt < ms ? lastKilled : null;
    }

    public static void consumeKill() { lastKilled = null; }

    /** Бил ли свой игрок эту сущность за последние ms миллисекунд. */
    public static boolean hitRecently(int entityId, long ms) {
        Long t = HITS.get(entityId);
        return t != null && System.currentTimeMillis() - t < ms;
    }

    public static boolean isPlayer(Entity e) { return e instanceof Player; }

    public static void reset() { last = null; lastKilled = null; HITS.clear(); }
}
