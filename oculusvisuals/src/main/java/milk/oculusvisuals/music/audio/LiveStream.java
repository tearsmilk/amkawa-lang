package milk.oculusvisuals.music.audio;

import milk.oculusvisuals.music.model.MusicError;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Живой поток радиостанции: запрос с {@code Icy-MetaData: 1}, свои редиректы (в т. ч. https → http), плейлисты
 * .pls / .m3u, вырезание ICY-метаданных и переподключение при обрыве (поток бесконечный — Range не нужен,
 * просто открываем заново; декодеры MP3 / AAC сами находят начало следующего кадра).
 *
 * http:// — свой маленький HTTP-клиент на сокете: старые SHOUTcast отвечают «ICY 200 OK», который
 * java.net.http не понимает; https:// — через java.net.http (HTTP/1.1, системные прокси).
 */
public final class LiveStream extends InputStream {
    public static final String UA = userAgent();
    private static final int MAX_REDIRECTS = 6, MAX_PLAYLIST = 256 * 1024, MAX_RETRIES = 6;
    private static final HttpClient HTTPS = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(8)).build();

    /** Открытое соединение: тело (уже без ICY), заголовки, чем закрыть. */
    record Conn(InputStream body, String contentType, int metaint, String name, Runnable closer, String url) {}

    private final String url;
    private final Consumer<String> onTitle;
    private volatile Conn conn;
    private volatile boolean closed;
    /** Как прервать соединение, которое сейчас открывается (сокет / запрос), — для abort() из другого потока. */
    private volatile Runnable inflight;
    private int retries;
    private long sinceReconnect;
    private String contentType = "";
    private String name;

    public LiveStream(String url, Consumer<String> onTitle) {
        this.url = url;
        this.onTitle = onTitle;
    }

    /** Подключиться (блокирует до первого ответа; abort() из другого потока прерывает и это). */
    public LiveStream connect() throws IOException {
        conn = open(url, 0);
        contentType = conn.contentType == null ? "" : conn.contentType;
        name = conn.name;
        return this;
    }

    /** Тип содержимого первого ответа (audio/mpeg, audio/aacp…). */
    public String contentType() { return contentType; }
    /** icy-name станции, если сервер его прислал. */
    public String icyName() { return name; }

    /** Формат по типу содержимого; UNKNOWN — определит сниффер по первым байтам. */
    Decoders.Format format() {
        String ct = contentType.toLowerCase(Locale.ROOT);
        if (ct.contains("mpeg") && !ct.contains("mpegurl") || ct.contains("mp3")) return Decoders.Format.MP3;
        if (ct.contains("aac") || ct.contains("mp4a") || ct.contains("audio/mp4")) return Decoders.Format.AAC;
        if (ct.contains("ogg") || ct.contains("opus") || ct.contains("flac") || ct.contains("webm") || ct.contains("wma") || ct.contains("x-ms")) return Decoders.Format.OGG;
        return Decoders.Format.UNKNOWN;
    }

    // ------------------------------------------------------------------ чтение
    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n <= 0 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        while (true) {
            if (closed) return -1;
            Conn c = conn;
            if (c == null) throw new IOException("поток не подключён");
            IOException failure;
            try {
                int n = c.body.read(b, off, len);
                if (n > 0) {
                    sinceReconnect += n;
                    if (sinceReconnect > 256 * 1024) retries = 0;   // долго играло — счётчик попыток с нуля
                    return n;
                }
                if (n == 0) continue;
                failure = new EOFException("сервер закрыл поток");
            } catch (IOException e) {
                failure = e;
            }
            if (closed) return -1;
            reconnect(failure);
        }
    }

    private void reconnect(IOException why) throws IOException {
        try { conn.closer.run(); } catch (Exception ignored) {}
        if (closed) return;
        while (!closed) {
            if (retries >= MAX_RETRIES) throw why;
            retries++;
            try { Thread.sleep(Math.min(4000, 500L * retries)); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw why; }
            if (closed) return;
            try {
                conn = open(url, 0);
                sinceReconnect = 0;
                return;
            } catch (MusicError.Failure f) {
                throw f;
            } catch (IOException e) {
                why = e;
            }
        }
    }

    /** Закрыть из любого потока: прерывает блокирующее чтение, переподключений больше не будет. */
    public void abort() {
        closed = true;
        Runnable f = inflight;
        if (f != null) try { f.run(); } catch (Exception ignored) {}
        Conn c = conn;
        if (c != null) try { c.closer.run(); } catch (Exception ignored) {}
    }

    @Override public void close() { abort(); }

    // ------------------------------------------------------------------ соединение
    private Conn open(String u, int depth) throws IOException {
        if (depth > 3) throw MusicError.RADIO_UNAVAILABLE.fail("слишком много вложенных плейлистов");
        String cur = u;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (closed) throw new IOException("закрыто");
            Response r = cur.toLowerCase(Locale.ROOT).startsWith("https://") ? https(cur) : http(cur);
            if (r.code >= 300 && r.code < 400 && r.location() != null) {
                r.closer.run();
                cur = URI.create(cur).resolve(r.location().trim()).toString();
                continue;
            }
            if (r.code >= 400 || r.code < 200) {
                r.closer.run();
                throw new ResilientStream.HttpStatusException(r.code);
            }
            String ct = r.header("content-type");
            if (Playlists.isPlaylist(ct, cur)) {
                String text;
                try (InputStream in = r.body) { text = new String(in.readNBytes(MAX_PLAYLIST), StandardCharsets.UTF_8); }
                finally { r.closer.run(); }
                // поток без типа, но с аудио внутри (.m3u-адрес, отдающий MP3) — не плейлист
                if (text.indexOf('\0') >= 0) throw MusicError.RADIO_FORMAT.fail("двоичный ответ вместо плейлиста");
                if (Playlists.isHls(text)) throw MusicError.RADIO_FORMAT.fail("HLS");
                List<String> entries = Playlists.parse(text, cur);
                IOException last = null;
                for (int i = 0; i < Math.min(3, entries.size()); i++) {
                    try { return open(entries.get(i), depth + 1); }
                    catch (MusicError.Failure f) { throw f; }
                    catch (IOException e) { last = e; }
                }
                if (last != null) throw last;
                throw MusicError.RADIO_UNAVAILABLE.fail("пустой плейлист");
            }
            int metaint = 0;
            try { metaint = Integer.parseInt(r.header("icy-metaint").trim()); } catch (Exception ignored) {}
            InputStream body = metaint > 0 ? new IcyReader(r.body, metaint, onTitle) : r.body;
            return new Conn(body, ct, metaint, r.header("icy-name"), r.closer, cur);
        }
        throw MusicError.RADIO_UNAVAILABLE.fail("слишком много перенаправлений");
    }

    record Response(int code, Map<String, String> headers, InputStream body, Runnable closer) {
        String header(String k) { String v = headers.get(k); return v == null ? "" : v; }
        String location() { return headers.get("location"); }
    }

    /** HTTP/1.1 на сокете с Connection: close (ответ «ICY 200 OK» тоже принимается, chunked — разбирается). */
    private Response http(String u) throws IOException {
        URI uri = URI.create(u);
        String host = uri.getHost();
        if (host == null) throw MusicError.RADIO_UNAVAILABLE.fail("плохой адрес " + u);
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
        Socket s = new Socket();
        Runnable closer = () -> { try { s.close(); } catch (IOException ignored) {} };
        inflight = closer;
        try {
            if (closed) throw new IOException("закрыто");
            s.connect(new InetSocketAddress(host, port), 8000);
            s.setSoTimeout(15000);
            OutputStream out = s.getOutputStream();
            String req = "GET " + path + " HTTP/1.1\r\n"
                    + "Host: " + host + (uri.getPort() > 0 ? ":" + port : "") + "\r\n"
                    + "User-Agent: " + UA + "\r\n"
                    + "Accept: */*\r\n"
                    + "Icy-MetaData: 1\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            InputStream in = new BufferedInputStream(s.getInputStream(), 1 << 15);
            String status = line(in);
            if (status == null) throw new EOFException("пустой ответ");
            String[] parts = status.split(" ", 3);
            int code;
            try { code = Integer.parseInt(parts.length > 1 ? parts[1].trim() : ""); }
            catch (NumberFormatException e) { throw new IOException("непонятный ответ: " + status); }
            Map<String, String> h = new HashMap<>();
            for (int i = 0; i < 100; i++) {
                String l = line(in);
                if (l == null || l.isEmpty()) break;
                int c = l.indexOf(':');
                if (c > 0) h.put(l.substring(0, c).trim().toLowerCase(Locale.ROOT), l.substring(c + 1).trim());
            }
            InputStream body = "chunked".equalsIgnoreCase(h.getOrDefault("transfer-encoding", "")) ? new Chunked(in) : in;
            return new Response(code, h, body, closer);
        } catch (IOException | RuntimeException e) {
            closer.run();
            throw e;
        }
    }

    /** Строка заголовка до CRLF (не длиннее 8 КБ), null — конец потока. */
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(80);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("слишком длинный заголовок");
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString(StandardCharsets.ISO_8859_1);
    }

    private Response https(String u) throws IOException {
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(u)).timeout(Duration.ofSeconds(15))
                    .setHeader("User-Agent", UA).setHeader("Icy-MetaData", "1").setHeader("Accept", "*/*").GET().build();
        } catch (IllegalArgumentException e) {
            throw MusicError.RADIO_UNAVAILABLE.fail("плохой адрес " + u);
        }
        HttpResponse<InputStream> r;
        java.util.concurrent.CompletableFuture<HttpResponse<InputStream>> f = HTTPS.sendAsync(req, HttpResponse.BodyHandlers.ofInputStream());
        inflight = () -> f.cancel(true);
        if (closed) f.cancel(true);
        try {
            r = f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("прервано");
        } catch (java.util.concurrent.CancellationException e) {
            throw new IOException("прервано");
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException(e.getCause());
        }
        Map<String, String> h = new HashMap<>();
        r.headers().map().forEach((k, v) -> { if (!v.isEmpty()) h.put(k.toLowerCase(Locale.ROOT), v.get(0)); });
        InputStream body = r.body();
        return new Response(r.statusCode(), h, body, () -> { try { body.close(); } catch (IOException ignored) {} });
    }

    /** Тело Transfer-Encoding: chunked. */
    private static final class Chunked extends InputStream {
        private final InputStream in;
        private int left;
        private boolean done;

        Chunked(InputStream in) { this.in = in; }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n <= 0 ? -1 : one[0] & 0xFF;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (done) return -1;
            if (left == 0) {
                String l = line(in);
                if (l != null && l.isEmpty()) l = line(in);   // CRLF после предыдущего куска
                if (l == null) { done = true; return -1; }
                int semi = l.indexOf(';');
                try { left = Integer.parseInt((semi >= 0 ? l.substring(0, semi) : l).trim(), 16); }
                catch (NumberFormatException e) { throw new IOException("chunked: " + l); }
                if (left == 0) { done = true; return -1; }
            }
            int n = in.read(b, off, Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }

        @Override public void close() throws IOException { in.close(); }
    }

    private static String userAgent() {
        String v;
        try { v = milk.oculusvisuals.OculusVisuals.version(); } catch (Throwable t) { v = "dev"; }
        return "OculusVisuals/" + v;
    }
}
