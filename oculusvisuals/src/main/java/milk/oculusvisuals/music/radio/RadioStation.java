package milk.oculusvisuals.music.radio;

import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Станция из каталога Radio Browser (то, что нужно виджету). url — url_resolved (прямой поток или плейлист),
 * codec / bitrate — как их видит каталог (bitrate 0 — неизвестен), hls — поток HLS (.m3u8), его мод не играет.
 * Хранится в music.json (избранные станции, последняя станция), поэтому — простая запись.
 */
public record RadioStation(String uuid, String name, String url, String homepage, String favicon, String tags,
                           String country, String countryCode, String codec, int bitrate, boolean hls,
                           int votes, int clicks) {

    /** Префикс id трека станции в MusicTrack и в music.json (lastUrl = radio:<uuid>). */
    public static final String PREFIX = "radio:";

    /** Кодек одним словом: MP3, AAC, AAC+, OGG… («?» — неизвестен). */
    public String codecLabel() {
        String c = codec == null ? "" : codec.trim().toUpperCase(Locale.ROOT);
        if (c.isEmpty() || c.equals("UNKNOWN")) return "?";
        if (c.equals("AACP") || c.equals("HE-AAC") || c.equals("HEAAC")) return "AAC+";
        return c;
    }

    /** Может ли мод сыграть станцию: MP3 и AAC / AAC+ (неизвестный кодек — пробуем, определим по потоку). */
    public boolean supported() {
        if (hls || (url != null && url.toLowerCase(Locale.ROOT).contains(".m3u8"))) return false;
        String c = codecLabel();
        if (c.contains("H.26") || c.contains("VP8") || c.contains("VP9")) return false;   // видеопотоки
        return switch (c) {
            case "MP3", "AAC", "AAC+", "?" -> true;
            default -> c.startsWith("MP3") || c.startsWith("AAC");
        };
    }

    /** Почему не играет (для подписи в каталоге) или null. */
    public String unsupportedReason() {
        if (supported()) return null;
        if (hls || (url != null && url.toLowerCase(Locale.ROOT).contains(".m3u8"))) return "HLS";
        return codecLabel();
    }

    /** Жанры списком (теги каталога через запятую), без пустых и повторов. */
    public List<String> tagList() {
        List<String> out = new ArrayList<>();
        if (tags == null) return out;
        for (String t : tags.split(",")) {
            String v = t.trim();
            if (!v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    /** «phonk, rap · RU» — подпись под названием. */
    public String subtitle(int maxTags) {
        List<String> t = tagList();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(maxTags, t.size()); i++) { if (i > 0) sb.append(", "); sb.append(t.get(i)); }
        String cc = countryCode == null ? "" : countryCode.trim();
        if (!cc.isEmpty()) { if (!sb.isEmpty()) sb.append(" · "); sb.append(cc.toUpperCase(Locale.ROOT)); }
        return sb.toString();
    }

    /** «MP3 128» / «AAC+» — формат и битрейт. */
    public String formatLabel() {
        String c = codecLabel();
        if (c.equals("?")) c = "";
        String b = bitrate > 0 ? bitrate + "" : "";
        return (c + " " + b).trim();
    }

    public String id() { return PREFIX + uuid; }

    /** Станция как «трек» очереди плеера: название станции, логотип вместо обложки. */
    public MusicTrack toTrack() {
        return new MusicTrack(id(), Source.RADIO, name == null || name.isBlank() ? "Радиостанция" : name.trim(), subtitle(2),
                null, favicon == null || favicon.isBlank() ? null : favicon, 0, PlaybackType.RADIO, homepage, url, supported(),
                supported() ? null : "Формат не поддерживается (" + unsupportedReason() + ")");
    }
}
