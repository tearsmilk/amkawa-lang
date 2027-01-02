package milk.oculusvisuals.core.util;

import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;

/**
 * TPS сервера. Сервер шлёт время мира раз в 20 тиков: при 20 TPS — раз в секунду. По интервалу между пакетами
 * считаем TPS (среднее по последним замерам). В одиночной игре берём время тика встроенного сервера напрямую.
 */
public final class ServerStats {
    private static final int WINDOW = 6;
    private static final double[] samples = new double[WINDOW];
    private static int count, head;
    private static long lastPacket;

    private ServerStats() {}

    public static void onTimePacket() {
        long now = System.nanoTime();
        if (lastPacket != 0) {
            double seconds = (now - lastPacket) / 1e9;
            if (seconds > 0.05) {
                samples[head] = Math.min(20.0, 20.0 / seconds);
                head = (head + 1) % WINDOW;
                count = Math.min(WINDOW, count + 1);
            }
        }
        lastPacket = now;
    }

    public static void reset() {
        count = 0;
        head = 0;
        lastPacket = 0;
    }

    /** TPS или -1, пока замеров нет. */
    public static double tps() {
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) {
            double mspt = server.getCurrentSmoothedTickTime();
            return mspt <= 0 ? 20.0 : Math.min(20.0, 1000.0 / mspt);
        }
        if (count == 0) return -1;
        // если пакетов давно нет — сервер завис: показываем, сколько прошло
        double silent = (System.nanoTime() - lastPacket) / 1e9;
        double sum = 0;
        for (int i = 0; i < count; i++) sum += samples[i];
        double avg = sum / count;
        return silent > 2.5 ? Math.min(avg, 20.0 / silent) : avg;
    }

    /** Пинг до сервера, мс, или -1. */
    public static int ping() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || mc.player == null) return -1;
        var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
    }
}
