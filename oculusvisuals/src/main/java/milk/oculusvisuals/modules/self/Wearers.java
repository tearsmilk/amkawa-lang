package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.util.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Общие настройки «на кого надето»: себе, друзьям, всем игрокам. Только визуально и только у нас на клиенте. */
public final class Wearers {
    public final BooleanSetting self;
    public final BooleanSetting friends;
    public final BooleanSetting others;

    public Wearers(boolean friendsDefault) {
        self = new BooleanSetting("Себе", "Показывать на своём персонаже", true);
        friends = new BooleanSetting("Друзьям", "Показывать на друзьях", friendsDefault);
        others = new BooleanSetting("Всем игрокам", "Показывать на всех игроках (видно только вам)", false);
    }

    /** Добавляет настройки в модуль: {@code new Wearers(true).addTo(this::add)}. */
    public Wearers addTo(SettingsSink sink) {
        sink.add(self);
        sink.add(friends);
        sink.add(others);
        return this;
    }

    public boolean wears(Player p) {
        if (p == null || p.isSpectator()) return false;
        if (p == Minecraft.getInstance().player) return self.on();
        return others.on() || friends.on() && Friends.isFriend(p);
    }

    /** То же, но свой персонаж от первого лица не считается (для эффектов в мире, которые лезли бы в камеру). */
    public boolean wearsVisible(Player p) {
        if (p == Minecraft.getInstance().player && Minecraft.getInstance().options.getCameraType().isFirstPerson()) return false;
        return wears(p) && !milk.oculusvisuals.core.util.Visibility.bodyHidden(p) && p.isAlive();
    }

    @FunctionalInterface
    public interface SettingsSink {
        void add(milk.oculusvisuals.core.setting.Setting<?> s);
    }
}
