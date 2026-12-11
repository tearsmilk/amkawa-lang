package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.RainModule;
import milk.oculusvisuals.modules.world.SnowModule;
import milk.oculusvisuals.modules.world.WeatherModule;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.WeatherRenderState;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Прячет ванильные полосы дождя / снега когда их заменяют свои частицы. */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$hide(MultiBufferSource buffers, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
        if (WeatherModule.hidesVanilla()) { ci.cancel(); return; }
        // свой снег / дождь заменяют только свой вид осадков: в тёплом биоме под «Снегопадом» дождь остаётся
        if (SnowModule.replacesVanilla()) state.snowColumns.clear();
        if (RainModule.replacesVanilla()) state.rainColumns.clear();
    }

    @Inject(method = "tickRainParticles", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$hideSplashes(ClientLevel level, Camera camera, int ticks, ParticleStatus status, int radius, CallbackInfo ci) {
        // звук и брызги дождя оставляем под своими частицами; глушим только по явной настройке «Погоды»
        if (WeatherModule.hidesVanilla()) ci.cancel();
    }
}
