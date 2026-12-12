package milk.oculusvisuals.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import milk.oculusvisuals.modules.world.AmbientSeasonsModule;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * «Сезоны»: весной часть дубовых и берёзовых рощ цветёт вишней, в траве — цветы, летом — папоротники.
 * Подменяется только модель при сборке чанка; мир, коллизии и сервер не меняются.
 */
@Mixin(SectionCompiler.class)
public abstract class SeasonPlantsMixin {
    @WrapOperation(method = "compile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState oculusvisuals$seasonPlant(RenderSectionRegion region, BlockPos pos, Operation<BlockState> original) {
        return AmbientSeasonsModule.renderPlant(original.call(region, pos), pos);
    }
}
