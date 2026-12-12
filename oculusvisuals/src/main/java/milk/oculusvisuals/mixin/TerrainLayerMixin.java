package milk.oculusvisuals.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import milk.oculusvisuals.core.fx.TerrainFx;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/**
 * Ландшафт: непрозрачный слой и слой с вырезом рисуются своими конвейерами (снег, лужи, ветер),
 * если их не подменила сама игра (каркас F3, прозрачность OIT). С Sodium не применяется.
 */
@Mixin(ChunkSectionsToRender.class)
public abstract class TerrainLayerMixin {
    @ModifyArgs(method = "renderLayers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;render(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;Lcom/mojang/renderpearl/api/pipeline/IndexType;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V"))
    private void oculusvisuals$terrainPipeline(Args args) {
        if (args.get(4) != null || args.get(5) != null) return;
        ChunkSectionLayer layer = args.get(0);
        RenderPass pass = args.get(1);
        RenderPipeline single = TerrainFx.override(layer, pass, false);
        if (single == null) return;
        args.set(4, single);
        args.set(5, TerrainFx.override(layer, pass, true));
    }
}
