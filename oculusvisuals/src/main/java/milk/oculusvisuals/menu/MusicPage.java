package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.render.Shapes;
import milk.oculusvisuals.core.theme.Theme;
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
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Раздел «Музыка» в меню OculusVisuals: поле для ссылки, плеер (обложка, платформа, перемотка, управление, громкость,
 * визуализатор), очередь карточками и всплывающие настройки. Все анимации — по реальному времени кадра.
 * Рисуется только пока раздел открыт; музыка играет независимо от меню.
 */
final class MusicPage {
    private static final int X0 = 10, W = OculusMenuScreen.DESIGN_W - X0 * 2, H = OculusMenuScreen.DESIGN_H - OculusMenuScreen.DOCK_H, PAD = 14, Y0 = OculusMenuScreen.TOP_H - 6;
    private static final int CARD_W = 300, TOP = Y0 + 58;

    private final OculusMenuScreen screen;
    private final MusicPlayer player = MusicPlayer.get();
    private final MusicSettings settings = player.settings();

    // поле ссылки
    private String url = "";
    private boolean focused;

    // анимации
    private long lastNs;
    private float dt;
    private double time;
    private final Anim appear = new Anim(0f, 6f);
    private final Anim queueScroll = new Anim(0f, 14f);
    private float queueMax;
    private final Anim queueShown = new Anim(1f, 10f);
    private final Anim settingsShown = new Anim(0f, 14f);
    private boolean showQueue = true, showSettings;
    private final Anim coverMix = new Anim(1f, 5f);
    private String coverUrl, prevCoverUrl;
    private int tint = 0xFF2A2420;
    private final Map<String, Anim> hovers = new HashMap<>();
    private final float[] bands = new float[24], bandsSmooth = new float[24];
    private float dragSeek = -1, dragVolume = -1;
    private long queueLoadedAt;
    private int lastQueueSize;
    private int pulseIndex = -1;
    private long pulseAt;

    MusicPage(OculusMenuScreen screen) { this.screen = screen; }

    void blur() { focused = false; }

    // ===================================================================================================== ввод
    boolean keyPressed(KeyEvent e) {
        if (!focused) return false;
        boolean mod = (e.modifiers() & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SUPER)) != 0;
        if (mod && e.key() == GLFW.GLFW_KEY_V) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            if (clip != null) url = (url + clip.replaceAll("[\\r\\n\\t]", "").trim());
            if (url.length() > 1024) url = url.substring(0, 1024);
            return true;
        }
        if (mod && e.key() == GLFW.GLFW_KEY_A) { url = ""; return true; }
        switch (e.key()) {
            case GLFW.GLFW_KEY_BACKSPACE -> { if (!url.isEmpty()) url = mod ? "" : url.substring(0, url.length() - 1); }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> submit();
            case GLFW.GLFW_KEY_ESCAPE -> focused = false;
            default -> {}
        }
        return true;
    }

    boolean charTyped(CharacterEvent e) {
        if (!focused) return false;
        if (url.length() < 1024) url += e.codepointAsString();
        return true;
    }

    private void submit() {
        if (url.isBlank()) return;
        if (milk.oculusvisuals.music.api.LinkParser.parse(url.trim(), settings.customHost) == null) player.search(url.trim());
        else player.load(url.trim());
        focused = false;
        queueScroll.snap(0);
    }

    // ===================================================================================================== отрисовка
    void draw(GuiGraphics g, Theme t) {
        long now = System.nanoTime();
        dt = lastNs == 0 ? 0.016f : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        time += dt;
        appear.to(1f);
        float a = Anim.easeOut(appear.get());

        MusicTrack track = player.display();
        String cover = track == null ? null : track.coverUrl();
        if (cover != null && !cover.equals(coverUrl)) { prevCoverUrl = coverUrl; coverUrl = cover; coverMix.snap(0); coverMix.to(1); }
        CoverCache.Cover c = CoverCache.get(coverUrl);
        int target = grey(c != null && c.texture != null ? c.color : 0xFF3A3A3C);   // монохром: от обложки берём только яркость
        tint = mixColor(tint, target, 1 - (float) Math.exp(-dt * 2.5f));

        Render2D.scissor(g, X0, Y0 + 1, W, H - Y0 - 1);
        background(g, t, a);
        topBar(g, t, a);
        playerCard(g, t, track, a);
        queueShown.to(showQueue ? 1 : 0);
        float qs = queueShown.get();
        if (qs > 0.01f) queuePanel(g, t, a * qs, qs);
        if (qs < 0.99f) bigVisual(g, t, a * (1 - qs));
        settingsShown.to(showSettings ? 1 : 0);
        float ss = settingsShown.get();
        if (ss > 0.01f) settingsPopup(g, t, ss);
        Render2D.unscissor(g);
    }

    // --- фон: градиент цвета обложки, объёмные кольца, плывущие пятна ------------------------------------
    private void background(GuiGraphics g, Theme t, float a) {
        float k = settings.backgroundAnimations ? settings.animationIntensity : 0;
        Render2D.gradientV(g, X0, Y0, W, H - Y0, ColorUtil.withAlpha(tint, Math.round(70 * a)), ColorUtil.withAlpha(tint, 0));
        if (k <= 0) return;
        float beat = beat();
        int cx = X0 + PAD + CARD_W / 2, cy = TOP + 170;
        for (int i = 0; i < 4; i++) {
            float phase = (float) (time * 0.25 * (1 + i * 0.3) + i * 1.7);
            float r = 120 + i * 58 + (float) Math.sin(phase) * 10 * k + beat * 14 * k;
            int alpha = Math.round((38 - i * 7) * a * k);
            ring(g, cx, cy, r, 2.5f + (3 - i) * 0.8f, ColorUtil.withAlpha(lighten(tint, 0.25f), alpha));
        }
        for (int i = 0; i < 5; i++) {
            double ph = time * (0.05 + i * 0.013) + i * 2.4;
            int bx = X0 + (int) (W * (0.5 + 0.42 * Math.sin(ph * 1.3 + i)));
            int by = (int) (H * (0.5 + 0.4 * Math.cos(ph + i * 0.7)));
            int br = 50 + i * 16;
            Render2D.circle(g, bx, by, br, ColorUtil.withAlpha(i % 2 == 0 ? tint : t.accent, Math.round(10 * a * k)));
        }
    }

    /** «Удар» музыки 0..1 по низким частотам — для пульсации колец. */
    private float beat() {
        if (!settings.visualizer || player.mode() != PlaybackType.STREAM || player.engine() == null) return 0;
        float s = 0;
        for (int i = 0; i < 4; i++) s += bandsSmooth[i];
        return Math.min(1, s / 3f);
    }

    private void ring(GuiGraphics g, int cx, int cy, float r, float thick, int color) {
        float sc = screen.menuScale();
        int n = Math.max(4, Math.round(r * sc)), tn = Math.max(1, Math.round(thick * sc));
        int ri = Math.round(r);
        g.blit(RenderPipelines.GUI_TEXTURED, Shapes.ring(n, tn), cx - ri, cy - ri, 0, 0, ri * 2, ri * 2, n * 2, n * 2, n * 2, n * 2, color);
    }

    // --- верх: поле ссылки и кнопка ---------------------------------------------------------------------
    private void topBar(GuiGraphics g, Theme t, float a) {
        int fx = X0 + PAD, fy = Y0 + 6, fw = W - PAD * 2 - 132 - 128, fh = 34;
        Render2D.roundedRect(g, fx, fy, fw, fh, 14, ColorUtil.withAlpha(t.panel, 225));
        Render2D.roundedOutline(g, fx, fy, fw, fh, 14, focused ? ColorUtil.withAlpha(t.accent, 160) : t.border);
        Render2D.textCrisp(g, "♫", fx + 12, fy + 12, screen.TXT, t.accent, false);
        int textX = fx + 30, maxW = (int) ((fw - 60) / screen.SMALL);
        boolean blink = focused && (System.currentTimeMillis() / 500) % 2 == 0;
        if (url.isEmpty() && !focused) {
            Render2D.textCrisp(g, "Название трека или ссылка (Spotify, YouTube, SoundCloud, Audius) — Enter", textX, fy + 13, screen.SMALL, t.textMuted, false);
        } else {
            String shown = url;
            while (Render2D.width(shown) > maxW && shown.length() > 1) shown = shown.substring(1);
            Render2D.textCrisp(g, shown + (blink ? "|" : ""), textX, fy + 13, screen.SMALL, t.text, false);
        }
        screen.hits.add(new OculusMenuScreen.Hit(fx, fy, fw - 30, fh, b -> focused = true, null, null, null));
        if (!url.isEmpty()) iconButton(g, t, "clear", fx + fw - 28, fy + 7, 20, 20, "✕", false, () -> url = "");

        int bx = fx + fw + 10, bw = 116;
        boolean busy = player.status() == MusicPlayer.Status.LOADING_TRACK || player.status() == MusicPlayer.Status.LOADING_PLAYLIST;
        float hv = hover("load", bx, fy, bw, fh);
        Render2D.roundedRect(g, bx, fy, bw, fh, 14, mixColor(t.accent, darken(t.accent, 0.12f), hv));
        String label = busy ? "Загрузка" + ".".repeat((int) (time * 3) % 4) : "Загрузить";
        Render2D.textCrisp(g, label, bx + bw / 2f - Render2D.width(label) * screen.TXT / 2f, fy + 11, screen.TXT, t.onAccent(), false);
        screen.hits.add(new OculusMenuScreen.Hit(bx, fy, bw, fh, b -> submit(), null, null, null));
        int lx = bx + bw + 6, lw = 122;
        float hl = hover("local", lx, fy, lw, fh);
        Render2D.roundedRect(g, lx, fy, lw, fh, 14, ColorUtil.withAlpha(t.panel, Math.round(200 + 40 * hl)));
        Render2D.roundedOutline(g, lx, fy, lw, fh, 14, ColorUtil.withAlpha(t.border, 255));
        String ll = "▤ Мои треки";
        Render2D.textCrisp(g, ll, lx + lw / 2f - Render2D.width(ll) * screen.TXT / 2f, fy + 11, screen.TXT, t.text, false);
        screen.hits.add(new OculusMenuScreen.Hit(lx, fy, lw, fh, b -> { player.loadLocal(); queueScroll.snap(0); }, null, null, null));

        // строка состояния / ошибки
        int sy = fy + fh + 8;
        String[] st = statusText();
        int col = player.status() == MusicPlayer.Status.ERROR ? t.danger : t.textMuted;
        Render2D.textCrisp(g, st[0], fx + 2, sy, screen.SMALL, col, false);
        if (st[1] != null) Render2D.textCrisp(g, st[1], fx + 2 + Render2D.width(st[0]) * screen.SMALL + 10, sy, screen.SMALL, t.textMuted, false);
        String api = "API: " + player.apiName();
        Render2D.textCrisp(g, api, X0 + W - PAD - Render2D.width(api) * screen.SMALL, sy, screen.SMALL, ColorUtil.withAlpha(t.textMuted, 150), false);
    }

    private String[] statusText() {
        MusicError e = player.error();
        return switch (player.status()) {
            case SEARCHING -> new String[]{"Поиск…", null};
            case LOADING_TRACK -> new String[]{"Загрузка композиции…", null};
            case LOADING_PLAYLIST -> new String[]{"Загрузка плейлиста…", null};
            case BUFFERING -> new String[]{"Буферизация…", null};
            case PLAYING -> new String[]{"Играет", player.playback() != null ? player.playback().message() : null};
            case PAUSED -> new String[]{"Пауза", null};
            case CLIENT -> new String[]{"Играет в приложении Spotify", milk.oculusvisuals.music.SpotifyClient.fullControl() ? null : "управление — в самом приложении"};
            case EXTERNAL -> new String[]{"Открыто во внешнем плеере", player.playback() != null && player.playback().message() != null ? player.playback().message() : null};
            case ERROR -> player.emptyLocal()
                    ? new String[]{"Папка «Мои треки» пуста", "Кинь MP3 / OGG / WAV в открывшуюся папку и нажми «Мои треки» ещё раз"}
                    : e == MusicError.UNAVAILABLE && player.current() != null && player.current().unavailableReason() != null
                    ? new String[]{player.current().unavailableReason(), settings.autoAdvance ? "переключаю на следующую…" : null}
                    : new String[]{e == null ? "Ошибка" : e.title, e == null ? null : e.hint};
            case IDLE -> new String[]{player.current() == null ? "Плейлист или трек появятся здесь" : "Готово — нажмите ▶", null};
        };
    }

    // --- плеер -----------------------------------------------------------------------------------------
    private void playerCard(GuiGraphics g, Theme t, MusicTrack track, float a) {
        int x = X0 + PAD, y = TOP, w = CARD_W, h = H - TOP - PAD;
        Render2D.shadow(g, x, y, w, h, 24, Math.round(60 * a));
        Render2D.roundedRect(g, x, y, w, h, 24, ColorUtil.withAlpha(t.panel, Math.round(200 * a)));
        Render2D.roundedOutline(g, x, y, w, h, 24, ColorUtil.withAlpha(lighten(tint, 0.3f), Math.round(60 * a)));
        int cs = Math.max(120, Math.min(w - 40, h - 200)), cx = x + (w - cs) / 2, cy = y + 16;

        // обложка со сменой (растворение + лёгкое увеличение)
        float mix = Anim.easeOut(coverMix.get());
        Render2D.roundedRect(g, cx, cy, cs, cs, 12, ColorUtil.withAlpha(darken(tint, 0.35f), 255));
        CoverCache.Cover prev = CoverCache.get(prevCoverUrl), cur = CoverCache.get(coverUrl);
        if (mix < 1 && prev != null && prev.texture != null) cover(g, prev.texture, cx, cy, cs, 1 - mix, 1f);
        if (cur != null && cur.texture != null) {
            float fadeIn = Math.min(1, (System.currentTimeMillis() - cur.readyAt) / 350f);
            cover(g, cur.texture, cx, cy, cs, Math.min(mix, fadeIn), 0.96f + 0.04f * mix);
        } else {
            String glyph = track == null ? "♫" : "…";
            Render2D.textCrisp(g, glyph, cx + cs / 2f - Render2D.width(glyph) * 3 / 2f, cy + cs / 2f - 12, 3f, ColorUtil.withAlpha(t.text, 120), false);
        }
        Render2D.roundedOutline(g, cx, cy, cs, cs, 12, ColorUtil.withAlpha(0xFFFFFFFF, 30));
        if (track != null) platformBadge(g, t, track.source(), cx + 10, cy + 10);

        // визуализатор поверх низа обложки
        boolean live = settings.visualizer && player.mode() == PlaybackType.STREAM && player.engine().spectrum().live();
        player.engine().spectrum().bands(bands);
        for (int i = 0; i < bands.length; i++) {
            float k = 1 - (float) Math.exp(-dt * (bands[i] > bandsSmooth[i] ? 22 : 7));
            bandsSmooth[i] += (bands[i] - bandsSmooth[i]) * k;
        }
        if (live) {
            int vb = bands.length, vw = cs - 24, bw = Math.max(2, vw / vb - 3), vh = 46, vx = cx + 12, vy = cy + cs - 12;
            Render2D.gradientV(g, cx, cy + cs - 70, cs, 70, 0, ColorUtil.withAlpha(0xFF000000, 150));
            for (int i = 0; i < vb; i++) {
                int bh = Math.max(2, Math.round(vh * bandsSmooth[i]));
                Render2D.roundedRect(g, vx + i * (bw + 3), vy - bh, bw, bh, 1, ColorUtil.withAlpha(lighten(tint, 0.45f), 220));
            }
        }

        int ty = cy + cs + 16;
        if (track == null) {
            emptyCard(g, t, x, ty, w);
            return;
        }
        // названия
        int textW = (int) ((w - 40) / screen.HEAD);
        Render2D.textCrisp(g, Render2D.trim(track.title(), textW), x + 20, ty, screen.HEAD * 0.85f, t.text, false);
        Render2D.textCrisp(g, Render2D.trim(track.artist() == null || track.artist().isBlank() ? track.source().title : track.artist(), (int) ((w - 40) / screen.TXT)),
                x + 20, ty + 24, screen.TXT, ColorUtil.withAlpha(t.text, 200), false);
        MusicCollection col = player.collection();
        String album = col != null ? (col.kind() == MusicCollection.Kind.ALBUM ? "Альбом · " : "Плейлист · ") + col.title()
                : track.album() != null ? "Альбом · " + track.album() : track.source().title;
        Render2D.textCrisp(g, Render2D.trim(album, (int) ((w - 40) / screen.SMALL)), x + 20, ty + 42, screen.SMALL, t.textMuted, false);

        // перемотка
        int sy = ty + 64, sx = x + 20, sw = w - 40;
        double dur = player.duration(), pos = player.position();
        float frac = dragSeek >= 0 ? dragSeek : dur > 0 ? (float) Math.min(1, pos / dur) : 0;
        boolean seekable = dur > 0 && (player.mode() == PlaybackType.STREAM || player.mode() == PlaybackType.CLIENT);
        float hv = hover("seek", sx, sy - 6, sw, 16);
        int th = 4 + Math.round(2 * hv);
        Render2D.roundedRect(g, sx, sy - th / 2, sw, th, th / 2, ColorUtil.withAlpha(t.text, 40));
        Render2D.roundedRect(g, sx, sy - th / 2, Math.max(th, Math.round(sw * frac)), th, th / 2, lighten(tint, 0.35f));
        if (seekable && (hv > 0.05f || dragSeek >= 0)) Render2D.circle(g, sx + Math.round(sw * frac), sy, 5, 0xFFFFFFFF);
        if (seekable) {
            screen.hits.add(new OculusMenuScreen.Hit(sx, sy - 8, sw, 16, null,
                    p -> dragSeek = (float) Math.max(0, Math.min(1, (p[0] - sx) / sw)),
                    null, () -> { if (dragSeek >= 0) player.seekFraction(dragSeek); dragSeek = -1; }));
        }
        String left = time(dragSeek >= 0 ? dragSeek * dur : pos), right = dur > 0 ? time(dur) : "—:—";
        Render2D.textCrisp(g, left, sx, sy + 9, screen.SMALL, t.textMuted, false);
        Render2D.textCrisp(g, right, sx + sw - Render2D.width(right) * screen.SMALL, sy + 9, screen.SMALL, t.textMuted, false);

        // управление
        int by = sy + 40, mid = x + w / 2;
        boolean playing = player.isPlaying();
        iconButton(g, t, "shuffle", mid - 128, by - 14, 28, 28, "⇄", player.shuffle(), player::toggleShuffle);
        drawButton(g, t, "prev", mid - 78, by - 16, 32, 32, () -> player.previous(), (bx, byy, col2) -> icPrev(g, bx, byy, col2));
        // большая кнопка воспроизведения
        float hp = hover("play", mid - 24, by - 24, 48, 48);
        int pr = 24 + Math.round(2 * hp);
        Render2D.shadow(g, mid - pr, by - pr, pr * 2, pr * 2, pr, 40);
        Render2D.circle(g, mid, by, pr, 0xFFFFFFFF);
        int ic = darken(tint, 0.55f);
        if (playing) { g.fill(mid - 7, by - 9, mid - 2, by + 9, ic); g.fill(mid + 2, by - 9, mid + 7, by + 9, ic); }
        else tri(g, mid - 6, by - 10, 18, 20, ic, true);
        screen.hits.add(new OculusMenuScreen.Hit(mid - 24, by - 24, 48, 48, b -> player.togglePlay(), null, null, null));
        drawButton(g, t, "next", mid + 46, by - 16, 32, 32, () -> player.next(), (bx, byy, col2) -> icNext(g, bx, byy, col2));
        MusicPlayer.Repeat rep = player.repeat();
        iconButton(g, t, "repeat", mid + 100, by - 14, 28, 28, rep == MusicPlayer.Repeat.ONE ? "↻¹" : "↻", rep != MusicPlayer.Repeat.OFF, player::cycleRepeat);

        // громкость, очередь, настройки
        int vy = by + 46;
        drawButton(g, t, "mute", x + 20, vy - 12, 24, 24, player::toggleMute, (bx, byy, col2) -> icSpeaker(g, bx, byy, col2, settings.muted || settings.volume == 0));
        int vx = x + 52, vw = w - 52 - 20 - 72;
        float vol = dragVolume >= 0 ? dragVolume : settings.muted ? 0 : settings.volume;
        float hvv = hover("vol", vx, vy - 6, vw, 12);
        Render2D.roundedRect(g, vx, vy - 2, vw, 4, 2, ColorUtil.withAlpha(t.text, 40));
        Render2D.roundedRect(g, vx, vy - 2, Math.max(4, Math.round(vw * vol)), 4, 2, ColorUtil.withAlpha(t.text, 200));
        Render2D.circle(g, vx + Math.round(vw * vol), vy, 4 + Math.round(hvv), 0xFFFFFFFF);
        screen.hits.add(new OculusMenuScreen.Hit(vx - 4, vy - 8, vw + 8, 16, null, p -> {
            dragVolume = (float) Math.max(0, Math.min(1, (p[0] - vx) / vw));
            player.setVolume(dragVolume);
        }, d -> player.setVolume(settings.volume + d.floatValue() * 0.05f), () -> { dragVolume = -1; settings.save(); }));
        iconButton(g, t, "queue", x + w - 20 - 60, vy - 13, 26, 26, "☰", showQueue, () -> showQueue = !showQueue);
        iconButton(g, t, "settings", x + w - 20 - 26, vy - 13, 26, 26, "⚙", showSettings, () -> showSettings = !showSettings);

        // подсказка режима
        String hint = switch (player.mode()) {
            case CLIENT -> "Звук — в приложении Spotify";
            case EXTERNAL -> "Звук — во внешнем плеере (" + track.source().title + ")";
            default -> null;
        };
        if (hint != null) Render2D.textCrisp(g, hint, x + 20, vy + 22, screen.SMALL, t.textMuted, false);
    }

    private void emptyCard(GuiGraphics g, Theme t, int x, int y, int w) {
        Render2D.textCrisp(g, "Нет музыки", x + 20, y, screen.HEAD * 0.85f, t.text, false);
        Render2D.textCrisp(g, "Название трека или ссылка — в поле сверху.", x + 20, y + 26, screen.SMALL, t.textMuted, false);
        int cy = y + 52, cx = x + 20;
        for (Source s : new Source[]{Source.SPOTIFY, Source.SOUNDCLOUD, Source.YOUTUBE, Source.YOUTUBE_MUSIC, Source.AUDIUS}) {
            int bw = (int) (Render2D.width(s.title) * screen.SMALL) + 24;
            if (cx + bw > x + w - 20) { cx = x + 20; cy += 26; }
            platformBadge(g, t, s, cx, cy);
            cx += bw + 8;
        }
        Render2D.textCrisp(g, "Впиши название (shadowraze, phonk…) — найду и включу в игре.", x + 20, cy + 34, screen.SMALL, t.textMuted, false);
        Render2D.textCrisp(g, "Ссылки ищутся в открытых источниках. Свои MP3 — «Мои треки».", x + 20, cy + 50, screen.SMALL, t.textMuted, false);
    }

    private void cover(GuiGraphics g, Identifier tex, int x, int y, int size, float alpha, float scale) {
        if (alpha <= 0.01f) return;
        int s = Math.round(size * scale), ox = x + (size - s) / 2, oy = y + (size - s) / 2;
        g.blit(RenderPipelines.GUI_TEXTURED, tex, ox, oy, 0, 0, s, s, 256, 256, 256, 256, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(255 * alpha)));
    }

    private void platformBadge(GuiGraphics g, Theme t, Source s, int x, int y) {
        int tw = (int) (Render2D.width(s.title) * screen.SMALL);
        int w = tw + 24, h = 18;
        Render2D.roundedRect(g, x, y, w, h, 9, ColorUtil.withAlpha(0xFF000000, 150));
        Render2D.circle(g, x + 9, y + 9, 5, lighten(grey(s.color), 0.35f));
        Render2D.textCrisp(g, s.title, x + 18, y + 5, screen.SMALL, 0xFFFFFFFF, false);
    }

    // --- очередь ---------------------------------------------------------------------------------------
    private void queuePanel(GuiGraphics g, Theme t, float a, float shown) {
        int x = X0 + PAD + CARD_W + 14 + Math.round((1 - shown) * 30), y = TOP, w = W - CARD_W - PAD * 2 - 14, h = H - TOP - PAD;
        Render2D.roundedRect(g, x, y, w, h, 24, ColorUtil.withAlpha(t.panel, Math.round(170 * a)));
        Render2D.roundedOutline(g, x, y, w, h, 24, ColorUtil.withAlpha(t.border, Math.round(255 * a)));
        List<MusicTrack> q = player.queue();
        if (q.size() != lastQueueSize) { if (lastQueueSize == 0 || q.size() < lastQueueSize) queueLoadedAt = System.currentTimeMillis(); lastQueueSize = q.size(); }
        MusicCollection col = player.collection();
        String head = col != null ? col.title() : "Очередь";
        Render2D.textCrisp(g, Render2D.trim(head, (int) ((w - 120) / screen.TXT)), x + 16, y + 14, screen.TXT * 1.1f, ColorUtil.withAlpha(t.text, Math.round(255 * a)), false);
        String count = q.isEmpty() ? "" : player.total() + " " + plural(player.total());
        Render2D.textCrisp(g, count, x + w - 16 - Render2D.width(count) * screen.SMALL, y + 16, screen.SMALL, t.textMuted, false);

        int top = y + 40, bottom = y + h - 10, rowH = 54, gap = 6;
        int rows = q.size() + (player.hasMore() ? 1 : 0);
        queueMax = Math.max(0, rows * (rowH + gap) - (bottom - top));
        float sc = queueScroll.get();
        if (player.hasMore() && sc > queueMax - 400) player.loadMore();
        Render2D.scissor(g, x, top, w, bottom - top);
        int first = Math.max(0, (int) (sc / (rowH + gap)) - 1);
        int last = Math.min(rows - 1, (int) ((sc + bottom - top) / (rowH + gap)) + 1);
        long now = System.currentTimeMillis();
        for (int i = first; i <= last; i++) {     // виртуализация: только видимые карточки
            int ry = top + i * (rowH + gap) - Math.round(sc);
            if (i >= q.size()) {
                String l = "Загрузка…";
                Render2D.textCrisp(g, l, x + w / 2f - Render2D.width(l) * screen.SMALL / 2, ry + 20, screen.SMALL, t.textMuted, false);
                continue;
            }
            // появление карточек «волной»
            float ap = Anim.easeOut(Math.min(1, Math.max(0, (now - queueLoadedAt - Math.min(i, 14) * 35) / 300f)));
            int rx = x + 10 + Math.round((1 - ap) * 16);
            card(g, t, q.get(i), i, rx, ry, w - 20, rowH, a * ap, top, bottom);
        }
        Render2D.unscissor(g);
        if (q.isEmpty()) {
            String l = player.status() == MusicPlayer.Status.LOADING_PLAYLIST ? "Загрузка плейлиста…" : "Пусто";
            Render2D.textCrisp(g, l, x + w / 2f - Render2D.width(l) * screen.SMALL / 2, y + h / 2f, screen.SMALL, t.textMuted, false);
        }
        screen.hits.add(new OculusMenuScreen.Hit(x, top, w, bottom - top, null, null,
                d -> queueScroll.to(Math.max(0, Math.min(queueMax, queueScroll.target() - d.floatValue() * 46))), null));
    }

    private void card(GuiGraphics g, Theme t, MusicTrack tr, int i, int x, int y, int w, int h, float a, int top, int bottom) {
        boolean cur = i == player.index();
        boolean visible = y + h > top && y < bottom;
        float hv = visible && screen.mouseY >= top && screen.mouseY < bottom ? hover("card" + i, x, y, w, h) : 0;
        float pulse = i == pulseIndex ? Math.max(0, 1 - (System.currentTimeMillis() - pulseAt) / 450f) : 0;
        int bg = cur ? ColorUtil.withAlpha(tint, Math.round(110 * a)) : ColorUtil.withAlpha(t.panelAlt, Math.round((120 + 60 * hv) * a));
        Render2D.roundedRect(g, x, y, w, h, 14, bg);
        if (cur || pulse > 0) Render2D.roundedOutline(g, x, y, w, h, 14, ColorUtil.withAlpha(lighten(tint, 0.4f), Math.round((cur ? 160 : 0) * a + 200 * pulse)));
        int alpha = Math.round(255 * a * (tr.available() ? 1 : 0.45f));
        String num = String.valueOf(i + 1);
        if (cur && player.isPlaying()) miniEq(g, x + 10, y + h / 2 - 6, lighten(tint, 0.45f), alpha);
        else Render2D.textCrisp(g, num, x + 18 - Render2D.width(num) * screen.SMALL / 2, y + h / 2f - 4, screen.SMALL, ColorUtil.withAlpha(t.textMuted, alpha), false);
        int thumb = h - 12;
        Render2D.roundedRect(g, x + 34, y + 6, thumb, thumb, 6, ColorUtil.withAlpha(darken(tint, 0.3f), alpha));
        CoverCache.Cover c = visible ? CoverCache.get(tr.coverUrl()) : null;   // обложки — только для видимых карточек
        if (c != null && c.texture != null) cover(g, c.texture, x + 34, y + 6, thumb, a * (tr.available() ? 1 : 0.45f), 1f);
        int tx = x + 34 + thumb + 10, tw = (int) ((w - (tx - x) - 60) / screen.TXT);
        Render2D.textCrisp(g, Render2D.trim(tr.title(), tw), tx, y + 12, screen.TXT, ColorUtil.withAlpha(cur ? 0xFFFFFFFF : t.text, alpha), false);
        String sub = tr.available() ? (tr.artist() == null || tr.artist().isBlank() ? tr.source().title : tr.artist())
                : "Недоступно" + (tr.unavailableReason() != null ? " · " + tr.unavailableReason() : "");
        Render2D.textCrisp(g, Render2D.trim(sub, (int) ((w - (tx - x) - 60) / screen.SMALL)), tx, y + 30, screen.SMALL,
                ColorUtil.withAlpha(tr.available() ? t.textMuted : t.danger, alpha), false);
        String d = tr.durationMs() > 0 ? time(tr.durationMs() / 1000.0) : "";
        Render2D.textCrisp(g, d, x + w - 12 - Render2D.width(d) * screen.SMALL, y + h / 2f - 4, screen.SMALL, ColorUtil.withAlpha(t.textMuted, alpha), false);
        Render2D.circle(g, x + w - 6, y + 8, 2, ColorUtil.withAlpha(lighten(grey(tr.source().color), 0.3f), alpha));
        if (visible) {
            final int idx = i;
            screen.hits.add(new OculusMenuScreen.Hit(x, Math.max(y, top), w, Math.min(y + h, bottom) - Math.max(y, top), b -> {
                pulseIndex = idx;
                pulseAt = System.currentTimeMillis();
                player.playIndex(idx);
            }, null, null, null));
        }
    }

    private void miniEq(GuiGraphics g, int x, int y, int color, int alpha) {
        for (int i = 0; i < 3; i++) {
            float v = 0.35f + 0.65f * (float) Math.abs(Math.sin(time * (5 + i * 2.3) + i));
            int bh = Math.max(2, Math.round(12 * v));
            g.fill(x + i * 4, y + 12 - bh, x + i * 4 + 2, y + 12, ColorUtil.withAlpha(color, alpha));
        }
    }

    /** Когда очередь скрыта — большой визуализатор / кольца на её месте. */
    private void bigVisual(GuiGraphics g, Theme t, float a) {
        int x = X0 + PAD + CARD_W + 14, y = TOP, w = W - CARD_W - PAD * 2 - 14, h = H - TOP - PAD;
        int cx = x + w / 2, cy = y + h / 2;
        float beat = beat();
        for (int i = 0; i < 6; i++) {
            float r = 40 + i * 26 + (float) Math.sin(time * 0.8 + i) * 4 + beat * 18 * (1 - i / 6f);
            ring(g, cx, cy, r, 2f, ColorUtil.withAlpha(lighten(tint, 0.3f), Math.round((90 - i * 12) * a)));
        }
        int n = bands.length;
        for (int i = 0; i < n; i++) {
            double ang = -Math.PI / 2 + i * Math.PI * 2 / n;
            float len = 8 + 60 * bandsSmooth[i];
            int r0 = 190;
            for (int s = 0; s < len; s += 2) {
                int px = cx + (int) Math.round(Math.cos(ang) * (r0 + s)), py = cy + (int) Math.round(Math.sin(ang) * (r0 + s));
                g.fill(px - 1, py - 1, px + 1, py + 1, ColorUtil.withAlpha(lighten(tint, 0.45f), Math.round(200 * a)));
            }
        }
    }

    // --- настройки ---------------------------------------------------------------------------------------
    private void settingsPopup(GuiGraphics g, Theme t, float s) {
        int w = 320, h = Math.min(430, H - Y0 - 12), x = X0 + PAD + CARD_W - w + 10, y = H - 8 - h + Math.round((1 - s) * 14);
        int a = Math.round(255 * s);
        // клик мимо — закрыть
        screen.hits.add(new OculusMenuScreen.Hit(X0, Y0 + 1, W, H - Y0 - 1, b -> showSettings = false, null, d -> {}, null));
        Render2D.shadow(g, x, y, w, h, 14, Math.round(90 * s));
        Render2D.roundedRect(g, x, y, w, h, 14, ColorUtil.withAlpha(t.background, Math.min(250, a)));
        Render2D.roundedOutline(g, x, y, w, h, 14, ColorUtil.withAlpha(t.border, a));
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
        ry = cycle(g, t, "Качество аудио", x, ry, w, q.isEmpty() ? "Авто (источник не даёт выбора)" : settings.quality,
                q.isEmpty() ? null : () -> { int k = (q.indexOf(settings.quality) + 1) % q.size(); settings.quality = q.get(k); }, a);
        ry = cycle(g, t, "Если песни нет в открытых", x, ry, w, settings.fallback.equals("app") ? "Открыть в Spotify / браузере" : "Пропустить",
                () -> settings.fallback = settings.fallback.equals("app") ? "skip" : "app", a);
        ry = toggle(g, t, "Ремиксы и каверы, если нет оригинала", x, ry, w, settings.allowVersions, v -> settings.allowVersions = v, a);
        String mode = switch (settings.apiMode) { case "remote" -> "Свой сервер"; case "mock" -> "Демо (Mock API)"; default -> "Встроенный"; };
        ry = cycle(g, t, "Music Bridge API", x, ry, w, mode, () -> {
            settings.apiMode = switch (settings.apiMode) { case "local" -> "remote"; case "remote" -> "mock"; default -> "local"; };
        }, a);
        String server = settings.apiUrl.isBlank() ? "адрес не задан — config/oculusvisuals/music.json, «apiUrl»" : settings.apiUrl;
        Render2D.textCrisp(g, Render2D.trim(server, (int) ((w - 32) / screen.SMALL)), x + 16, ry + 2, screen.SMALL, ColorUtil.withAlpha(t.textMuted, a), false);
    }

    private int toggle(GuiGraphics g, Theme t, String label, int x, int y, int w, boolean on, java.util.function.Consumer<Boolean> set, int a) {
        Render2D.textCrisp(g, Render2D.trim(label, (int) ((w - 80) / screen.SMALL)), x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        Anim k = hovers.computeIfAbsent("sw" + label, z -> new Anim(on ? 1 : 0, 16f));
        k.to(on ? 1 : 0);
        float v = k.get();
        int sx = x + w - 16 - 30, sy = y + 3;
        Render2D.roundedRect(g, sx, sy, 30, 16, 8, ColorUtil.withAlpha(mixColor(t.panelAlt, t.accent, v), a));
        Render2D.circle(g, sx + 8 + Math.round(14 * v), sy + 8, 6, ColorUtil.withAlpha(mixColor(0xFFFFFFFF, t.onAccent() == 0xFFFFFFFF ? 0xFFFFFFFF : 0xFF1C1C1E, v), a));
        screen.hits.add(new OculusMenuScreen.Hit(x + 10, y, w - 20, 22, b -> { set.accept(!on); player.applySettings(); }, null, null, null));
        return y + 22;
    }

    private int slider(GuiGraphics g, Theme t, String label, int x, int y, int w, float value, java.util.function.Consumer<Float> set, int a) {
        Render2D.textCrisp(g, label, x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        String pct = Math.round(value * 100) + "%";
        int sx = x + w - 16 - 130, sw = 100;
        Render2D.roundedRect(g, sx, y + 9, sw, 4, 2, ColorUtil.withAlpha(t.text, a / 6));
        Render2D.roundedRect(g, sx, y + 9, Math.max(4, Math.round(sw * value)), 4, 2, ColorUtil.withAlpha(t.accent, a));
        Render2D.circle(g, sx + Math.round(sw * value), y + 12, 6, ColorUtil.withAlpha(0xFF000000, a / 4));
        Render2D.circle(g, sx + Math.round(sw * value), y + 11, 5, ColorUtil.withAlpha(0xFFFFFFFF, a));
        Render2D.textCrisp(g, pct, x + w - 16 - Render2D.width(pct) * screen.SMALL, y + 6, screen.SMALL, ColorUtil.withAlpha(t.textMuted, a), false);
        screen.hits.add(new OculusMenuScreen.Hit(sx - 6, y, sw + 12, 22, null,
                p -> set.accept((float) Math.max(0, Math.min(1, (p[0] - sx) / sw))), null, () -> player.applySettings()));
        return y + 22;
    }

    private int cycle(GuiGraphics g, Theme t, String label, int x, int y, int w, String value, Runnable next, int a) {
        Render2D.textCrisp(g, label, x + 16, y + 6, screen.SMALL, ColorUtil.withAlpha(t.text, a), false);
        String shown = Render2D.trim(value, (int) (150 / screen.SMALL));
        float vw = Render2D.width(shown) * screen.SMALL + 16;
        int bx = Math.round(x + w - 16 - vw);
        Render2D.roundedRect(g, bx, y + 2, Math.round(vw), 18, 6, ColorUtil.withAlpha(t.panel, a));
        Render2D.textCrisp(g, shown, bx + 8, y + 7, screen.SMALL, ColorUtil.withAlpha(next == null ? t.textMuted : t.text, a), false);
        if (next != null) screen.hits.add(new OculusMenuScreen.Hit(bx, y, Math.round(vw), 22, b -> { next.run(); player.applySettings(); }, null, null, null));
        return y + 22;
    }

    // --- кнопки и значки ---------------------------------------------------------------------------------
    private interface Icon { void draw(int x, int y, int color); }

    private float hover(String id, int x, int y, int w, int h) {
        Anim k = hovers.computeIfAbsent(id, z -> new Anim(0, 14f));
        k.to(screen.hover(x, y, w, h) ? 1 : 0);
        return k.get();
    }

    private void drawButton(GuiGraphics g, Theme t, String id, int x, int y, int w, int h, Runnable action, Icon icon) {
        float hv = hover(id, x, y, w, h);
        if (hv > 0.01f) Render2D.roundedRect(g, x, y, w, h, Math.min(w, h) / 2, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(28 * hv)));
        icon.draw(x + w / 2, y + h / 2, mixColor(ColorUtil.withAlpha(t.text, 210), 0xFFFFFFFF, hv));
        screen.hits.add(new OculusMenuScreen.Hit(x, y, w, h, b -> action.run(), null, null, null));
    }

    private void iconButton(GuiGraphics g, Theme t, String id, int x, int y, int w, int h, String glyph, boolean active, Runnable action) {
        drawButton(g, t, id, x, y, w, h, action, (cx, cy, col) -> {
            int c = active ? lighten(tint, 0.5f) : col;
            float gw = Render2D.width(glyph) * screen.TXT;
            Render2D.textCrisp(g, glyph, cx - gw / 2f, cy - 4 * screen.TXT, screen.TXT, c, false);
            if (active) Render2D.circle(g, cx, cy + h / 2 - 2, 2, c);
        });
    }

    /** Треугольник построчно (вправо или влево). */
    private static void tri(GuiGraphics g, int x, int y, int w, int h, int color, boolean right) {
        for (int row = 0; row < h; row++) {
            float k = 1 - Math.abs(row - (h - 1) / 2f) / (h / 2f);
            int len = Math.max(1, Math.round(w * k));
            if (right) g.fill(x, y + row, x + len, y + row + 1, color);
            else g.fill(x + w - len, y + row, x + w, y + row + 1, color);
        }
    }

    private static void icPrev(GuiGraphics g, int cx, int cy, int c) { g.fill(cx - 7, cy - 6, cx - 5, cy + 6, c); tri(g, cx - 5, cy - 6, 11, 12, c, false); }
    private static void icNext(GuiGraphics g, int cx, int cy, int c) { tri(g, cx - 6, cy - 6, 11, 12, c, true); g.fill(cx + 5, cy - 6, cx + 7, cy + 6, c); }

    private static void icSpeaker(GuiGraphics g, int cx, int cy, int c, boolean muted) {
        g.fill(cx - 6, cy - 2, cx - 3, cy + 3, c);
        tri(g, cx - 3, cy - 5, 5, 11, c, false);
        if (muted) {
            for (int i = -3; i <= 3; i++) { g.fill(cx + 4 + i, cy + i, cx + 5 + i, cy + i + 1, c); g.fill(cx + 4 + i, cy - i, cx + 5 + i, cy - i + 1, c); }
        } else {
            g.fill(cx + 3, cy - 2, cx + 4, cy + 3, c);
            g.fill(cx + 5, cy - 4, cx + 6, cy + 5, c);
        }
    }

    // --- утилиты -----------------------------------------------------------------------------------------
    private static String time(double sec) {
        if (sec <= 0 || Double.isNaN(sec)) return "0:00";
        int s = (int) sec;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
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
