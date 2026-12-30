package milk.oculusvisuals.modules.hud;

import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.media.NowPlaying;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.ServerStats;
import milk.oculusvisuals.modules.other.MusicModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * «Остров» сверху по центру, как Dynamic Island: чёрная пилюля. Обычно — пинг и TPS; когда играет музыка,
 * плавно расширяется: эквалайзер слева, бегущая строка с названием трека, пинг справа.
 */
public class IslandModule extends HudModule {
    private static final int BOX_W = 240;   // габарит для редактора HUD: пилюля рисуется по центру этой ширины
    private static final int H = 20;

    private final BooleanSetting centered = add(new BooleanSetting("По центру", "Всегда по центру экрана сверху", true));
    private final BooleanSetting ping = add(new BooleanSetting("Пинг", "", true));
    private final BooleanSetting tps = add(new BooleanSetting("TPS", "", true));
    private final BooleanSetting fps = add(new BooleanSetting("FPS", "", false));
    private final NumberSetting opacity = add(new NumberSetting("Непрозрачность", "", 94, 40, 100, 1, "%"));
    private final ColorSetting accent = add(new ColorSetting("Эквалайзер", "Цвет полос эквалайзера", 0xFFD97757));

    private final Anim width = new Anim(80, 9f);
    private final Anim musicMix = new Anim(0, 7f);
    /** Уезжает вверх, пока открыт список игроков (TAB), чтобы не перекрывать его. */
    private final Anim tabHide = new Anim(0, 12f);
    private final Anim[] barAnims = new Anim[8];
    private String marqueeText = "";
    private long marqueeStart = System.currentTimeMillis();

    public IslandModule() {
        super("Island", "Остров", "Чёрная «пилюля» сверху, как на айфоне: пинг и TPS, а при музыке — эквалайзер и название трека", 0.5, 0.008);
        accent.setMode(ColorSetting.Mode.THEME);
        for (int i = 0; i < barAnims.length; i++) barAnims[i] = new Anim(0.2f, 16f);
    }

    @Override public boolean defaultEnabled() { return true; }

    @Override
    public int x() {
        if (!centered.on()) return super.x();
        return (Minecraft.getInstance().getWindow().getGuiScaledWidth() - scaledWidth()) / 2;
    }

    // ------------------------------------------------------------ данные
    private String stats() {
        StringBuilder sb = new StringBuilder();
        if (ping.on()) {
            int p = ServerStats.ping();
            sb.append(p < 0 ? "— ms" : p + " ms");
        }
        if (tps.on()) {
            double t = ServerStats.tps();
            if (!sb.isEmpty()) sb.append("   ");
            sb.append(t < 0 ? "— tps" : String.format("%.1f tps", t));
        }
        if (fps.on()) {
            if (!sb.isEmpty()) sb.append("   ");
            sb.append(mc().getFps()).append(" fps");
        }
        return sb.toString();
    }

    private static int pingColor(int p) {
        if (p < 0) return 0xFF8A8A8A;
        if (p < 80) return 0xFF6EE7A0;
        if (p < 160) return 0xFFF5C26B;
        return 0xFFFF6B6B;
    }

    // ------------------------------------------------------------ отрисовка
    @Override
    protected void renderHud(GuiGraphicsExtractor g, float partial, boolean editor) {
        setSize(BOX_W, H + 2);
        tabHide.to(!editor && mc().options.keyPlayerList.isDown() ? 1 : 0);
        float hide = tabHide.get();
        if (hide > 0.995f) return;
        g.pose().pushMatrix();
        g.pose().translate(0, -(y() + H + 8) * Anim.easeInOut(hide));
        try { draw(g, editor); } finally { g.pose().popMatrix(); }
    }

    private void draw(GuiGraphicsExtractor g, boolean editor) {
        MusicModule music = null; // музыку убрали в 1.4.2: остров показывает только статистику
        NowPlaying.Track track = music == null ? null : music.track();
        if (track == null && editor && music != null) track = new NowPlaying.Track("Название трека", "Исполнитель", "", true);

        String stats = stats();
        int statsW = Render2D.width(stats);
        int compactW = Math.max(56, statsW + 26);
        int musicW = BOX_W - 8;
        width.to(track != null ? musicW : compactW);
        musicMix.to(track != null ? 1 : 0);
        float w = width.get();
        float mix = musicMix.get();

        int pw = Math.round(w);
        int px = (BOX_W - pw) / 2;
        int alpha = Math.round(255 * opacity.getFloat() / 100f);
        int bg = ColorUtil.withAlpha(0xFF000000, alpha);

        Render2D.shadow(g, px, 1, pw, H, H / 2, 6);
        Render2D.roundedRect(g, px, 1, pw, H, H / 2, bg);
        Render2D.roundedOutline(g, px, 1, pw, H, H / 2, ColorUtil.withAlpha(0xFFFFFFFF, 18));

        int textY = 1 + (H - 8) / 2;
        // обычный режим: точка-индикатор + пинг / TPS
        if (mix < 0.999f) {
            int a = Math.round(255 * (1 - mix));
            if (a > 8) {
                int cx = BOX_W / 2;
                int dotX = cx - (statsW + 10) / 2;
                Render2D.circle(g, dotX + 2, 1 + H / 2, 2, ColorUtil.withAlpha(pingColor(ServerStats.ping()), a));
                Render2D.text(g, stats, dotX + 8, textY, ColorUtil.withAlpha(0xFFF2F2F2, a));
            }
        }
        // музыка: эквалайзер | бегущая строка | пинг
        if (mix > 0.001f && track != null) {
            int a = Math.round(255 * mix);
            int left = px + 10;
            int right = px + pw - 10;
            int eqW = drawEqualizer(g, left, 1 + 5, H - 10, track.playing(), music.bars.getInt(), a);
            String small = ping.on() ? (ServerStats.ping() < 0 ? "—" : ServerStats.ping() + "ms") : "";
            int smallW = small.isEmpty() ? 0 : Render2D.width(small);
            if (!small.isEmpty()) Render2D.text(g, small, right - smallW, textY, ColorUtil.withAlpha(0xFF9A9A9A, a));
            int areaX = left + eqW + 8;
            int areaW = right - (smallW > 0 ? smallW + 8 : 0) - areaX;
            if (areaW > 10) {
                String line = music.artist.on() ? track.line() : track.title();
                drawMarquee(g, line, areaX, textY, areaW, music.scrollSpeed.getFloat(), ColorUtil.withAlpha(0xFFF5F5F5, a), bg);
            }
        }
    }

    /** Простой эквалайзер: полосы «дышат» от суммы синусов; на паузе опускаются. Возвращает ширину. */
    private int drawEqualizer(GuiGraphicsExtractor g, int x, int y, int h, boolean playing, int n, int alpha) {
        n = Math.max(3, Math.min(8, n));
        double t = System.nanoTime() / 1e9;
        int color = ColorUtil.withAlpha(accent.color(), alpha);
        int bw = 2, gap = 2;
        for (int i = 0; i < n; i++) {
            float target = playing
                    ? (float) (0.35 + 0.3 * Math.sin(t * (5.1 + i * 1.7) + i * 1.3) + 0.25 * Math.sin(t * (8.3 - i * 0.9) + i * 2.1)
                    + 0.1 * Math.sin(t * 13.7 + i))
                    : 0.15f;
            float v = barAnims[i].to(Math.max(0.12f, Math.min(1f, target))).get();
            int bh = Math.max(2, Math.round(h * v));
            Render2D.roundedRect(g, x + i * (bw + gap), y + (h - bh) / 2, bw, bh, 1, color);
        }
        return n * (bw + gap) - gap;
    }

    /** Бегущая строка: стоит 1.5 с, потом едет по кругу; края мягко уходят в фон. */
    private void drawMarquee(GuiGraphicsExtractor g, String text, int x, int y, int areaW, float speed, int color, int bg) {
        if (!text.equals(marqueeText)) {
            marqueeText = text;
            marqueeStart = System.currentTimeMillis();
        }
        int tw = Render2D.width(text);
        if (tw <= areaW) {
            Render2D.text(g, text, x + (areaW - tw) / 2, y, color);
            return;
        }
        int gap = 36;
        float cycle = tw + gap;
        float elapsed = Math.max(0, (System.currentTimeMillis() - marqueeStart) / 1000f - 1.5f);
        float offset = (elapsed * speed) % cycle;
        Render2D.scissor(g, x, y - 2, areaW, 12);
        Render2D.text(g, text, Math.round(x - offset), y, color);
        Render2D.text(g, text, Math.round(x - offset + cycle), y, color);
        Render2D.unscissor(g);
        int fade = 8;
        int clear = bg & 0x00FFFFFF;
        Render2D.gradientH(g, x, y - 2, fade, 12, bg, clear);
        Render2D.gradientH(g, x + areaW - fade, y - 2, fade, 12, clear, bg);
    }
}
