package milk.oculusvisuals.core.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * Что игрок и так видит в ванили. Визуалы не должны выдавать то, что игра скрывает: невидимых (зелье, /effect),
 * наблюдателей. Иначе визуал превращается в чит (видно невидимых игроков).
 */
public final class Visibility {
    private Visibility() {}

    /** true — сущность скрыта от нашего игрока, и рисовать на ней / по ней ничего нельзя. */
    public static boolean hidden(Entity e) {
        if (e == null) return true;
        var self = Minecraft.getInstance().player;
        if (e == self) return false;
        if (e.isSpectator()) return true;
        // isInvisibleTo учитывает ванильное «видеть невидимых союзников» в команде и режим наблюдателя у нас
        return self == null ? e.isInvisible() : e.isInvisibleTo(self);
    }
}
