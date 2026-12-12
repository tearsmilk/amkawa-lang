package milk.oculusvisuals.music.audio;

import milk.oculusvisuals.music.api.Http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Сетевой поток с переподключением: при обрыве открывает заново с заголовком Range с того же байта (до 4 попыток).
 * Данные идут потоком — файл целиком в память не грузится.
 */
final class ResilientStream extends InputStream {
    private final String url;
    private InputStream in;
    private long pos;
    private long length = -1;
    private boolean rangeOk;
    private int retries;
    private volatile boolean closed;

    ResilientStream(String url, long startAt) throws IOException {
        this.url = url;
        open(startAt);
    }

    long length() { return length; }
    boolean supportsRange() { return rangeOk; }
    String contentType;

    private void open(long from) throws IOException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", Http.UA);
        if (from > 0) b.header("Range", "bytes=" + from + "-");
        HttpResponse<InputStream> r;
        try {
            r = Http.CLIENT.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        }
        int code = r.statusCode();
        if (code >= 400) {
            r.body().close();
            throw new HttpStatusException(code);
        }
        contentType = r.headers().firstValue("Content-Type").orElse("");
        rangeOk = code == 206;
        long len = r.headers().firstValueAsLong("Content-Length").orElse(-1);
        if (code == 206) {
            String cr = r.headers().firstValue("Content-Range").orElse("");
            int slash = cr.lastIndexOf('/');
            if (slash > 0) try { length = Long.parseLong(cr.substring(slash + 1).trim()); } catch (NumberFormatException ignored) {}
        } else if (len > 0) {
            length = len;
        }
        in = r.body();
        if (from > 0 && code != 206) in.skipNBytes(from);   // сервер не умеет Range — пропускаем вручную
        pos = from;
    }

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
            try {
                int n = in.read(b, off, len);
                if (n > 0) { pos += n; retries = 0; }
                return n;
            } catch (IOException e) {
                if (closed || retries >= 4 || e instanceof HttpStatusException) throw e;
                retries++;
                try { Thread.sleep(400L * retries); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw e; }
                try { in.close(); } catch (IOException ignored) {}
                open(pos);
            }
        }
    }

    @Override
    public void close() throws IOException {
        closed = true;
        in.close();
    }

    static final class HttpStatusException extends IOException {
        final int code;
        HttpStatusException(int code) { super("HTTP " + code); this.code = code; }
    }
}
