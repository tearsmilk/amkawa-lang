package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.util.ServerStats;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Время мира приходит раз в 20 серверных тиков — по интервалу считаем TPS. TAIL: срабатывает уже в главном потоке. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleSetTime", at = @At("TAIL"), require = 0)
    private void oculusvisuals$time(ClientboundSetTimePacket packet, CallbackInfo ci) {
        ServerStats.onTimePacket();
    }
}
