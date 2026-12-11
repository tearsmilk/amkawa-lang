package milk.oculusvisuals.music;

import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Свои треки: MP3 / OGG / WAV из папки (по умолчанию config/oculusvisuals/music, можно указать свою в music.json).
 * Название, исполнитель, альбом и обложка — из тегов ID3v2, иначе из имени файла «Исполнитель - Название».
 */
public final class LocalLibrary {
    private LocalLibrary() {}

    public static Path folder() {
        String custom = MusicSettings.get().localFolder;
        if (custom != null && !custom.isBlank()) return Path.of(custom.replaceFirst("^~", System.getProperty("user.home")));
        return ConfigManager.root().resolve("music");
    }

    public static List<MusicTrack> scan() throws IOException {
        Path dir = folder();
        Files.createDirectories(dir);
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir, 4)) {
            files = s.filter(Files::isRegularFile).filter(p -> {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return n.endsWith(".mp3") || n.endsWith(".ogg") || n.endsWith(".wav");
            }).sorted(Comparator.comparing(p -> p.toString().toLowerCase(Locale.ROOT))).toList();
        }
        List<MusicTrack> out = new ArrayList<>();
        for (Path p : files) out.add(track(p));
        return out;
    }

    static MusicTrack track(Path p) {
        String name = p.getFileName().toString().replaceAll("\\.[^.]+$", "");
        String title = name, artist = "", album = null;
        int dash = name.indexOf(" - ");
        if (dash > 0) { artist = name.substring(0, dash).trim(); title = name.substring(dash + 3).trim(); }
        String cover = null;
        if (p.toString().toLowerCase(Locale.ROOT).endsWith(".mp3")) {
            Id3 tag = Id3.read(p);
            if (tag != null) {
                if (tag.title != null && !tag.title.isBlank()) title = tag.title;
                if (tag.artist != null && !tag.artist.isBlank()) artist = tag.artist;
                if (tag.album != null && !tag.album.isBlank()) album = tag.album;
                if (tag.hasCover) cover = "id3:" + p.toAbsolutePath();
            }
        }
        if (cover == null) {
            for (String c : new String[]{"cover.jpg", "cover.png", "folder.jpg", "folder.png"}) {
                Path f = p.resolveSibling(c);
                if (Files.exists(f)) { cover = f.toUri().toString(); break; }
            }
        }
        String uri = p.toUri().toString();
        return new MusicTrack("local:" + p.toAbsolutePath(), Source.DIRECT, title, artist, album, cover, 0, PlaybackType.STREAM, uri, uri, true, null);
    }

    /** Минимальный разбор ID3v2.3 / 2.4: TIT2, TPE1, TALB, APIC. */
    static final class Id3 {
        String title, artist, album;
        boolean hasCover;
        byte[] cover;

        static Id3 read(Path p) { return read(p, false); }

        static Id3 read(Path p, boolean wantCover) {
            try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "r")) {
                byte[] h = new byte[10];
                if (f.read(h) != 10 || h[0] != 'I' || h[1] != 'D' || h[2] != '3') return null;
                int ver = h[3];
                int size = syncsafe(h, 6);
                if (size <= 0 || size > 32 << 20) return null;
                byte[] body = new byte[size];
                f.readFully(body);
                Id3 tag = new Id3();
                int pos = 0;
                if ((h[5] & 0x40) != 0 && size > 4) pos += (ver == 4 ? syncsafe(body, 0) : be(body, 0) + 4);   // расширенный заголовок
                while (pos + 10 <= size) {
                    String id = new String(body, pos, 4, StandardCharsets.ISO_8859_1);
                    if (id.charAt(0) == 0) break;
                    int len = ver == 4 ? syncsafe(body, pos + 4) : be(body, pos + 4);
                    int start = pos + 10;
                    if (len <= 0 || start + len > size) break;
                    switch (id) {
                        case "TIT2" -> tag.title = text(body, start, len);
                        case "TPE1" -> tag.artist = text(body, start, len);
                        case "TALB" -> tag.album = text(body, start, len);
                        case "APIC" -> {
                            tag.hasCover = true;
                            if (wantCover) tag.cover = apic(body, start, len);
                        }
                        default -> {}
                    }
                    pos = start + len;
                }
                return tag;
            } catch (Exception e) {
                return null;
            }
        }

        private static String text(byte[] b, int off, int len) {
            if (len < 1) return null;
            Charset cs = switch (b[off]) {
                case 1 -> StandardCharsets.UTF_16;
                case 2 -> StandardCharsets.UTF_16BE;
                case 3 -> StandardCharsets.UTF_8;
                default -> Charset.forName("windows-1251");   // у русских mp3 «латиница» часто на деле cp1251
            };
            return new String(b, off + 1, len - 1, cs).replace("\u0000", "").trim();
        }

        private static byte[] apic(byte[] b, int off, int len) {
            int end = off + len, p = off;
            int enc = b[p++];
            while (p < end && b[p] != 0) p++;   // MIME
            p++;
            p++;                                // тип картинки
            if (enc == 1 || enc == 2) { while (p + 1 < end && !(b[p] == 0 && b[p + 1] == 0)) p += 2; p += 2; }
            else { while (p < end && b[p] != 0) p++; p++; }
            if (p >= end) return null;
            byte[] img = new byte[end - p];
            System.arraycopy(b, p, img, 0, img.length);
            return img;
        }

        private static int syncsafe(byte[] b, int o) { return (b[o] & 0x7F) << 21 | (b[o + 1] & 0x7F) << 14 | (b[o + 2] & 0x7F) << 7 | (b[o + 3] & 0x7F); }
        private static int be(byte[] b, int o) { return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF); }
    }

    /** Байты обложки для CoverCache: id3:<путь> или file:URI. */
    static byte[] coverBytes(String ref) throws IOException {
        if (ref.startsWith("id3:")) {
            Id3 tag = Id3.read(Path.of(ref.substring(4)), true);
            return tag == null ? null : tag.cover;
        }
        try (InputStream in = Files.newInputStream(Path.of(java.net.URI.create(ref)))) { return in.readAllBytes(); }
    }
}
