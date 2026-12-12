package milk.oculusvisuals.core.render;

import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/** Примитивы 2D: прямоугольники со скруглением, градиенты, рамки, текст, полосы прогресса. */
public final class Render2D {
    private Render2D() {}

    public static Font font() { return Minecraft.getInstance().font; }

    /** Шрифт интерфейса: Comfortaa (assets/oculusvisuals/font/ui_*.json, OFL) или ванильный пиксельный. */
    public static boolean prettyFont = true;
    /**
     * Буквы TTF растеризуются заранее с плотностью oversample пикселей на единицу GUI. Чтобы текст был резким на любом
     * экране (2K, Retina) и при любом масштабе GUI, берём набор, чья плотность ближе всего к реальной: пиксели экрана
     * на единицу = масштаб матрицы × масштаб GUI. Иначе картинка букв ужимается/растягивается и мылится.
     */
    private static final int[] DENSITY = {1, 2, 3, 4, 5, 6, 8};
    private static final Style[] STYLES = new Style[DENSITY.length];
    static {
        for (int i = 0; i < DENSITY.length; i++)
            STYLES[i] = Style.EMPTY.withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("oculusvisuals", "ui_" + DENSITY[i])));
    }

    private static Style styleFor(float pixelsPerUnit) {
        for (int i = 0; i < DENSITY.length; i++) if (DENSITY[i] >= pixelsPerUnit - 0.35f) return STYLES[i];
        return STYLES[DENSITY.length - 1];
    }

    private static Component ui(String s) { return Component.literal(s).withStyle(STYLES[3]); }

    private static void draw(GuiGraphicsExtractor g, String s, int x, int y, int color, boolean shadow) {
        if (prettyFont) { if (SdfFont.ready()) SdfFont.draw(g, s, x, y, 1f, color, shadow); else SmoothFont.draw(g, s, x, y, 1f, color, shadow); return; }
        if (false) {
            float ppu = Math.abs(g.pose().m00()) * (float) Minecraft.getInstance().getWindow().getGuiScale();
            g.text(font(), Component.literal(s).withStyle(styleFor(ppu)), x, y, color, shadow);
        } else {
            g.text(font(), s, x, y, color, shadow);
        }
    }

    public static void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        if (w <= 0 || h <= 0 || ColorUtil.alpha(color) == 0) return;
        g.fill(x, y, x + w, y + h, color);
    }

    /** Размер одной единицы текущей матрицы в пикселях экрана. */
    private static float pxScale(GuiGraphicsExtractor g) {
        float m = Math.abs(g.pose().m00());
        return m < 0.01f ? 1f : m * (float) Minecraft.getInstance().getWindow().getGuiScale();
    }

    private static int px(GuiGraphicsExtractor g, float units) { return Math.max(1, Math.round(units * pxScale(g))); }

    /** Четверть текстуры (2·n × 2·n) в прямоугольник (x, y, s, s). qx/qy — 0 или 1 (левая/правая, верх/низ). */
    private static void quarter(GuiGraphicsExtractor g, net.minecraft.resources.Identifier tex, int x, int y, int s, int n, int qx, int qy, int color) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, tex, x, y, qx * n, qy * n, s, s, n, n, n * 2, n * 2, color);
    }

    /** Скруглённый прямоугольник со сглаженными углами: крест из заливок + четыре угла-текстуры, без щелей. */
    public static void roundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || ColorUtil.alpha(color) == 0) return;
        if (Gfx.active()) { Gfx.rect(g, x, y, w, h, Math.min(radius, Math.min(w, h) / 2f), color); return; }
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r == 0) { g.fill(x, y, x + w, y + h, color); return; }
        g.fill(x + r, y, x + w - r, y + h, color);
        g.fill(x, y + r, x + r, y + h - r, color);
        g.fill(x + w - r, y + r, x + w, y + h - r, color);
        int n = px(g, r);
        var tex = Shapes.disk(n);
        quarter(g, tex, x, y, r, n, 0, 0, color);
        quarter(g, tex, x + w - r, y, r, n, 1, 0, color);
        quarter(g, tex, x, y + h - r, r, n, 0, 1, color);
        quarter(g, tex, x + w - r, y + h - r, r, n, 1, 1, color);
    }

    /** Тонкая сглаженная обводка (1 единица) того же скругления. */
    public static void roundedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || ColorUtil.alpha(color) == 0) return;
        if (Gfx.active()) { Gfx.outline(g, x, y, w, h, Math.min(radius, Math.min(w, h) / 2f), 1f, color); return; }
        int r = Math.max(1, Math.min(radius, Math.min(w, h) / 2));
        g.fill(x + r, y, x + w - r, y + 1, color);
        g.fill(x + r, y + h - 1, x + w - r, y + h, color);
        g.fill(x, y + r, x + 1, y + h - r, color);
        g.fill(x + w - 1, y + r, x + w, y + h - r, color);
        int n = px(g, r);
        var tex = Shapes.ring(n, Math.min(n, px(g, 1)));
        quarter(g, tex, x, y, r, n, 0, 0, color);
        quarter(g, tex, x + w - r, y, r, n, 1, 0, color);
        quarter(g, tex, x, y + h - r, r, n, 0, 1, color);
        quarter(g, tex, x + w - r, y + h - r, r, n, 1, 1, color);
    }

    public static void gradientV(GuiGraphicsExtractor g, int x, int y, int w, int h, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        if (Gfx.active()) { Gfx.gradient(g, x, y, w, h, 0, top, top, bottom, bottom); return; }
        g.fillGradient(x, y, x + w, y + h, top, bottom);
    }

    /** Горизонтальный градиент — полосами по 1 px. */
    public static void gradientH(GuiGraphicsExtractor g, int x, int y, int w, int h, int left, int right) {
        if (w <= 0 || h <= 0) return;
        if (Gfx.active()) { Gfx.gradient(g, x, y, w, h, 0, left, right, right, left); return; }
        for (int i = 0; i < w; i++) {
            g.fill(x + i, y, x + i + 1, y + h, ColorUtil.lerp(left, right, i / (float) Math.max(1, w - 1)));
        }
    }

    public static void outline(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.outline(x, y, w, h, color);
    }

    /** Мягкая тень вокруг панели (гауссоподобный спад), внутри панели не рисуется. */
    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int strength) {
        if (strength <= 0 || w <= 0 || h <= 0) return;
        if (Gfx.active()) { Gfx.shadow(g, x, y + 3, w, h, Math.min(radius, Math.min(w, h) / 2f), 12, ColorUtil.argb(Math.min(255, Math.round(strength * 1.4f)), 0, 0, 0)); return; }
        int r = Math.max(1, Math.min(radius, Math.min(w, h) / 2));
        int s = 10;
        int n = px(g, r), sp = px(g, s), c = r + s, nc = n + sp;
        var tex = Shapes.shadow(n, sp);
        int color = ColorUtil.argb(Math.min(255, strength * 2), 0, 0, 0);
        y += 2;
        quarter(g, tex, x - s, y - s, c, nc, 0, 0, color);
        quarter(g, tex, x + w - r, y - s, c, nc, 1, 0, color);
        quarter(g, tex, x - s, y + h - r, c, nc, 0, 1, color);
        quarter(g, tex, x + w - r, y + h - r, c, nc, 1, 1, color);
        var pl = net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
        int t = nc * 2;
        if (w > 2 * r) {
            g.blit(pl, tex, x + r, y - s, nc - 1, 0, w - 2 * r, s, 1, sp, t, t, color);
            g.blit(pl, tex, x + r, y + h, nc - 1, nc + n, w - 2 * r, s, 1, sp, t, t, color);
        }
        if (h > 2 * r) {
            g.blit(pl, tex, x - s, y + r, 0, nc - 1, s, h - 2 * r, sp, 1, t, t, color);
            g.blit(pl, tex, x + w, y + r, nc + n, nc - 1, s, h - 2 * r, sp, 1, t, t, color);
        }
    }

    public static void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        draw(g, s, x, y, color, false);
    }

    public static void textShadow(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        draw(g, s, x, y, color, true);
    }

    public static void text(GuiGraphicsExtractor g, String s, int x, int y, int color, boolean shadow) {
        draw(g, s, x, y, color, shadow);
    }

    public static void textCentered(GuiGraphicsExtractor g, String s, int cx, int y, int color, boolean shadow) {
        draw(g, s, cx - width(s) / 2, y, color, shadow);
    }

    public static void textRight(GuiGraphicsExtractor g, String s, int rightX, int y, int color, boolean shadow) {
        draw(g, s, rightX - width(s), y, color, shadow);
    }

    /** Текст, масштабированный через матрицу (для дробных размеров). */
    public static void textScaled(GuiGraphicsExtractor g, String s, float x, float y, float scale, int color, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        draw(g, s, 0, 0, color, shadow);
        g.pose().popMatrix();
    }

    /** Текст без размытия внутри масштабированной матрицы: точка переводится в экранные пиксели и округляется, а шрифт
     *  рисуется с чистым масштабом (кратным 0,5, не меньше 1), чтобы глифы ложились на пиксели. */
    public static void textCrisp(GuiGraphicsExtractor g, String s, float x, float y, float scale, int color, boolean shadow) {
        if (prettyFont) { if (SdfFont.ready()) SdfFont.draw(g, s, x, y, scale, color, shadow); else SmoothFont.draw(g, s, x, y, scale, color, shadow); return; }
        var pose = g.pose();
        float m = pose.m00();
        org.joml.Vector2f p = pose.transformPosition(new org.joml.Vector2f(x, y));
        pose.pushMatrix();
        pose.identity();
        if (prettyFont) {
            // буквы 1:1 с пикселями экрана: размер подгоняется к ближайшему набору шрифта, позиция — к целому пикселю
            float gs = (float) Minecraft.getInstance().getWindow().getGuiScale();
            float want = scale * m * gs;
            int d = DENSITY[0];
            for (int v : DENSITY) if (Math.abs(v - want) < Math.abs(d - want)) d = v;
            float e = d / gs;
            pose.translate(Math.round(p.x * gs) / gs, Math.round(p.y * gs) / gs);
            pose.scale(e, e);
        } else {
            float e = crispScale(scale * m);
            pose.translate(Math.round(p.x), Math.round(p.y));
            pose.scale(e, e);
        }
        draw(g, s, 0, 0, color, shadow);
        pose.popMatrix();
    }

    /** Ближайший «чистый» масштаб шрифта: кратный 0,5 и не меньше 1. */
    public static float crispScale(float effective) {
        return Math.max(1f, Math.round(effective * 2f) / 2f);
    }

    private static float prettyWidth(String s) { return SdfFont.ready() ? SdfFont.width(s) : SmoothFont.width(s); }

    public static int width(String s) { return prettyFont ? (int) Math.ceil(prettyWidth(s)) : font().width(s); }

    /** Точная (дробная) ширина в единицах GUI. */
    public static float widthF(String s) { return prettyFont ? prettyWidth(s) : font().width(s); }
    public static int lineHeight() { return font().lineHeight; }

    public static String trim(String s, int maxWidth) {
        if (width(s) <= maxWidth) return s;
        int room = Math.max(0, maxWidth - width("…"));
        String t;
        if (prettyFont) {
            int n = s.length();
            while (n > 0 && prettyWidth(s.substring(0, n)) > room) n--;
            t = s.substring(0, n);
        } else t = font().plainSubstrByWidth(s, room);
        return t + "…";
    }

    /** Полоса прогресса со скруглением. */
    public static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float fraction, int back, int fill) {
        roundedRect(g, x, y, w, h, h / 2, back);
        int fw = Math.round(w * Math.max(0, Math.min(1, fraction)));
        if (fw > 0) roundedRect(g, x, y, Math.max(fw, Math.min(w, h)), h, h / 2, fill);
    }

    /** Полоса с градиентом слева направо. */
    public static void barGradient(GuiGraphicsExtractor g, int x, int y, int w, int h, float fraction, int back, int from, int to) {
        roundedRect(g, x, y, w, h, h / 2, back);
        int fw = Math.round(w * Math.max(0, Math.min(1, fraction)));
        if (fw <= 0) return;
        g.enableScissor(x, y, x + fw, y + h);
        for (int i = 0; i < fw; i++) {
            int c = ColorUtil.lerp(from, to, i / (float) Math.max(1, w - 1));
            g.fill(x + i, y, x + i + 1, y + h, c);
        }
        g.disableScissor();
    }

    /** Заполненный круг. */
    public static void circle(GuiGraphicsExtractor g, int cx, int cy, int radius, int color) {
        if (radius <= 0 || ColorUtil.alpha(color) == 0) return;
        if (Gfx.active()) { Gfx.circle(g, cx, cy, radius, color); return; }
        int n = px(g, radius);
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Shapes.disk(n), cx - radius, cy - radius, 0, 0,
                radius * 2, radius * 2, n * 2, n * 2, n * 2, n * 2, color);
    }

    /** Кольцо (дуга в долях 0..1 от верха по часовой): шейдерная дуга, без шейдера — шагами по 1 px. */
    public static void ring(GuiGraphicsExtractor g, float cx, float cy, float radius, float thickness, float fraction, int color) {
        if (Gfx.active()) { Gfx.arc(g, cx, cy, radius - thickness / 2f, thickness, -90f, 360f * Math.max(0, Math.min(1, fraction)), color); return; }
        int steps = (int) Math.max(24, radius * 8);
        int n = (int) Math.round(steps * Math.max(0, Math.min(1, fraction)));
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i / (double) steps * Math.PI * 2;
            for (float t = 0; t < thickness; t += 0.5f) {
                int px = Math.round(cx + (float) Math.cos(a) * (radius - t));
                int py = Math.round(cy + (float) Math.sin(a) * (radius - t));
                g.fill(px, py, px + 1, py + 1, color);
            }
        }
    }

    public static void scissor(GuiGraphicsExtractor g, int x, int y, int w, int h) { g.enableScissor(x, y, x + w, y + h); }
    public static void unscissor(GuiGraphicsExtractor g) { g.disableScissor(); }
}
