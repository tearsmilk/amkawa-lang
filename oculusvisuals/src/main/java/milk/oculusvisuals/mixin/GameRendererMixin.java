package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import milk.oculusvisuals.core.fx.PostFx;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final private CrossFrameResourcePool resourcePool;

    /** Пост-эффекты мира (свечение, грейдинг, размытие движения) — сразу после контуров сущностей, до HUD. */
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;blitEntityOutline()V", shift = At.Shift.AFTER))
    private void oculusvisuals$postFx(CallbackInfo ci) {
        PostFx.renderAll(resourcePool);
    }
}
