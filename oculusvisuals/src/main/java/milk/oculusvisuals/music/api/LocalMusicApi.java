package milk.oculusvisuals.music.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.music.MusicSettings;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.ResolveResult;
import milk.oculusvisuals.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Встроенный Music Bridge без своего сервера. Звук — только из источников, которые разрешают играть полные треки
 * в сторонних приложениях (Audius, Jamendo с ключом), прямых ссылок и своих файлов. Ссылки Spotify / YouTube /
 * SoundCloud дают название и исполнителя (oEmbed или официальный Spotify API со своими ключами), а сама песня
 * ищется в открытых источниках и играет прямо в игре.
 */
public final class LocalMusicApi implements MusicApi {
    private final MusicSettings s;
    private final SpotifyWebApi spotify;
    private final Map<String, MusicTrack> tracks = new ConcurrentHashMap<>();
    private final Map<String, MusicCollection> collections = new ConcurrentHashMap<>();
    private final Map<String, List<MusicTrack>> collectionTracks = new ConcurrentHashMap<>();
    private final Map<String, MusicTrack> matches = new ConcurrentHashMap<>();

    public LocalMusicApi(MusicSettings settings) {
        this.s = settings;
        this.spotify = new SpotifyWebApi(settings.spotifyClientId, settings.spotifyClientSecret);
    }

    @Override public String name() { return "Встроенный · Audius" + (s.jamendoClientId.isBlank() ? "" : " + Jamendo"); }

    @Override
    public CompletableFuture<List<MusicTrack>> search(String query) {
        return OpenSources.search(query, s.jamendoClientId, 30).thenApply(list -> { list.forEach(this::remember); return list; });
    }

    @Override
    public CompletableFuture<ResolveResult> resolve(String url) {
        LinkParser.Link link = LinkParser.parse(url, s.customHost);
        if (link == null) return CompletableFuture.failedFuture(MusicError.INVALID_LINK.fail(url));
        return switch (link.source()) {
            case AUDIUS -> audiusResolve(link);
            case SPOTIFY -> spotify.configured() && link.id() != null ? spotifyResolve(link)
                    : oembed("https://open.spotify.com/oembed?url=" + Http.enc(link.url()), link);
            case YOUTUBE, YOUTUBE_MUSIC -> oembed("https://www.youtube.com/oembed?format=json&url=" + Http.enc(youtubeUrl(link)), link);
            case SOUNDCLOUD -> oembed("https://soundcloud.com/oembed?format=json&url=" + Http.enc(link.url()), link);
            case DIRECT -> {
                String name = link.url().replaceAll(".*/", "").replaceAll("\\.[^.]+$", "");
                MusicTrack t = remember(new MusicTrack("direct:" + link.url(), Source.DIRECT, java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8),
                        "", null, null, 0, PlaybackType.STREAM, link.url(), link.url(), true, null));
                yield CompletableFuture.completedFuture(new ResolveResult(t, null, List.of()));
            }
            case RADIO -> CompletableFuture.failedFuture(MusicError.UNSUPPORTED_PLATFORM.fail("радио — во вкладке «Радио»"));
            case CUSTOM -> CompletableFuture.failedFuture(link.kind() == LinkParser.Kind.UNKNOWN
                    ? MusicError.UNSUPPORTED_PLATFORM.fail(url) : MusicError.API_ERROR.fail("Свой сервис — через сервер Music Bridge"));
        };
    }

    /** Свои файлы — коллекция «Мои треки». */
    public ResolveResult local(List<MusicTrack> files) {
        MusicCollection c = new MusicCollection("local:all", Source.DIRECT, MusicCollection.Kind.PLAYLIST, "Мои треки", "", null, files.size(), null, null);
        files.forEach(this::remember);
        collections.put(c.id(), c);
        collectionTracks.put(c.id(), files);
        return new ResolveResult(null, c, files.subList(0, Math.min(50, files.size())));
    }

    @Override
    public CompletableFuture<MusicTrack> track(String id) {
        MusicTrack t = tracks.get(id);
        return t != null ? CompletableFuture.completedFuture(t) : CompletableFuture.failedFuture(MusicError.UNAVAILABLE.fail(id));
    }

    @Override
    public CompletableFuture<PlaybackInfo> playback(MusicTrack t, String quality) {
        if (t.playback() == PlaybackType.UNAVAILABLE || !t.available()) return CompletableFuture.completedFuture(PlaybackInfo.unavailable(t.unavailableReason()));
        if (t.playback() == PlaybackType.STREAM) return streamOf(t, null);
        // ссылка Spotify / YouTube / SoundCloud: ищем ту же песню там, где её можно играть в игре
        if (t.id().endsWith("#all")) {
            return CompletableFuture.completedFuture(s.fallback.equals("app") ? appPlayback(t)
                    : PlaybackInfo.unavailable("Для плейлиста " + t.source().title + " нужны свои ключи Spotify API (music.json)"));
        }
        MusicTrack cached = matches.get(t.id());
        CompletableFuture<MusicTrack> m = cached != null ? CompletableFuture.completedFuture(cached)
                : OpenSources.match(t.title(), t.artist(), t.durationMs(), s.jamendoClientId, s.allowVersions);
        return m.thenCompose(found -> {
            if (found != null) {
                matches.put(t.id(), found);
                return streamOf(found, "Звук: " + found.source().title + " — " + found.line());
            }
            return CompletableFuture.completedFuture(s.fallback.equals("app") ? appPlayback(t) : PlaybackInfo.unavailable("Нет в открытых источниках"));
        });
    }

    private CompletableFuture<PlaybackInfo> streamOf(MusicTrack t, String note) {
        if (t.source() == Source.AUDIUS) {
            String id = t.id().substring("audius:".length());
            return OpenSources.audiusHost().thenApply(h -> new PlaybackInfo(PlaybackType.STREAM, OpenSources.audiusStream(h, id), "mp3", t.pageUrl(), note, List.of()));
        }
        return CompletableFuture.completedFuture(new PlaybackInfo(PlaybackType.STREAM, t.uri(), null, t.pageUrl(), note, List.of()));
    }

    private static PlaybackInfo appPlayback(MusicTrack t) {
        return t.source() == Source.SPOTIFY
                ? new PlaybackInfo(PlaybackType.CLIENT, null, null, t.uri(), "Играет в приложении Spotify", List.of())
                : new PlaybackInfo(PlaybackType.EXTERNAL, null, null, t.pageUrl(), "Открыто во внешнем плеере", List.of());
    }

    @Override
    public CompletableFuture<MusicCollection> playlist(String id) {
        MusicCollection c = collections.get(id);
        return c != null ? CompletableFuture.completedFuture(c) : CompletableFuture.failedFuture(MusicError.UNAVAILABLE.fail(id));
    }

    @Override
    public CompletableFuture<Page> playlistTracks(MusicCollection c, int offset, int limit) {
        if (c.id().startsWith("spotify:") && spotify.configured() && !collectionTracks.containsKey(c.id())) {
            return spotify.tracks(c, offset, limit).thenApply(p -> { p.items().forEach(this::remember); return p; });
        }
        List<MusicTrack> all = collectionTracks.getOrDefault(c.id(), List.of());
        int from = Math.min(offset, all.size()), to = Math.min(all.size(), offset + limit);
        return CompletableFuture.completedFuture(new Page(List.copyOf(all.subList(from, to)), all.size(), to < all.size() ? to : -1));
    }

    // ------------------------------------------------------------------ Spotify (свои ключи)
    private CompletableFuture<ResolveResult> spotifyResolve(LinkParser.Link link) {
        return switch (link.kind()) {
            case TRACK -> spotify.track(link.id()).thenApply(t -> new ResolveResult(remember(t), null, List.of()));
            case PLAYLIST, ALBUM -> (link.kind() == LinkParser.Kind.ALBUM ? spotify.album(link.id()) : spotify.playlist(link.id()))
                    .thenCompose(c -> { collections.put(c.id(), c); return spotify.tracks(c, 0, 50).thenApply(p -> {
                        p.items().forEach(this::remember);
                        return new ResolveResult(null, new MusicCollection(c.id(), c.source(), c.kind(), c.title(), c.owner(), c.coverUrl(),
                                p.total() >= 0 ? p.total() : c.total(), c.pageUrl(), c.uri()), p.items());
                    }); });
            default -> oembed("https://open.spotify.com/oembed?url=" + Http.enc(link.url()), link);
        };
    }

    // ------------------------------------------------------------------ Audius
    private CompletableFuture<ResolveResult> audiusResolve(LinkParser.Link link) {
        return OpenSources.audiusHost().thenCompose(h -> Http.getJson(h + "/v1/resolve?app_name=" + OpenSources.APP + "&url=" + Http.enc(link.url())).thenCompose(e -> {
            JsonElement data = e.getAsJsonObject().get("data");
            if (data == null || data.isJsonNull()) throw MusicError.UNAVAILABLE.fail(link.url());
            JsonObject o = data.isJsonArray() ? data.getAsJsonArray().get(0).getAsJsonObject() : data.getAsJsonObject();
            if (o.has("playlist_name")) {
                String id = Json.str(o, "id");
                boolean album = Json.bool(o, "is_album", false);
                JsonObject art = Json.obj(o, "artwork"), user = Json.obj(o, "user");
                String cover = art == null ? null : Json.str(art, "480x480");
                MusicCollection c = new MusicCollection("audius:" + id, Source.AUDIUS, album ? MusicCollection.Kind.ALBUM : MusicCollection.Kind.PLAYLIST,
                        Json.str(o, "playlist_name", "Плейлист"), user == null ? "" : Json.str(user, "name", ""), cover, (int) Json.num(o, "track_count", -1), link.url(), null);
                return Http.getJson(h + "/v1/playlists/" + Http.enc(id) + "/tracks?app_name=" + OpenSources.APP).thenApply(te -> {
                    List<MusicTrack> list = new ArrayList<>();
                    if (te.getAsJsonObject().get("data") instanceof com.google.gson.JsonArray a)
                        for (JsonElement x : a) list.add(remember(OpenSources.audiusTrack(x.getAsJsonObject()).withAlbum(c.title())));
                    MusicCollection full = new MusicCollection(c.id(), c.source(), c.kind(), c.title(), c.owner(), c.coverUrl(), list.size(), c.pageUrl(), null);
                    collections.put(full.id(), full);
                    collectionTracks.put(full.id(), list);
                    return new ResolveResult(null, full, list.subList(0, Math.min(50, list.size())));
                });
            }
            return CompletableFuture.completedFuture(new ResolveResult(remember(OpenSources.audiusTrack(o)), null, List.of()));
        }));
    }

    // ------------------------------------------------------------------ oEmbed (название и обложка)
    private CompletableFuture<ResolveResult> oembed(String endpoint, LinkParser.Link link) {
        return Http.getJson(endpoint).thenApply(e -> {
            JsonObject o = e.getAsJsonObject();
            String title = Json.str(o, "title", link.source().title);
            String author = Json.str(o, "author_name", "");
            String cover = Json.str(o, "thumbnail_url");
            Source src = link.source();
            if (src == Source.SOUNDCLOUD && title.contains(" by ")) {
                int i = title.lastIndexOf(" by ");
                if (author.isBlank()) author = title.substring(i + 4);
                title = title.substring(0, i);
            }
            if (src == Source.YOUTUBE || src == Source.YOUTUBE_MUSIC) {
                author = author.replaceAll("(?i)\\s*(vevo|- topic|official)$", "").trim();
                int dash = title.indexOf(" - ");
                if (dash > 0) { author = title.substring(0, dash).trim(); title = title.substring(dash + 3).trim(); }
            }
            PlaybackType type = src == Source.SPOTIFY ? PlaybackType.CLIENT : PlaybackType.EXTERNAL;
            String uri = src == Source.SPOTIFY && link.id() != null ? "spotify:" + kindWord(link.kind()) + ":" + link.id() : null;
            if (link.kind() == LinkParser.Kind.PLAYLIST || link.kind() == LinkParser.Kind.ALBUM) {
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
