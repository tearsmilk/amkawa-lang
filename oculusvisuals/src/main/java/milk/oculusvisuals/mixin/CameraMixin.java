package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.other.AspectRatioModule;
import milk.oculusvisuals.modules.self.ZoomModule;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Поле зрения и проекция мира в 26.x считаются в Camera (раньше — в GameRenderer):
 * приближение (Zoom) меняет FOV мира (руки считаются отдельно, calculateHudFov), «Растяжение» — ширину проекции.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$zoom(float partialTicks, CallbackInfoReturnable<Float> cir) {
        ZoomModule z = ZoomModule.get();
        float fov = cir.getReturnValueF();
        float zoomed = z.apply(fov);
        if (zoomed != fov) cir.setReturnValue(zoomed);
    }

    /** Растяжение картинки по горизонтали: шире «экран» проекции — уже картинка, как scale(1 / k, 1, 1) в 1.21.11. */
    @ModifyVariable(method = "setupPerspective", at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float oculusvisuals$aspect(float width) {
        AspectRatioModule m = ModuleRegistry.get(AspectRatioModule.class);
        return m != null && m.isEnabled() ? m.stretchWidth(width) : width;
    }
}
