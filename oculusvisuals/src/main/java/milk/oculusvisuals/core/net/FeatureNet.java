package milk.oculusvisuals.core.net;

import io.netty.buffer.ByteBuf;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.module.ModuleRegistry;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;

/**
 * Сетевая часть Feature Control: канал {@code liteapi:feature-control}, пакет — сырые байты строки UTF-8 JSON
 * (без префикса длины, как в официальном примере HolyWorld). Работает на любом сервере, который зарегистрировал канал.
 */
public final class FeatureNet {
    private FeatureNet() {}

    public static final Identifier CHANNEL = Identifier.fromNamespaceAndPath(FeatureControl.CHANNEL_NAMESPACE, FeatureControl.CHANNEL_PATH);

    /** Пакет канала в обе стороны: просто JSON-строка. */
    public record Payload(String json) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(CHANNEL);
        public static final StreamCodec<ByteBuf, Payload> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeBytes(p.json().getBytes(StandardCharsets.UTF_8)),
                buf -> {
                    byte[] bytes = new byte[buf.readableBytes()];
                    buf.readBytes(bytes);
                    return new Payload(new String(bytes, StandardCharsets.UTF_8));
                });

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static boolean registered;

    /** Регистрация канала и обработчиков; вызывается один раз из инициализации клиента. */
    public static void init() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.serverboundPlay().register(Payload.TYPE, Payload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        // обработчик вызывается на потоке клиента — блок-лист применяется к модулям там же
        ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE, (payload, context) -> FeatureControl.get().onPacket(payload.json()));

        FeatureControl fc = FeatureControl.get();
        fc.setCatalog(Features::all);
        fc.setTransport(new FeatureControl.Transport() {
            @Override public boolean available() {
                try {
                    return ClientPlayNetworking.canSend(Payload.TYPE);
                } catch (IllegalStateException e) {
                    return false; // не в игре
                }
            }

            @Override public void send(String json) { ClientPlayNetworking.send(new Payload(json)); }
        });
        fc.setOnChange(FeatureNet::apply);
    }

    /** Блок-лист изменился: выключить и спрятать запрещённое, вернуть разрешённое; закрыть страницу скрытого модуля. */
    public static void apply() {
        int n = ModuleRegistry.applyBlocklist(FeatureControl::blocked);
        milk.oculusvisuals.menu.MenuState.dropBlocked();
        OculusVisuals.LOGGER.info("Feature Control: скрыто модулей — {}, отдельных функций — {}", n,
                Features.EXTRA.stream().filter(FeatureControl::blocked).count());
    }
}
