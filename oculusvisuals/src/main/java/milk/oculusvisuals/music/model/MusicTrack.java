package milk.oculusvisuals.music.model;

/**
 * Композиция в едином для всех платформ виде. id — уникальный «источник:идентификатор»
 * (например {@code audius:D7KyD}), pageUrl — ссылка на страницу трека у платформы.
 */
public record MusicTrack(String id, Source source, String title, String artist, String album, String coverUrl,
                         long durationMs, PlaybackType playback, String pageUrl, String uri, boolean available,
                         String unavailableReason) {
    public String line() { return artist == null || artist.isBlank() ? title : title + " — " + artist; }

    public MusicTrack withPlayback(PlaybackType p) {
        return new MusicTrack(id, source, title, artist, album, coverUrl, durationMs, p, pageUrl, uri, available, unavailableReason);
    }

    public MusicTrack withAlbum(String a) {
        return new MusicTrack(id, source, title, artist, a, coverUrl, durationMs, playback, pageUrl, uri, available, unavailableReason);
    }
}
