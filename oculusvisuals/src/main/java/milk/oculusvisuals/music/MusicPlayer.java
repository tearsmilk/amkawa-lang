package milk.oculusvisuals.music;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.music.api.LocalMusicApi;
import milk.oculusvisuals.music.api.MockMusicApi;
import milk.oculusvisuals.music.api.MusicApi;
import milk.oculusvisuals.music.api.RemoteMusicApi;
import milk.oculusvisuals.music.api.LinkParser;
import milk.oculusvisuals.music.api.SpotifyConnect;
import milk.oculusvisuals.music.api.SpotifyProtocol;
import milk.oculusvisuals.music.audio.AudioEngine;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackInfo;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.ResolveResult;
import milk.oculusvisuals.music.radio.AdRules;
import milk.oculusvisuals.music.radio.RadioBrowser;
import milk.oculusvisuals.music.radio.RadioStation;
import milk.oculusvisuals.music.radio.TrackCovers;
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

    // Spotify Connect: очередь из Web API, играет устройство пользователя (браузер), состояние — опросом /me/player
    private SpotifyConnect spotify;
    private boolean connectQueue;
    private SpotifyProtocol.State spState;
    private SpotifyProtocol.Device spDevice;
    private List<SpotifyProtocol.Device> spDevices = List.of();
    private long spPolledAt, spHoldUntil, spErrorUntil, spVolumeAt;
    private boolean spPolling;
    private int spVolumePending = -1;

    // Радио: станция, список, из которого её включили (для «далее / назад»), название из эфира (пишет поток движка)
    private RadioStation station;
    private List<RadioStation> stationContext = List.of();
    private volatile String radioTitle;
    private MusicTrack radioShown;
    private String radioShownKey;
    private long radioTitleAt;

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

    /** Spotify Connect (вход через браузер). */
    public SpotifyConnect spotify() {
        if (spotify == null) spotify = new SpotifyConnect(settings, r -> Minecraft.getInstance().execute(r));
        return spotify;
    }

    /** Состояние Spotify из последнего опроса (null — ничего не играет / не опрашивали). */
    public SpotifyProtocol.State spotifyState() { return spState; }
    public SpotifyProtocol.Device spotifyDevice() { return spDevice; }
    public List<SpotifyProtocol.Device> spotifyDevices() { return spDevices; }
    /** Очередь пришла из Spotify Connect (клики по трекам включают их в браузере). */
    public boolean connectQueue() { return connectQueue; }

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

    /** Звук идёт через встроенный движок (файлы, потоки, радио) — есть настоящий спектр. */
    public boolean engineMode() { return mode() == PlaybackType.STREAM || mode() == PlaybackType.RADIO; }

    public boolean isPlaying() {
        return switch (mode()) {
            case STREAM, RADIO -> engine != null && (engine.state() == AudioEngine.State.PLAYING || engine.state() == AudioEngine.State.BUFFERING);
            case CLIENT -> SpotifyClient.now() != null ? SpotifyClient.now().playing() : status == Status.CLIENT;
            case CONNECT -> spState != null ? spState.playing() : status == Status.PLAYING || status == Status.BUFFERING;
            default -> false;
        };
    }

    public double position() {
        if (engineMode() && engine != null) return engine.position();
        if (mode() == PlaybackType.CLIENT && SpotifyClient.now() != null) return SpotifyClient.now().position();
        if (mode() == PlaybackType.CONNECT && spState != null) return spState.positionNow(System.currentTimeMillis()) / 1000.0;
        return 0;
    }

    public double duration() {
        if (mode() == PlaybackType.RADIO) return 0;   // эфир бесконечный
        if (mode() == PlaybackType.STREAM && engine != null && engine.duration() > 0) return engine.duration();
        if (mode() == PlaybackType.CLIENT && SpotifyClient.now() != null) return SpotifyClient.now().duration();
        if (mode() == PlaybackType.CONNECT && spState != null && spState.durationMs() > 0) return spState.durationMs() / 1000.0;
        return current == null ? 0 : current.durationMs() / 1000.0;
    }

    /** Название/исполнитель/обложка для показа: в режиме Spotify — то, что реально играет в приложении. */
    public MusicTrack display() {
        if (mode() == PlaybackType.RADIO && station != null) return radioDisplay();
        if (mode() == PlaybackType.CONNECT && spState != null && spState.track() != null) return spState.track();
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
        if (url.startsWith(RadioStation.PREFIX)) { restoreStation(url.substring(RadioStation.PREFIX.length()), autoplay); return; }
        if (url.equals(SpotifyProtocol.LIKED_ID)) {
            if (spotify().signedIn()) loadConnect(SpotifyProtocol.liked(-1), autoplay, startIndex);
            else fail(MusicError.SPOTIFY_LOGIN);
            return;
        }
        // ссылка Spotify и вход выполнен — играем через Spotify Connect (браузер); иначе — как раньше, поиск в открытых источниках
        LinkParser.Link link = LinkParser.parse(url.trim(), settings.customHost);
        if (link != null && link.source() == milk.oculusvisuals.music.model.Source.SPOTIFY && link.id() != null
                && link.kind() != LinkParser.Kind.UNKNOWN && spotify().signedIn()) {
            loadConnectLink(link, url.trim(), autoplay, startIndex, startPos);
            return;
        }
        loadOpen(url, autoplay, startIndex, startPos);
    }

    private void loadOpen(String url, boolean autoplay, int startIndex, double startPos) {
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
        connectQueue = false;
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
            connectQueue = false;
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
                connectQueue = false;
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
        if (t.source() == milk.oculusvisuals.music.model.Source.RADIO) {
            for (RadioStation f : settings.favoriteStations) if (t.id().equals(f.id())) return true;
            return false;
        }
        for (MusicTrack f : settings.favorites) if (f.id().equals(t.id())) return true;
        return false;
    }

    public void toggleFavorite(MusicTrack t) {
        if (t == null) return;
        if (t.source() == milk.oculusvisuals.music.model.Source.RADIO) {
            if (station != null && t.id().equals(station.id())) toggleFavoriteStation(station);
            else settings.favoriteStations.removeIf(f -> t.id().equals(f.id()));
            settings.save();
            return;
        }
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
        connectQueue = false;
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
        if (connectQueue) {
            spotify().items(collection, nextOffset, 50).whenComplete((page, err) -> Minecraft.getInstance().execute(() -> {
                loadingMore = false;
                if (token != loadToken) return;
                if (err == null) {
                    queue.addAll(page.items());
                    total = page.total() >= 0 ? page.total() : total;
                    nextOffset = page.nextOffset();
                    rebuildOrder();
                } else nextOffset = -1;
                if (then != null) then.run();
            }));
            return;
        }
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
        if (connectQueue) { connectPlay(i, startPos); return; }
        index = i;
        current = queue.get(i);
        changedAt = System.currentTimeMillis();
        error = null;
        stopPlayback();
        if (mode() == PlaybackType.CONNECT) { leaveConnect(); playback = null; }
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
        if (info.type() != PlaybackType.CONNECT) leaveConnect();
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
            case CONNECT -> connectPlay(Math.max(0, index), startPos);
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
            case RADIO -> {
                // эфир не ставится на паузу (буфер устарел бы): стоп и переподключение заново
                if (isPlaying()) { engine().stop(); status = Status.PAUSED; }
                else if (station != null) startRadio(false);
            }
            case CONNECT -> {
                if (spState == null || spState.track() == null) { playIndex(Math.max(0, index)); return; }
                boolean play = !spState.playing();
                hold(new SpotifyProtocol.State(play, spState.positionNow(System.currentTimeMillis()), spState.durationMs(), spState.track(),
                        spState.contextUri(), spState.shuffle(), spState.repeat(), spState.device(), System.currentTimeMillis()));
                status = play ? Status.PLAYING : Status.PAUSED;
                command(play ? spotify().resume(null) : spotify().pause(null));
            }
            default -> playIndex(index);
        }
    }

    public void next() {
        if (mode() == PlaybackType.RADIO) { stepStation(1); return; }
        if (mode() == PlaybackType.CONNECT && spState != null) { command(spotify().next(null)); spPolledAt = 0; return; }
        if (index < 0 && !order.isEmpty()) { playIndex(order.get(0)); return; }
        if (mode() == PlaybackType.CLIENT && SpotifyClient.fullControl() && queue.size() <= 1) { SpotifyClient.next(); return; }
        int pos = order.indexOf(index);
        if (pos < 0) pos = 0;
        if (pos + 1 < order.size()) playIndex(order.get(pos + 1));
        else if (repeat() == Repeat.ALL && !order.isEmpty()) { if (settings.shuffle) rebuildOrder(); playIndex(order.get(0)); }
        else if (hasMore()) loadMore(() -> { int p = order.indexOf(index); if (p + 1 < order.size()) playIndex(order.get(p + 1)); });
    }

    public void previous() {
        if (mode() == PlaybackType.RADIO) { stepStation(-1); return; }
        if (mode() == PlaybackType.CONNECT && spState != null) { command(spotify().previous(null)); spPolledAt = 0; return; }
        if (mode() == PlaybackType.CLIENT && SpotifyClient.fullControl() && queue.size() <= 1) { SpotifyClient.previous(); return; }
        if (position() > 3) { seek(0); return; }
        int pos = order.indexOf(index);
        if (pos > 0) playIndex(order.get(pos - 1));
        else if (repeat() == Repeat.ALL && !order.isEmpty()) playIndex(order.get(order.size() - 1));
        else seek(0);
    }

    public void seekFraction(double f) { seek(Math.max(0, Math.min(1, f)) * duration()); }

    public void seek(double sec) {
        if (mode() == PlaybackType.RADIO) return;   // перемотки в эфире нет
        if (mode() == PlaybackType.STREAM && engine != null) engine.seek(sec);
        else if (mode() == PlaybackType.CLIENT) SpotifyClient.seek(sec);
        else if (mode() == PlaybackType.CONNECT && spState != null) {
            long ms = Math.round(Math.max(0, sec) * 1000);
            hold(new SpotifyProtocol.State(spState.playing(), ms, spState.durationMs(), spState.track(), spState.contextUri(),
                    spState.shuffle(), spState.repeat(), spState.device(), System.currentTimeMillis()));
            command(spotify().seek(null, ms));
        }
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
        if (mode() == PlaybackType.CONNECT) spVolumePending = Math.round((settings.muted ? 0 : settings.volume) * 100);   // отправит тик (не чаще 4 раз в секунду)
    }

    public void toggleShuffle() {
        settings.shuffle = !settings.shuffle;
        rebuildOrder();
        if (mode() == PlaybackType.CLIENT) SpotifyClient.shuffle(settings.shuffle);
        if (mode() == PlaybackType.CONNECT) command(spotify().shuffle(null, settings.shuffle));
        settings.save();
    }

    public void cycleRepeat() {
        Repeat r = repeat();
        settings.repeat = (r == Repeat.OFF ? Repeat.ALL : r == Repeat.ALL ? Repeat.ONE : Repeat.OFF).name();
        if (mode() == PlaybackType.CLIENT) SpotifyClient.repeat(repeat() != Repeat.OFF);
        if (mode() == PlaybackType.CONNECT) command(spotify().repeat(null, SpotifyProtocol.repeatState(repeat() != Repeat.OFF, repeat() == Repeat.ONE)));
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
        station = null;
        radioTitle = null;
        connectQueue = false;
        spState = null;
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
        if (mode() == PlaybackType.CONNECT) tickConnect();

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

    // ------------------------------------------------------------------ радио
    public RadioStation station() { return station; }
    /** Станция, которая сейчас выбрана в плеере (играет, на паузе или с ошибкой). */
    public RadioStation radioStation() { return mode() == PlaybackType.RADIO ? station : null; }
    /** Название трека из эфира («Исполнитель - Трек») или null. */
    public String radioTitle() { return mode() == PlaybackType.RADIO ? radioTitle : null; }
    /** Формат играющего потока («MP3 128», «AAC 96») или null. */
    public String radioFormat() { return mode() == PlaybackType.RADIO && engine != null ? engine.liveFormat() : null; }

    /** Включить станцию; context — список, по которому ходят «далее / назад» (выдача каталога, избранное). */
    public void playStation(RadioStation s, List<RadioStation> context) {
        if (s == null) return;
        stationContext = context == null || context.isEmpty() ? List.of(s) : List.copyOf(context);
        selectStation(s);
        if (!s.supported()) { fail(MusicError.RADIO_FORMAT); return; }
        startRadio(true);
    }

    /** Станция становится текущей «композицией» плеера (без запуска звука). */
    private void selectStation(RadioStation s) {
        ++loadToken;
        if (mode() == PlaybackType.CONNECT) leaveConnect();   // радио включили — Spotify на паузу
        stopPlayback();
        station = s;
        radioTitle = null;
        radioShown = null;
        current = s.toTrack();
        index = -1;
        changedAt = System.currentTimeMillis();
        error = null;
        playback = new PlaybackInfo(PlaybackType.RADIO, s.url(), s.codecLabel(), s.homepage(), s.name(), List.of());
        status = Status.IDLE;
        settings.lastUrl = s.id();
        settings.lastStation = s;
        settings.save();
    }

    private void startRadio(boolean click) {
        RadioStation s = station;
        if (s == null) return;
        error = null;
        status = Status.BUFFERING;
        radioTitle = null;
        radioShown = null;
        RadioStation playing = s;
        engine().playLive(s.url(), title -> { if (station == playing) { radioTitle = title; radioTitleAt = System.currentTimeMillis(); } });
        if (click) RadioBrowser.get().click(s.uuid());
    }

    private void stepStation(int dir) {
        if (station == null || stationContext.size() < 2) return;
        int i = -1;
        for (int k = 0; k < stationContext.size(); k++) if (stationContext.get(k).uuid().equals(station.uuid())) { i = k; break; }
        // пропускаем станции, которые мод не сыграет
        for (int step = 1; step <= stationContext.size(); step++) {
            RadioStation n = stationContext.get(Math.floorMod(i + dir * step, stationContext.size()));
            if (n.supported()) { playStation(n, stationContext); return; }
        }
    }

    /** Восстановление после перезапуска: станция из music.json, без сети до нажатия «Играть». */
    private void restoreStation(String uuid, boolean autoplay) {
        RadioStation s = settings.lastStation;
        if (s == null || !uuid.equals(s.uuid())) {
            for (RadioStation f : settings.favoriteStations) if (f.uuid().equals(uuid)) s = f;
        }
        if (s == null) return;
        boolean fav = false;
        for (RadioStation f : settings.favoriteStations) if (f.uuid().equals(s.uuid())) fav = true;
        stationContext = fav ? List.copyOf(settings.favoriteStations) : List.of(s);
        selectStation(s);
        if (autoplay && s.supported()) startRadio(false);
    }

    public boolean isFavoriteStation(RadioStation s) {
        if (s == null) return false;
        for (RadioStation f : settings.favoriteStations) if (f.uuid().equals(s.uuid())) return true;
        return false;
    }

    public void toggleFavoriteStation(RadioStation s) {
        if (s == null) return;
        if (!settings.favoriteStations.removeIf(f -> f.uuid().equals(s.uuid()))) settings.favoriteStations.add(0, s);
        settings.save();
    }

    /** Метка рекламы станции (отметка пользователя важнее встроенных правил). */
    public AdRules.Ads ads(RadioStation s) { return AdRules.builtin().effective(s, settings.stationAds); }

    /** Своя отметка: NONE / SOME, UNKNOWN — сбросить к встроенным правилам. */
    public void markAds(RadioStation s, AdRules.Ads a) {
        if (s == null) return;
        if (a == null || a == AdRules.Ads.UNKNOWN) settings.stationAds.remove(s.uuid());
        else settings.stationAds.put(s.uuid(), a.key());
        settings.save();
    }

    /** Отметка пользователя (без правил) или UNKNOWN. */
    public AdRules.Ads userAds(RadioStation s) { return s == null ? AdRules.Ads.UNKNOWN : AdRules.Ads.parse(settings.stationAds.get(s.uuid())); }

    /** Что показывать для радио: трек из эфира (исполнитель / название), станция — «альбомом», обложка трека или логотип. */
    private MusicTrack radioDisplay() {
        RadioStation s = station;
        String t = radioTitle;
        String cover = settings.radioTrackCovers && t != null ? TrackCovers.get(t) : null;
        if (cover == null) cover = s.favicon() == null || s.favicon().isBlank() ? null : s.favicon();
        String key = t + "|" + cover;
        if (radioShown != null && key.equals(radioShownKey)) return radioShown;
        String[] sp = milk.oculusvisuals.music.audio.IcyReader.split(t);
        String name = s.name() == null || s.name().isBlank() ? "Радиостанция" : s.name().trim();
        String title = sp[1] != null ? sp[1] : name;
        String artist = sp[0] != null ? sp[0] : t != null ? name : s.subtitle(2);
        radioShown = new MusicTrack(s.id(), milk.oculusvisuals.music.model.Source.RADIO, title, artist, name, cover, 0,
                PlaybackType.RADIO, s.homepage(), s.url(), true, null);
        radioShownKey = key;
        return radioShown;
    }

    /** Когда пришло последнее название из эфира (для анимации смены). */
    public long radioTitleAt() { return radioTitleAt; }

    // ------------------------------------------------------------------ Spotify Connect
    /** Плейлист / альбом / «Любимые треки» из Spotify: первая страница в очередь, (авто)запуск на устройстве. */
    public void playSpotify(MusicCollection c) { loadConnect(c, true, 0); }

    private void loadConnect(MusicCollection c, boolean autoplay, int startIndex) {
        long token = ++loadToken;
        error = null;
        status = Status.LOADING_PLAYLIST;
        spotify().items(c, 0, 50).whenComplete((page, err) -> Minecraft.getInstance().execute(() -> {
            if (token != loadToken) return;
            if (err != null) { fail(MusicError.of(err)); return; }
            stopPlayback();
            queue.clear();
            queue.addAll(page.items());
            connectQueue = true;
            String cover = c.coverUrl() == null && !page.items().isEmpty() ? page.items().get(0).coverUrl() : c.coverUrl();
            collection = new MusicCollection(c.id(), c.source(), c.kind(), c.title(), c.owner(), cover,
                    page.total() >= 0 ? page.total() : c.total(), c.pageUrl(), c.uri());
            total = collection.total();
            nextOffset = page.nextOffset();
            index = -1;
            rebuildOrder();
            sourceUrl = SpotifyProtocol.LIKED_ID.equals(c.id()) ? SpotifyProtocol.LIKED_ID : c.pageUrl();
            settings.lastUrl = sourceUrl;
            settings.save();
            changedAt = System.currentTimeMillis();
            if (queue.isEmpty()) { fail(MusicError.UNAVAILABLE); return; }
            int i = Math.max(0, Math.min(queue.size() - 1, startIndex));
            if (autoplay) connectPlay(i, 0);
            else { index = i; current = queue.get(i); status = Status.IDLE; }
        }));
    }

    /** Ссылка Spotify при выполненном входе: трек — один в очереди, плейлист / альбом — как коллекция. */
    private void loadConnectLink(LinkParser.Link link, String url, boolean autoplay, int startIndex, double startPos) {
        long token = ++loadToken;
        error = null;
        status = link.kind() == LinkParser.Kind.TRACK ? Status.LOADING_TRACK : Status.LOADING_PLAYLIST;
        if (link.kind() == LinkParser.Kind.TRACK) {
            spotify().track(link.id()).whenComplete((t, err) -> Minecraft.getInstance().execute(() -> {
                if (token != loadToken) return;
                if (err != null) { connectFallback(err, url, autoplay, startIndex, startPos); return; }
                stopPlayback();
                queue.clear();
                queue.add(t);
                connectQueue = true;
                collection = null;
                total = 1;
                nextOffset = -1;
                index = -1;
                rebuildOrder();
                sourceUrl = url;
                settings.lastUrl = url;
                settings.save();
                if (autoplay) connectPlay(0, startPos); else { index = 0; current = t; status = Status.IDLE; }
            }));
            return;
        }
        (link.kind() == LinkParser.Kind.ALBUM ? spotify().album(link.id()) : spotify().playlist(link.id()))
                .whenComplete((c, err) -> Minecraft.getInstance().execute(() -> {
                    if (token != loadToken) return;
                    if (err != null || c == null) { connectFallback(err, url, autoplay, startIndex, startPos); return; }
                    loadConnect(c, autoplay, startIndex);
                }));
    }

    /** Spotify не дал данные (закрытый плейлист, ограничения режима разработки) — пробуем открытые источники, как без входа. */
    private void connectFallback(Throwable err, String url, boolean autoplay, int startIndex, double startPos) {
        MusicError e = MusicError.of(err);
        if (e == MusicError.OFFLINE || e == MusicError.SPOTIFY_RATE_LIMIT) { fail(e); return; }
        OculusVisuals.LOGGER.info("Spotify Connect: {} — ищу в открытых источниках", SpotifyConnect.detail(err));
        loadOpen(url, autoplay, startIndex, startPos);
    }

    /** Включить трек очереди на устройстве Spotify (контекст плейлиста с этим треком или список uris). */
    private void connectPlay(int i, double startPos) {
        if (i < 0 || i >= queue.size()) return;
        index = i;
        current = queue.get(i);
        changedAt = System.currentTimeMillis();
        error = null;
        stopPlayback();
        playback = new PlaybackInfo(PlaybackType.CONNECT, null, null, current.uri(), "Spotify в браузере", List.of());
        if (!current.available() || current.uri() == null) { unavailable(current, current.unavailableReason()); return; }
        status = Status.BUFFERING;
        long token = ++loadToken;
        MusicTrack t = current;
        String context = collection != null && collection.uri() != null ? collection.uri() : null;
        List<String> uris = new ArrayList<>();
        if (context == null) for (int k = i; k < queue.size() && uris.size() < 100; k++) if (queue.get(k).uri() != null && queue.get(k).available()) uris.add(queue.get(k).uri());
        long pos = Math.round(Math.max(0, startPos) * 1000);
        SpotifyConnect sp = spotify();
        sp.devices().thenCompose(list -> {
            SpotifyProtocol.Device d = SpotifyProtocol.pickDevice(list, settings.spotifyDeviceId);
            Minecraft.getInstance().execute(() -> { spDevices = list; spDevice = d; });
            if (d == null) throw MusicError.SPOTIFY_NO_DEVICE.fail(null);
            return sp.play(d.id(), context, uris, context != null ? t.uri() : null, 0, pos);
        }).whenComplete((v, err) -> Minecraft.getInstance().execute(() -> {
            if (token != loadToken) return;
            if (err != null) { connectError(err); return; }
            status = Status.PLAYING;
            hold(new SpotifyProtocol.State(true, pos, t.durationMs(), t, context, settings.shuffle, "off", spDevice, System.currentTimeMillis()));
            spPolledAt = System.currentTimeMillis() - 400;   // первый опрос — чуть позже, когда устройство переключится
        }));
        if (index >= queue.size() - 5) loadMore();
    }

    /** Выбрать устройство (и перенести на него воспроизведение, если что-то играет). */
    public void selectSpotifyDevice(SpotifyProtocol.Device d) {
        if (d == null) return;
        spDevice = d;
        settings.spotifyDeviceId = d.id() == null ? "" : d.id();
        settings.save();
        if (d.id() != null && mode() == PlaybackType.CONNECT && isPlaying()) command(spotify().transfer(d.id(), true));
    }

    /** Обновить список устройств (для меню). */
    public void refreshSpotifyDevices() {
        if (!spotify().signedIn()) return;
        spotify().devices().whenComplete((list, err) -> Minecraft.getInstance().execute(() -> {
            if (err != null) return;
            spDevices = list;
            spDevice = SpotifyProtocol.pickDevice(list, settings.spotifyDeviceId);
        }));
    }

    /** Команда плееру: ошибку показываем, состояние уточнит следующий опрос. */
    private void command(java.util.concurrent.CompletableFuture<?> f) {
        f.whenComplete((v, err) -> Minecraft.getInstance().execute(() -> {
            if (err != null) connectError(err);
            else spPolledAt = Math.min(spPolledAt, System.currentTimeMillis() - 700);
        }));
    }

    private void connectError(Throwable err) {
        MusicError e = MusicError.of(err);
        OculusVisuals.LOGGER.debug("Spotify Connect: {}", SpotifyConnect.detail(err));
        spHoldUntil = 0;
        spErrorUntil = System.currentTimeMillis() + 5000;
        fail(e);
    }

    /** Оптимистичное состояние сразу после команды — чтобы кнопки не «прыгали», пока Spotify не ответит. */
    private void hold(SpotifyProtocol.State s) {
        spState = s;
        spHoldUntil = System.currentTimeMillis() + 1200;
    }

    /** Состояние плеера уходит из Spotify, если играет что-то своё (поток, файлы). */
    private void leaveConnect() {
        if (mode() == PlaybackType.CONNECT && spState != null && spState.playing() && spotify().signedIn()) spotify().pause(null).exceptionally(t -> null);
        spState = null;
    }

    /** Опрос /me/player: раз в секунду при открытом меню, раз в 2 с в игре, только пока играет или открыто меню; 429 — пауза. */
    private void tickConnect() {
        SpotifyConnect sp = spotify();
        long now = System.currentTimeMillis();
        if (spVolumePending >= 0 && now - spVolumeAt > 250 && sp.signedIn()) {
            spVolumeAt = now;
            command(sp.volume(null, spVolumePending));
            spVolumePending = -1;
        }
        if (!sp.signedIn() || spPolling || sp.rateLimited()) return;
        boolean menu = Minecraft.getInstance().gui.screen() instanceof milk.oculusvisuals.menu.OculusMenuScreen;
        if (!menu && !isPlaying()) return;
        if (now - spPolledAt < (menu ? 1000 : 2000)) return;
        spPolledAt = now;
        spPolling = true;
        long token = loadToken;
        sp.state().whenComplete((st, err) -> Minecraft.getInstance().execute(() -> {
            spPolling = false;
            if (err != null) {
                MusicError e = MusicError.of(err);
                if (e == MusicError.SPOTIFY_LOGIN) fail(e);
                return;
            }
            if (token != loadToken || mode() != PlaybackType.CONNECT || System.currentTimeMillis() < spHoldUntil) return;
            spState = st;
            if (st != null && st.device() != null) spDevice = st.device();
            if (st != null && st.track() != null && st.track().uri() != null) {
                for (int k = 0; k < queue.size(); k++) if (st.track().uri().equals(queue.get(k).uri())) {
                    if (k != index) { index = k; current = queue.get(k); changedAt = System.currentTimeMillis(); }
                    break;
                }
                if (index >= queue.size() - 5) loadMore();
            }
            if (System.currentTimeMillis() < spErrorUntil) return;
            if (st == null || st.track() == null) { if (status == Status.PLAYING) status = Status.PAUSED; return; }
            error = null;
            status = st.playing() ? Status.PLAYING : Status.PAUSED;
            // режимы Spotify → кнопки плеера
            settings.shuffle = st.shuffle();
            settings.repeat = switch (st.repeat()) { case "track" -> Repeat.ONE.name(); case "context" -> Repeat.ALL.name(); default -> Repeat.OFF.name(); };
        }));
    }

    private void onTrackEnded() {
        if (repeat() == Repeat.ONE) { playIndex(index); return; }
        if (!settings.autoAdvance) { status = Status.PAUSED; return; }
        int pos = order.indexOf(index);
        if (pos + 1 < order.size() || repeat() == Repeat.ALL || hasMore()) next();
        else { status = Status.IDLE; OculusVisuals.LOGGER.debug("Музыка: очередь закончилась"); }
    }
}
