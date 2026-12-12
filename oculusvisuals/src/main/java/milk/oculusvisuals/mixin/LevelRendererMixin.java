package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.fx.TerrainFx;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** До построения графа кадра (ни один проход рендера ещё не открыт) обновляем блок униформ ландшафта. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void oculusvisuals$terrainParams(CallbackInfo ci) {
        TerrainFx.beforeLevel();
    }
}
