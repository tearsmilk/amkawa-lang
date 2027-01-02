package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.WeatherModule;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Брызги и звук дождя (в 26.x — ClientLevel.tickWeatherEffects): глушим только по явной настройке «Погоды». */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "tickWeatherEffects", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$hideSplashes(CallbackInfo ci) {
        if (WeatherModule.hidesVanilla()) ci.cancel();
    }
}
