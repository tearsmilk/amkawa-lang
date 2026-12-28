package milk.oculusvisuals.mixin;

import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Шапка и подвал таба — по ним модуль HolyWorld узнаёт, на каком сервере игрок. */
@Mixin(PlayerTabOverlay.class)
public interface PlayerTabOverlayAccessor {
    @Accessor("header")
    Component oculusvisuals$header();

    @Accessor("footer")
    Component oculusvisuals$footer();
}
