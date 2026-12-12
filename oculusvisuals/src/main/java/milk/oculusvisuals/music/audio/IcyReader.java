package milk.oculusvisuals.music.audio;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Метаданные ICY (SHOUTcast / Icecast): при {@code Icy-MetaData: 1} сервер каждые icy-metaint байт аудио вставляет
 * блок «длина/16 + текст». Этот поток вырезает блоки (декодер получает чистое аудио) и отдаёт название трека
 * из {@code StreamTitle='Исполнитель - Трек';} — с подбором кодировки (UTF-8, windows-1251, latin-1).
 */
public final class IcyReader extends FilterInputStream {
    private static final Charset CP1251 = Charset.forName("windows-1251");

    private final int metaint;
    private final Consumer<String> onTitle;
    private int left;
    private String last;

    public IcyReader(InputStream in, int metaint, Consumer<String> onTitle) {
        super(in);
        this.metaint = metaint;
        this.onTitle = onTitle;
        this.left = metaint;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n <= 0 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        if (metaint <= 0) return in.read(b, off, len);
        if (left == 0) {
            if (!readMeta()) return -1;
            left = metaint;
        }
        int n = in.read(b, off, Math.min(len, left));
        if (n > 0) left -= n;
        return n;
    }

    @Override public long skip(long n) throws IOException {
        byte[] tmp = new byte[(int) Math.min(n, 8192)];
        long done = 0;
        while (done < n) {
            int r = read(tmp, 0, (int) Math.min(tmp.length, n - done));
            if (r <= 0) break;
            done += r;
        }
        return done;
    }

    @Override public int available() throws IOException { return Math.min(in.available(), Math.max(0, left)); }
    @Override public boolean markSupported() { return false; }

    /** Блок метаданных: байт длины (×16) и текст. false — поток закончился. */
    private boolean readMeta() throws IOException {
        int l = in.read();
        if (l < 0) return false;
        if (l == 0) return true;
        byte[] meta = new byte[l * 16];
        int got = 0;
        while (got < meta.length) {
            int n = in.read(meta, got, meta.length - got);
            if (n < 0) throw new EOFException("ICY: обрыв в метаданных");
            got += n;
        }
        String title = streamTitle(meta);
        if (title != null && !title.equals(last)) {
            last = title;
            if (onTitle != null) onTitle.accept(title);
        }
        return true;
    }

    // ------------------------------------------------------------------ разбор
    /** Название из блока метаданных или null (пусто / нет StreamTitle). */
    public static String streamTitle(byte[] meta) {
        if (meta == null) return null;
        int end = meta.length;
        while (end > 0 && meta[end - 1] == 0) end--;
        byte[] key = "StreamTitle='".getBytes(StandardCharsets.US_ASCII);
        int start = indexOf(meta, key, 0, end);
        if (start < 0) return null;
        start += key.length;
        // конец — «';» (внутри названия апостроф бывает), иначе последний апостроф
        int stop = -1;
        for (int i = start; i + 1 < end; i++) if (meta[i] == '\'' && meta[i + 1] == ';') { stop = i; break; }
        if (stop < 0) for (int i = end - 1; i >= start; i--) if (meta[i] == '\'') { stop = i; break; }
        if (stop < 0) stop = end;
        byte[] raw = java.util.Arrays.copyOfRange(meta, start, stop);
        String s = decode(raw).replaceAll("\\s+", " ").trim();
        if (s.isEmpty() || s.equals("-") || s.equals(" - ")) return null;
        if (s.startsWith("- ")) s = s.substring(2).trim();
        if (s.endsWith(" -")) s = s.substring(0, s.length() - 2).trim();
        return s.isEmpty() ? null : s;
    }

    /**
     * Байты названия → строка: строгий UTF-8; если не UTF-8 — windows-1251, когда выходит кириллица, иначе latin-1.
     * Плюс починка «кракозябр» — UTF-8, однажды прочитанного как latin-1 («Ð¡Ð»...») или как cp1251 («РЎР»...»).
     */
    public static String decode(byte[] raw) {
        String utf = strict(raw, StandardCharsets.UTF_8);
        if (utf != null) return fixMojibake(utf);
        String cp = new String(raw, CP1251);
        // cp1251, если выходят русские слова: почти все не-ASCII байты — кириллица, и буквы стоят рядом друг с другом
        int cyr = 0, high = 0, joined = 0;
        for (byte b : raw) if ((b & 0x80) != 0) high++;
        for (int i = 0; i < cp.length(); i++) {
            if (!isCyr(cp.charAt(i))) continue;
            cyr++;
            if (i > 0 && isCyr(cp.charAt(i - 1)) || i + 1 < cp.length() && isCyr(cp.charAt(i + 1))) joined++;
        }
        if (high > 0 && cyr >= 2 && cyr * 10 >= high * 7 && joined * 10 >= cyr * 6) return cp;
        return new String(raw, StandardCharsets.ISO_8859_1);
    }

    private static boolean isCyr(char c) { return Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CYRILLIC; }

    static String fixMojibake(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0x7F) { ascii = false; break; }
        if (ascii) return s;
        // UTF-8 → latin-1 → UTF-8: «Ð», «Ñ», «Ã» перед символами 0x80–0xBF
        if (s.matches("(?s).*[\\u00C2-\\u00DF][\\u0080-\\u00BF].*")) {
            boolean latin = true;
            for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0xFF) { latin = false; break; }
            if (latin) {
                String fixed = strict(s.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
                if (fixed != null) return fixed;
            }
        }
        // UTF-8 → cp1251 → UTF-8: русские буквы превращаются в пары «Р»/«С» + знак
        if (s.matches("(?s).*[РС][\\u0400-\\u045F\\u0490-\\u04FF\\u2018-\\u203A\\u00A0-\\u00BF].*") && countPairs(s) * 3 >= cyrillic(s)) {
            byte[] b = encodeStrict(s, CP1251);
            if (b != null) {
                String fixed = strict(b, StandardCharsets.UTF_8);
                if (fixed != null && cyrillic(fixed) > 0) return fixed;
            }
        }
        return s;
    }

    private static int countPairs(String s) {
        int n = 0;
        for (int i = 0; i + 1 < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == 'Р' || c == 'С') && s.charAt(i + 1) > 0x7F) { n++; i++; }
        }
        return n;
    }

    private static int cyrillic(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.UnicodeBlock.of(s.charAt(i)) == Character.UnicodeBlock.CYRILLIC) n++;
        return n;
    }

    private static String strict(byte[] b, Charset cs) {
        try {
            return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static byte[] encodeStrict(String s, Charset cs) {
        try {
            ByteBuffer bb = cs.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(s));
            byte[] out = new byte[bb.remaining()];
            bb.get(out);
            return out;
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static int indexOf(byte[] a, byte[] key, int from, int to) {
        outer:
        for (int i = from; i + key.length <= to; i++) {
            for (int k = 0; k < key.length; k++) if (a[i + k] != key[k]) continue outer;
            return i;
        }
        return -1;
    }

    /** «Исполнитель - Трек» → {исполнитель, трек}; без разделителя — {null, всё}. */
    public static String[] split(String title) {
        if (title == null) return new String[]{null, null};
        for (String sep : new String[]{" - ", " – ", " — "}) {
            int i = title.indexOf(sep);
            if (i > 0 && i + sep.length() < title.length()) {
                return new String[]{title.substring(0, i).trim(), title.substring(i + sep.length()).trim()};
            }
        }
        return new String[]{null, title.trim()};
    }
}
