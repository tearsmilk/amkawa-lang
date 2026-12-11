package milk.naovisual.music.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.naovisual.music.model.MusicCollection;
import milk.naovisual.music.model.MusicError;
import milk.naovisual.music.model.MusicTrack;
import milk.naovisual.music.model.PlaybackInfo;
import milk.naovisual.music.model.PlaybackType;
import milk.naovisual.music.model.ResolveResult;
import milk.naovisual.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Встроенная реализация Music Bridge без своего сервера — только открытые и разрешённые API:
 * Audius (публичный API, поток разрешён), oEmbed Spotify / YouTube / SoundCloud (название и обложка).
 * Spotify играет через официальный клиент, YouTube и SoundCloud — во внешнем плеере.
 */
public final class LocalMusicApi implements MusicApi {
    private static final String APP = "NaoVisual";
    private final String customHost;
    private volatile String audiusHost;
    private final Map<String, MusicTrack> tracks = new ConcurrentHashMap<>();
    private final Map<String, MusicCollection> collections = new ConcurrentHashMap<>();
    private final Map<String, List<MusicTrack>> collectionTracks = new ConcurrentHashMap<>();

    public LocalMusicApi(String customHost) { this.customHost = customHost; }

    @Override public String name() { return "Встроенный (без сервера)"; }

    @Override
    public CompletableFuture<ResolveResult> resolve(String url) {
        LinkParser.Link link = LinkParser.parse(url, customHost);
        if (link == null) return CompletableFuture.failedFuture(MusicError.INVALID_LINK.fail(url));
        return switch (link.source()) {
            case AUDIUS -> audiusResolve(link);
            case SPOTIFY -> oembed("https://open.spotify.com/oembed?url=" + Http.enc(link.url()), link);
            case YOUTUBE, YOUTUBE_MUSIC -> oembed("https://www.youtube.com/oembed?format=json&url=" + Http.enc(youtubeUrl(link)), link);
            case SOUNDCLOUD -> oembed("https://soundcloud.com/oembed?format=json&url=" + Http.enc(link.url()), link);
            case DIRECT -> {
                String name = link.url().replaceAll(".*/", "").replaceAll("\\.[^.]+$", "");
                MusicTrack t = remember(new MusicTrack("direct:" + link.url(), Source.DIRECT, java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8),
                        "", null, null, 0, PlaybackType.STREAM, link.url(), link.url(), true, null));
                yield CompletableFuture.completedFuture(new ResolveResult(t, null, List.of()));
            }
            case CUSTOM -> CompletableFuture.failedFuture(link.kind() == LinkParser.Kind.UNKNOWN
                    ? MusicError.UNSUPPORTED_PLATFORM.fail(url)
                    : MusicError.API_ERROR.fail("Свой сервис доступен только через сервер Music Bridge"));
        };
    }

    @Override
    public CompletableFuture<MusicTrack> track(String id) {
        MusicTrack t = tracks.get(id);
        return t != null ? CompletableFuture.completedFuture(t) : CompletableFuture.failedFuture(MusicError.UNAVAILABLE.fail(id));
    }

    @Override
    public CompletableFuture<PlaybackInfo> playback(MusicTrack t, String quality) {
        return switch (t.playback()) {
            case STREAM -> {
                if (t.source() == Source.AUDIUS) {
                    String trackId = t.id().substring("audius:".length());
                    yield audiusHost().thenApply(h -> new PlaybackInfo(PlaybackType.STREAM, h + "/v1/tracks/" + Http.enc(trackId) + "/stream?app_name=" + APP,
                            "mp3", t.pageUrl(), null, List.of()));
                }
                yield CompletableFuture.completedFuture(new PlaybackInfo(PlaybackType.STREAM, t.uri(), null, t.pageUrl(), null, List.of()));
            }
            case CLIENT -> CompletableFuture.completedFuture(new PlaybackInfo(PlaybackType.CLIENT, null, null, t.uri(),
                    "Играет в приложении " + t.source().title, List.of()));
            case EXTERNAL -> CompletableFuture.completedFuture(new PlaybackInfo(PlaybackType.EXTERNAL, null, null, t.pageUrl(),
                    t.source().title + " не разрешает играть звук вне своего плеера — откроется в браузере", List.of()));
            case UNAVAILABLE -> CompletableFuture.completedFuture(PlaybackInfo.unavailable(t.unavailableReason()));
        };
    }

    @Override
    public CompletableFuture<MusicCollection> playlist(String id) {
        MusicCollection c = collections.get(id);
        return c != null ? CompletableFuture.completedFuture(c) : CompletableFuture.failedFuture(MusicError.UNAVAILABLE.fail(id));
    }

    @Override
    public CompletableFuture<Page> playlistTracks(MusicCollection c, int offset, int limit) {
        List<MusicTrack> all = collectionTracks.getOrDefault(c.id(), List.of());
        int from = Math.min(offset, all.size()), to = Math.min(all.size(), offset + limit);
        List<MusicTrack> page = all.subList(from, to);
        return CompletableFuture.completedFuture(new Page(List.copyOf(page), all.size(), to < all.size() ? to : -1));
    }

    // ------------------------------------------------------------------ Audius
    private CompletableFuture<String> audiusHost() {
        if (audiusHost != null) return CompletableFuture.completedFuture(audiusHost);
        return Http.getJson("https://api.audius.co").thenApply(e -> {
            JsonArray hosts = e.getAsJsonObject().getAsJsonArray("data");
            if (hosts == null || hosts.isEmpty()) throw MusicError.API_ERROR.fail("Audius: нет узлов");
            audiusHost = hosts.get(0).getAsString().replaceAll("/+$", "");
            return audiusHost;
        });
    }

    private CompletableFuture<ResolveResult> audiusResolve(LinkParser.Link link) {
        return audiusHost().thenCompose(h -> Http.getJson(h + "/v1/resolve?app_name=" + APP + "&url=" + Http.enc(link.url())).thenCompose(e -> {
            JsonElement data = e.getAsJsonObject().get("data");
            if (data == null || data.isJsonNull()) throw MusicError.UNAVAILABLE.fail(link.url());
            JsonObject o = data.isJsonArray() ? data.getAsJsonArray().get(0).getAsJsonObject() : data.getAsJsonObject();
            if (o.has("playlist_name")) {
                String id = Json.str(o, "id");
                boolean album = Json.bool(o, "is_album", false);
                MusicCollection c = new MusicCollection("audius:" + id, Source.AUDIUS, album ? MusicCollection.Kind.ALBUM : MusicCollection.Kind.PLAYLIST,
                        Json.str(o, "playlist_name", "Плейлист"), userName(o), artwork(o), (int) Json.num(o, "track_count", -1), link.url(), null);
                return Http.getJson(h + "/v1/playlists/" + Http.enc(id) + "/tracks?app_name=" + APP).thenApply(te -> {
                    List<MusicTrack> list = new ArrayList<>();
                    JsonElement arr = te.getAsJsonObject().get("data");
                    if (arr instanceof JsonArray a) for (JsonElement x : a) list.add(remember(audiusTrack(x.getAsJsonObject()).withAlbum(c.title())));
                    MusicCollection full = new MusicCollection(c.id(), c.source(), c.kind(), c.title(), c.owner(), c.coverUrl(), list.size(), c.pageUrl(), null);
                    collections.put(full.id(), full);
                    collectionTracks.put(full.id(), list);
                    return new ResolveResult(null, full, list.subList(0, Math.min(50, list.size())));
                });
            }
            return CompletableFuture.completedFuture(new ResolveResult(remember(audiusTrack(o)), null, List.of()));
        }));
    }

    private static MusicTrack audiusTrack(JsonObject o) {
        boolean streamable = Json.bool(o, "is_streamable", true) && !Json.bool(o, "is_delete", false);
        String permalink = Json.str(o, "permalink");
        return new MusicTrack("audius:" + Json.str(o, "id"), Source.AUDIUS, Json.str(o, "title", "Без названия"), userName(o), null,
                artwork(o), Json.num(o, "duration", 0) * 1000, streamable ? PlaybackType.STREAM : PlaybackType.UNAVAILABLE,
                permalink == null ? null : "https://audius.co" + permalink, null, streamable, streamable ? null : "Трек закрыт автором");
    }

    private static String userName(JsonObject o) {
        JsonObject u = Json.obj(o, "user");
        return u == null ? "" : Json.str(u, "name", "");
    }

    private static String artwork(JsonObject o) {
        JsonObject a = Json.obj(o, "artwork");
        if (a == null) return null;
        String s = Json.str(a, "480x480");
        return s != null ? s : Json.str(a, "150x150");
    }

    // ------------------------------------------------------------------ oEmbed
    private CompletableFuture<ResolveResult> oembed(String endpoint, LinkParser.Link link) {
        return Http.getJson(endpoint).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            String title = Json.str(o, "title", link.source().title);
            String author = Json.str(o, "author_name", "");
            String cover = Json.str(o, "thumbnail_url");
            Source src = link.source();
            if (src == Source.SOUNDCLOUD && title.contains(" by ") && author.isBlank()) {
                int i = title.lastIndexOf(" by ");
                author = title.substring(i + 4);
                title = title.substring(0, i);
            }
            PlaybackType type = src == Source.SPOTIFY ? PlaybackType.CLIENT : PlaybackType.EXTERNAL;
            String uri = src == Source.SPOTIFY && link.id() != null ? "spotify:" + kindWord(link.kind()) + ":" + link.id() : null;
            if (link.kind() == LinkParser.Kind.PLAYLIST || link.kind() == LinkParser.Kind.ALBUM) {
                // без своего сервера список композиций этих платформ недоступен: коллекция играет целиком в их плеере
                MusicCollection c = new MusicCollection(src.name().toLowerCase() + ":" + link.id(), src,
                        link.kind() == LinkParser.Kind.ALBUM ? MusicCollection.Kind.ALBUM : MusicCollection.Kind.PLAYLIST,
                        title, author, cover, 1, link.url(), uri);
                MusicTrack whole = remember(new MusicTrack(c.id() + "#all", src, title,
                        (link.kind() == LinkParser.Kind.ALBUM ? "Альбом" : "Плейлист") + " целиком · " + src.title, title, cover, 0, type, link.url(), uri, true, null));
                collections.put(c.id(), c);
                collectionTracks.put(c.id(), List.of(whole));
                return new ResolveResult(null, c, List.of(whole));
            }
            MusicTrack t = remember(new MusicTrack(src.name().toLowerCase() + ":" + link.id(), src, title, author, null, cover, 0, type,
                    link.url(), uri, true, null));
            return new ResolveResult(t, null, List.of());
        });
    }

    private static String kindWord(LinkParser.Kind k) {
        return switch (k) { case ALBUM -> "album"; case PLAYLIST -> "playlist"; default -> "track"; };
    }

    private static String youtubeUrl(LinkParser.Link link) {
        if (link.kind() == LinkParser.Kind.TRACK && link.id() != null) return "https://www.youtube.com/watch?v=" + link.id();
        if (link.kind() == LinkParser.Kind.PLAYLIST && link.id() != null) return "https://www.youtube.com/playlist?list=" + link.id();
        return link.url();
    }

    private MusicTrack remember(MusicTrack t) {
        tracks.put(t.id(), t);
        return t;
    }
}
