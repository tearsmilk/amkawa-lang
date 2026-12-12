package milk.oculusvisuals.music.api;

import milk.oculusvisuals.music.model.MusicTrack;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Поиск «той же песни» среди кандидатов из открытых источников: название + исполнитель + длительность, без ремиксов. */
public final class Matcher {
    private static final String[] VERSIONS = {"remix", "cover", "edit", "bootleg", "flip", "rework", "mashup", "sped up", "slowed",
            "nightcore", "reverb", "8d", "instrumental", "karaoke", "ремикс", "кавер"};

    private Matcher() {}

    public static String norm(String s) {
        if (s == null) return "";
        String x = s.toLowerCase(Locale.ROOT).replace('ё', 'е');
        x = x.replaceAll("\\((?:[^)]*\\b(?:feat|ft|prod|official|video|audio|lyrics?|clip|клип|remaster(?:ed)?|hd|hq)\\b[^)]*)\\)", " ");
        x = x.replaceAll("\\[[^]]*]", " ");
        x = x.replaceAll("\\b(?:feat|ft)\\.?\\s.*$", " ");
        x = x.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return x;
    }

    static Set<String> tokens(String s) {
        Set<String> out = new HashSet<>();
        for (String t : norm(s).split(" ")) if (!t.isBlank()) out.add(t);
        return out;
    }

    static double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int inter = 0;
        for (String t : a) if (b.contains(t)) inter++;
        return inter / (double) (a.size() + b.size() - inter);
    }

    /** Доля токенов a, найденных в b. */
    static double cover(Set<String> a, Set<String> b) {
        if (a.isEmpty()) return 0;
        int n = 0;
        for (String t : a) if (b.contains(t)) n++;
        return n / (double) a.size();
    }

    static boolean isVersion(String s) {
        String l = s == null ? "" : s.toLowerCase(Locale.ROOT);
        for (String v : VERSIONS) if (l.contains(v)) return true;
        return false;
    }

    /** Лучший кандидат или null. artist может быть пустым (тогда нужно почти точное совпадение названия). */
    public static MusicTrack best(String title, String artist, long durationMs, List<MusicTrack> candidates, boolean allowVersions) {
        Set<String> wantTitle = tokens(title), wantArtist = tokens(artist);
        boolean wantVersion = isVersion(title);
        MusicTrack best = null;
        double bestScore = 0;
        for (MusicTrack c : candidates) {
            if (!c.available()) continue;
            String ct = c.title(), ca = c.artist();
            // «Исполнитель - Название» в названии загрузки
            int dash = ct.indexOf(" - ");
            Set<String> candArtist = tokens(ca), candTitle = tokens(ct);
            if (dash > 0) {
                Set<String> left = tokens(ct.substring(0, dash));
                if (!wantArtist.isEmpty() && cover(wantArtist, left) >= 0.5) { candArtist.addAll(left); candTitle = tokens(ct.substring(dash + 3)); }
            }
            if (!allowVersions && !wantVersion && isVersion(ct)) continue;
            double ts = Math.max(jaccard(wantTitle, candTitle), cover(wantTitle, candTitle) * 0.9);
            double as = wantArtist.isEmpty() ? 0.5 : Math.max(jaccard(wantArtist, candArtist), cover(wantArtist, candArtist));
            double score = 0.6 * ts + 0.4 * as;
            if (durationMs > 0 && c.durationMs() > 0) {
                long diff = Math.abs(durationMs - c.durationMs());
                score += diff < 8000 ? 0.1 : diff > 30000 ? -0.25 : 0;
            }
            boolean ok = wantArtist.isEmpty() ? ts >= 0.85 : ts >= 0.6 && as >= 0.5 && score >= 0.72;
            if (ok && score > bestScore) { best = c; bestScore = score; }
        }
        return best;
    }
}
