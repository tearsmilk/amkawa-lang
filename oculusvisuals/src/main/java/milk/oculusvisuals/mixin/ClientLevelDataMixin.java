package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.world.TimeModule;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.ClientLevelData.class)
public abstract class ClientLevelDataMixin {
    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$dayTime(CallbackInfoReturnable<Long> cir) {
        TimeModule m = ModuleRegistry.get(TimeModule.class);
        if (m.isEnabled()) cir.setReturnValue(m.dayTime());
    }
}
