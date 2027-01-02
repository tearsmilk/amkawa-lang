package milk.oculusvisuals.music.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.ResolveResult;
import milk.oculusvisuals.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Свой сервер Music Bridge (адрес — в настройках). Ключи платформ живут на сервере, не в jar. */
public final class RemoteMusicApi implements MusicApi {
    private final String base;
    private final String device;

    public RemoteMusicApi(String baseUrl, String deviceId) {
        this.base = baseUrl.replaceAll("/+$", "");
        this.device = deviceId;
    }

    @Override public String name() { return "Music Bridge · " + base; }

    @Override
    public CompletableFuture<ResolveResult> resolve(String url) {
        JsonObject body = new JsonObject();
        body.addProperty("url", url);
        return Http.postJson(base + "/v1/resolve", body).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            if (o.has("collection") && o.get("collection").isJsonObject()) {
                return new ResolveResult(null, collection(o.getAsJsonObject("collection")), tracks(o.get("tracks")));
            }
            return new ResolveResult(track(Json.obj(o, "track")), null, List.of());
        });
    }

    @Override
    public CompletableFuture<MusicTrack> track(String id) {
        return Http.getJson(base + "/v1/tracks/" + Http.enc(id)).thenApply(e -> track(e.getAsJsonObject()));
    }

    @Override
    public CompletableFuture<PlaybackInfo> playback(MusicTrack t, String quality) {
        String q = quality == null || quality.isBlank() ? "" : "?quality=" + Http.enc(quality);
        return Http.getJson(base + "/v1/tracks/" + Http.enc(t.id()) + "/playback" + q).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            List<String> qualities = new ArrayList<>();
            if (o.has("qualities") && o.get("qualities").isJsonArray()) o.getAsJsonArray("qualities").forEach(x -> qualities.add(x.getAsString()));
            String url = Json.str(o, "url");
            if (url != null && url.startsWith("/")) url = base + url;   // сервер может отдавать свой прокси-путь
            return new PlaybackInfo(PlaybackType.parse(Json.str(o, "type")), url, Json.str(o, "format"),
                    Json.str(o, "uri"), Json.str(o, "message"), qualities);
        });
    }

    @Override
    public CompletableFuture<MusicCollection> playlist(String id) {
        return Http.getJson(base + "/v1/playlists/" + Http.enc(id)).thenApply(e -> collection(e.getAsJsonObject()));
    }

    @Override
    public CompletableFuture<Page> playlistTracks(MusicCollection c, int offset, int limit) {
        return Http.getJson(base + "/v1/playlists/" + Http.enc(c.id()) + "/tracks?offset=" + offset + "&limit=" + limit).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            List<MusicTrack> items = tracks(o.get("items"));
            int total = (int) Json.num(o, "total", -1);
            int next = (int) Json.num(o, "next_offset", items.size() < limit ? -1 : offset + items.size());
            return new Page(items, total, next);
        });
    }

    @Override
    public CompletableFuture<List<MusicTrack>> search(String query) {
        return Http.getJson(base + "/v1/search?q=" + Http.enc(query)).thenApply(e -> tracks(e.isJsonObject() ? e.getAsJsonObject().get("items") : e));
    }

    @Override
    public CompletableFuture<Void> saveState(JsonObject state) {
        state.addProperty("device", device);
        return Http.postJson(base + "/v1/playback/state", state).thenApply(x -> null);
    }

    @Override
    public CompletableFuture<JsonObject> loadState() {
        return Http.getJson(base + "/v1/playback/state?device=" + Http.enc(device)).thenApply(e -> e.isJsonObject() ? e.getAsJsonObject() : null);
    }

    public String syncUrl() { return base.replaceFirst("^http", "ws") + "/v1/sync?device=" + Http.enc(device); }

    // --- разбор универсальной схемы -------------------------------------------------------------
    static MusicTrack track(JsonObject o) {
        if (o == null) throw milk.oculusvisuals.music.model.MusicError.UNAVAILABLE.fail("empty track");
        return new MusicTrack(Json.str(o, "id"), Source.parse(Json.str(o, "source")), Json.str(o, "title", "Без названия"),
                Json.str(o, "artist", ""), Json.str(o, "album"), Json.str(o, "cover"), Json.num(o, "duration_ms", 0),
                PlaybackType.parse(Json.str(o, "playback")), Json.str(o, "url"), Json.str(o, "uri"),
                Json.bool(o, "available", true), Json.str(o, "reason"));
    }

    static MusicCollection collection(JsonObject o) {
        return new MusicCollection(Json.str(o, "id"), Source.parse(Json.str(o, "source")),
                "album".equalsIgnoreCase(Json.str(o, "kind")) ? MusicCollection.Kind.ALBUM : MusicCollection.Kind.PLAYLIST,
                Json.str(o, "title", "Плейлист"), Json.str(o, "owner", ""), Json.str(o, "cover"), (int) Json.num(o, "total", -1),
                Json.str(o, "url"), Json.str(o, "uri"));
    }

    static List<MusicTrack> tracks(JsonElement e) {
        List<MusicTrack> out = new ArrayList<>();
        if (e instanceof JsonArray a) for (JsonElement x : a) if (x.isJsonObject()) out.add(track(x.getAsJsonObject()));
        return out;
    }
}
