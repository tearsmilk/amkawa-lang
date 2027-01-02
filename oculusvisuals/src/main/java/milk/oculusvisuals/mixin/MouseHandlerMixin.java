package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.self.ZoomModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Приближение: колесо мыши меняет кратность, движение мыши замедляется. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (window != minecraft.getWindow().handle() || minecraft.gui.screen() != null) return;
        if (ZoomModule.get().onScroll(vertical)) ci.cancel();
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"))
    private void oculusvisuals$zoomSensitivity(double time, CallbackInfo ci) {
        double k = ZoomModule.get().mouseFactor();
        if (k != 1.0) {
            accumulatedDX *= k;
            accumulatedDY *= k;
        }
    }
}
