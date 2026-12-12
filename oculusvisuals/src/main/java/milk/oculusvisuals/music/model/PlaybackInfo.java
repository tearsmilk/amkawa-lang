package milk.oculusvisuals.music.model;

/** Способ воспроизведения конкретной композиции: url — поток (STREAM), uri — ссылка для клиента / браузера. */
public record PlaybackInfo(PlaybackType type, String url, String format, String uri, String message,
                           java.util.List<String> qualities) {
    public static PlaybackInfo unavailable(String why) {
        return new PlaybackInfo(PlaybackType.UNAVAILABLE, null, null, null, why, java.util.List.of());
    }
}
