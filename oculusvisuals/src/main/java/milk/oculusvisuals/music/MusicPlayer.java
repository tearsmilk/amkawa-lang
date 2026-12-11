package milk.oculusvisuals.music;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.music.api.LocalMusicApi;
import milk.oculusvisuals.music.api.MockMusicApi;
import milk.oculusvisuals.music.api.MusicApi;
import milk.oculusvisuals.music.api.RemoteMusicApi;
import milk.oculusvisuals.music.audio.AudioEngine;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.ResolveResult;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Плеер Music Bridge: очередь, случайный порядок, повтор, автопереключение, состояние и ошибки для виджета.
 * Всё состояние меняется в главном потоке (ответы API приходят через mc.execute), рендер его только читает.
 * Живёт независимо от меню, мира и сервера.
 */
public final class MusicPlayer {
    public enum Status { IDLE, SEARCHING, LOADING_TRACK, LOADING_PLAYLIST, BUFFERING, PLAYING, PAUSED, CLIENT, EXTERNAL, ERROR }
    public enum Repeat { OFF, ALL, ONE }

    private static MusicPlayer instance;

    public static MusicPlayer get() {
        if (instance == null) instance = new MusicPlayer();
        return instance;
    }

    private final MusicSettings settings = MusicSettings.get();
    private AudioEngine engine;
    private MusicApi api;
    private String apiKey = "";

    private String sourceUrl = "";
    private MusicCollection collection;
    private final List<MusicTrack> queue = new ArrayList<>();
    private final List<Integer> order = new ArrayList<>();
    private int total = -1, nextOffset = -1;
    private boolean loadingMore;
    private int index = -1;
    private MusicTrack current;
    private PlaybackInfo playback;
    private Status status = Status.IDLE;
    private MusicError error;
    private long changedAt = System.currentTimeMillis();
    private long loadToken;
    private volatile boolean endedFlag;
    private boolean autoPaused;
    private int ticks;
    private boolean restored;

    private MusicPlayer() {}

    // ------------------------------------------------------------------ доступ
    public MusicSettings settings() { return settings; }
    public Status status() { return status; }
    public MusicError error() { return error; }
    public MusicTrack current() { return current; }
    public MusicCollection collection() { return collection; }
    public List<MusicTrack> queue() { return queue; }
    public int index() { return index; }
    public int total() { return total < 0 ? queue.size() : total; }
    public boolean hasMore() { return nextOffset >= 0; }
    public long changedAt() { return changedAt; }
    public PlaybackInfo playback() { return playback; }
    public String sourceUrl() { return sourceUrl; }
    public boolean shuffle() { return settings.shuffle; }
    public Repeat repeat() { try { return Repeat.valueOf(settings.repeat); } catch (Exception e) { return Repeat.OFF; } }
    public String apiName() { return api().name(); }

    public AudioEngine engine() {
        if (engine == null) {
            engine = new AudioEngine();
            engine.setVolume(settings.volume);
            engine.setMuted(settings.muted);
            engine.setFades(settings.smoothVolume);
            engine.onEnded(e -> endedFlag = true);
            engine.onError(e -> Minecraft.getInstance().execute(() -> { if (status != Status.ERROR) fail(e); }));
        }
        return engine;
    }

    public MusicApi api() {
        String key = settings.apiMode + "|" + settings.apiUrl + "|" + settings.customHost + "|" + settings.jamendoClientId + "|"
                + settings.spotifyClientId + "|" + settings.spotifyClientSecret + "|" + settings.fallback + "|" + settings.allowVersions;
        if (api == null || !key.equals(apiKey)) {
            apiKey = key;
            api = switch (settings.apiMode) {
                case "remote" -> settings.apiUrl.isBlank() ? new LocalMusicApi(settings) : new RemoteMusicApi(settings.apiUrl, settings.deviceId);
                case "mock" -> new MockMusicApi();
                default -> new LocalMusicApi(settings);
            };
        }
        return api;
    }

    /** Режим воспроизведения текущего трека. */
    public PlaybackType mode() { return playback == null ? PlaybackType.UNAVAILABLE : playback.type(); }

    public boolean isPlaying() {
        return switch (mode()) {
            case STREAM -> engine != null && (engine.state() == AudioEngine.State.PLAYING || engine.state() == AudioEngine.State.BUFFERING);
            case CLIENT -> SpotifyClient.now() != null ? SpotifyClient.now().playing() : status == Status.CLIENT;
            default -> false;
        };
    }

    public double position() {
        if (mode() == PlaybackType.STREAM && engine != null) return engine.position();
        if (mode() == PlaybackType.CLIENT && SpotifyClient.now() != null) return SpotifyClient.now().position();
        return 0;
    }

    public double duration() {
        if (mode() == PlaybackType.STREAM && engine != null && engine.duration() > 0) return engine.duration();
        if (mode() == PlaybackType.CLIENT && SpotifyClient.now() != null) return SpotifyClient.now().duration();
        return current == null ? 0 : current.durationMs() / 1000.0;
    }

    /** Название/исполнитель/обложка для показа: в режиме Spotify — то, что реально играет в приложении. */
    public MusicTrack display() {
        if (current == null) return null;
        SpotifyClient.Now n = mode() == PlaybackType.CLIENT ? SpotifyClient.now() : null;
        if (n == null || n.title() == null || n.title().isBlank()) return current;
        return new MusicTrack(current.id(), current.source(), n.title(), n.artist(), n.album(),
                n.artwork() == null || n.artwork().isBlank() ? current.coverUrl() : n.artwork(),
                (long) (n.duration() * 1000), current.playback(), current.pageUrl(), current.uri(), true, null);
    }

    // ------------------------------------------------------------------ загрузка
    public void load(String url) { load(url, settings.autoplay, 0, 0); }

    private void load(String url, boolean autoplay, int startIndex, double startPos) {
        if (url == null || url.isBlank()) { fail(MusicError.INVALID_LINK); return; }
        if (url.equals("local:")) { loadLocal(); return; }
        if (url.equals("fav:")) { loadFavorites(autoplay, startIndex, startPos); return; }
        long token = ++loadToken;
        sourceUrl = url.trim();
        error = null;
        status = Status.LOADING_TRACK;
        api().resolve(sourceUrl).whenComplete((res, err) -> Minecraft.getInstance().execute(() -> {
            if (token != loadToken) return;
            if (err != null) { fail(MusicError.of(err)); return; }
            applyResolve(res, autoplay, startIndex, startPos);
        }));
    }

    private void applyResolve(ResolveResult res, boolean autoplay, int startIndex, double startPos) {
        stopPlayback();
        queue.clear();
        collection = res.collection();
        if (res.isCollection()) {
            queue.addAll(res.firstPage());
            total = collection.total();
            nextOffset = res.firstPage().size() < Math.max(1, total) ? res.firstPage().size() : -1;
            if (queue.isEmpty() && nextOffset < 0) nextOffset = 0;
            status = Status.LOADING_PLAYLIST;
        } else {
            queue.add(res.track());
            total = 1;
            nextOffset = -1;
        }
        rebuildOrder();
        settings.lastUrl = sourceUrl;
        settings.save();
        if (queue.isEmpty()) { loadMore(() -> afterQueue(autoplay, startIndex, startPos)); return; }
        afterQueue(autoplay, startIndex, startPos);
    }

    private void afterQueue(boolean autoplay, int startIndex, double startPos) {
        if (queue.isEmpty()) { fail(MusicError.UNAVAILABLE); return; }
        int i = Math.max(0, Math.min(queue.size() - 1, startIndex));
        if (autoplay) playIndex(i, startPos);
        else {
            index = i;
            current = queue.get(i);
            playback = null;
            status = Status.IDLE;
            changedAt = System.currentTimeMillis();
        }
    }

    /** Поиск по названию: результаты становятся очередью, текущая песня продолжает играть. */
    public void search(String query) {
        if (query == null || query.isBlank()) return;
        long token = ++loadToken;
        String q = query.trim();
        error = null;
        Status before = status;
        status = Status.SEARCHING;
        api().search(q).whenComplete((list, err) -> Minecraft.getInstance().execute(() -> {
            if (token != loadToken) return;
            if (err != null) { fail(MusicError.of(err)); return; }
            boolean playingNow = isPlaying();
            queue.clear();
            queue.addAll(list);
            collection = new MusicCollection("search:" + q, milk.oculusvisuals.music.model.Source.CUSTOM, MusicCollection.Kind.PLAYLIST,
                    "Поиск: " + q, "", null, list.size(), null, null);
            total = list.size();
            nextOffset = -1;
            index = -1;
            rebuildOrder();
            changedAt = System.currentTimeMillis();
            if (list.isEmpty()) { fail(MusicError.UNAVAILABLE); return; }
            status = playingNow ? (before == Status.SEARCHING ? Status.PLAYING : before) : Status.IDLE;
            if (status == Status.ERROR || status == Status.SEARCHING) status = playingNow ? Status.PLAYING : Status.IDLE;
        }));
    }

    /** Свои файлы из папки: всё сразу в очередь. */
    public void loadLocal() {
        long token = ++loadToken;
        error = null;
        status = Status.LOADING_PLAYLIST;
        milk.oculusvisuals.music.api.Http.POOL.execute(() -> {
            List<MusicTrack> files;
            try { files = LocalLibrary.scan(); } catch (Exception e) { files = List.of(); }
            List<MusicTrack> found = files;
            Minecraft.getInstance().execute(() -> {
                if (token != loadToken) return;
                if (found.isEmpty()) {
                    OpenLink.open(LocalLibrary.folder().toUri().toString());
                    error = MusicError.UNAVAILABLE;
                    status = Status.ERROR;
                    emptyLocal = true;
                    return;
                }
                emptyLocal = false;
                stopPlayback();
                queue.clear();
                queue.addAll(found);
                collection = new MusicCollection("local:all", milk.oculusvisuals.music.model.Source.DIRECT, MusicCollection.Kind.PLAYLIST,
                        "Мои треки", "", null, found.size(), null, null);
                total = found.size();
                nextOffset = -1;
                sourceUrl = "local:";
                rebuildOrder();
                settings.lastUrl = "local:";
                settings.save();
                afterQueue(settings.autoplay, 0, 0);
            });
        });
    }

    private boolean emptyLocal;
    public boolean emptyLocal() { return emptyLocal; }

    // ------------------------------------------------------------------ избранное
    public boolean isFavorite(MusicTrack t) {
        if (t == null) return false;
        for (MusicTrack f : settings.favorites) if (f.id().equals(t.id())) return true;
        return false;
    }

    public void toggleFavorite(MusicTrack t) {
        if (t == null) return;
        if (!settings.favorites.removeIf(f -> f.id().equals(t.id()))) settings.favorites.add(0, t);
        settings.save();
    }

    public boolean favoritesOpen() { return "fav:".equals(sourceUrl); }

    /** Избранное как плейлист. */
    public void loadFavorites() { loadFavorites(settings.autoplay, 0, 0); }

    private void loadFavorites(boolean autoplay, int startIndex, double startPos) {
        ++loadToken;
        error = null;
        if (settings.favorites.isEmpty()) { fail(MusicError.UNAVAILABLE); return; }
        stopPlayback();
        queue.clear();
        queue.addAll(settings.favorites);
        collection = new MusicCollection("fav:all", milk.oculusvisuals.music.model.Source.CUSTOM, MusicCollection.Kind.PLAYLIST,
                "Избранное", "", settings.favorites.get(0).coverUrl(), queue.size(), null, null);
        total = queue.size();
        nextOffset = -1;
        sourceUrl = "fav:";
        rebuildOrder();
        settings.lastUrl = "fav:";
        settings.save();
        afterQueue(autoplay, Math.min(startIndex, queue.size() - 1), startPos);
    }

    /** Следующая страница большого плейлиста (по мере прокрутки). */
    public void loadMore() { loadMore(null); }

    private void loadMore(Runnable then) {
        if (collection == null || nextOffset < 0 || loadingMore) { if (then != null) then.run(); return; }
        loadingMore = true;
        long token = loadToken;
        api().playlistTracks(collection, nextOffset, 50).whenComplete((page, err) -> Minecraft.getInstance().execute(() -> {
            loadingMore = false;
            if (token != loadToken) return;
            if (err == null) {
                int before = queue.size();
                queue.addAll(page.items());
                total = page.total() >= 0 ? page.total() : total;
                nextOffset = page.nextOffset();
                for (int i = before; i < queue.size(); i++) order.add(i);
                if (settings.shuffle) shuffleTail(before);
            } else {
                nextOffset = -1;
            }
            if (then != null) then.run();
        }));
    }

    // ------------------------------------------------------------------ воспроизведение
    public void playIndex(int i) { playIndex(i, 0); }

    private void playIndex(int i, double startPos) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        current = queue.get(i);
        changedAt = System.currentTimeMillis();
        error = null;
        stopPlayback();
        if (!current.available() || current.playback() == PlaybackType.UNAVAILABLE) { unavailable(current, current.unavailableReason()); return; }
        status = Status.BUFFERING;
        long token = ++loadToken;
        MusicTrack t = current;
        // свои файлы и прямые ссылки играют сами, без API
        if (t.source() == milk.oculusvisuals.music.model.Source.DIRECT && t.uri() != null) {
            startPlayback(t, new PlaybackInfo(PlaybackType.STREAM, t.uri(), null, t.pageUrl(), null, List.of()), startPos);
            return;
        }
        api().playback(t, settings.quality).whenComplete((info, err) -> Minecraft.getInstance().execute(() -> {
            if (token != loadToken) return;
            if (err != null) { fail(MusicError.of(err)); return; }
            startPlayback(t, info, startPos);
        }));
        if (index >= queue.size() - 5) loadMore();
    }

    private void startPlayback(MusicTrack t, PlaybackInfo info, double startPos) {
        playback = info;
        switch (info.type()) {
            case STREAM -> {
                if (info.url() == null) { fail(MusicError.UNAVAILABLE); return; }
                engine().play(info.url(), startPos, t.durationMs() / 1000.0);
                status = Status.BUFFERING;
            }
            case CLIENT -> {
                SpotifyClient.play(info.uri() != null ? info.uri() : t.uri(), collection != null ? collection.uri() : null);
                SpotifyClient.volume(settings.muted ? 0 : settings.volume);
                status = Status.CLIENT;
            }
            case EXTERNAL -> {
                OpenLink.open(info.uri() != null ? info.uri() : t.pageUrl());
                status = Status.EXTERNAL;
            }
            case UNAVAILABLE -> { if ("restricted".equals(info.message())) fail(MusicError.RESTRICTED); else unavailable(t, info.message()); }
        }
    }

    /** Трек нельзя сыграть: помечаем карточку и (при автопереключении) через секунду берём следующий. */
    private void unavailable(MusicTrack t, String reason) {
        int i = queue.indexOf(t);
        MusicTrack marked = new MusicTrack(t.id(), t.source(), t.title(), t.artist(), t.album(), t.coverUrl(), t.durationMs(),
                PlaybackType.UNAVAILABLE, t.pageUrl(), t.uri(), false, reason == null ? "Недоступно" : reason);
        if (i >= 0) queue.set(i, marked);
        if (current == t) current = marked;
        fail(MusicError.UNAVAILABLE);
        if (settings.autoAdvance && queue.size() > 1 && skipped < queue.size()) {
            skipped++;
            skipAt = System.currentTimeMillis() + 900;
        }
    }

    private long skipAt;
    private int skipped;

    private void stopPlayback() {
        if (engine != null) engine.stop();
        endedFlag = false;
    }

    public void togglePlay() {
        if (current == null) return;
        switch (mode()) {
            case STREAM -> {
                AudioEngine e = engine();
                if (e.state() == AudioEngine.State.PAUSED) { e.resume(); status = Status.PLAYING; }
                else if (e.state() == AudioEngine.State.PLAYING || e.state() == AudioEngine.State.BUFFERING) { e.pause(); status = Status.PAUSED; }
                else playIndex(index);
            }
            case CLIENT -> {
                if (SpotifyClient.fullControl()) SpotifyClient.toggle(!isPlaying());
                else startPlayback(current, playback, 0);
            }
            case EXTERNAL -> OpenLink.open(playback.uri() != null ? playback.uri() : current.pageUrl());
            default -> playIndex(index);
        }
    }

    public void next() {
        if (index < 0 && !order.isEmpty()) { playIndex(order.get(0)); return; }
        if (mode() == PlaybackType.CLIENT && SpotifyClient.fullControl() && queue.size() <= 1) { SpotifyClient.next(); return; }
        int pos = order.indexOf(index);
        if (pos < 0) pos = 0;
        if (pos + 1 < order.size()) playIndex(order.get(pos + 1));
        else if (repeat() == Repeat.ALL && !order.isEmpty()) { if (settings.shuffle) rebuildOrder(); playIndex(order.get(0)); }
        else if (hasMore()) loadMore(() -> { int p = order.indexOf(index); if (p + 1 < order.size()) playIndex(order.get(p + 1)); });
    }

    public void previous() {
        if (mode() == PlaybackType.CLIENT && SpotifyClient.fullControl() && queue.size() <= 1) { SpotifyClient.previous(); return; }
        if (position() > 3) { seek(0); return; }
        int pos = order.indexOf(index);
        if (pos > 0) playIndex(order.get(pos - 1));
        else if (repeat() == Repeat.ALL && !order.isEmpty()) playIndex(order.get(order.size() - 1));
        else seek(0);
    }

    public void seekFraction(double f) { seek(Math.max(0, Math.min(1, f)) * duration()); }

    public void seek(double sec) {
        if (mode() == PlaybackType.STREAM && engine != null) engine.seek(sec);
        else if (mode() == PlaybackType.CLIENT) SpotifyClient.seek(sec);
    }

    public void setVolume(float v) {
        settings.volume = Math.max(0, Math.min(1, v));
        if (settings.volume > 0 && settings.muted) settings.muted = false;
        applyVolume();
    }

    public void toggleMute() {
        settings.muted = !settings.muted;
        applyVolume();
        settings.save();
    }

    private void applyVolume() {
        if (engine != null) { engine.setVolume(settings.volume); engine.setMuted(settings.muted); }
        if (mode() == PlaybackType.CLIENT) SpotifyClient.volume(settings.muted ? 0 : settings.volume);
    }

    public void toggleShuffle() {
        settings.shuffle = !settings.shuffle;
        rebuildOrder();
        if (mode() == PlaybackType.CLIENT) SpotifyClient.shuffle(settings.shuffle);
        settings.save();
    }

    public void cycleRepeat() {
        Repeat r = repeat();
        settings.repeat = (r == Repeat.OFF ? Repeat.ALL : r == Repeat.ALL ? Repeat.ONE : Repeat.OFF).name();
        if (mode() == PlaybackType.CLIENT) SpotifyClient.repeat(repeat() != Repeat.OFF);
        settings.save();
    }

    public void applySettings() {
        if (engine != null) engine.setFades(settings.smoothVolume);
        applyVolume();
        settings.save();
    }

    public void clear() {
        loadToken++;
        stopPlayback();
        queue.clear();
        order.clear();
        collection = null;
        current = null;
        playback = null;
        index = -1;
        status = Status.IDLE;
        error = null;
        settings.lastUrl = "";
        settings.save();
    }

    private void rebuildOrder() {
        order.clear();
        for (int i = 0; i < queue.size(); i++) order.add(i);
        if (settings.shuffle && order.size() > 1) {
            Collections.shuffle(order, new Random());
            // текущий — первым, чтобы «дальше» не повторял его
            if (index >= 0 && order.remove((Integer) index)) order.add(0, index);
        }
    }

    private void shuffleTail(int from) {
        int start = order.size() - (queue.size() - from);
        if (start < 0) return;
        Collections.shuffle(order.subList(start, order.size()), new Random());
    }

    private void fail(MusicError e) {
        error = e;
        status = Status.ERROR;
    }

    // ------------------------------------------------------------------ тик (главный поток, 20 раз в секунду)
    public static void tickIfStarted() {
        if (instance != null) instance.tick();
        else if (MusicSettings.get().rememberPlaylist && !MusicSettings.get().lastUrl.isBlank()) get().tick();
    }

    private void tick() {
        ticks++;
        if (!restored && ticks > 40) {
            restored = true;
            if (settings.rememberPlaylist && !settings.lastUrl.isBlank() && current == null) {
                load(settings.lastUrl, settings.resumeOnStart, settings.lastIndex, settings.resumeOnStart ? settings.lastPosition : 0);
            }
        }
        if (skipAt > 0 && System.currentTimeMillis() >= skipAt) { skipAt = 0; next(); }
        if (status == Status.PLAYING || status == Status.CLIENT) skipped = 0;
        if (endedFlag) {
            endedFlag = false;
            onTrackEnded();
        }
        if (engine != null && status == Status.BUFFERING && engine.state() == AudioEngine.State.PLAYING) status = Status.PLAYING;
        if (mode() == PlaybackType.CLIENT) SpotifyClient.poll();

        // свёрнутая игра
        if (!settings.playWhenMinimized && engine != null) {
            long win = Minecraft.getInstance().getWindow().handle();
            boolean iconified = (org.lwjgl.sdl.SDLVideo.SDL_GetWindowFlags(win) & org.lwjgl.sdl.SDLVideo.SDL_WINDOW_MINIMIZED) != 0;
            if (iconified && engine.state() == AudioEngine.State.PLAYING) { engine.pause(); autoPaused = true; }
            else if (!iconified && autoPaused) { engine.resume(); autoPaused = false; }
        }
        // запоминаем, где остановились
        if (ticks % 100 == 0 && current != null && settings.rememberPlaylist) {
            settings.lastIndex = Math.max(0, index);
            settings.lastPosition = position();
            settings.save();
            if (api instanceof RemoteMusicApi remote) remote.saveState(settings.stateJson()).exceptionally(t -> null);
        }
    }

    private void onTrackEnded() {
        if (repeat() == Repeat.ONE) { playIndex(index); return; }
        if (!settings.autoAdvance) { status = Status.PAUSED; return; }
        int pos = order.indexOf(index);
        if (pos + 1 < order.size() || repeat() == Repeat.ALL || hasMore()) next();
        else { status = Status.IDLE; OculusVisuals.LOGGER.debug("Музыка: очередь закончилась"); }
    }
}
