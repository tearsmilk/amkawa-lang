package milk.oculusvisuals.core.util;

import milk.oculusvisuals.core.net.FeatureControl;
import milk.oculusvisuals.core.net.Features;
import milk.oculusvisuals.core.setting.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * Кого визуалам можно показывать. Наблюдателей не показываем никогда (обычно это модераторы, игра их не рисует).
 * Невидимых (зелье, /effect) — по настройке «Показывать невидимых» (по умолчанию да, как до 1.1.3: на HolyWorld
 * это не запрещено, и ванильный F3+B тоже рисует их хитбоксы). Выключена — невидимые скрыты от всех визуалов.
 */
public final class Visibility {
    private Visibility() {}

    /** Общая настройка; показана в модулях «Видимость» (Клиент) и «Хитбоксы» — это один и тот же объект. */
    public static final BooleanSetting SHOW_INVISIBLE = new BooleanSetting("Показывать невидимых",
            "Хитбоксы, цели, следы, числа урона и прочие визуалы работают и на игроках в инвизе (наблюдатели скрыты всегда)", true)
            .<BooleanSetting>feature(Features.SHOW_INVISIBLE)
            .onChange(on -> { if (on) FeatureControl.get().noteUsed(Features.SHOW_INVISIBLE); });

    /** Показывать ли невидимых: настройка включена и сервер её не запретил (Feature Control: show_invisible). */
    public static boolean showInvisible() { return SHOW_INVISIBLE.on() && !SHOW_INVISIBLE.isBlocked(); }

    /** true — сущность скрыта от визуалов: наблюдатель или (если невидимых показывать нельзя) невидимка. */
    public static boolean hidden(Entity e) {
        if (e == null) return true;
        var self = Minecraft.getInstance().player;
        if (e == self) return false;
        if (e.isSpectator()) return true;
        return !showInvisible() && invisible(e);
    }

    /** Невидима ли сущность для нашего игрока (isInvisibleTo учитывает «видеть невидимых союзников» в команде). */
    public static boolean invisible(Entity e) {
        if (e == null) return false;
        var self = Minecraft.getInstance().player;
        if (e == self) return false;
        return self == null ? e.isInvisible() : e.isInvisibleTo(self);
    }

    /**
     * Тело сущности игра не рисует: косметику, которая крепится к модели (крылья, шляпы, призраки, элитры), на нём
     * не рисуем даже при «Показывать невидимых» — иначе она висит в воздухе. Так было и до 1.1.3.
     */
    public static boolean bodyHidden(Entity e) { return hidden(e) || invisible(e); }
}
