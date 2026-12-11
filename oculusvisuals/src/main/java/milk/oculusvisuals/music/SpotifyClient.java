package milk.oculusvisuals.music;

import milk.oculusvisuals.music.api.Http;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Управление официальным клиентом Spotify. macOS — полное (AppleScript: трек, пауза, перемотка, громкость,
 * случайный порядок, повтор, что играет). Другие системы — открытие трека в приложении по ссылке spotify:.
 * Звук Spotify не перехватывается и не записывается.
 */
public final class SpotifyClient {
    public record Now(boolean playing, double position, double duration, String title, String artist, String album, String artwork) {}

    public static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");
    private static volatile Now now;
    private static volatile long polled;

    private SpotifyClient() {}

    public static Now now() { return now; }
    public static boolean fullControl() { return MAC; }

    public static void play(String uri, String contextUri) {
        if (!MAC) { OpenLink.open(uri); return; }
        String cmd = contextUri != null && uri != null && !uri.equals(contextUri)
                ? "play track \"" + esc(uri) + "\" in context \"" + esc(contextUri) + "\""
                : "play track \"" + esc(uri) + "\"";
        tell(cmd);
    }

    public static void toggle(boolean play) { if (MAC) tell(play ? "play" : "pause"); }
    public static void next() { if (MAC) tell("next track"); }
    public static void previous() { if (MAC) tell("previous track"); }
    public static void seek(double sec) { if (MAC) tell("set player position to " + Math.max(0, (int) sec)); }
    public static void volume(float v) { if (MAC) tell("set sound volume to " + Math.round(v * 100)); }
    public static void shuffle(boolean on) { if (MAC) tell("set shuffling to " + on); }
    public static void repeat(boolean on) { if (MAC) tell("set repeating to " + on); }

    /** Опрос состояния (раз в секунду из тика, сам запрос — в сетевом пуле). */
    public static void poll() {
        if (!MAC || System.currentTimeMillis() - polled < 1000) return;
        polled = System.currentTimeMillis();
        Http.POOL.execute(() -> {
            String out = run("if application \"Spotify\" is running then\n tell application \"Spotify\"\n"
                    + "  set t to current track\n"
                    + "  return (player state as text) & tab & (player position as text) & tab & ((duration of t) as text) & tab & (name of t) & tab & (artist of t) & tab & (album of t) & tab & (artwork url of t)\n"
                    + " end tell\nend if\nreturn \"\"");
            if (out == null || out.isBlank()) { now = null; return; }
            String[] f = out.strip().split("\t", -1);
            if (f.length < 7) return;
            try {
                now = new Now(f[0].equals("playing"), Double.parseDouble(f[1].replace(',', '.')), Double.parseDouble(f[2].replace(',', '.')) / 1000.0,
                        f[3], f[4], f[5], f[6]);
            } catch (NumberFormatException ignored) {}
        });
    }

    private static void tell(String cmd) {
        Http.POOL.execute(() -> run("tell application \"Spotify\" to " + cmd));
        polled = 0;
    }

    private static String esc(String s) { return s.replace("\\", "").replace("\"", ""); }

    private static String run(String script) {
        try {
            Process p = new ProcessBuilder("osascript", "-e", script).start();
            if (!p.waitFor(3, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
