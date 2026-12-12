package milk.oculusvisuals.music.api;

import com.google.gson.JsonObject;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.ResolveResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Music Bridge API: единая точка для всех платформ. Интерфейс виджета знает только эти методы и универсальные модели —
 * откуда данные (свой сервер, открытые API платформ или демо), решает реализация.
 */
public interface MusicApi {
    record Page(List<MusicTrack> items, int total, int nextOffset) {}

    String name();

    /** POST /v1/resolve */
    CompletableFuture<ResolveResult> resolve(String url);

    /** GET /v1/tracks/{id} */
    CompletableFuture<MusicTrack> track(String id);

    /** GET /v1/tracks/{id}/playback */
    CompletableFuture<PlaybackInfo> playback(MusicTrack track, String quality);

    /** GET /v1/playlists/{id} */
    CompletableFuture<MusicCollection> playlist(String id);

    /** GET /v1/playlists/{id}/tracks */
    CompletableFuture<Page> playlistTracks(MusicCollection collection, int offset, int limit);

    /** GET /v1/search?q= — поиск по названию в источниках, которые можно играть в игре. */
    default CompletableFuture<List<MusicTrack>> search(String query) {
        return CompletableFuture.failedFuture(milk.oculusvisuals.music.model.MusicError.UNSUPPORTED_PLATFORM.fail("search"));
    }

    /** POST /v1/playback/state — только у своего сервера; локально состояние хранит сам мод. */
    default CompletableFuture<Void> saveState(JsonObject state) { return CompletableFuture.completedFuture(null); }

    /** GET /v1/playback/state */
    default CompletableFuture<JsonObject> loadState() { return CompletableFuture.completedFuture(null); }
}
