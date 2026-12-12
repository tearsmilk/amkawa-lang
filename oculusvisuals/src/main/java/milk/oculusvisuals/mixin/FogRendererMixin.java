package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.world.FogModule;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.fog.FogData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void oculusvisuals$fogColor(Camera camera, int renderDistance, DeltaTracker delta, float darkness, ClientLevel level, CallbackInfoReturnable<FogData> cir) {
        FogModule m = ModuleRegistry.get(FogModule.class);
        FogData fog = cir.getReturnValue();
        if (m.isEnabled() && fog != null) m.applyColor(fog.color);
    }
}
