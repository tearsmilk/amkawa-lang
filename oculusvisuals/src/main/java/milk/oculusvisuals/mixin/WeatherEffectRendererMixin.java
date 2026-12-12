package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.RainModule;
import milk.oculusvisuals.modules.world.SnowModule;
import milk.oculusvisuals.modules.world.WeatherModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Прячет ванильные полосы дождя / снега когда их заменяют свои частицы. В 26.x колонны осадков собираются в
 * extractRenderState, поэтому чистим списки сразу после сборки — рисовать будет нечего.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void oculusvisuals$hide(ClientLevel level, float partial, Vec3 camera, WeatherRenderState state, CallbackInfo ci) {
        if (WeatherModule.hidesVanilla()) {
            state.rainColumns.clear();
            state.snowColumns.clear();
            return;
        }
        // свой снег / дождь заменяют только свой вид осадков: в тёплом биоме под «Снегопадом» дождь остаётся
        if (SnowModule.replacesVanilla()) state.snowColumns.clear();
        if (RainModule.replacesVanilla()) state.rainColumns.clear();
    }
}
