package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.modules.world.TimeModule;
import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Время суток только на клиенте (модуль «Время»). В 26.x время мира — это часы (WorldClock), небо и свет считаются от
 * их тиков; подменяем время внутри суток, номер дня оставляем (фазы луны не прыгают).
 */
@Mixin(ClientClockManager.ClientClockInstance.class)
public abstract class ClientClockMixin {
    @Inject(method = "totalTicks", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$dayTime(CallbackInfoReturnable<Long> cir) {
        TimeModule m = ModuleRegistry.get(TimeModule.class);
        if (m == null || !m.isEnabled()) return;
        long real = cir.getReturnValueJ();
        cir.setReturnValue(Math.floorDiv(real, 24000L) * 24000L + m.dayTime());
    }

    @Inject(method = "partialTick", at = @At("RETURN"), cancellable = true)
    private void oculusvisuals$partial(CallbackInfoReturnable<Float> cir) {
        TimeModule m = ModuleRegistry.get(TimeModule.class);
        if (m != null && m.isEnabled()) cir.setReturnValue(0f);
    }
}
