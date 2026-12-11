package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.other.AspectRatioModule;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "getProjectionMatrix", at = @At("RETURN"))
    private void oculusvisuals$aspect(float fov, CallbackInfoReturnable<Matrix4f> cir) {
        AspectRatioModule m = ModuleRegistry.get(AspectRatioModule.class);
        if (m.isEnabled()) m.apply(cir.getReturnValue());
    }
}
