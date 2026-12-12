package milk.oculusvisuals.music.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Источники, которые официально разрешают играть полные треки в сторонних приложениях: Audius и Jamendo (с ключом). */
public final class OpenSources {
    static final String APP = "OculusVisuals";
    private static volatile String audiusHost;

    private OpenSources() {}

    public static CompletableFuture<String> audiusHost() {
        if (audiusHost != null) return CompletableFuture.completedFuture(audiusHost);
        return Http.getJson("https://api.audius.co").thenApply(e -> {
            JsonArray hosts = e.getAsJsonObject().getAsJsonArray("data");
            audiusHost = hosts == null || hosts.isEmpty() ? "https://api.audius.co" : hosts.get(0).getAsString().replaceAll("/+$", "");
            return audiusHost;
        });
    }

    public static String audiusStream(String host, String trackId) {
        return host + "/v1/tracks/" + Http.enc(trackId) + "/stream?app_name=" + APP;
    }

    static MusicTrack audiusTrack(JsonObject o) {
        boolean streamable = Json.bool(o, "is_streamable", true) && !Json.bool(o, "is_delete", false);
        String permalink = Json.str(o, "permalink");
        JsonObject u = Json.obj(o, "user"), art = Json.obj(o, "artwork");
        String cover = art == null ? null : Json.str(art, "480x480") != null ? Json.str(art, "480x480") : Json.str(art, "150x150");
        return new MusicTrack("audius:" + Json.str(o, "id"), Source.AUDIUS, Json.str(o, "title", "Без названия"), u == null ? "" : Json.str(u, "name", ""),
                null, cover, Json.num(o, "duration", 0) * 1000, streamable ? PlaybackType.STREAM : PlaybackType.UNAVAILABLE,
                permalink == null ? null : "https://audius.co" + permalink, null, streamable, streamable ? null : "Трек закрыт автором");
    }

    /** Поиск по всем открытым источникам: сначала Audius, затем Jamendo (если задан ключ). */
    public static CompletableFuture<List<MusicTrack>> search(String query, String jamendoClientId, int limit) {
        CompletableFuture<List<MusicTrack>> audius = audiusHost().thenCompose(h ->
                Http.getJson(h + "/v1/tracks/search?app_name=" + APP + "&limit=" + limit + "&query=" + Http.enc(query))).thenApply(e -> {
            List<MusicTrack> out = new ArrayList<>();
            JsonElement data = e.getAsJsonObject().get("data");
            if (data instanceof JsonArray a) for (JsonElement x : a) out.add(audiusTrack(x.getAsJsonObject()));
            return out;
        }).exceptionally(t -> new ArrayList<>());
        if (jamendoClientId == null || jamendoClientId.isBlank()) return audius;
        CompletableFuture<List<MusicTrack>> jamendo = Http.getJson("https://api.jamendo.com/v3.0/tracks/?format=json&audioformat=mp32&include=musicinfo&limit=" + limit
                + "&client_id=" + Http.enc(jamendoClientId) + "&search=" + Http.enc(query)).thenApply(e -> {
            List<MusicTrack> out = new ArrayList<>();
            JsonElement res = e.getAsJsonObject().get("results");
            if (res instanceof JsonArray a) for (JsonElement x : a) {
                JsonObject o = x.getAsJsonObject();
                String audio = Json.str(o, "audio");
                boolean ok = audio != null && !audio.isBlank();
                out.add(new MusicTrack("jamendo:" + Json.str(o, "id"), Source.CUSTOM, Json.str(o, "name", "Без названия"), Json.str(o, "artist_name", ""),
                        Json.str(o, "album_name"), Json.str(o, "image"), Json.num(o, "duration", 0) * 1000,
                        ok ? PlaybackType.STREAM : PlaybackType.UNAVAILABLE, Json.str(o, "shareurl"), audio, ok, ok ? null : "Нет потока"));
            }
            return out;
        }).exceptionally(t -> new ArrayList<>());
        return audius.thenCombine(jamendo, (a, b) -> { List<MusicTrack> all = new ArrayList<>(a); all.addAll(b); return all; });
    }

    /** Найти ту же песню в открытых источниках. */
    public static CompletableFuture<MusicTrack> match(String title, String artist, long durationMs, String jamendoClientId, boolean allowVersions) {
        String q = (artist == null ? "" : artist + " ") + Matcher.norm(title);
        return search(q.trim(), jamendoClientId, 15).thenCompose(found -> {
            MusicTrack m = Matcher.best(title, artist, durationMs, found, allowVersions);
            if (m != null || artist == null || artist.isBlank()) return CompletableFuture.completedFuture(m);
            // вторая попытка: только название (у загрузок исполнитель часто в названии)
            return search(Matcher.norm(title), jamendoClientId, 15).thenApply(f2 -> Matcher.best(title, artist, durationMs, f2, allowVersions));
        });
    }
}
