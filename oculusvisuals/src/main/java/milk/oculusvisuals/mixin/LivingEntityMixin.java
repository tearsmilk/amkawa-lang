package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.util.Targets;
import milk.oculusvisuals.modules.other.HandTweaksModule;
import net.minecraft.client.Minecraft;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "getModifiedSwingDuration", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$swingSpeed(CallbackInfoReturnable<Integer> cir) {
        if ((Object) this != Minecraft.getInstance().player) return;
        HandTweaksModule m = ModuleRegistry.get(HandTweaksModule.class);
        if (m.isEnabled() && m.customSwing()) cir.setReturnValue(Math.max(1, m.swingDuration()));
    }

    @Inject(method = "handleEntityEvent", at = @At("HEAD"))
    private void oculusvisuals$entityEvent(byte id, CallbackInfo ci) {
        if (id == 35) ModuleRegistry.totemPop((LivingEntity) (Object) this);
        else if (id == 3) ModuleRegistry.entityDeath((LivingEntity) (Object) this);
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void oculusvisuals$damage(DamageSource source, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() != null && self.level().isClientSide()) ModuleRegistry.damage(self);
    }

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void oculusvisuals$jump(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() != null && self.level().isClientSide()) ModuleRegistry.jump(self);
    }
}
