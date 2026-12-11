package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.fx.WorldFx;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Атрибуты окружения камеры: «Цвет мира» и «Ночное небо» подкрашивают небо, туман, облака и звёзды. */
@Mixin(EnvironmentAttributeProbe.class)
public abstract class EnvironmentAttributeProbeMixin {
    @Inject(method = "getValue", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$value(EnvironmentAttribute<?> attribute, float partial, CallbackInfoReturnable<Object> cir) {
        Object value = cir.getReturnValue();
        Object out = WorldFx.attribute(attribute, value);
        if (out != value) cir.setReturnValue(out);
    }
}
