package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.other.HandTweaksModule;
import milk.oculusvisuals.modules.self.SwingAnimationModule;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class ItemInHandRendererMixin {
    @Inject(method = "submitArmWithItem", at = @At("HEAD"))
    private void oculusvisuals$handTweaks(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState state, float partialTick, float pitch,
                                       InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress,
                                       PoseStack poseStack, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        HandTweaksModule m = ModuleRegistry.get(HandTweaksModule.class);
        if (m.isEnabled()) m.transform(poseStack, hand, swingProgress);
        ModuleRegistry.get(SwingAnimationModule.class).setCurrent(stack);
    }

    /** Своя анимация взмаха (модуль SwingAnimation) вместо ванильной. */
    @Inject(method = "swingArm", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$swing(float progress, PoseStack poseStack, int side, HumanoidArm arm, CallbackInfo ci) {
        SwingAnimationModule m = ModuleRegistry.get(SwingAnimationModule.class);
        if (m.isEnabled() && m.apply(poseStack, progress, side)) ci.cancel();
    }
}
