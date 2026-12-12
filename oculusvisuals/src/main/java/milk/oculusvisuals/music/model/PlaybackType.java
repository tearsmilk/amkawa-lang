package milk.oculusvisuals.music.model;

/** Как можно воспроизвести композицию. Никаких обходов DRM: поток — только там, где источник его разрешает. */
public enum PlaybackType {
    /** Разрешённый прямой аудиопоток — играет встроенный аудиодвижок. */
    STREAM,
    /** Управление официальным клиентом платформы (Spotify). */
    CLIENT,
    /** Spotify Connect: играет устройство пользователя (браузерный Web Player на open.spotify.com), мод управляет им через Web API. */
    CONNECT,
    /** Интернет-радио: бесконечный поток станции (MP3 / AAC) через встроенный движок, без длительности и перемотки. */
    RADIO,
    /** Открыть во внешнем плеере / браузере. */
    EXTERNAL,
    /** Недоступно. */
    UNAVAILABLE;

    public static PlaybackType parse(String s) {
        if (s == null) return UNAVAILABLE;
        return switch (s.toLowerCase()) {
            case "stream", "direct" -> STREAM;
            case "client", "client_control", "official_client" -> CLIENT;
            case "external", "external_player" -> EXTERNAL;
            default -> UNAVAILABLE;
        };
    }
}
