package milk.oculusvisuals.music.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import milk.oculusvisuals.music.model.MusicError;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Общий HTTP-клиент музыки: один маленький пул потоков на всё (никаких потоков «на трек»), всё асинхронно. */
public final class Http {
    public static final String UA = "OculusVisuals-MusicBridge/1.0";
    private static final AtomicInteger N = new AtomicInteger();
    public static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "OculusVisuals-Music-Net-" + N.incrementAndGet());
        t.setDaemon(true);
        return t;
    });
    public static final HttpClient CLIENT = HttpClient.newBuilder()
            .executor(POOL)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private Http() {}

    public static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    public static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).header("User-Agent", UA).header("Accept", "application/json");
    }

    public static CompletableFuture<JsonElement> getJson(String url) { return json(request(url).GET().build()); }

    public static CompletableFuture<JsonElement> postJson(String url, JsonElement body) {
        return json(request(url).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build());
    }

    public static CompletableFuture<JsonElement> json(HttpRequest req) {
        return CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((resp, err) -> {
                    if (err != null) throw MusicError.of(err) == MusicError.OFFLINE || err.getCause() instanceof IOException
                            ? MusicError.OFFLINE.fail(err.toString()) : MusicError.API_ERROR.fail(err.toString());
                    JsonElement body = null;
                    try { body = JsonParser.parseString(resp.body()); } catch (Exception ignored) {}
                    int code = resp.statusCode();
                    if (code >= 200 && code < 300 && body != null) return body;
                    throw errorFor(code, body);
                });
    }

    /** Код ответа (и поле error.code от Music Bridge) → состояние виджета. */
    static MusicError.Failure errorFor(int code, JsonElement body) {
        String apiCode = null, message = null;
        try {
            var err = body.getAsJsonObject().getAsJsonObject("error");
            apiCode = err.get("code").getAsString();
            if (err.has("message")) message = err.get("message").getAsString();
        } catch (Exception ignored) {}
        if (apiCode != null) {
            MusicError e = switch (apiCode) {
                case "invalid_link" -> MusicError.INVALID_LINK;
                case "unsupported_platform", "unsupported" -> MusicError.UNSUPPORTED_PLATFORM;
                case "unavailable", "not_found" -> MusicError.UNAVAILABLE;
                case "auth_required" -> MusicError.AUTH_REQUIRED;
                case "restricted" -> MusicError.RESTRICTED;
                default -> MusicError.API_ERROR;
            };
            return e.fail(message);
        }
        return switch (code) {
            case 400 -> MusicError.INVALID_LINK.fail("HTTP 400");
            case 401 -> MusicError.AUTH_REQUIRED.fail("HTTP 401");
            case 403, 451 -> MusicError.RESTRICTED.fail("HTTP " + code);
            case 404, 410 -> MusicError.UNAVAILABLE.fail("HTTP " + code);
            default -> MusicError.API_ERROR.fail("HTTP " + code);
        };
    }
}
