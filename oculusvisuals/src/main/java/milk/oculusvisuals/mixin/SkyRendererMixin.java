package milk.oculusvisuals.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import milk.oculusvisuals.modules.world.SkyShaderModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Шейдерное небо: рисуем свой фон в проходе неба и пропускаем ванильное. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void oculusvisuals$shaderSky(GpuBufferSlice skyFog, SkyRenderState state, CallbackInfo ci) {
        if (SkyShaderModule.draw(Minecraft.getInstance().gameRenderer.mainRenderTarget(), state)) ci.cancel();
    }
}
