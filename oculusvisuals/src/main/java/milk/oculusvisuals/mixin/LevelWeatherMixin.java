package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.WeatherModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** «Погода»: сила дождя и грозы только в клиентском мире (серверный мир одиночной игры не трогаем). */
@Mixin(Level.class)
public abstract class LevelWeatherMixin {
    @Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$rain(float partial, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel && WeatherModule.overrides()) cir.setReturnValue(WeatherModule.rain(partial));
    }

    @Inject(method = "getThunderLevel", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$thunder(float partial, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel && WeatherModule.overrides()) cir.setReturnValue(WeatherModule.thunder(partial));
    }
}
