package milk.oculusvisuals.music;

/** Открыть ссылку (https:, spotify:) в системе: браузер или приложение платформы. */
public final class OpenLink {
    private OpenLink() {}

    public static void open(String uri) {
        if (uri == null || uri.isBlank()) return;
        String os = System.getProperty("os.name", "").toLowerCase();
        String[] cmd = os.contains("mac") ? new String[]{"open", uri}
                : os.contains("win") ? new String[]{"rundll32", "url.dll,FileProtocolHandler", uri}
                : new String[]{"xdg-open", uri};
        milk.oculusvisuals.music.api.Http.POOL.execute(() -> {
            try { new ProcessBuilder(cmd).start(); } catch (Exception ignored) {}
        });
    }
}
