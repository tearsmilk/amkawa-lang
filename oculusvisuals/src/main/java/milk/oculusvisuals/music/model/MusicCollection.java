package milk.oculusvisuals.music.model;

/** Плейлист или альбом. total — сколько всего композиций (для постраничной загрузки), -1 — неизвестно. */
public record MusicCollection(String id, Source source, Kind kind, String title, String owner, String coverUrl,
                              int total, String pageUrl, String uri) {
    public enum Kind { PLAYLIST, ALBUM }
}
