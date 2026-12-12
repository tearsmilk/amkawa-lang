package milk.oculusvisuals.music.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Чистая часть Spotify Connect без сети и без Minecraft: PKCE, адреса и тела запросов, разбор ответов Web API.
 * Всё здесь проверяется юнит-тестами.
 */
public final class SpotifyProtocol {
    /** Порт локального сервера для возврата из браузера. Этот адрес пользователь вписывает в Redirect URI своего приложения. */
    public static final int PORT = 43821;
    public static final String REDIRECT_URI = "http://127.0.0.1:" + PORT + "/callback";
    public static final String AUTHORIZE = "https://accounts.spotify.com/authorize";
    public static final String TOKEN = "https://accounts.spotify.com/api/token";
    public static final String API = "https://api.spotify.com/v1";
    public static final String SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing "
            + "playlist-read-private playlist-read-collaborative user-library-read";
    /** Особый id коллекции «Любимые треки» (у неё нет context_uri — играем списком uris). */
    public static final String LIKED_ID = "spotify:liked";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String VERIFIER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";

    private SpotifyProtocol() {}

    // ================================================================================================ PKCE
    /** code_verifier по RFC 7636: 43–128 символов из [A-Z a-z 0-9 - . _ ~]. */
    public static String verifier() { return verifier(64); }

    public static String verifier(int len) {
        len = Math.max(43, Math.min(128, len));
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(VERIFIER_CHARS.charAt(RANDOM.nextInt(VERIFIER_CHARS.length())));
        return sb.toString();
    }

    /** code_challenge = BASE64URL(SHA-256(verifier)) без «=». */
    public static String challenge(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Случайный state против подделки ответа. */
    public static String state() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    // ================================================================================================ запросы
    public static String form(Map<String, String> fields) {
        return fields.entrySet().stream().map(e -> Http.enc(e.getKey()) + "=" + Http.enc(e.getValue())).collect(Collectors.joining("&"));
    }

    public static String authorizeUrl(String clientId, String challenge, String state) {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("client_id", clientId);
        q.put("response_type", "code");
        q.put("redirect_uri", REDIRECT_URI);
        q.put("code_challenge_method", "S256");
        q.put("code_challenge", challenge);
        q.put("state", state);
        q.put("scope", SCOPES);
        return AUTHORIZE + "?" + form(q);
    }

    public static String tokenBody(String clientId, String code, String verifier) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("grant_type", "authorization_code");
        f.put("code", code);
        f.put("redirect_uri", REDIRECT_URI);
        f.put("client_id", clientId);
        f.put("code_verifier", verifier);
        return form(f);
    }

    public static String refreshBody(String clientId, String refreshToken) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("grant_type", "refresh_token");
        f.put("refresh_token", refreshToken);
        f.put("client_id", clientId);
        return form(f);
    }

    /** Путь с device_id (если выбран). */
    public static String withDevice(String path, String deviceId) {
        if (deviceId == null || deviceId.isBlank()) return path;
        return path + (path.contains("?") ? "&" : "?") + "device_id=" + Http.enc(deviceId);
    }

    /**
     * Тело PUT /me/player/play. contextUri — плейлист / альбом (offset — uri трека внутри); без контекста — список uris
     * (тогда offset — позиция в нём). positionMs — с какого места.
     */
    public static JsonObject playBody(String contextUri, List<String> uris, String offsetUri, int offsetIndex, long positionMs) {
        JsonObject o = new JsonObject();
        if (contextUri != null && !contextUri.isBlank()) {
            o.addProperty("context_uri", contextUri);
            if (offsetUri != null && !offsetUri.isBlank()) {
                JsonObject off = new JsonObject();
                off.addProperty("uri", offsetUri);
                o.add("offset", off);
            } else if (offsetIndex > 0) {
                JsonObject off = new JsonObject();
                off.addProperty("position", offsetIndex);
                o.add("offset", off);
            }
        } else if (uris != null && !uris.isEmpty()) {
            JsonArray a = new JsonArray();
            uris.forEach(a::add);
            o.add("uris", a);
            if (offsetIndex > 0 && offsetIndex < uris.size()) {
                JsonObject off = new JsonObject();
                off.addProperty("position", offsetIndex);
                o.add("offset", off);
            }
        }
        if (positionMs > 0) o.addProperty("position_ms", positionMs);
        return o;
    }

    /** Режим повтора Spotify: off / context / track. */
    public static String repeatState(boolean on, boolean one) { return one ? "track" : on ? "context" : "off"; }

    /** Адрес страницы коллекции / треков: у плейлиста с 2026 года — /items (старый /tracks — запасной). */
    public static String itemsPath(MusicCollection c, int offset, int limit, boolean legacy) {
        if (LIKED_ID.equals(c.id())) return "/me/tracks?offset=" + offset + "&limit=" + Math.min(50, limit);
        String id = c.id().substring(c.id().lastIndexOf(':') + 1);
        if (c.kind() == MusicCollection.Kind.ALBUM) return "/albums/" + Http.enc(id) + "/tracks?offset=" + offset + "&limit=" + Math.min(50, limit);
        return "/playlists/" + Http.enc(id) + (legacy ? "/tracks" : "/items") + "?offset=" + offset + "&limit=" + Math.min(50, limit);
    }

    // ================================================================================================ ответы
    public record Token(String access, String refresh, long expiresInSec) {}

    public record Device(String id, String name, String type, boolean active, boolean restricted, int volume) {
        /** Браузерный плеер open.spotify.com называется «Web Player (Chrome)» и т. п. */
        public boolean webPlayer() { return name != null && name.toLowerCase().contains("web player"); }
    }

    /** Состояние плеера из GET /me/player. track == null — ничего не выбрано (или реклама / подкаст без данных). */
    public record State(boolean playing, long progressMs, long durationMs, MusicTrack track, String contextUri,
                        boolean shuffle, String repeat, Device device, long fetchedAt) {
        /** Позиция «сейчас» с учётом времени с последнего опроса. */
        public long positionNow(long nowMs) {
            long p = progressMs + (playing ? Math.max(0, nowMs - fetchedAt) : 0);
            return durationMs > 0 ? Math.min(durationMs, p) : p;
        }
    }

    public record Page<T>(List<T> items, int total, int nextOffset) {}

    public static Token parseToken(JsonObject o, String previousRefresh) {
        String refresh = Json.str(o, "refresh_token");
        return new Token(Json.str(o, "access_token"), refresh == null || refresh.isBlank() ? previousRefresh : refresh, Json.num(o, "expires_in", 3600));
    }

    public static List<Device> parseDevices(JsonObject o) {
        List<Device> out = new ArrayList<>();
        if (o != null && o.get("devices") instanceof JsonArray a) for (JsonElement e : a) {
            if (e.isJsonObject()) out.add(device(e.getAsJsonObject()));
        }
        return out;
    }

    static Device device(JsonObject d) {
        return new Device(Json.str(d, "id"), Json.str(d, "name", "Устройство"), Json.str(d, "type", ""), Json.bool(d, "is_active", false),
                Json.bool(d, "is_restricted", false), (int) Json.num(d, "volume_percent", -1));
    }

    /**
     * Какое устройство взять: сохранённое (если оно есть в списке), иначе браузерный Web Player, иначе активное,
     * иначе первое без ограничений. null — устройств нет.
     */
    public static Device pickDevice(List<Device> list, String preferredId) {
        if (list == null || list.isEmpty()) return null;
        if (preferredId != null && !preferredId.isBlank()) for (Device d : list) if (preferredId.equals(d.id())) return d;
        for (Device d : list) if (d.webPlayer() && !d.restricted()) return d;
        for (Device d : list) if (d.active() && !d.restricted()) return d;
        for (Device d : list) if (!d.restricted()) return d;
        return list.get(0);
    }

    /** Разбор GET /me/player (тело пустое при 204 — тогда state == null). */
    public static State parseState(JsonObject o, long now) {
        if (o == null) return null;
        JsonObject item = Json.obj(o, "item");
        MusicTrack track = null;
        long dur = 0;
        if (item != null && "track".equals(Json.str(item, "type", "track"))) {
            track = track(item, null, null);
            dur = track.durationMs();
        } else if (item != null) {
            dur = Json.num(item, "duration_ms", 0);
            String img = firstImage(item.get("images"));
            track = new MusicTrack("spotify:" + Json.str(item, "id", "item"), Source.SPOTIFY, Json.str(item, "name", "Без названия"),
                    Json.obj(item, "show") != null ? Json.str(Json.obj(item, "show"), "name", "") : "", null, img, dur, PlaybackType.CONNECT,
                    null, Json.str(item, "uri"), true, null);
        }
        JsonObject ctx = Json.obj(o, "context");
        JsonObject dev = Json.obj(o, "device");
        return new State(Json.bool(o, "is_playing", false), Json.num(o, "progress_ms", 0), dur, track, ctx == null ? null : Json.str(ctx, "uri"),
                Json.bool(o, "shuffle_state", false), Json.str(o, "repeat_state", "off"), dev == null ? null : device(dev), now);
    }

    /** Трек Web API → MusicTrack (режим CONNECT: играет устройство Spotify, не игра). */
    public static MusicTrack track(JsonObject t, String albumTitle, String albumCover) {
        List<String> artists = new ArrayList<>();
        if (t.get("artists") instanceof JsonArray a) for (JsonElement x : a) if (x.isJsonObject()) artists.add(Json.str(x.getAsJsonObject(), "name", ""));
        JsonObject album = Json.obj(t, "album");
        String cover = albumCover;
        if (album != null) {
            String img = firstImage(album.get("images"));
            if (img != null) cover = img;
            if (albumTitle == null) albumTitle = Json.str(album, "name");
        }
        String tid = Json.str(t, "id");
        String uri = Json.str(t, "uri", tid == null ? null : "spotify:track:" + tid);
        boolean local = Json.bool(t, "is_local", false);
        boolean playable = Json.bool(t, "is_playable", true);
        return new MusicTrack("spotify:" + (tid != null ? tid : uri), Source.SPOTIFY, Json.str(t, "name", "Без названия"), String.join(", ", artists),
                albumTitle, cover, Json.num(t, "duration_ms", 0), PlaybackType.CONNECT, tid == null ? null : "https://open.spotify.com/track/" + tid,
                uri, uri != null && playable, !playable ? "Недоступно в вашем регионе" : local ? "Локальный файл Spotify" : null);
    }

    /** Самая подходящая картинка: первая (Spotify отдаёт от большой к маленькой). */
    static String firstImage(JsonElement imgs) {
        if (imgs instanceof JsonArray ia) for (JsonElement e : ia) {
            if (e.isJsonObject()) { String u = Json.str(e.getAsJsonObject(), "url"); if (u != null) return u; }
        }
        return null;
    }

    /** Страница GET /me/playlists → коллекции. */
    public static Page<MusicCollection> parsePlaylists(JsonObject o, int offset) {
        List<MusicCollection> out = new ArrayList<>();
        if (o != null && o.get("items") instanceof JsonArray a) for (JsonElement e : a) {
            if (!e.isJsonObject()) continue;
            MusicCollection c = collection(e.getAsJsonObject());
            if (c != null) out.add(c);
        }
        return new Page<>(out, (int) Json.num(o, "total", -1), Json.str(o, "next") != null ? offset + out.size() : -1);
    }

    /** Плейлист или альбом (из списка или GET /playlists/{id}, /albums/{id}). */
    public static MusicCollection collection(JsonObject o) {
        String id = Json.str(o, "id");
        if (id == null) return null;
        boolean album = "album".equals(Json.str(o, "type"));
        JsonObject owner = Json.obj(o, "owner");
        String by = owner != null ? Json.str(owner, "display_name", "") : "";
        if (album && o.get("artists") instanceof JsonArray ar) {
            List<String> names = new ArrayList<>();
            for (JsonElement x : ar) if (x.isJsonObject()) names.add(Json.str(x.getAsJsonObject(), "name", ""));
            by = String.join(", ", names);
        }
        // с 2026 года количество — в items.total, раньше было в tracks.total
        JsonObject cnt = Json.obj(o, "items") != null ? Json.obj(o, "items") : Json.obj(o, "tracks");
        int total = cnt != null ? (int) Json.num(cnt, "total", -1) : (int) Json.num(o, "total_tracks", -1);
        String kind = album ? "album" : "playlist";
        return new MusicCollection("spotify:" + kind + ":" + id, Source.SPOTIFY, album ? MusicCollection.Kind.ALBUM : MusicCollection.Kind.PLAYLIST,
                Json.str(o, "name", album ? "Альбом" : "Плейлист"), by, firstImage(o.get("images")), total,
                "https://open.spotify.com/" + kind + "/" + id, Json.str(o, "uri", "spotify:" + kind + ":" + id));
    }

    public static MusicCollection liked(int total) {
        return new MusicCollection(LIKED_ID, Source.SPOTIFY, MusicCollection.Kind.PLAYLIST, "Любимые треки", "Spotify", null, total,
                "https://open.spotify.com/collection/tracks", null);
    }

    /** Страница треков плейлиста (items[].item или старое items[].track), альбома (items[] — сами треки) или «Любимых». */
    public static Page<MusicTrack> parseItems(JsonObject o, MusicCollection c, int offset) {
        boolean album = c.kind() == MusicCollection.Kind.ALBUM;
        List<MusicTrack> out = new ArrayList<>();
        int seen = 0;
        if (o != null && o.get("items") instanceof JsonArray a) for (JsonElement e : a) {
            seen++;
            if (!e.isJsonObject()) continue;
            JsonObject it = e.getAsJsonObject();
            JsonObject t = album ? it : Json.obj(it, "item") != null ? Json.obj(it, "item") : Json.obj(it, "track");
            if (t == null || !"track".equals(Json.str(t, "type", "track"))) continue;
            MusicTrack mt = track(t, album ? c.title() : null, album ? c.coverUrl() : null);
            out.add(album ? mt.withAlbum(c.title()) : mt);
        }
        return new Page<>(out, (int) Json.num(o, "total", -1), Json.str(o, "next") != null ? offset + seen : -1);
    }

    /** Код ошибки плеера из тела ({"error":{"status":403,"message":"…","reason":"PREMIUM_REQUIRED"}}). */
    public static String reason(String body) {
        try {
            JsonObject err = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error");
            String r = Json.str(err, "reason");
            return r != null ? r : Json.str(err, "message");
        } catch (Exception e) {
            return null;
        }
    }

    /** Разбор строки запроса /callback?code=…&state=… */
    public static Map<String, String> query(String q) {
        Map<String, String> m = new LinkedHashMap<>();
        if (q == null) return m;
        for (String kv : q.split("&")) {
            int eq = kv.indexOf('=');
            if (eq <= 0) continue;
            m.put(java.net.URLDecoder.decode(kv.substring(0, eq), StandardCharsets.UTF_8), java.net.URLDecoder.decode(kv.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return m;
    }
}
