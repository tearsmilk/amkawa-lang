package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.visual.HitboxesModule;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Ванильная табличка с ником (префикс команды / донат, ник, суффикс, очки под ником) и у игроков в инвизе —
 * как у обычного игрока, но только когда игрок в прямой видимости (за блоками ника нет). Правила команды
 * (nametagVisibility) ваниль проверяет дальше сама.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
    @Redirect(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isInvisibleTo(Lnet/minecraft/world/entity/player/Player;)Z"))
    private boolean oculusvisuals$invisibleName(LivingEntity entity, Player viewer) {
        boolean invisible = entity.isInvisibleTo(viewer);
        if (invisible && entity instanceof Player && !entity.isSpectator() && HitboxesModule.invisibleNames()
                && viewer.hasLineOfSight(entity)) return false;   // за блоками ника нет — никакой просветки
        return invisible;
    }
}
