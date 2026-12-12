package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.fx.WorldParams;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final private CrossFrameResourcePool resourcePool;

    /** Пост-эффекты мира (свечение, грейдинг, размытие движения) — сразу после контуров сущностей, до HUD. */
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;blitEntityOutline()V", shift = At.Shift.AFTER))
    private void oculusvisuals$postFx(CallbackInfo ci) {
        PostFx.renderAll(resourcePool);
    }

    /** Точная проекция мира (с покачиванием камеры и тошнотой) — по ней эффекты восстанавливают точки из глубины. */
    @ModifyArg(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private Matrix4f oculusvisuals$captureProjection(Matrix4f projection) {
        WorldParams.captureProjection(projection);
        return projection;
    }

    /**
     * {@code consistentDepthRequired = !appliedPostEffects.isEmpty()}: пока ванильных цепочек нет, рука рисуется
     * прямо в глубину мира (после её очистки). Нашим SSAO / отражениям / свету нужна целая глубина — притворяемся,
     * что список не пуст, и игра рисует руку в отдельную глубину, а потом вклеивает её поверх.
     */
    @ModifyExpressionValue(method = "renderLevel", require = 0, at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"))
    private boolean oculusvisuals$keepWorldDepth(boolean empty) {
        return empty && !PostFx.needsDepth();
    }
}
