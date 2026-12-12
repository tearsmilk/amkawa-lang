package milk.oculusvisuals.music.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.music.MusicSettings;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Spotify Connect: мод управляет устройством Spotify пользователя (обычно — браузерный Web Player на open.spotify.com)
 * через официальный Web API. Звук играет сам Spotify в браузере, в игру он не попадает — никаких обходов DRM.
 * <p>
 * Вход — OAuth 2.0 Authorization Code with PKCE (без секрета): локальный сервер на {@link SpotifyProtocol#REDIRECT_URI}
 * ловит code из браузера, refresh token хранится только в music.json пользователя, access token обновляется сам.
 * Все сетевые вызовы асинхронные (пул {@link Http#POOL}); изменения настроек — в главном потоке через {@code main}.
 */
public final class SpotifyConnect {
    /**
     * Встроенный Client ID (не секрет — PKCE без client secret). Пусто — встроенного нет, нужен свой.
     * Можно также положить его в ресурс assets/oculusvisuals/spotify_client_id.txt при сборке.
     */
    public static final String DEFAULT_CLIENT_ID = "";
    private static final String CLIENT_ID_RESOURCE = "/assets/oculusvisuals/spotify_client_id.txt";

    public enum Auth { SIGNED_OUT, WAITING_BROWSER, EXCHANGING, SIGNED_IN }

    private static String builtin;

    private final MusicSettings settings;
    private final Executor main;

    private volatile Auth auth;
    private volatile String authMessage;
    private volatile String accessToken;
    private volatile long accessExpires;
    private volatile CompletableFuture<String> refreshing;
    private volatile long backoffUntil;
    private volatile ServerSocket server;

    public SpotifyConnect(MusicSettings settings, Executor main) {
        this.settings = settings;
        this.main = main;
        this.auth = settings.spotifyRefreshToken.isBlank() ? Auth.SIGNED_OUT : Auth.SIGNED_IN;
    }

    // ================================================================================================ Client ID
    /** Встроенный Client ID: константа или ресурс в jar. Пусто — нет. */
    public static String builtinClientId() {
        if (builtin == null) {
            String id = DEFAULT_CLIENT_ID == null ? "" : DEFAULT_CLIENT_ID.trim();
            if (id.isEmpty()) {
                try (InputStream in = SpotifyConnect.class.getResourceAsStream(CLIENT_ID_RESOURCE)) {
                    if (in != null) id = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
                } catch (Exception ignored) {}
            }
            builtin = id;
        }
        return builtin;
    }

    /** Свой Client ID из music.json важнее встроенного. */
    public String clientId() {
        String own = settings.spotifyClientId == null ? "" : settings.spotifyClientId.trim();
        return own.isEmpty() ? builtinClientId() : own;
    }

    public boolean ownClientId() { return settings.spotifyClientId != null && !settings.spotifyClientId.isBlank(); }
    public boolean hasClientId() { return !clientId().isEmpty(); }

    // ================================================================================================ состояние
    public Auth auth() { return auth; }
    public String authMessage() { return authMessage; }
    public boolean signedIn() { return auth == Auth.SIGNED_IN && !settings.spotifyRefreshToken.isBlank(); }
    public String user() { return settings.spotifyUser; }
    public boolean rateLimited() { return System.currentTimeMillis() < backoffUntil; }

    // ================================================================================================ вход
    /** Открыть браузер на странице входа Spotify и ждать возврата на локальный адрес. */
    public void login() {
        String id = clientId();
        if (id.isEmpty()) { authMessage = "Сначала вставь Client ID своего приложения Spotify"; return; }
        stopServer();
        String verifier = SpotifyProtocol.verifier(), state = SpotifyProtocol.state();
        ServerSocket ss;
        try {
            ss = new ServerSocket(SpotifyProtocol.PORT, 8, InetAddress.getLoopbackAddress());
            ss.setSoTimeout(5 * 60_000);
        } catch (Exception e) {
            authMessage = "Порт " + SpotifyProtocol.PORT + " занят — закрой другую копию игры и попробуй снова";
            return;
        }
        server = ss;
        auth = Auth.WAITING_BROWSER;
        authMessage = "Подтверди вход в открывшемся браузере…";
        Thread t = new Thread(() -> waitCallback(ss, id, verifier, state), "OculusVisuals-Spotify-Login");
        t.setDaemon(true);
        t.start();
        milk.oculusvisuals.music.OpenLink.open(SpotifyProtocol.authorizeUrl(id, SpotifyProtocol.challenge(verifier), state));
    }

    public void cancelLogin() {
        stopServer();
        if (auth != Auth.SIGNED_IN) auth = settings.spotifyRefreshToken.isBlank() ? Auth.SIGNED_OUT : Auth.SIGNED_IN;
        authMessage = null;
    }

    public void logout() {
        stopServer();
        accessToken = null;
        auth = Auth.SIGNED_OUT;
        authMessage = null;
        main.execute(() -> {
            settings.spotifyRefreshToken = "";
            settings.spotifyUser = "";
            settings.save();
        });
    }

    private void stopServer() {
        ServerSocket s = server;
        server = null;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    /** Локальный HTTP-сервер на один ответ: ждём GET /callback?code=…&state=… */
    private void waitCallback(ServerSocket ss, String clientId, String verifier, String state) {
        try (ss) {
            while (!ss.isClosed()) {
                try (Socket s = ss.accept()) {
                    s.setSoTimeout(5000);
                    String line = readLine(s.getInputStream());
                    if (line == null || !line.startsWith("GET ")) { respond(s.getOutputStream(), 400, "Неверный запрос"); continue; }
                    String target = line.split(" ")[1];
                    URI u = URI.create("http://127.0.0.1" + target);
                    if (!"/callback".equals(u.getPath())) { respond(s.getOutputStream(), 404, "Не найдено"); continue; }
                    Map<String, String> q = SpotifyProtocol.query(u.getRawQuery());
                    if (!state.equals(q.get("state"))) { respond(s.getOutputStream(), 400, "Ответ не от этого входа — попробуй ещё раз из игры."); continue; }
                    if (q.containsKey("error")) {
                        respond(s.getOutputStream(), 200, "Вход отменён. Можно закрыть вкладку.");
                        fail("access_denied".equals(q.get("error")) ? "Вход отменён" : "Spotify: " + q.get("error"));
                        return;
                    }
                    String code = q.get("code");
                    if (code == null) { respond(s.getOutputStream(), 400, "Нет кода входа"); continue; }
                    respond(s.getOutputStream(), 200, "Готово! Spotify подключён к OculusVisuals — возвращайся в игру. Вкладку можно закрыть.");
                    exchange(clientId, code, verifier);
                    return;
                }
            }
        } catch (SocketTimeoutException e) {
            fail("Время входа вышло — нажми «Войти» ещё раз");
        } catch (Exception e) {
            if (server == ss) fail("Вход прерван: " + e.getMessage());
        } finally {
            if (server == ss) server = null;
        }
    }

    private void fail(String message) {
        auth = settings.spotifyRefreshToken.isBlank() ? Auth.SIGNED_OUT : Auth.SIGNED_IN;
        authMessage = message;
    }

    private static String readLine(InputStream in) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0 && c != '\n') { if (c != '\r') sb.append((char) c); if (sb.length() > 8192) break; }
        return c < 0 && sb.isEmpty() ? null : sb.toString();
    }

    private static void respond(OutputStream out, int code, String text) throws java.io.IOException {
        String html = "<!doctype html><html lang=\"ru\"><head><meta charset=\"utf-8\"><title>OculusVisuals · Spotify</title></head>"
                + "<body style=\"font-family:Georgia,serif;background:#F5F1EA;color:#2B2A27;display:flex;align-items:center;justify-content:center;height:100vh;margin:0\">"
                + "<div style=\"max-width:480px;text-align:center\"><h2 style=\"color:#D97757\">OculusVisuals</h2><p>" + text + "</p></div></body></html>";
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : code == 404 ? " Not Found" : " Bad Request") + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private void exchange(String clientId, String code, String verifier) {
        auth = Auth.EXCHANGING;
        authMessage = "Получаю доступ…";
        tokenRequest(SpotifyProtocol.tokenBody(clientId, code, verifier), null).thenCompose(tok -> get("/me")).whenComplete((me, err) -> {
            if (err != null) {
                OculusVisuals.LOGGER.warn("Spotify: вход не удался: {}", err.toString());
                main.execute(() -> { settings.spotifyRefreshToken = ""; settings.save(); });
                fail("Не удалось войти: " + detail(err));
                return;
            }
            String name = me == null ? "" : Json.str(me, "display_name", Json.str(me, "id", ""));
            main.execute(() -> { settings.spotifyUser = name; settings.save(); });
            auth = Auth.SIGNED_IN;
            authMessage = null;
        });
    }

    /** Короткое описание ошибки для строки состояния. */
    public static String detail(Throwable t) {
        MusicError e = MusicError.of(t);
        while (t != null && !(t instanceof MusicError.Failure) && t.getCause() != null && t.getCause() != t) t = t.getCause();
        String d = t instanceof MusicError.Failure f ? f.detail : null;
        return d == null || d.isBlank() ? e.title : e.title + " (" + d + ")";
    }

    // ================================================================================================ токены
    private CompletableFuture<SpotifyProtocol.Token> tokenRequest(String body, String previousRefresh) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(SpotifyProtocol.TOKEN)).timeout(Duration.ofSeconds(15))
                .header("User-Agent", Http.UA).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
        return Http.CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(resp -> {
            JsonObject o = null;
            try { o = JsonParser.parseString(resp.body()).getAsJsonObject(); } catch (Exception ignored) {}
            if (resp.statusCode() != 200 || o == null || Json.str(o, "access_token") == null) {
                String why = o == null ? "HTTP " + resp.statusCode() : Json.str(o, "error_description", Json.str(o, "error", "HTTP " + resp.statusCode()));
                throw MusicError.SPOTIFY_LOGIN.fail(why);
            }
            SpotifyProtocol.Token tok = SpotifyProtocol.parseToken(o, previousRefresh);
            accessToken = tok.access();
            accessExpires = System.currentTimeMillis() + tok.expiresInSec() * 1000;
            if (tok.refresh() != null && !tok.refresh().equals(settings.spotifyRefreshToken)) {
                String r = tok.refresh();
                settings.spotifyRefreshToken = r;      // сразу — чтобы следующий запрос не взял старый
                main.execute(settings::save);
            }
            return tok;
        });
    }

    private CompletableFuture<String> token() {
        String t = accessToken;
        if (t != null && System.currentTimeMillis() < accessExpires - 60_000) return CompletableFuture.completedFuture(t);
        return refresh();
    }

    private synchronized CompletableFuture<String> refresh() {
        CompletableFuture<String> r = refreshing;
        if (r != null && !r.isDone()) return r;
        String rt = settings.spotifyRefreshToken;
        if (rt == null || rt.isBlank() || clientId().isEmpty()) return CompletableFuture.failedFuture(MusicError.SPOTIFY_LOGIN.fail(null));
        r = tokenRequest(SpotifyProtocol.refreshBody(clientId(), rt), rt).thenApply(SpotifyProtocol.Token::access);
        r.whenComplete((v, err) -> {
            if (err != null && MusicError.of(err) == MusicError.SPOTIFY_LOGIN) {
                // refresh token отозван или Client ID сменился — нужен новый вход
                auth = Auth.SIGNED_OUT;
                authMessage = "Сессия Spotify истекла — войди снова";
                main.execute(() -> { settings.spotifyRefreshToken = ""; settings.save(); });
            }
        });
        refreshing = r;
        return r;
    }

    // ================================================================================================ вызовы API
    public CompletableFuture<JsonObject> get(String path) { return call("GET", path, null, false); }

    private CompletableFuture<JsonObject> put(String path, JsonElement body) { return call("PUT", path, body, false); }

    private CompletableFuture<JsonObject> post(String path) { return call("POST", path, null, false); }

    /** Запрос к Web API: 401 — обновить токен и повторить один раз, 429 — пауза по Retry-After, 204 — null. */
    private CompletableFuture<JsonObject> call(String method, String path, JsonElement body, boolean retried) {
        if (System.currentTimeMillis() < backoffUntil) return CompletableFuture.failedFuture(MusicError.SPOTIFY_RATE_LIMIT.fail(null));
        return token().thenCompose(t -> {
            HttpRequest.BodyPublisher pub = body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8);
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(SpotifyProtocol.API + path)).timeout(Duration.ofSeconds(15))
                    .header("User-Agent", Http.UA).header("Accept", "application/json").header("Authorization", "Bearer " + t)
                    .method(method, pub);
            if (body != null) b.header("Content-Type", "application/json");
            return Http.CLIENT.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }).thenCompose(resp -> {
            int code = resp.statusCode();
            if (code == 401 && !retried) { accessToken = null; return call(method, path, body, true); }
            if (code >= 200 && code < 300) {
                String s = resp.body();
                if (s == null || s.isBlank()) return CompletableFuture.completedFuture(null);
                try {
                    JsonElement e = JsonParser.parseString(s);
                    return CompletableFuture.completedFuture(e.isJsonObject() ? e.getAsJsonObject() : null);
                } catch (Exception e) {
                    return CompletableFuture.completedFuture(null);   // плеер иногда отвечает 200 с непустым не-JSON
                }
            }
            if (code == 429) {
                long sec = resp.headers().firstValue("Retry-After").map(v -> { try { return Long.parseLong(v.trim()); } catch (Exception e) { return 5L; } }).orElse(5L);
                backoffUntil = System.currentTimeMillis() + Math.max(1, Math.min(600, sec)) * 1000;
            }
            throw errorFor(code, SpotifyProtocol.reason(resp.body()));
        });
    }

    /** Код ответа плеера → понятная ошибка. */
    public static MusicError.Failure errorFor(int code, String reason) {
        String r = reason == null ? "" : reason;
        if (code == 401) return MusicError.SPOTIFY_LOGIN.fail(reason);
        if (code == 429) return MusicError.SPOTIFY_RATE_LIMIT.fail(null);
        if (r.equals("PREMIUM_REQUIRED") || (code == 403 && r.toLowerCase().contains("premium"))) return MusicError.SPOTIFY_PREMIUM.fail(null);
        if (r.equals("NO_ACTIVE_DEVICE") || (code == 404 && r.toLowerCase().contains("device"))) return MusicError.SPOTIFY_NO_DEVICE.fail(null);
        if (code == 403) return MusicError.RESTRICTED.fail(reason);
        if (code == 404) return MusicError.UNAVAILABLE.fail(reason);
        return MusicError.API_ERROR.fail(reason == null ? "HTTP " + code : reason);
    }

    // ================================================================================================ библиотека
    public CompletableFuture<SpotifyProtocol.Page<MusicCollection>> playlists(int offset) {
        return get("/me/playlists?limit=50&offset=" + offset).thenApply(o -> SpotifyProtocol.parsePlaylists(o, offset));
    }

    /** Сколько «Любимых треков» (для строки в списке). */
    public CompletableFuture<Integer> likedCount() {
        return get("/me/tracks?limit=1").thenApply(o -> (int) Json.num(o, "total", -1));
    }

    /** Страница треков коллекции; у плейлиста сначала новый адрес /items, при ошибке — старый /tracks. */
    public CompletableFuture<SpotifyProtocol.Page<MusicTrack>> items(MusicCollection c, int offset, int limit) {
        CompletableFuture<JsonObject> f = get(SpotifyProtocol.itemsPath(c, offset, limit, false));
        if (c.kind() == MusicCollection.Kind.PLAYLIST && !SpotifyProtocol.LIKED_ID.equals(c.id())) {
            f = f.exceptionallyCompose(err -> {
                MusicError e = MusicError.of(err);
                return e == MusicError.UNAVAILABLE || e == MusicError.RESTRICTED || e == MusicError.API_ERROR
                        ? get(SpotifyProtocol.itemsPath(c, offset, limit, true)) : CompletableFuture.failedFuture(err);
            });
        }
        return f.thenApply(o -> SpotifyProtocol.parseItems(o, c, offset));
    }

    public CompletableFuture<MusicCollection> playlist(String id) {
        return get("/playlists/" + Http.enc(id) + "?fields=id,type,name,uri,owner(display_name),images,items(total),tracks(total)")
                .thenApply(SpotifyProtocol::collection);
    }

    public CompletableFuture<MusicCollection> album(String id) {
        return get("/albums/" + Http.enc(id)).thenApply(SpotifyProtocol::collection);
    }

    public CompletableFuture<MusicTrack> track(String id) {
        return get("/tracks/" + Http.enc(id)).thenApply(o -> SpotifyProtocol.track(o, null, null));
    }

    // ================================================================================================ плеер
    public CompletableFuture<List<SpotifyProtocol.Device>> devices() {
        return get("/me/player/devices").thenApply(SpotifyProtocol::parseDevices);
    }

    public CompletableFuture<SpotifyProtocol.State> state() {
        return get("/me/player?additional_types=track,episode").thenApply(o -> SpotifyProtocol.parseState(o, System.currentTimeMillis()));
    }

    /** Включить на устройстве: контекст (плейлист/альбом) с треком или список uris. */
    public CompletableFuture<JsonObject> play(String deviceId, String contextUri, List<String> uris, String offsetUri, int offsetIndex, long positionMs) {
        return put(SpotifyProtocol.withDevice("/me/player/play", deviceId), SpotifyProtocol.playBody(contextUri, uris, offsetUri, offsetIndex, positionMs));
    }

    public CompletableFuture<JsonObject> resume(String deviceId) { return put(SpotifyProtocol.withDevice("/me/player/play", deviceId), null); }
    public CompletableFuture<JsonObject> pause(String deviceId) { return put(SpotifyProtocol.withDevice("/me/player/pause", deviceId), null); }
    public CompletableFuture<JsonObject> next(String deviceId) { return post(SpotifyProtocol.withDevice("/me/player/next", deviceId)); }
    public CompletableFuture<JsonObject> previous(String deviceId) { return post(SpotifyProtocol.withDevice("/me/player/previous", deviceId)); }

    public CompletableFuture<JsonObject> seek(String deviceId, long ms) {
        return put(SpotifyProtocol.withDevice("/me/player/seek?position_ms=" + Math.max(0, ms), deviceId), null);
    }

    public CompletableFuture<JsonObject> volume(String deviceId, int percent) {
        return put(SpotifyProtocol.withDevice("/me/player/volume?volume_percent=" + Math.max(0, Math.min(100, percent)), deviceId), null);
    }

    public CompletableFuture<JsonObject> shuffle(String deviceId, boolean on) {
        return put(SpotifyProtocol.withDevice("/me/player/shuffle?state=" + on, deviceId), null);
    }

    public CompletableFuture<JsonObject> repeat(String deviceId, String state) {
        return put(SpotifyProtocol.withDevice("/me/player/repeat?state=" + state, deviceId), null);
    }

    /** Перенести воспроизведение на устройство (play=false — не запускать). */
    public CompletableFuture<JsonObject> transfer(String deviceId, boolean play) {
        JsonObject o = new JsonObject();
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        a.add(deviceId);
        o.add("device_ids", a);
        o.addProperty("play", play);
        return put("/me/player", o);
    }
}
