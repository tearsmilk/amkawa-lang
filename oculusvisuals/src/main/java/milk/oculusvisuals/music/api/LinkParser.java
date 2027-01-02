package milk.oculusvisuals.music.api;

import milk.oculusvisuals.music.model.Source;

import java.net.URI;
import java.util.Locale;

/** Платформа, вид и идентификатор по ссылке — без ручного выбора платформы. */
public final class LinkParser {
    public enum Kind { TRACK, ALBUM, PLAYLIST, UNKNOWN }

    public record Link(Source source, Kind kind, String id, String url) {}

    private LinkParser() {}

    /** null — это не ссылка вовсе. Source.CUSTOM с Kind.UNKNOWN — ссылка на неизвестный сайт. */
    public static Link parse(String raw, String customHost) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.startsWith("spotify:")) {
            String[] p = text.split(":");
            if (p.length >= 3) return new Link(Source.SPOTIFY, kind(p[1]), p[2], "https://open.spotify.com/" + p[1] + "/" + p[2]);
            return null;
        }
        if (!text.matches("(?i)^https?://.+")) {
            if (text.matches("(?i)^[a-z0-9.-]+\\.[a-z]{2,}/.*")) text = "https://" + text;
            else return null;
        }
        URI uri;
        try { uri = URI.create(text.replace(" ", "%20")); } catch (IllegalArgumentException e) { return null; }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^(www|m)\\.", "");
        String path = uri.getPath() == null ? "" : uri.getPath();
        String query = uri.getQuery() == null ? "" : uri.getQuery();
        String[] seg = path.replaceAll("^/+|/+$", "").split("/");

        if (host.equals("open.spotify.com") || host.equals("play.spotify.com")) {
            int i = seg.length > 0 && seg[0].startsWith("intl-") ? 1 : 0;   // open.spotify.com/intl-ru/track/…
            if (seg.length >= i + 2) return new Link(Source.SPOTIFY, kind(seg[i]), seg[i + 1], text);
            return new Link(Source.SPOTIFY, Kind.UNKNOWN, null, text);
        }
        if (host.equals("music.youtube.com")) {
            String list = param(query, "list"), v = param(query, "v");
            if (path.startsWith("/playlist") && list != null) return new Link(Source.YOUTUBE_MUSIC, Kind.PLAYLIST, list, text);
            if (v != null) return new Link(Source.YOUTUBE_MUSIC, Kind.TRACK, v, text);
            if (path.startsWith("/browse/MPREb")) return new Link(Source.YOUTUBE_MUSIC, Kind.ALBUM, seg[seg.length - 1], text);
            return new Link(Source.YOUTUBE_MUSIC, Kind.UNKNOWN, null, text);
        }
        if (host.equals("youtube.com") || host.equals("youtu.be")) {
            String list = param(query, "list"), v = param(query, "v");
            if (host.equals("youtu.be") && seg.length > 0 && !seg[0].isEmpty()) v = seg[0];
            if (path.startsWith("/shorts/") && seg.length > 1) v = seg[1];
            if (path.startsWith("/playlist") && list != null) return new Link(Source.YOUTUBE, Kind.PLAYLIST, list, text);
            if (v != null) return new Link(Source.YOUTUBE, Kind.TRACK, v, text);
            if (list != null) return new Link(Source.YOUTUBE, Kind.PLAYLIST, list, text);
            return new Link(Source.YOUTUBE, Kind.UNKNOWN, null, text);
        }
        if (host.equals("soundcloud.com") || host.equals("on.soundcloud.com")) {
            // soundcloud.com/<user>/<track>, /<user>/sets/<playlist>
            Kind k = seg.length >= 3 && seg[1].equals("sets") ? Kind.PLAYLIST : seg.length >= 2 ? Kind.TRACK : Kind.UNKNOWN;
            if (host.equals("on.soundcloud.com")) k = Kind.TRACK;   // короткая ссылка: вид узнаёт API
            return new Link(Source.SOUNDCLOUD, k, path, text);
        }
        if (host.equals("audius.co")) {
            // audius.co/<user>/<track>, /<user>/playlist/<name>, /<user>/album/<name>
            Kind k = seg.length >= 3 && seg[1].equals("playlist") ? Kind.PLAYLIST
                    : seg.length >= 3 && seg[1].equals("album") ? Kind.ALBUM
                    : seg.length >= 2 ? Kind.TRACK : Kind.UNKNOWN;
            return new Link(Source.AUDIUS, k, path, text);
        }
        if (customHost != null && !customHost.isBlank() && host.equals(customHost.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""))) {
            return new Link(Source.CUSTOM, seg.length > 1 ? kind(seg[0]) : Kind.UNKNOWN, path, text);
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".wav")) return new Link(Source.DIRECT, Kind.TRACK, text, text);
        return new Link(Source.CUSTOM, Kind.UNKNOWN, null, text);
    }

    private static Kind kind(String s) {
        return switch (s.toLowerCase(Locale.ROOT)) {
            case "track", "song", "tracks" -> Kind.TRACK;
            case "album", "albums" -> Kind.ALBUM;
            case "playlist", "playlists", "set", "sets" -> Kind.PLAYLIST;
            default -> Kind.UNKNOWN;
        };
    }

    static String param(String query, String name) {
        if (query == null) return null;
        for (String kv : query.split("&")) {
            int eq = kv.indexOf('=');
            if (eq > 0 && kv.substring(0, eq).equals(name)) return kv.substring(eq + 1);
        }
        return null;
    }
}
