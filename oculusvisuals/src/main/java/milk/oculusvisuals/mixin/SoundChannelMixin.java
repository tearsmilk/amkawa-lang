package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.audio.Channel;
import milk.oculusvisuals.modules.world.RtxSoundsModule;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** «Звук RTX»: в момент запуска источника OpenAL вешаем на него фильтр приглушения и посыл в реверберацию (поток звука). */
@Mixin(Channel.class)
public abstract class SoundChannelMixin {
    @Shadow @Final private int source;

    @Inject(method = "play", at = @At("HEAD"))
    private void oculusvisuals$applyEfx(CallbackInfo ci) {
        RtxSoundsModule.onChannelPlay(source);
    }
}
