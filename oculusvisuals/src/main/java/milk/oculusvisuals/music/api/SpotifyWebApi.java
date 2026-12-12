package milk.oculusvisuals.music.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Официальный Spotify Web API со СВОИМИ ключами пользователя (client credentials, лежат только в его music.json):
 * читаем названия, исполнителей и списки треков. Звук Spotify не берём — он ищется в открытых источниках.
 */
final class SpotifyWebApi {
    private final String id, secret;
    private volatile String token;
    private volatile long expires;

    SpotifyWebApi(String id, String secret) { this.id = id; this.secret = secret; }

    boolean configured() { return id != null && !id.isBlank() && secret != null && !secret.isBlank(); }

    private CompletableFuture<String> token() {
        if (token != null && System.currentTimeMillis() < expires - 60_000) return CompletableFuture.completedFuture(token);
        String basic = Base64.getEncoder().encodeToString((id + ":" + secret).getBytes(StandardCharsets.UTF_8));
        HttpRequest req = Http.request("https://accounts.spotify.com/api/token").header("Authorization", "Basic " + basic)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")).build();
        return Http.json(req).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            token = Json.str(o, "access_token");
            expires = System.currentTimeMillis() + Json.num(o, "expires_in", 3600) * 1000;
            return token;
        });
    }

    private CompletableFuture<JsonObject> get(String path) {
        return token().thenCompose(t -> Http.json(Http.request("https://api.spotify.com/v1" + path).header("Authorization", "Bearer " + t).GET().build()))
                .thenApply(JsonElement::getAsJsonObject);
    }

    static MusicTrack track(JsonObject t, String albumTitle, String albumCover) {
        List<String> artists = new ArrayList<>();
        JsonElement arr = t.get("artists");
        if (arr instanceof JsonArray a) for (JsonElement x : a) artists.add(Json.str(x.getAsJsonObject(), "name", ""));
        JsonObject album = Json.obj(t, "album");
        String cover = albumCover;
        if (album != null) {
            JsonElement imgs = album.get("images");
            if (imgs instanceof JsonArray ia && !ia.isEmpty()) cover = Json.str(ia.get(0).getAsJsonObject(), "url");
            if (albumTitle == null) albumTitle = Json.str(album, "name");
        }
        String tid = Json.str(t, "id");
        boolean local = Json.bool(t, "is_local", false);
        return new MusicTrack("spotify:" + tid, Source.SPOTIFY, Json.str(t, "name", "Без названия"), String.join(", ", artists), albumTitle, cover,
                Json.num(t, "duration_ms", 0), PlaybackType.CLIENT, tid == null ? null : "https://open.spotify.com/track/" + tid,
                tid == null ? null : "spotify:track:" + tid, tid != null && !local, local ? "Локальный файл Spotify" : null);
    }

    CompletableFuture<MusicTrack> track(String trackId) { return get("/tracks/" + Http.enc(trackId)).thenApply(o -> track(o, null, null)); }

    CompletableFuture<MusicCollection> playlist(String plId) {
        return get("/playlists/" + Http.enc(plId) + "?fields=name,owner(display_name),images,tracks(total)").thenApply(o -> {
            JsonObject tr = Json.obj(o, "tracks"), owner = Json.obj(o, "owner");
            JsonElement imgs = o.get("images");
            String cover = imgs instanceof JsonArray ia && !ia.isEmpty() ? Json.str(ia.get(0).getAsJsonObject(), "url") : null;
            return new MusicCollection("spotify:playlist:" + plId, Source.SPOTIFY, MusicCollection.Kind.PLAYLIST, Json.str(o, "name", "Плейлист"),
                    owner == null ? "" : Json.str(owner, "display_name", ""), cover, (int) Json.num(tr, "total", -1),
                    "https://open.spotify.com/playlist/" + plId, "spotify:playlist:" + plId);
        });
    }

    CompletableFuture<MusicCollection> album(String albumId) {
        return get("/albums/" + Http.enc(albumId)).thenApply(o -> {
            JsonElement imgs = o.get("images");
            String cover = imgs instanceof JsonArray ia && !ia.isEmpty() ? Json.str(ia.get(0).getAsJsonObject(), "url") : null;
            List<String> artists = new ArrayList<>();
            if (o.get("artists") instanceof JsonArray a) for (JsonElement x : a) artists.add(Json.str(x.getAsJsonObject(), "name", ""));
            return new MusicCollection("spotify:album:" + albumId, Source.SPOTIFY, MusicCollection.Kind.ALBUM, Json.str(o, "name", "Альбом"),
                    String.join(", ", artists), cover, (int) Json.num(o, "total_tracks", -1), "https://open.spotify.com/album/" + albumId, "spotify:album:" + albumId);
        });
    }

    /** Страница треков плейлиста или альбома. */
    CompletableFuture<MusicApi.Page> tracks(MusicCollection c, int offset, int limit) {
        String[] p = c.id().split(":");
        boolean album = c.kind() == MusicCollection.Kind.ALBUM;
        String path = (album ? "/albums/" : "/playlists/") + Http.enc(p[2]) + "/tracks?offset=" + offset + "&limit=" + Math.min(limit, album ? 50 : 100);
        return get(path).thenApply(o -> {
            List<MusicTrack> items = new ArrayList<>();
            if (o.get("items") instanceof JsonArray a) for (JsonElement x : a) {
                JsonObject it = x.getAsJsonObject();
                JsonObject t = album ? it : Json.obj(it, "track");
                if (t != null && "track".equals(Json.str(t, "type", "track"))) items.add(track(t, album ? c.title() : null, album ? c.coverUrl() : null).withAlbum(c.title()));
            }
            int total = (int) Json.num(o, "total", -1);
            int next = Json.str(o, "next") != null ? offset + (album ? Math.min(limit, 50) : Math.min(limit, 100)) : -1;
            return new MusicApi.Page(items, total, next);
        });
    }
}
