package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.other.AspectRatioModule;
import milk.oculusvisuals.modules.self.ZoomModule;
import net.minecraft.client.Camera;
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

    /** Приближение (модуль Zoom): только поле зрения мира, руки не трогаем (для них useFovSetting = false). */
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$zoom(Camera camera, float partialTick, boolean useFovSetting, CallbackInfoReturnable<Float> cir) {
        if (!useFovSetting) return;
        ZoomModule z = ZoomModule.get();
        float fov = cir.getReturnValueF();
        float zoomed = z.apply(fov);
        if (zoomed != fov) cir.setReturnValue(zoomed);
    }
}
