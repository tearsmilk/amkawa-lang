package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.world.ChunkAnimatorModule;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** «Появление чанков»: сдвигает позицию отрисовки только что загруженных секций. require = 0 — с Sodium просто не применяется. */
@Mixin(LevelRenderer.class)
public abstract class ChunkAnimatorMixin {
    @Redirect(method = "extractSectionDrawGroups", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getRenderOrigin()Lnet/minecraft/core/BlockPos;"))
    private BlockPos oculusvisuals$animateOrigin(SectionRenderDispatcher.RenderSection section) {
        BlockPos origin = section.getRenderOrigin();
        return ChunkAnimatorModule.offset(origin, ((RenderSectionAccessor) (Object) section).oculusvisuals$uploadedTime(), Util.getMillis());
    }
}
