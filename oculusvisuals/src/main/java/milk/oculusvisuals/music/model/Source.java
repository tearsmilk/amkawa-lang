package milk.oculusvisuals.music.model;

/** Музыкальная платформа. Цвет — для значка платформы в виджете (свой рисунок, не логотип). */
public enum Source {
    SPOTIFY("Spotify", "S", 0xFF1DB954),
    SOUNDCLOUD("SoundCloud", "SC", 0xFFFF5500),
    YOUTUBE("YouTube", "YT", 0xFFFF3B30),
    YOUTUBE_MUSIC("YouTube Music", "YM", 0xFFFF2D55),
    AUDIUS("Audius", "A", 0xFFCC0FE0),
    CUSTOM("Свой сервис", "N", 0xFFD97757),
    DIRECT("Файл", "♪", 0xFF8E8E93),
    /** Интернет-радио из каталога Radio Browser. */
    RADIO("Радио", "R", 0xFFE5484D);

    public final String title;
    public final String badge;
    public final int color;

    Source(String title, String badge, int color) {
        this.title = title;
        this.badge = badge;
        this.color = color;
    }

    public static Source parse(String s) {
        if (s == null) return CUSTOM;
        for (Source v : values()) if (v.name().equalsIgnoreCase(s.replace('-', '_'))) return v;
        return CUSTOM;
    }
}
