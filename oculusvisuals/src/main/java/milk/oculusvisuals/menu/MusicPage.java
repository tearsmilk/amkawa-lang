package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.ui.Icons;
import milk.oculusvisuals.core.ui.Icons.Icon;
import milk.oculusvisuals.core.ui.TextEdit;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.music.CoverCache;
import milk.oculusvisuals.music.MusicPlayer;
import milk.oculusvisuals.music.MusicSettings;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import milk.oculusvisuals.core.util.Keys;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Музыка в меню OculusVisuals: поле ссылки в шапке (с значками платформ), большая обложка с визуализатором,
 * панель плейлиста справа и нижняя панель плеера, которая видна во всех разделах меню.
 * Сердечко добавляет трек в «Избранное» (свой плейлист в music.json). Музыка играет независимо от меню.
 */
final class MusicPage {
    private static final int PAD = 16, LIST_W = 384;

    private final OculusMenuScreen screen;
    private final MusicPlayer player = MusicPlayer.get();
    private final MusicSettings settings = player.settings();

    // поле ссылки
    private final TextEdit url = new TextEdit(1024);
    private boolean focused;

    // анимации
    private long lastNs;
    private float dt;
    private double time;
    private final Anim appear = new Anim(0f, 6f);
    private final Anim queueScroll = new Anim(0f, 14f);
    private float queueMax;
    private final Anim settingsShown = new Anim(0f, 14f), moreShown = new Anim(0f, 16f);
    private boolean showSettings, showMore;
    private final Anim coverMix = new Anim(1f, 5f);
    private String coverUrl, prevCoverUrl;
    private int tint = 0xFF3B2A5C;
    private final float[] bands = new float[32], bandsSmooth = new float[32];
    private float dragSeek = -1, dragVolume = -1;
    private long queueLoadedAt;
    private int lastQueueSize;
    private int pulseIndex = -1;
    private long pulseAt;
    // область содержимого раздела (задаёт меню)
    private int X0, Y0, W, H;

    private final Widgets ui;

    MusicPage(OculusMenuScreen screen) { this.screen = screen; this.ui = screen.ui; }

    // панель Spotify Connect (меню «•••» → «Spotify»)
    private final Anim spotifyShown = new Anim(0f, 14f), spScroll = new Anim(0f, 14f);
    private boolean showSpotify, idFocused;
    private final TextEdit clientId = new TextEdit(64);
    private List<MusicCollection> spLists;
    private int spNext = -1, spLiked = -1;
    private boolean spLoading;
    private String spListError;
    private float spMax;
    private long spCopiedAt;

    void blur() { focused = false; idFocused = false; }

    // ===================================================================================================== ввод
    boolean keyPressed(KeyEvent e) {
        if (idFocused) {
            switch (e.key()) {
                case Keys.ENTER, Keys.KP_ENTER -> { idFocused = false; applyClientId(); player.spotify().login(); }
                case Keys.ESCAPE -> { idFocused = false; applyClientId(); }
                default -> { Widgets.editKey(clientId, e); applyClientId(); }
            }
            return true;
        }
        if (!focused) return false;
        boolean mod = (e.modifiers() & (Keys.MOD_CONTROL | Keys.MOD_SUPER)) != 0;
        if (mod && e.key() == Keys.A) { url.clear(); return true; }
        switch (e.key()) {
            case Keys.ENTER, Keys.KP_ENTER -> submit();
            case Keys.ESCAPE -> focused = false;
            default -> Widgets.editKey(url, e);
        }
        return true;
    }

    boolean charTyped(CharacterEvent e) {
        if (idFocused) { clientId.insert(e.codepointAsString().trim()); applyClientId(); return true; }
        if (!focused) return false;
        url.insert(e.codepointAsString());
        return true;
    }

    private void submit() {
        String u = url.text().trim();
        if (u.isEmpty()) return;
        if (milk.oculusvisuals.music.api.LinkParser.parse(u, settings.customHost) == null) player.search(u);
        else player.load(u);
        focused = false;
        queueScroll.snap(0);
        MenuState.page = MenuState.Page.MUSIC;
    }

    private void tick(Theme t) {
        long now = System.nanoTime();
        if (now - lastNs < 1_000_000L) return;      // уже посчитано в этом кадре
        dt = lastNs == 0 ? 0.016f : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        time += dt;
        MusicTrack track = player.display();
        String cover = track == null ? null : track.coverUrl();
        if (cover != null && !cover.equals(coverUrl)) { prevCoverUrl = coverUrl; coverUrl = cover; coverMix.snap(0); coverMix.to(1); }
        CoverCache.Cover c = CoverCache.get(coverUrl);
        int base = c != null && c.texture != null ? c.color : t.accent;
        int target = t.glass() ? base : grey(base);
        tint = mixColor(tint, target | 0xFF000000, 1 - (float) Math.exp(-dt * 2.5f));
        boolean live = settings.visualizer && player.mode() == PlaybackType.STREAM && player.engine().spectrum().live();
        if (live) player.engine().spectrum().bands(bands);
        else for (int i = 0; i < bands.length; i++) bands[i] = player.isPlaying() ? 0.25f + 0.2f * (float) Math.abs(Math.sin(time * 2.1 + i * 0.7)) : 0.04f;
        for (int i = 0; i < bands.length; i++) {
            float k = 1 - (float) Math.exp(-dt * (bands[i] > bandsSmooth[i] ? 22 : 7));
            bandsSmooth[i] += (bands[i] - bandsSmooth[i]) * k;
        }
    }

    /** Акцент для музыки: цвет темы, на монохроме — белый. */
    private int acc(Theme t) { return t.accent; }

    // ===================================================================================================== шапка
    /** Поле ссылки + стрелка + значки платформ + «•••» (настройки музыки). */
    void drawLinkBar(GuiGraphicsExtractor g, Theme t, int x, int y, int w, int h) {
        tick(t);
        int icons = 4 * (h + 8);
        int fw = w - icons - 4;
        ui.field(g, t, url, focused, x, y, fw - h - 4, h, "Вставь ссылку или впиши название трека", Icon.LINK,
                () -> { focused = true; MenuState.page = MenuState.Page.MUSIC; }, null);
        // кнопка «загрузить» (во время загрузки — бегущие точки)
        int ax = x + fw - h, ay = y, as = h;
        boolean busy = player.status() == MusicPlayer.Status.LOADING_TRACK || player.status() == MusicPlayer.Status.LOADING_PLAYLIST || player.status() == MusicPlayer.Status.SEARCHING;
        float ha = ui.hover("go", ax, ay, as, as), pa = ui.press("go", ax, ay, as, as);
        ui.pushPress(g, ax, ay, as, as, pa);
        ui.primary(g, t, ax, ay, as, as, as / 2f, ha, pa);
        int ic = t.onAccent();
        if (busy) {
            for (int i = 0; i < 3; i++) {
                double an = time * 6 + i * 2.1;
                Gfx.circle(g, ax + as / 2f + (float) Math.cos(an) * 5, ay + as / 2f + (float) Math.sin(an) * 5, 1.8f, ic);
            }
        } else Icons.draw(g, Icon.ARROW_RIGHT, ax + as / 2f + 1.5f * ha, ay + as / 2f, 14, 1.9f, ic);
        ui.pop(g);
        screen.hits.add(new OculusMenuScreen.Hit(ax, ay, as, as, b -> submit(), null, null, null));

        // значки платформ: клик — вставить ссылку из буфера (или просто фокус на поле)
        int ix = x + fw + 12, s = h;
        platformIcon(g, t, "sp", ix, y, s, Source.SPOTIFY);
        platformIcon(g, t, "yt", ix + (s + 8), y, s, Source.YOUTUBE);
        platformIcon(g, t, "sc", ix + 2 * (s + 8), y, s, Source.SOUNDCLOUD);
        int mx = ix + 3 * (s + 8);
        ui.iconButton(g, t, "more", Icon.MORE, mx, y, s, s, true, showSettings, () -> { showSettings = !showSettings; showMore = false; MenuState.page = MenuState.Page.MUSIC; });
    }

    private void platformIcon(GuiGraphicsExtractor g, Theme t, String id, int x, int y, int s, Source src) {
        float hv = ui.hover(id, x, y, s, s), pv = ui.press(id, x, y, s, s);
        int cx = x + s / 2, cy = y + s / 2, r = s / 2;
        ui.pushPress(g, x, y, s, s, pv);
        ui.glass(g, t, x, y, s, s, r, hv, pv, 0);
        int col = t.glass() ? src.color | 0xFF000000 : t.text;
        switch (src) {
            case SPOTIFY -> {
                Render2D.circle(g, cx, cy, r - 6, col);
                int dark = t.glass() ? 0xFF0E0E10 : 0xFF000000;
                for (int i = 0; i < 3; i++) {
                    int lw = 12 - i * 2, ly = cy - 4 + i * 4;
                    Render2D.roundedRect(g, cx - lw / 2, ly, lw, 2, 1, dark);
                }
            }
            case YOUTUBE -> {
                Render2D.roundedRect(g, cx - 9, cy - 6, 18, 12, 4, col);
                Gfx.triangle(g, cx - 2.2f, cy - 3, cx + 3.4f, cy, cx - 2.2f, cy + 3, 0.5f, 0xFFFFFFFF);
            }
            default -> {
                // облако SoundCloud
                Render2D.circle(g, cx - 4, cy + 1, 4, col);
                Render2D.circle(g, cx + 1, cy - 1, 5, col);
                Render2D.circle(g, cx + 6, cy + 1, 4, col);
                Render2D.roundedRect(g, cx - 8, cy + 1, 18, 4, 2, col);
            }
        }
        ui.pop(g);
        screen.hits.add(new OculusMenuScreen.Hit(x, y, s, s, b -> {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            if (clip != null && milk.oculusvisuals.music.api.LinkParser.parse(clip.trim(), settings.customHost) != null) { url.set(clip.trim()); submit(); }
            else { focused = true; MenuState.page = MenuState.Page.MUSIC; }
        }, null, null, null));
    }

    // ===================================================================================================== раздел
    void draw(GuiGraphicsExtractor g, Theme t, int x0, int y0, int w, int h) {
        X0 = x0; Y0 = y0; W = w; H = h;
        tick(t);
        appear.to(1f);
        float a = Anim.easeOut(appear.get());
        MusicTrack track = player.display();
        Render2D.scissor(g, X0, Y0, W, H);
        stage(g, t, track, a);
        queuePanel(g, t, a);
        moreShown.to(showMore ? 1 : 0);
        if (moreShown.get() > 0.01f) moreMenu(g, t, moreShown.get());
        spotifyShown.to(showSpotify ? 1 : 0);
        if (spotifyShown.get() > 0.01f) spotifyPanel(g, t, spotifyShown.get());
        Render2D.unscissor(g);
        settingsShown.to(showSettings ? 1 : 0);
        float ss = settingsShown.get();
        if (ss > 0.01f) settingsPopup(g, t, ss);
    }

    /** Левая часть: большая обложка с сердечком, свечением и визуализатором под ней. */
    private void stage(GuiGraphicsExtractor g, Theme t, MusicTrack track, float a) {
        int lw = W - LIST_W - PAD;
        int cs = Math.max(140, Math.min(lw - 80, H - 96));
        int cx = X0 + (lw - cs) / 2, cy = Y0 + 12;
        float beat = beat();
        // свечение цветом обложки
        for (int i = 4; i >= 1; i--) {
            int r = cs / 2 + i * 14 + Math.round(beat * 8);
            Render2D.circle(g, cx + cs / 2, cy + cs / 2, r, ColorUtil.withAlpha(tint, Math.round((10 + (4 - i) * 6) * a)));
        }
        Render2D.shadow(g, cx, cy, cs, cs, 22, Math.round(90 * a));
        Render2D.roundedRect(g, cx, cy, cs, cs, 22, ColorUtil.withAlpha(darken(tint, 0.45f), Math.round(255 * a)));
        float mix = Anim.easeOut(coverMix.get());
        CoverCache.Cover prev = CoverCache.get(prevCoverUrl), cur = CoverCache.get(coverUrl);
        if (mix < 1 && prev != null && prev.texture != null) cover(g, prev.texture, cx, cy, cs, (1 - mix) * a, 1f);
        if (cur != null && cur.texture != null) {
            float fadeIn = Math.min(1, (System.currentTimeMillis() - cur.readyAt) / 350f);
            cover(g, cur.texture, cx, cy, cs, Math.min(mix, fadeIn) * a, 0.97f + 0.03f * mix);
        } else {
            Icons.draw(g, Icon.NOTE, cx + cs / 2f, cy + cs / 2f, Math.min(64, cs * 0.3f), ColorUtil.withAlpha(t.text, 110));
        }
        Render2D.roundedOutline(g, cx, cy, cs, cs, 22, ColorUtil.withAlpha(0xFFFFFFFF, 34));
        if (track != null) {
            boolean fav = player.isFavorite(track);
            int hs = 30, hx = cx + cs - hs - 12, hy = cy + 12;
            float hh = hover("bigheart", hx, hy, hs, hs), ph = ui.press("bigheart", hx, hy, hs, hs);
            ui.pushPress(g, hx, hy, hs, hs, ph);
            Gfx.circle(g, hx + hs / 2f, hy + hs / 2f, hs / 2f, ColorUtil.withAlpha(0xFF000000, Math.round(90 + 50 * hh)));
            Gfx.ring(g, hx + hs / 2f, hy + hs / 2f, hs / 2f, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(30 + 40 * hh)));
            heartIcon(g, hx + hs / 2f, hy + hs / 2f, 15, fav, fav ? heartColor(t) : ColorUtil.withAlpha(0xFFFFFFFF, Math.round(190 + 65 * hh)));
            ui.pop(g);
            screen.hits.add(new OculusMenuScreen.Hit(hx, hy, hs, hs, b -> player.toggleFavorite(track), null, null, null));
            platformBadge(g, t, track.source(), cx + 12, cy + 12);
        }
        // визуализатор
        int vb = bands.length, vw = cs + 40, gap = 3, bw = Math.max(2, (vw - (vb - 1) * gap) / vb), vh = 34;
        int vx = cx + cs / 2 - (vb * (bw + gap) - gap) / 2, vy = cy + cs + 14 + vh;
        for (int i = 0; i < vb; i++) {
            int bh = Math.max(3, Math.round(vh * Math.min(1, bandsSmooth[i])));
            int col = mixColor(lighten(acc(t), 0.25f), lighten(tint, 0.35f), i / (float) vb);
            Render2D.roundedRect(g, vx + i * (bw + gap), vy - bh, bw, bh, Math.min(bw / 2, 2), ColorUtil.withAlpha(col, Math.round(220 * a)));
        }
        // строка состояния
        String[] st = statusText();
        int col = player.status() == MusicPlayer.Status.ERROR ? t.danger : t.textMuted;
        String line = st[1] == null ? st[0] : st[0] + "  ·  " + st[1];
        line = Render2D.trim(line, (int) ((lw - 20) / screen.SMALL));
        Render2D.textCrisp(g, line, X0 + lw / 2f - Render2D.width(line) * screen.SMALL / 2f, vy + 12, screen.SMALL, col, false);
        // Spotify без устройства: одна кнопка — открыть веб-плеер в браузере
        if (player.error() == MusicError.SPOTIFY_NO_DEVICE && player.status() == MusicPlayer.Status.ERROR) {
            String bl = "Открыть Spotify в браузере";
            float obw = ui.buttonWidth(bl, Icon.LINK);
            ui.button(g, t, "spopen", bl, Icon.LINK, X0 + lw / 2f - obw / 2f, cy + cs - 42, obw, 26, Widgets.Kind.PRIMARY,
                    () -> milk.oculusvisuals.music.OpenLink.open("https://open.spotify.com"));
        } else if (player.error() == MusicError.SPOTIFY_LOGIN && player.status() == MusicPlayer.Status.ERROR) {
            String bl = "Войти в Spotify";
            float obw = ui.buttonWidth(bl, Icon.KEY);
            ui.button(g, t, "splogin", bl, Icon.KEY, X0 + lw / 2f - obw / 2f, cy + cs - 42, obw, 26, Widgets.Kind.PRIMARY, this::openSpotify);
        }
    }

    private String[] statusText() {
        MusicError e = player.error();
        return switch (player.status()) {
            case SEARCHING -> new String[]{"Поиск…", null};
            case LOADING_TRACK -> new String[]{"Загрузка композиции…", null};
            case LOADING_PLAYLIST -> new String[]{"Загрузка плейлиста…", null};
            case BUFFERING -> new String[]{"Буферизация…", null};
            case PLAYING -> player.mode() == PlaybackType.CONNECT
                    ? new String[]{"Играет в Spotify", deviceName()}
                    : new String[]{"Играет", player.playback() != null ? player.playback().message() : null};
            case PAUSED -> new String[]{"Пауза", player.mode() == PlaybackType.CONNECT ? deviceName() : null};
            case CLIENT -> new String[]{"Играет в приложении Spotify", milk.oculusvisuals.music.SpotifyClient.fullControl() ? null : "управление — в самом приложении"};
            case EXTERNAL -> new String[]{"Открыто во внешнем плеере", player.playback() != null && player.playback().message() != null ? player.playback().message() : null};
            case ERROR -> player.emptyLocal()
                    ? new String[]{"Папка «Мои треки» пуста", "кинь MP3 / OGG / WAV в открывшуюся папку"}
                    : player.favoritesOpen() || (e == MusicError.UNAVAILABLE && settings.favorites.isEmpty() && player.queue().isEmpty())
                    ? new String[]{"В избранном пусто", "жми сердечко у трека"}
                    : e == MusicError.UNAVAILABLE && player.current() != null && player.current().unavailableReason() != null
                    ? new String[]{player.current().unavailableReason(), settings.autoAdvance ? "переключаю на следующую…" : null}
                    : new String[]{e == null ? "Ошибка" : e.title, e == null ? null : e.hint};
            case IDLE -> new String[]{player.current() == null ? "Вставь ссылку сверху или впиши название — найду и включу" : "Готово — нажми «Играть»", null};
        };
    }

    private String deviceName() {
        var d = player.spotifyDevice();
        return d == null ? "звук — в браузере, не в игре" : d.name() + " · звук — там, не в игре";
    }

    private void cover(GuiGraphicsExtractor g, Identifier tex, int x, int y, int size, float alpha, float scale) {
        if (alpha <= 0.01f) return;
        int s = Math.round(size * scale), ox = x + (size - s) / 2, oy = y + (size - s) / 2;
        g.blit(RenderPipelines.GUI_TEXTURED, tex, ox, oy, 0, 0, s, s, 256, 256, 256, 256, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(255 * alpha)));
    }

    private void platformBadge(GuiGraphicsExtractor g, Theme t, Source s, int x, int y) {
        int tw = (int) (Render2D.width(s.title) * screen.SMALL);
        int w = tw + 24, h = 20;
        Render2D.roundedRect(g, x, y, w, h, 10, ColorUtil.withAlpha(0xFF000000, 140));
        Render2D.circle(g, x + 10, y + 10, 4, t.glass() ? s.color | 0xFF000000 : lighten(grey(s.color), 0.35f));
        Render2D.textCrisp(g, s.title, x + 18, y + 10 - 4.5f * screen.SMALL, screen.SMALL, 0xFFFFFFFF, false);
    }

    /** «Удар» музыки 0..1 по низким частотам. */
    private float beat() {
        if (!settings.visualizer || player.mode() != PlaybackType.STREAM || player.engine() == null) return 0;
        float s = 0;
        for (int i = 0; i < 4; i++) s += bandsSmooth[i];
        return Math.min(1, s / 3f);
    }

    private static int heartColor(Theme t) { return t.glass() ? 0xFFFF5C8A : t.text; }

    /** Сердечко: заливка, если трек в избранном, иначе контур. */
    static void heartIcon(GuiGraphicsExtractor g, float cx, float cy, float size, boolean filled, int color) {
        Icons.draw(g, filled ? Icon.HEART_FILL : Icon.HEART, cx, cy, size, 1.8f, color);
    }

    // ===================================================================================================== плейлист
    private void queuePanel(GuiGraphicsExtractor g, Theme t, float a) {
        int x = X0 + W - LIST_W, y = Y0 + 4, w = LIST_W, h = H - 8;
        Render2D.roundedRect(g, x, y, w, h, 20, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(14 * a)));
        Render2D.roundedOutline(g, x, y, w, h, 20, ColorUtil.withAlpha(t.border, Math.round(255 * a)));
        List<MusicTrack> q = player.queue();
        if (q.size() != lastQueueSize) { if (lastQueueSize == 0 || q.size() < lastQueueSize) queueLoadedAt = System.currentTimeMillis(); lastQueueSize = q.size(); }

        // шапка: обложка плейлиста, название, «Плейлист · N треков · время», кнопки
        MusicCollection col = player.collection();
        int hc = 56, hx = x + 16, hy = y + 16;
        Render2D.roundedRect(g, hx, hy, hc, hc, 12, mixColor(acc(t), tint, 0.5f));
        String cu = col != null && col.coverUrl() != null ? col.coverUrl() : coverUrl;
        CoverCache.Cover cc = CoverCache.get(cu);
        if (cc != null && cc.texture != null) cover(g, cc.texture, hx, hy, hc, a, 1f);
        else Icons.draw(g, Icon.NOTE, hx + hc / 2f, hy + hc / 2f, 24, 0xFFFFFFFF);
        String head = col != null ? col.title() : "Очередь";
        int tx = hx + hc + 12, tw = (int) ((x + w - 16 - tx) / (screen.TXT * 1.25f));
        Render2D.textCrisp(g, Render2D.trim(head, tw), tx, hy + 6, screen.TXT * 1.25f, t.text, false);
        long totalMs = 0;
        for (MusicTrack tr : q) totalMs += Math.max(0, tr.durationMs());
        String kind = col != null && col.kind() == MusicCollection.Kind.ALBUM ? "Альбом" : "Плейлист";
        String sub = kind + " · " + player.total() + " " + tracks(player.total()) + (totalMs > 0 ? " · " + longTime(totalMs) : "");
        Render2D.textCrisp(g, Render2D.trim(sub, (int) ((x + w - 16 - tx) / screen.SMALL)), tx, hy + 24, screen.SMALL, t.textMuted, false);
        // кнопки
        int by = hy + 36;
        MusicPlayer.Repeat rep = player.repeat();
        ui.iconButton(g, t, "shuffle", Icon.SHUFFLE, tx - 4, by, 28, 26, false, player.shuffle(), player::toggleShuffle);
        ui.iconButton(g, t, "repeat", rep == MusicPlayer.Repeat.ONE ? Icon.REPEAT_ONE : Icon.REPEAT, tx + 26, by, 28, 26, false, rep != MusicPlayer.Repeat.OFF, player::cycleRepeat);
        float aw = ui.buttonWidth("Добавить", Icon.PLUS);
        int mx = x + w - 16 - 26;
        ui.button(g, t, "add", "Добавить", Icon.PLUS, mx - 6 - aw, by + 1, aw, 24, Widgets.Kind.GLASS, () -> { focused = true; url.clear(); });
        ui.iconButton(g, t, "qmore", Icon.MORE, mx, by + 1, 26, 24, true, showMore, () -> { showMore = !showMore; showSettings = false; });

        int top = hy + hc + 22, bottom = y + h - 8, rowH = 46, gap = 2;
        ui.divider(g, t, x + 16, top - 8, w - 32);
        int rows = q.size() + (player.hasMore() ? 1 : 0);
        queueMax = Math.max(0, rows * (rowH + gap) - (bottom - top));
        float sc = queueScroll.get();
        if (player.hasMore() && sc > queueMax - 400) player.loadMore();
        Render2D.scissor(g, x, top, w, bottom - top);
        Gfx.pushClip(g, x, top, w, bottom - top, 14, Math.min(16, sc), Math.min(20, queueMax - sc));
        int first = Math.max(0, (int) (sc / (rowH + gap)) - 1);
        int last = Math.min(rows - 1, (int) ((sc + bottom - top) / (rowH + gap)) + 1);
        long now = System.currentTimeMillis();
        for (int i = first; i <= last; i++) {
            int ry = top + i * (rowH + gap) - Math.round(sc);
            if (i >= q.size()) {
                String l = "Загрузка…";
                Render2D.textCrisp(g, l, x + w / 2f - Render2D.width(l) * screen.SMALL / 2, ry + 18, screen.SMALL, t.textMuted, false);
                continue;
            }
            float ap = Anim.easeOut(Math.min(1, Math.max(0, (now - queueLoadedAt - Math.min(i, 14) * 35) / 300f)));
            row(g, t, q.get(i), i, x + 8 + Math.round((1 - ap) * 16), ry, w - 16, rowH, a * ap, top, bottom);
        }
        Gfx.popClip();
        Render2D.unscissor(g);
        if (q.isEmpty()) {
            String l = player.status() == MusicPlayer.Status.LOADING_PLAYLIST ? "Загрузка плейлиста…" : "Здесь появятся треки";
            Render2D.textCrisp(g, l, x + w / 2f - Render2D.width(l) * screen.SMALL / 2, top + 40, screen.SMALL, t.textMuted, false);
            String l2 = "Ссылка или название — в поле сверху";
            Render2D.textCrisp(g, l2, x + w / 2f - Render2D.width(l2) * screen.SMALL / 2, top + 58, screen.SMALL, ColorUtil.withAlpha(t.textMuted, 150), false);
        }
        screen.hits.add(new OculusMenuScreen.Hit(x, top, w, bottom - top, null, null,
                d -> queueScroll.to(Math.max(0, Math.min(queueMax, queueScroll.target() - d.floatValue() * 46))), null));
        ui.scrollbar(g, t, "queue", x + w - 7, top + 4, bottom - top - 8, sc, queueMax, v -> queueScroll.snap((float) v));
    }

    private void row(GuiGraphicsExtractor g, Theme t, MusicTrack tr, int i, int x, int y, int w, int h, float a, int top, int bottom) {
        boolean cur = i == player.index();
        boolean visible = y + h > top && y < bottom;
        float hv = visible && screen.mouseY >= top && screen.mouseY < bottom ? hover("row" + i, x, y, w, h) : 0;
        float pulse = i == pulseIndex ? Math.max(0, 1 - (System.currentTimeMillis() - pulseAt) / 450f) : 0;
        if (cur) Render2D.roundedRect(g, x, y, w, h, 12, ColorUtil.withAlpha(acc(t), Math.round(60 * a)));
        else if (hv > 0.01f || pulse > 0) Render2D.roundedRect(g, x, y, w, h, 12, ColorUtil.withAlpha(0xFFFFFFFF, Math.round((16 * hv + 40 * pulse) * a)));
        int alpha = Math.round(255 * a * (tr.available() ? 1 : 0.45f));
        int midY = y + h / 2;
        if (cur && player.isPlaying()) {
            if (hv > 0.5f) Icons.draw(g, Icon.PAUSE, x + 17, midY, 11, ColorUtil.withAlpha(t.text, alpha));
            else miniEq(g, x + 11, midY - 6, lighten(acc(t), 0.3f), alpha);
        } else if (hv > 0.5f) Icons.draw(g, Icon.PLAY, x + 17, midY, 11, ColorUtil.withAlpha(t.text, alpha));
        else {
            String num = String.valueOf(i + 1);
            float ns = screen.SMALL;
            Render2D.textCrisp(g, num, x + 17 - Render2D.width(num) * ns / 2, midY - 4.5f * ns, ns, ColorUtil.withAlpha(cur ? lighten(acc(t), 0.3f) : t.textMuted, alpha), false);
        }
        int thumb = h - 10, thx = x + 34;
        Render2D.roundedRect(g, thx, y + 5, thumb, thumb, 8, ColorUtil.withAlpha(darken(tint, 0.3f), alpha));
        CoverCache.Cover c = visible ? CoverCache.get(tr.coverUrl()) : null;
        if (c != null && c.texture != null) cover(g, c.texture, thx, y + 5, thumb, a * (tr.available() ? 1 : 0.45f), 1f);
        int tx = thx + thumb + 10, right = 74;
        int tw = (int) ((w - (tx - x) - right) / screen.TXT);
        Render2D.textCrisp(g, Render2D.trim(tr.title(), tw), tx, y + 9, screen.TXT, ColorUtil.withAlpha(cur ? lighten(acc(t), 0.45f) : t.text, alpha), false);
        String sub = tr.available() ? (tr.artist() == null || tr.artist().isBlank() ? tr.source().title : tr.artist())
                : "Недоступно" + (tr.unavailableReason() != null ? " · " + tr.unavailableReason() : "");
        Render2D.textCrisp(g, Render2D.trim(sub, (int) ((w - (tx - x) - right) / screen.SMALL)), tx, y + 26, screen.SMALL,
                ColorUtil.withAlpha(tr.available() ? t.textMuted : t.danger, alpha), false);
        String d = tr.durationMs() > 0 ? time(tr.durationMs() / 1000.0) : "";
        Render2D.textCrisp(g, d, x + w - 40 - Render2D.width(d) * screen.SMALL, midY - 4.5f * screen.SMALL, screen.SMALL, ColorUtil.withAlpha(t.textMuted, alpha), false);
        boolean fav = player.isFavorite(tr);
        int hx = x + w - 30, hs = 22;
        float hh = visible ? hover("heart" + i, hx, midY - hs / 2, hs, hs) : 0;
        heartIcon(g, hx + hs / 2f, midY, 11, fav, fav ? heartColor(t) : ColorUtil.withAlpha(t.text, Math.round((60 + 150 * Math.max(hh, hv * 0.6f)) * a)));
        if (visible) {
            final int idx = i;
            int cy0 = Math.max(y, top), ch = Math.min(y + h, bottom) - cy0;
            screen.hits.add(new OculusMenuScreen.Hit(x, cy0, w - 34, ch, b -> {
                pulseIndex = idx;
                pulseAt = System.currentTimeMillis();
                if (idx == player.index()) player.togglePlay(); else player.playIndex(idx);
            }, null, null, null));
            screen.hits.add(new OculusMenuScreen.Hit(hx, cy0, hs + 8, ch, b -> player.toggleFavorite(tr), null, null, null));
        }
    }

    private void miniEq(GuiGraphicsExtractor g, int x, int y, int color, int alpha) {
        for (int i = 0; i < 3; i++) {
            float v = 0.35f + 0.65f * (float) Math.abs(Math.sin(time * (5 + i * 2.3) + i));
            int bh = Math.max(2, Math.round(12 * v));
            Render2D.roundedRect(g, x + i * 4, y + 12 - bh, 2, bh, 1, ColorUtil.withAlpha(color, alpha));
        }
    }

    /** Меню «•••» плейлиста. */
    private void moreMenu(GuiGraphicsExtractor g, Theme t, float s) {
        int w = 200, ih = 28;
        String[] items = {"Spotify (браузер)", "Избранное", "Мои треки", "Настройки музыки", "Очистить очередь"};
        Icon[] icons = {Icon.NOTE, Icon.HEART, Icon.FOLDER, Icon.GEAR, Icon.TRASH};
        int h = items.length * ih + 12, x = X0 + W - 16 - w, y = Y0 + 4 + 16 + 38 + 26 + Math.round((1 - s) * 8);
        int a = Math.round(255 * s);
        screen.hits.add(new OculusMenuScreen.Hit(X0, Y0, W, H, b -> showMore = false, null, d -> {}, null));
        popupBg(g, t, x, y, w, h, s);
        for (int i = 0; i < items.length; i++) {
            int iy = y + 6 + i * ih;
            float hv = hover("mm" + i, x + 6, iy, w - 12, ih);
            if (hv > 0.01f) Render2D.roundedRect(g, x + 6, iy, w - 12, ih, 9, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(22 * hv * s)));
            int ic = ColorUtil.withAlpha(i == items.length - 1 ? t.danger : t.text, a);
            Icons.draw(g, icons[i], x + 22, iy + ih / 2f, 13, ic);
            Render2D.textCrisp(g, items[i], x + 38, iy + ih / 2f - 4.5f * screen.SMALL, screen.SMALL, ic, false);
            final int k = i;
            screen.hits.add(new OculusMenuScreen.Hit(x + 6, iy, w - 12, ih, b -> {
                showMore = false;
                switch (k) {
                    case 0 -> openSpotify();
                    case 1 -> { player.loadFavorites(); queueScroll.snap(0); }
                    case 2 -> { player.loadLocal(); queueScroll.snap(0); }
                    case 3 -> showSettings = true;
                    default -> player.clear();
                }
            }, null, null, null));
        }
    }

    // ===================================================================================================== Spotify Connect
    private void openSpotify() {
        showSpotify = true;
        showMore = false;
        showSettings = false;
        clientId.set(settings.spotifyClientId == null ? "" : settings.spotifyClientId);
        spLists = null;
        spListError = null;
        spScroll.snap(0);
        player.refreshSpotifyDevices();
    }

    private void applyClientId() {
        String v = clientId.text().trim();
        if (!v.equals(settings.spotifyClientId)) { settings.spotifyClientId = v; settings.save(); }
    }

    /** Плейлисты пользователя постранично (первой строкой — «Любимые треки»). */
    private void loadSpotifyLists() {
        if (spLoading) return;
        var sp = player.spotify();
        int offset = spLists == null ? 0 : spNext;
        if (offset < 0) return;
        spLoading = true;
        if (offset == 0) sp.likedCount().whenComplete((n, err) -> Minecraft.getInstance().execute(() -> { if (err == null) spLiked = n; }));
        sp.playlists(offset).whenComplete((page, err) -> Minecraft.getInstance().execute(() -> {
            spLoading = false;
            if (err != null) {
                spListError = milk.oculusvisuals.music.api.SpotifyConnect.detail(err);
                if (spLists == null) spLists = new java.util.ArrayList<>();
                spNext = -1;
                return;
            }
            if (spLists == null) spLists = new java.util.ArrayList<>();
            spLists.addAll(page.items());
            spNext = page.nextOffset();
        }));
    }

    /** Панель Spotify поверх плейлиста: вход (инструкция, Client ID), устройство и плейлисты пользователя. */
    private void spotifyPanel(GuiGraphicsExtractor g, Theme t, float s) {
        var sp = player.spotify();
        int x = X0 + W - LIST_W, y = Y0 + 4 + Math.round((1 - s) * 10), w = LIST_W, h = H - 8;
        int a = Math.round(255 * s);
        screen.hits.add(new OculusMenuScreen.Hit(X0, Y0, W, H, b -> { showSpotify = false; idFocused = false; applyClientId(); }, null, d -> {}, null));
        popupBg(g, t, x, y, w, h, s);
        screen.hits.add(new OculusMenuScreen.Hit(x, y, w, h, b -> idFocused = false, null, d -> {}, null));
        Gfx.pushAlpha(s);
        // шапка: значок, заголовок, закрыть
        Render2D.circle(g, x + 26, y + 24, 9, t.glass() ? Source.SPOTIFY.color | 0xFF000000 : t.text);
        for (int i = 0; i < 3; i++) Render2D.roundedRect(g, x + 26 - (8 - i * 2) / 2, y + 21 + i * 3, 8 - i * 2, 1, 1, 0xFF0E0E10);
        Render2D.textCrisp(g, "Spotify через браузер", x + 44, y + 15, screen.TXT * 1.15f, t.text, false);
        ui.iconButton(g, t, "spclose", Icon.CLOSE, x + w - 16 - 26, y + 11, 26, 26, false, false, () -> { showSpotify = false; idFocused = false; applyClientId(); });
        String idLine = !sp.hasClientId() ? "Client ID не задан" : sp.ownClientId()
                ? "Client ID: свой (…" + tail(sp.clientId()) + ")" : "Client ID: встроенный";
        int ty = y + 44;
        if (!sp.signedIn()) ty = spotifyLogin(g, t, sp, x, ty, w, idLine);
        else spotifyLibrary(g, t, sp, x, ty, w, y + h, idLine);
        Gfx.popAlpha();
    }

    private int spotifyLogin(GuiGraphicsExtractor g, Theme t, milk.oculusvisuals.music.api.SpotifyConnect sp, int x, int y, int w, String idLine) {
        int lx = x + 18, tw = w - 36;
        boolean builtin = !milk.oculusvisuals.music.api.SpotifyConnect.builtinClientId().isEmpty();
        y = para(g, t, "Музыка играет в Spotify на open.spotify.com, а мод включает твои плейлисты и управляет плеером. "
                + "Звук в игру не передаётся. Управление требует Spotify Premium.", lx, y, tw, t.textMuted);
        y += 6;
        if (!builtin) {
            y = para(g, t, "1. Открой developer.spotify.com → Dashboard → Create app (отметь Web API).", lx, y, tw, t.text);
            y = para(g, t, "2. В Redirect URIs впиши этот адрес и сохрани:", lx, y, tw, t.text);
            String ru = milk.oculusvisuals.music.api.SpotifyProtocol.REDIRECT_URI;
            boolean copied = System.currentTimeMillis() - spCopiedAt < 1500;
            String cl = copied ? "Скопировано" : "Копировать";
            float cw = ui.buttonWidth(cl, copied ? Icon.CHECK : Icon.LINK);
            Render2D.roundedRect(g, lx, y, tw, 24, 8, ColorUtil.withAlpha(0xFFFFFFFF, 18));
            Render2D.textCrisp(g, Render2D.trim(ru, (int) ((tw - cw - 20) / screen.SMALL)), lx + 10, y + 12 - 4.5f * screen.SMALL, screen.SMALL, t.text, false);
            ui.button(g, t, "spcopy", cl, copied ? Icon.CHECK : Icon.LINK, lx + tw - cw - 2, y + 2, cw, 20, Widgets.Kind.GLASS, () -> {
                Minecraft.getInstance().keyboardHandler.setClipboard(ru);
                spCopiedAt = System.currentTimeMillis();
            });
            y += 30;
            y = para(g, t, "3. Settings → User Management — добавь e-mail своего аккаунта Spotify.", lx, y, tw, t.text);
            y = para(g, t, "4. Скопируй Client ID приложения сюда и нажми «Войти». Секрет не нужен.", lx, y, tw, t.text);
        } else {
            y = para(g, t, "Нажми «Войти в Spotify» — откроется браузер, подтверди доступ и вернись в игру.", lx, y, tw, t.text);
            y = para(g, t, "Свой Client ID (необязательно) — вместо встроенного:", lx, y, tw, t.textMuted);
        }
        y += 4;
        ui.field(g, t, clientId, idFocused, lx, y, tw, 28, builtin ? "Встроенный Client ID" : "Client ID приложения Spotify", Icon.KEY,
                () -> { idFocused = true; focused = false; }, () -> { clientId.clear(); applyClientId(); });
        y += 34;
        Render2D.textCrisp(g, idLine, lx, y, screen.SMALL, t.textMuted, false);
        y += 18;
        var auth = sp.auth();
        boolean waiting = auth == milk.oculusvisuals.music.api.SpotifyConnect.Auth.WAITING_BROWSER || auth == milk.oculusvisuals.music.api.SpotifyConnect.Auth.EXCHANGING;
        String ll = waiting ? "Жду браузер…" : "Войти в Spotify";
        float lw = ui.buttonWidth(ll, Icon.KEY);
        ui.button(g, t, "splogin2", ll, Icon.KEY, lx, y, lw, 28, Widgets.Kind.PRIMARY, () -> { idFocused = false; applyClientId(); sp.login(); });
        float bx = lx + lw + 8;
        if (waiting) {
            float cw = ui.buttonWidth("Отмена", Icon.CLOSE);
            ui.button(g, t, "spcancel", "Отмена", Icon.CLOSE, bx, y, cw, 28, Widgets.Kind.GLASS, sp::cancelLogin);
        } else if (!builtin) {
            String dl = "developer.spotify.com";
            float dw = ui.buttonWidth(dl, Icon.LINK);
            ui.button(g, t, "spdev", dl, Icon.LINK, bx, y, dw, 28, Widgets.Kind.GLASS,
                    () -> milk.oculusvisuals.music.OpenLink.open("https://developer.spotify.com/dashboard"));
        }
        y += 36;
        if (sp.authMessage() != null) y = para(g, t, sp.authMessage(), lx, y, tw, waiting ? t.textMuted : t.danger);
        return y;
    }

    private void spotifyLibrary(GuiGraphicsExtractor g, Theme t, milk.oculusvisuals.music.api.SpotifyConnect sp, int x, int y, int w, int bottom, String idLine) {
        int lx = x + 18, tw = w - 36;
        String who = sp.user() == null || sp.user().isBlank() ? "Вход выполнен" : "Вошли как " + sp.user();
        float ow = ui.buttonWidth("Выйти", null);
        Render2D.textCrisp(g, Render2D.trim(who, (int) ((tw - ow - 10) / screen.SMALL)), lx, y + 2, screen.SMALL, t.text, false);
        Render2D.textCrisp(g, idLine, lx, y + 16, screen.SMALL, t.textMuted, false);
        ui.button(g, t, "splogout", "Выйти", null, lx + tw - ow, y, ow, 24, Widgets.Kind.GLASS, () -> { sp.logout(); spLists = null; });
        y += 36;
        // устройство: клик — следующее из списка, «обновить» — заново спросить Spotify
        var devs = player.spotifyDevices();
        var dev = player.spotifyDevice();
        Render2D.roundedRect(g, lx, y, tw, 30, 10, ColorUtil.withAlpha(0xFFFFFFFF, 16));
        if (devs.isEmpty()) {
            Render2D.textCrisp(g, Render2D.trim("Нет устройств — открой Spotify в браузере", (int) ((tw - 150) / screen.SMALL)), lx + 10, y + 15 - 4.5f * screen.SMALL, screen.SMALL, t.textMuted, false);
            float bw = ui.buttonWidth("open.spotify.com", Icon.LINK);
            ui.button(g, t, "spopen2", "open.spotify.com", Icon.LINK, lx + tw - bw - 34, y + 4, bw, 22, Widgets.Kind.PRIMARY,
                    () -> milk.oculusvisuals.music.OpenLink.open("https://open.spotify.com"));
        } else {
            String dl = "Устройство: " + (dev == null ? "—" : dev.name() + (dev.active() ? " · активно" : "")) + (devs.size() > 1 ? "  ›" : "");
            Render2D.textCrisp(g, Render2D.trim(dl, (int) ((tw - 50) / screen.SMALL)), lx + 10, y + 15 - 4.5f * screen.SMALL, screen.SMALL, t.text, false);
            if (devs.size() > 1) screen.hits.add(new OculusMenuScreen.Hit(lx, y, tw - 34, 30, b -> {
                int i = dev == null ? -1 : devs.indexOf(dev);
                player.selectSpotifyDevice(devs.get((i + 1 + devs.size()) % devs.size()));
            }, null, null, null));
        }
        ui.iconButton(g, t, "spdevs", Icon.RESET, lx + tw - 30, y + 3, 26, 24, false, false, player::refreshSpotifyDevices);
        y += 40;
        Render2D.textCrisp(g, "Мои плейлисты", lx, y, screen.TXT, t.text, false);
        y += 20;
        ui.divider(g, t, lx, y - 4, tw);
        if (spLists == null && !spLoading) loadSpotifyLists();
        // список: «Любимые треки» + плейлисты, с подгрузкой при прокрутке
        int top = y, bot = bottom - 10, rowH = 44;
        List<MusicCollection> lists = new java.util.ArrayList<>();
        lists.add(milk.oculusvisuals.music.api.SpotifyProtocol.liked(spLiked));
        if (spLists != null) lists.addAll(spLists);
        int rows = lists.size() + (spNext >= 0 || spLoading ? 1 : 0);
        spMax = Math.max(0, rows * rowH - (bot - top));
        float sc = spScroll.get();
        if (spNext >= 0 && !spLoading && sc > spMax - 300) loadSpotifyLists();
        Render2D.scissor(g, x, top, w, bot - top);
        for (int i = 0; i < rows; i++) {
            int ry = top + i * rowH - Math.round(sc);
            if (ry + rowH < top || ry > bot) continue;
            if (i >= lists.size()) {
                String l = spLoading ? "Загрузка…" : "";
                Render2D.textCrisp(g, l, x + w / 2f - Render2D.width(l) * screen.SMALL / 2, ry + 16, screen.SMALL, t.textMuted, false);
                continue;
            }
            MusicCollection c = lists.get(i);
            boolean cur = player.connectQueue() && player.collection() != null && c.id().equals(player.collection().id());
            float hv = screen.mouseY >= top && screen.mouseY < bot ? hover("spl" + i, lx - 6, ry, tw + 12, rowH - 2) : 0;
            if (cur) Render2D.roundedRect(g, lx - 6, ry, tw + 12, rowH - 2, 10, ColorUtil.withAlpha(acc(t), 60));
            else if (hv > 0.01f) Render2D.roundedRect(g, lx - 6, ry, tw + 12, rowH - 2, 10, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(18 * hv)));
            int th = rowH - 10;
            Render2D.roundedRect(g, lx, ry + 4, th, th, 7, i == 0 ? mixColor(0xFF4B3BCB, 0xFF9AD8C4, 0.35f) : darken(tint, 0.3f));
            CoverCache.Cover cc = c.coverUrl() != null ? CoverCache.get(c.coverUrl()) : null;
            if (cc != null && cc.texture != null) cover(g, cc.texture, lx, ry + 4, th, 1f, 1f);
            else if (i == 0) heartIcon(g, lx + th / 2f, ry + 4 + th / 2f, 13, true, 0xFFFFFFFF);
            else Icons.draw(g, Icon.NOTE, lx + th / 2f, ry + 4 + th / 2f, 14, 0xFFFFFFFF);
            int nx = lx + th + 10, nw = tw - th - 10;
            Render2D.textCrisp(g, Render2D.trim(c.title(), (int) (nw / screen.TXT)), nx, ry + 7, screen.TXT, cur ? lighten(acc(t), 0.45f) : t.text, false);
            String sub = (c.total() >= 0 ? c.total() + " " + tracks(c.total()) : "Плейлист") + (c.owner() == null || c.owner().isBlank() ? "" : " · " + c.owner());
            Render2D.textCrisp(g, Render2D.trim(sub, (int) (nw / screen.SMALL)), nx, ry + 24, screen.SMALL, t.textMuted, false);
            int cy0 = Math.max(ry, top), ch = Math.min(ry + rowH, bot) - cy0;
            if (ch > 0) screen.hits.add(new OculusMenuScreen.Hit(lx - 6, cy0, tw + 12, ch, b -> {
                player.playSpotify(c);
                showSpotify = false;
                queueScroll.snap(0);
            }, null, null, null));
        }
        Render2D.unscissor(g);
        if (spListError != null) Render2D.textCrisp(g, Render2D.trim(spListError, (int) (tw / screen.SMALL)), lx, bot - 12, screen.SMALL, t.danger, false);
        screen.hits.add(new OculusMenuScreen.Hit(x, top, w, bot - top, null, null,
                d -> spScroll.to(Math.max(0, Math.min(spMax, spScroll.target() - d.floatValue() * 44))), null));
    }

    /** Абзац с переносом по словам; возвращает y под ним. */
    private int para(GuiGraphicsExtractor g, Theme t, String text, int x, int y, int w, int color) {
        float sc = screen.SMALL;
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (Render2D.width(next) * sc > w && !line.isEmpty()) {
                Render2D.textCrisp(g, line.toString(), x, y, sc, color, false);
                y += 13;
                line = new StringBuilder(word);
            } else line = new StringBuilder(next);
        }
        if (!line.isEmpty()) { Render2D.textCrisp(g, line.toString(), x, y, sc, color, false); y += 13; }
        return y + 3;
    }

    private static String tail(String s) { return s.length() <= 4 ? s : s.substring(s.length() - 4); }

    // ===================================================================================================== нижний плеер
    void drawPlayerBar(GuiGraphicsExtractor g, Theme t, int x, int y, int w, int h) {
        tick(t);
        MusicTrack track = player.display();
        ui.divider(g, t, x + 18, y, w - 36);
        int midY = y + h / 2;
        // слева: обложка, название, сердечко
        int th = h - 24, tx = x + 20, ty = midY - th / 2;
        Render2D.roundedRect(g, tx, ty, th, th, 10, mixColor(acc(t), tint, 0.5f));
        CoverCache.Cover c = CoverCache.get(coverUrl);
        if (track != null && c != null && c.texture != null) cover(g, c.texture, tx, ty, th, 1f, 1f);
        else Icons.draw(g, Icon.NOTE, tx + th / 2f, ty + th / 2f, 18, 0xFFFFFFFF);
        Gfx.outline(g, tx, ty, th, th, 10, 1f, 0x26FFFFFF);
        int nameW = 210, nx = tx + th + 12;
        String title = track == null ? "Ничего не играет" : track.title();
        String artist = track == null ? "Музыка в игре — раздел «Музыка»" : (track.artist() == null || track.artist().isBlank() ? track.source().title : track.artist());
        Render2D.textCrisp(g, Render2D.trim(title, (int) (nameW / screen.TXT)), nx, midY - 13, screen.TXT, t.text, false);
        Render2D.textCrisp(g, Render2D.trim(artist, (int) (nameW / screen.SMALL)), nx, midY + 4, screen.SMALL, t.textMuted, false);
        if (track != null) {
            int hx = nx + nameW + 6, hs = 24;
            float hh = hover("barheart", hx, midY - hs / 2, hs, hs), ph = ui.press("barheart", hx, midY - hs / 2, hs, hs);
            boolean fav = player.isFavorite(track);
            ui.pushPress(g, hx, midY - hs / 2f, hs, hs, ph * 2);
            heartIcon(g, hx + hs / 2f, midY, 14, fav, fav ? heartColor(t) : ColorUtil.withAlpha(t.text, Math.round(120 + 135 * hh)));
            ui.pop(g);
            screen.hits.add(new OculusMenuScreen.Hit(hx, midY - hs / 2, hs, hs, b -> player.toggleFavorite(track), null, null, null));
        }

        // центр: управление и перемотка
        int mid = x + w / 2, cy = midY - 9;
        ui.iconButton(g, t, "bshuffle", Icon.SHUFFLE, mid - 106, cy - 13, 28, 26, false, player.shuffle(), player::toggleShuffle);
        ui.iconButton(g, t, "prev", Icon.PREV, mid - 64, cy - 14, 30, 28, false, false, player::previous);
        // большая кнопка «играть»: белый глянцевый круг, при наведении чуть больше, при нажатии — меньше
        float hp = ui.hover("play", mid - 18, cy - 18, 36, 36), pp = ui.press("play", mid - 18, cy - 18, 36, 36);
        float pr = 17 + 1.5f * hp - 1.5f * pp;
        Gfx.shadow(g, mid - pr, cy - pr + 2, pr * 2, pr * 2, pr, 6, 0x60000000);
        Gfx.gradient(g, mid - pr, cy - pr, pr * 2, pr * 2, pr, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFE2E2E8, 0xFFEDEDF1);
        Gfx.ring(g, mid, cy, pr, 0.8f, 0x30000000);
        int ic = 0xFF141218;
        Icons.draw(g, player.isPlaying() ? Icon.PAUSE : Icon.PLAY, mid + (player.isPlaying() ? 0 : 1), cy, 15, ic);
        screen.hits.add(new OculusMenuScreen.Hit(mid - 18, cy - 18, 36, 36, b -> player.togglePlay(), null, null, null));
        ui.iconButton(g, t, "next", Icon.NEXT, mid + 34, cy - 14, 30, 28, false, false, player::next);
        MusicPlayer.Repeat rep = player.repeat();
        ui.iconButton(g, t, "brepeat", rep == MusicPlayer.Repeat.ONE ? Icon.REPEAT_ONE : Icon.REPEAT, mid + 78, cy - 13, 28, 26, false, rep != MusicPlayer.Repeat.OFF, player::cycleRepeat);

        int sw = Math.min(460, w - 2 * (nameW + 140)), sx = mid - sw / 2, sy = midY + 19;
        double dur = player.duration(), pos = player.position();
        float frac = dragSeek >= 0 ? dragSeek : dur > 0 ? (float) Math.min(1, pos / dur) : 0;
        boolean seekable = dur > 0 && (player.mode() == PlaybackType.STREAM || player.mode() == PlaybackType.CLIENT || player.mode() == PlaybackType.CONNECT);
        float hv = hover("seek", sx, sy - 6, sw, 12);
        int tk = 4 + Math.round(hv);
        Render2D.roundedRect(g, sx, sy - tk / 2, sw, tk, tk / 2, ColorUtil.withAlpha(t.text, 40));
        Render2D.roundedRect(g, sx, sy - tk / 2, Math.max(tk, Math.round(sw * frac)), tk, tk / 2, lighten(acc(t), 0.15f));
        if (seekable && (hv > 0.01f || dragSeek >= 0)) {
            float kr = 4.5f + 1.5f * Math.max(hv, dragSeek >= 0 ? 1 : 0);
            ui.knob(g, sx + sw * frac - kr, sy - kr, kr * 2, kr * 2, 0xFFFFFFFF);
        }
        if (seekable) screen.hits.add(new OculusMenuScreen.Hit(sx, sy - 7, sw, 14, null,
                p -> dragSeek = (float) Math.max(0, Math.min(1, (p[0] - sx) / sw)),
                null, () -> { if (dragSeek >= 0) player.seekFraction(dragSeek); dragSeek = -1; }));
        String left = time(dragSeek >= 0 ? dragSeek * dur : pos), right = dur > 0 ? time(dur) : "0:00";
        Render2D.textCrisp(g, left, sx - 10 - Render2D.width(left) * screen.SMALL, sy - 4.5f * screen.SMALL, screen.SMALL, t.textMuted, false);
        Render2D.textCrisp(g, right, sx + sw + 10, sy - 4.5f * screen.SMALL, screen.SMALL, t.textMuted, false);

        // справа: громкость и переход в раздел «Музыка»
        int gx = x + w - 20 - 26;
        boolean onMusic = MenuState.page == MenuState.Page.MUSIC;
        ui.iconButton(g, t, "grid", Icon.GRID, gx - 2, midY - 15, 30, 30, onMusic, onMusic, () -> MenuState.page = MenuState.Page.MUSIC);
        int vw = 100, vx = gx - 14 - vw;
        boolean muted = settings.muted || settings.volume == 0;
        ui.iconButton(g, t, "mute", muted ? Icon.VOLUME_MUTE : settings.volume < 0.4f ? Icon.VOLUME_LOW : Icon.VOLUME, vx - 34, midY - 14, 28, 28, false, false, player::toggleMute);
        float vol = dragVolume >= 0 ? dragVolume : settings.muted ? 0 : settings.volume;
        float hvv = hover("vol", vx, midY - 6, vw, 12);
        Render2D.roundedRect(g, vx, midY - 2, vw, 4, 2, ColorUtil.withAlpha(t.text, 40));
        Render2D.roundedRect(g, vx, midY - 2, Math.max(4, Math.round(vw * vol)), 4, 2, lighten(acc(t), 0.15f));
        float vk = 4.5f + 1.5f * Math.max(hvv, dragVolume >= 0 ? 1 : 0);
        ui.knob(g, vx + vw * vol - vk, midY - vk, vk * 2, vk * 2, 0xFFFFFFFF);
        screen.hits.add(new OculusMenuScreen.Hit(vx - 4, midY - 8, vw + 8, 16, null, p -> {
            dragVolume = (float) Math.max(0, Math.min(1, (p[0] - vx) / vw));
            player.setVolume(dragVolume);
        }, d -> player.setVolume(settings.volume + d.floatValue() * 0.05f), () -> { dragVolume = -1; settings.save(); }));
    }

    // --- настройки ---------------------------------------------------------------------------------------
    private void settingsPopup(GuiGraphicsExtractor g, Theme t, float s) {
        int w = 330, h = Math.min(430, H - 8), x = X0 + W - w - 8, y = Y0 + 4 + Math.round((1 - s) * 10);
        int a = Math.round(255 * s);
        // клик мимо — закрыть
        screen.hits.add(new OculusMenuScreen.Hit(0, 0, OculusMenuScreen.DESIGN_W, OculusMenuScreen.DESIGN_H, b -> showSettings = false, null, d -> {}, null));
        popupBg(g, t, x, y, w, h, s);
        screen.hits.add(new OculusMenuScreen.Hit(x, y, w, h, b -> {}, null, d -> {}, null));   // клики внутри не закрывают
        Render2D.textCrisp(g, "Настройки музыки", x + 16, y + 14, screen.TXT * 1.1f, ColorUtil.withAlpha(t.text, a), false);
        int ry = y + 40;
        ry = slider(g, t, "Громкость", x, ry, w, settings.volume, v -> player.setVolume(v), a);
        ry = toggle(g, t, "Автовоспроизведение после загрузки", x, ry, w, settings.autoplay, v -> settings.autoplay = v, a);
        ry = toggle(g, t, "Автопереключение композиций", x, ry, w, settings.autoAdvance, v -> settings.autoAdvance = v, a);
        ry = toggle(g, t, "Запоминать последний плейлист", x, ry, w, settings.rememberPlaylist, v -> settings.rememberPlaylist = v, a);
        ry = toggle(g, t, "Продолжать после перезапуска игры", x, ry, w, settings.resumeOnStart, v -> settings.resumeOnStart = v, a);
        ry = toggle(g, t, "Играть, когда игра свёрнута", x, ry, w, settings.playWhenMinimized, v -> settings.playWhenMinimized = v, a);
        ry = toggle(g, t, "Плавная громкость при смене треков", x, ry, w, settings.smoothVolume, v -> settings.smoothVolume = v, a);
        ry = toggle(g, t, "Фоновые анимации", x, ry, w, settings.backgroundAnimations, v -> settings.backgroundAnimations = v, a);
        ry = slider(g, t, "Интенсивность анимаций", x, ry, w, settings.animationIntensity, v -> settings.animationIntensity = v, a);
        ry = toggle(g, t, "Визуализатор частот", x, ry, w, settings.visualizer, v -> settings.visualizer = v, a);
        List<String> q = player.playback() != null && !player.playback().qualities().isEmpty() ? player.playback().qualities() : List.of();
        ry = choice(g, t, "Качество аудио", x, ry, w, q.isEmpty() ? "Авто (источник не даёт выбора)" : settings.quality, q,
                v -> settings.quality = v, a);
        List<String> fb = List.of("Открыть в Spotify / браузере", "Пропустить");
        ry = choice(g, t, "Если песни нет в открытых", x, ry, w, settings.fallback.equals("app") ? fb.get(0) : fb.get(1), fb,
                v -> settings.fallback = v.equals(fb.get(0)) ? "app" : "skip", a);
        ry = toggle(g, t, "Ремиксы и каверы, если нет оригинала", x, ry, w, settings.allowVersions, v -> settings.allowVersions = v, a);
        List<String> modes = List.of("Встроенный", "Свой сервер", "Демо (Mock API)");
        String mode = switch (settings.apiMode) { case "remote" -> modes.get(1); case "mock" -> modes.get(2); default -> modes.get(0); };
        ry = choice(g, t, "Music Bridge API", x, ry, w, mode, modes, v -> {
            settings.apiMode = v.equals(modes.get(1)) ? "remote" : v.equals(modes.get(2)) ? "mock" : "local";
        }, a);
        String server = settings.apiUrl.isBlank() ? "адрес не задан — config/oculusvisuals/music.json, «apiUrl»" : settings.apiUrl;
        Render2D.textCrisp(g, Render2D.trim(server, (int) ((w - 32) / screen.SMALL)), x + 16, ry + 2, screen.SMALL, ColorUtil.withAlpha(t.textMuted, a), false);
    }

    /** Подложка всплывающего окна: тёмное стекло с бликом и тенью, появляется с лёгким сдвигом. */
    private void popupBg(GuiGraphicsExtractor g, Theme t, int x, int y, int w, int h, float s) {
        int a = Math.round(255 * s);
        Gfx.shadow(g, x, y + 6, w, h, 16, 18, ColorUtil.withAlpha(0xFF000000, Math.round(130 * s)));
        Gfx.gradient(g, x, y, w, h, 16, ColorUtil.withAlpha(0xFF2E2E34, Math.min(246, a)), ColorUtil.withAlpha(0xFF2A2A30, Math.min(246, a)),
                ColorUtil.withAlpha(0xFF1C1C21, Math.min(246, a)), ColorUtil.withAlpha(0xFF202025, Math.min(246, a)));
        Gfx.shape(g, x + 1, y + 1, w - 2, 30, 15, 15, 2, 2, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(22 * s)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(22 * s)), 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, 16, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(60 * s)));
    }

    private int toggle(GuiGraphicsExtractor g, Theme t, String label, int x, int y, int w, boolean on, java.util.function.Consumer<Boolean> set, int a) {
        Render2D.textCrisp(g, Render2D.trim(label, (int) ((w - 80) / screen.SMALL)), x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        Gfx.pushAlpha(a / 255f);
        ui.toggle(g, t, "msw" + label, x + w - 16 - 34, y + 2, 34, 18, on, x + 10, y, w - 20, 22);
        Gfx.popAlpha();
        screen.hits.add(new OculusMenuScreen.Hit(x + 10, y, w - 20, 22, b -> { set.accept(!on); player.applySettings(); }, null, null, null));
        return y + 22;
    }

    private int slider(GuiGraphicsExtractor g, Theme t, String label, int x, int y, int w, float value, java.util.function.Consumer<Float> set, int a) {
        Render2D.textCrisp(g, label, x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        String pct = Math.round(value * 100) + "%";
        int sx = x + w - 16 - 140, sw = 104;
        Gfx.pushAlpha(a / 255f);
        ui.slider(g, t, "msl" + label, sx, y + 11, sw, value, 0, pct, sx - 6, y, sw + 12, 22, 4, 12);
        Gfx.popAlpha();
        Render2D.textCrisp(g, pct, x + w - 16 - Render2D.width(pct) * screen.SMALL, y + 6, screen.SMALL, ColorUtil.withAlpha(t.textMuted, a), false);
        screen.hits.add(new OculusMenuScreen.Hit(sx - 6, y, sw + 12, 22, null,
                p -> set.accept((float) Math.max(0, Math.min(1, (p[0] - sx) / sw))), null, () -> player.applySettings()));
        return y + 22;
    }

    /** Выбор из списка: выпадающий список (popover); без вариантов — просто текст. */
    private int choice(GuiGraphicsExtractor g, Theme t, String label, int x, int y, int w, String value, List<String> options,
                       java.util.function.Consumer<String> set, int a) {
        Render2D.textCrisp(g, label, x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        String shown = Render2D.trim(value, (int) (150 / screen.SMALL));
        float vw = Math.min(170, Render2D.width(shown) * screen.SMALL + 40);
        int bx = Math.round(x + w - 16 - vw);
        if (options.isEmpty()) {
            Render2D.textCrisp(g, shown, x + w - 16 - Render2D.width(shown) * screen.SMALL, y + 6, screen.SMALL, ColorUtil.withAlpha(t.textMuted, a), false);
            return y + 22;
        }
        Gfx.pushAlpha(a / 255f);
        ui.dropdown(g, t, "mch" + label, bx, y + 1, vw, 20, value, options, v -> { set.accept(v); player.applySettings(); });
        Gfx.popAlpha();
        return y + 22;
    }

    // --- кнопки и значки ---------------------------------------------------------------------------------
    private float hover(String id, int x, int y, int w, int h) { return ui.hover("m" + id, x, y, w, h); }

    // --- утилиты -----------------------------------------------------------------------------------------
    private static String time(double sec) {
        if (sec <= 0 || Double.isNaN(sec)) return "0:00";
        int s = (int) sec;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    private static String tracks(int n) {
        int m = n % 100, k = n % 10;
        if (m >= 11 && m <= 14) return "треков";
        return k == 1 ? "трек" : k >= 2 && k <= 4 ? "трека" : "треков";
    }

    private static String longTime(long ms) {
        long min = Math.round(ms / 60000.0);
        return min >= 60 ? (min / 60) + " ч " + (min % 60) + " мин" : min + " мин";
    }

    private static String plural(int n) {
        int m = n % 100, k = n % 10;
        if (m >= 11 && m <= 14) return "композиций";
        return k == 1 ? "композиция" : k >= 2 && k <= 4 ? "композиции" : "композиций";
    }

    private static int mixColor(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int aa = (a >>> 24), ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24), br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    /** Цвет → серый той же яркости. */
    private static int grey(int c) {
        int l = Math.round(0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF));
        return (c & 0xFF000000) | l << 16 | l << 8 | l;
    }

    private static int lighten(int c, float k) { return mixColor(c | 0xFF000000, 0xFFFFFFFF, k); }
    private static int darken(int c, float k) { return mixColor(c | 0xFF000000, 0xFF000000, k); }
}
