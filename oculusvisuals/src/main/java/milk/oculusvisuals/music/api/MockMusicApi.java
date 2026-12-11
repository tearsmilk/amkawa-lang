package milk.oculusvisuals.music.api;

import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.ResolveResult;
import milk.oculusvisuals.music.model.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Тестовый Mock API (режим «Демо» в настройках): явно помеченные демо-данные, без обращения к платформам и без звука.
 * Нужен, чтобы проверить интерфейс без сети и без сервера. Не выдаёт себя за ответы настоящих платформ.
 */
public final class MockMusicApi implements MusicApi {
    private final List<MusicTrack> demo = new ArrayList<>();
    private final MusicCollection playlist = new MusicCollection("mock:pl", Source.CUSTOM, MusicCollection.Kind.PLAYLIST,
            "Демо-плейлист", "Mock API", null, 120, null, null);

    public MockMusicApi() {
        for (int i = 1; i <= 120; i++) {
            demo.add(new MusicTrack("mock:" + i, Source.CUSTOM, "Демо-трек " + i, "Mock API", playlist.title(), null,
                    (120 + i * 7L % 180) * 1000, i % 9 == 0 ? PlaybackType.UNAVAILABLE : PlaybackType.EXTERNAL, null, null,
                    i % 9 != 0, i % 9 == 0 ? "Демо: недоступная композиция" : null));
        }
    }

    @Override public String name() { return "Демо (Mock API)"; }

    @Override
    public CompletableFuture<ResolveResult> resolve(String url) {
        if (url == null || url.isBlank()) return CompletableFuture.failedFuture(MusicError.INVALID_LINK.fail(url));
        return CompletableFuture.completedFuture(new ResolveResult(null, playlist, demo.subList(0, 50)));
    }

    @Override
    public CompletableFuture<MusicTrack> track(String id) {
        return demo.stream().filter(t -> t.id().equals(id)).findFirst().map(CompletableFuture::completedFuture)
                .orElse(CompletableFuture.failedFuture(MusicError.UNAVAILABLE.fail(id)));
    }

    @Override
    public CompletableFuture<PlaybackInfo> playback(MusicTrack t, String quality) {
        return CompletableFuture.completedFuture(t.available() ? new PlaybackInfo(PlaybackType.EXTERNAL, null, null, null, "Демо: звука нет", List.of())
                : PlaybackInfo.unavailable(t.unavailableReason()));
    }

    @Override public CompletableFuture<MusicCollection> playlist(String id) { return CompletableFuture.completedFuture(playlist); }

    @Override
    public CompletableFuture<Page> playlistTracks(MusicCollection c, int offset, int limit) {
        int to = Math.min(demo.size(), offset + limit);
        return CompletableFuture.completedFuture(new Page(List.copyOf(demo.subList(Math.min(offset, to), to)), demo.size(), to < demo.size() ? to : -1));
    }
}
