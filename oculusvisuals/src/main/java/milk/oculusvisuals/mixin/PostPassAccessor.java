package milk.oculusvisuals.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.client.renderer.PostPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(PostPass.class)
public interface PostPassAccessor {
    /** Блоки юниформов из JSON — HashMap, в который можно подменить буфер. */
    @Accessor("customUniforms")
    Map<String, GpuBuffer> oculusvisuals$customUniforms();
}
