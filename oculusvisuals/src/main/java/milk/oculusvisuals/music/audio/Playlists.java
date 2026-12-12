package milk.oculusvisuals.music.audio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Плейлисты радиостанций: .pls, .m3u (и XSPF на всякий случай) → адреса потоков. HLS (.m3u8 с сегментами) не играем. */
public final class Playlists {
    private static final Pattern XSPF = Pattern.compile("<location>\\s*([^<\\s]+)\\s*</location>", Pattern.CASE_INSENSITIVE);

    private Playlists() {}

    /** Ответ — плейлист (по типу содержимого или по адресу), а не сам аудиопоток. */
    public static boolean isPlaylist(String contentType, String url) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("scpls") || ct.contains("pls+xml") || ct.contains("mpegurl") || ct.contains("x-mpegurl")
                || ct.contains("xspf") || ct.startsWith("text/") || ct.contains("audio/x-pn-realaudio")) return true;
        if (ct.startsWith("audio/") && !ct.contains("url")) return false;
        String u = url == null ? "" : url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        return u.endsWith(".pls") || u.endsWith(".m3u") || u.endsWith(".m3u8") || u.endsWith(".xspf");
    }

    /** Текст — HLS-плейлист (сегменты), а не список потоков. */
    public static boolean isHls(String text) {
        return text != null && (text.contains("#EXT-X-TARGETDURATION") || text.contains("#EXT-X-STREAM-INF")
                || text.contains("#EXT-X-MEDIA-SEQUENCE"));
    }

    /** Адреса потоков из .pls / .m3u / .xspf (по порядку, без повторов). base — для относительных ссылок. */
    public static List<String> parse(String text, String base) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        if (text.startsWith("﻿")) text = text.substring(1);
        if (text.contains("<location>")) {
            Matcher m = XSPF.matcher(text);
            while (m.find()) add(out, m.group(1), base);
            return out;
        }
        boolean pls = text.toLowerCase(Locale.ROOT).contains("[playlist]");
        for (String raw : text.split("\\r?\\n|\\r")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue;
            if (pls || line.toLowerCase(Locale.ROOT).matches("file\\d+\\s*=.*")) {
                int eq = line.indexOf('=');
                if (eq > 0 && line.substring(0, eq).trim().toLowerCase(Locale.ROOT).startsWith("file")) add(out, line.substring(eq + 1).trim(), base);
                continue;
            }
            add(out, line, base);
        }
        return out;
    }

    private static void add(List<String> out, String u, String base) {
        if (u == null || u.isBlank()) return;
        String v = u.trim();
        if (!v.contains("://")) {
            if (base == null) return;
            try { v = java.net.URI.create(base).resolve(v).toString(); } catch (Exception e) { return; }
        }
        String low = v.toLowerCase(Locale.ROOT);
        if (!(low.startsWith("http://") || low.startsWith("https://"))) return;
        if (!out.contains(v)) out.add(v);
    }
}
