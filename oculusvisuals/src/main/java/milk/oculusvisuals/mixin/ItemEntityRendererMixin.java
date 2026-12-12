package milk.oculusvisuals.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.util.ItemPhysicsState;
import milk.oculusvisuals.modules.world.ItemPhysicsModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** «Физика предметов»: на земле — без подпрыгивания и вращения, плоские предметы лежат плашмя. */
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin {
    @Unique private static ItemEntityRenderState oculusvisuals$current;

    @Unique
    private static boolean oculusvisuals$active(ItemEntityRenderState s) {
        return s instanceof ItemPhysicsState ps && ps.oculusvisuals$onGround() && ModuleRegistry.get(ItemPhysicsModule.class).isEnabled();
    }

    @Unique
    private static boolean oculusvisuals$flat(ItemEntityRenderState s) {
        return s.item.getModelBoundingBox().getZsize() < 0.13;
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V", at = @At("TAIL"))
    private void oculusvisuals$extract(ItemEntity entity, ItemEntityRenderState state, float partial, CallbackInfo ci) {
        if (state instanceof ItemPhysicsState ps) {
            ps.oculusvisuals$setOnGround(entity.onGround());
            ps.oculusvisuals$setYaw((float) Math.toRadians(Math.floorMod(entity.getId() * 2654435761L >>> 8, 360L)));
        }
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"))
    private void oculusvisuals$head(ItemEntityRenderState state, PoseStack ps, SubmitNodeCollector c, CameraRenderState cam, CallbackInfo ci) {
        oculusvisuals$current = state;
    }

    @ModifyArg(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V", ordinal = 0), index = 1)
    private float oculusvisuals$noBob(float y) {
        ItemEntityRenderState s = oculusvisuals$current;
        if (s == null || !oculusvisuals$active(s)) return y;
        if (oculusvisuals$flat(s)) return 0.035f;
        return y - (Mth.sin(s.ageInTicks / 10.0F + ((ItemEntityRenderState) s).bobOffset) * 0.1F + 0.1F);
    }

    @Redirect(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;getSpin(FF)F"))
    private float oculusvisuals$noSpin(float age, float bob) {
        ItemEntityRenderState s = oculusvisuals$current;
        if (s != null && oculusvisuals$active(s)) return ((ItemPhysicsState) s).oculusvisuals$yaw();
        return ItemEntity.getSpin(age, bob);
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;submitMultipleFromCount(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/ItemClusterRenderState;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/phys/AABB;)V"))
    private void oculusvisuals$layFlat(ItemEntityRenderState state, PoseStack ps, SubmitNodeCollector c, CameraRenderState cam, CallbackInfo ci) {
        if (oculusvisuals$active(state) && oculusvisuals$flat(state)) ps.rotate(Axis.XP.rotationDegrees(90));
    }
}
