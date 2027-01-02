package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.RtxSoundsModule;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** «Звук RTX»: перед запуском звука трассируем путь от источника до ушей (клиентский поток). */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Inject(method = "play", at = @At("HEAD"))
    private void oculusvisuals$traceSound(SoundInstance instance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        RtxSoundsModule.onSound(instance);
    }
}
