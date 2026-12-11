package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.other.AspectRatioModule;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final private CrossFrameResourcePool resourcePool;

    @Inject(method = "getProjectionMatrix", at = @At("RETURN"))
    private void oculusvisuals$aspect(float fov, CallbackInfoReturnable<Matrix4f> cir) {
        AspectRatioModule m = ModuleRegistry.get(AspectRatioModule.class);
        if (m.isEnabled()) m.apply(cir.getReturnValue());
    }

    /** Пост-эффекты мира (свечение, грейдинг, размытие движения) — сразу после контуров сущностей, до HUD. */
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;doEntityOutline()V", shift = At.Shift.AFTER))
    private void oculusvisuals$postFx(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        PostFx.renderAll(resourcePool);
    }
}
