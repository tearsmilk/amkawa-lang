package milk.oculusvisuals.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import milk.oculusvisuals.modules.world.AmbientSeasonsModule;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** «Сезоны»: перекраска листвы и травы — поверх биомного цвета смешиваем цвет сезона. */
@Mixin(BlockColors.class)
public abstract class SeasonTintMixin {
    @ModifyReturnValue(method = "getTintSources", at = @At("RETURN"))
    private List<BlockTintSource> oculusvisuals$seasonTint(List<BlockTintSource> sources, BlockState state) {
        return AmbientSeasonsModule.tintSources(state, sources);
    }
}
