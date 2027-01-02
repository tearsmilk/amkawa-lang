package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Vector2f;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Свой рендер шрифта интерфейса, как у обычных программ: буквы растеризует Java2D (сглаживание, хинтинг,
 * дробные метрики) сразу в нужном размере в пикселях экрана, складывает в атлас и выводит 1:1 —
 * без растягивания картинок букв, поэтому текст гладкий на любом экране и масштабе GUI.
 * Символов, которых нет в шрифте (значки ♫ ⚙ …), касается ванильный шрифт.
 */
public final class SmoothFont {
    private static final String FONT = "/assets/oculusvisuals/font/comfortaa-medium.ttf";
    private static final int ATLAS = 1024;
    /** Высота строки в единицах GUI при масштабе 1 — как у ванильного шрифта, чтобы раскладка не съезжала. */
    public static final float LINE = 9f;
    private static final float EM = 0.9f;        // кегль относительно высоты строки
    private static final float BASELINE = 0.80f; // базовая линия от верха строки

    private static Font base;
    private static final Map<Integer, Atlas> ATLASES = new HashMap<>();
    private static final Map<String, Float> WIDTHS = new LinkedHashMap<>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Float> e) { return size() > 4096; }
    };
    private static int counter;

    private SmoothFont() {}

    private static Font base() {
        if (base == null) {
            try (InputStream in = SmoothFont.class.getResourceAsStream(FONT)) {
                base = Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (Exception e) {
                base = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            }
        }
        return base;
    }

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private static final class Tex extends DynamicTexture {
        Tex(NativeImage img) {
            super(() -> "oculusvisuals font", img);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }

    private record Glyph(int u, int v, int w, int h, int ox, int oy, float advance) {}

    /** Атлас букв одного размера (в пикселях экрана). */
    private static final class Atlas {
        final int px;
        final Font font;
        final Tex tex;
        final Identifier id;
        final NativeImage img;
        final Map<Integer, Glyph> glyphs = new HashMap<>();
        int cx = 1, cy = 1, rowH;
        boolean dirty, full;

        Atlas(int px) {
            this.px = px;
            font = base().deriveFont(px * EM);
            img = new NativeImage(ATLAS, ATLAS, true);
            tex = new Tex(img);
            id = Identifier.fromNamespaceAndPath("oculusvisuals", "font/atlas_" + px + "_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, tex);
        }

        /** null — символа нет в шрифте или атлас заполнен (тогда рисуется ванильным шрифтом). */
        Glyph glyph(int cp) {
            Glyph g = glyphs.get(cp);
            if (g != null || glyphs.containsKey(cp)) return g;
            if (!font.canDisplay(cp)) { glyphs.put(cp, null); return null; }
            GlyphVector gv = font.createGlyphVector(FRC, new String(Character.toChars(cp)));
            float adv = (float) gv.getGlyphMetrics(0).getAdvanceX();
            Rectangle b = gv.getPixelBounds(FRC, 0, 0);
            if (b.width <= 0 || b.height <= 0) {
                g = new Glyph(0, 0, 0, 0, 0, 0, adv);
                glyphs.put(cp, g);
                return g;
            }
            int w = b.width + 2, h = b.height + 2;
            if (cx + w >= ATLAS) { cx = 1; cy += rowH + 1; rowH = 0; }
            if (cy + h >= ATLAS) { full = true; return null; }
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = bi.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.setColor(java.awt.Color.WHITE);
            g2.drawGlyphVector(gv, -b.x + 1, -b.y + 1);
            g2.dispose();
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++) {
                    int a = (bi.getRGB(x, y) >>> 24) & 0xFF;
                    img.setPixel(cx + x, cy + y, (a << 24) | 0xFFFFFF);
                }
            g = new Glyph(cx, cy, w, h, b.x - 1, b.y - 1, adv);
            glyphs.put(cp, g);
            cx += w + 1;
            rowH = Math.max(rowH, h);
            dirty = true;
            return g;
        }
    }

    private static Atlas atlas(int px) {
        return ATLASES.computeIfAbsent(px, Atlas::new);
    }

    private static float guiScale() { return (float) Minecraft.getInstance().getWindow().getGuiScale(); }

    /** Ширина строки в единицах GUI при масштабе 1. */
    public static float width(String s) {
        Float w = WIDTHS.get(s);
        if (w != null) return w;
        Font ref = base().deriveFont(LINE * 8 * EM);
        float total = 0;
        net.minecraft.client.gui.Font mc = Minecraft.getInstance().font;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (ref.canDisplay(cp)) total += (float) ref.createGlyphVector(FRC, new String(Character.toChars(cp))).getGlyphMetrics(0).getAdvanceX() / 8f;
            else total += mc.width(new String(Character.toChars(cp)));
        }
        WIDTHS.put(s, total);
        return total;
    }

    /** Текст с верхним левым углом (x, y) в текущей матрице и множителем размера scale. */
    public static void draw(GuiGraphicsExtractor g, String s, float x, float y, float scale, int color, boolean shadow) {
        if (s == null || s.isEmpty() || (color >>> 24) == 0) return;
        if (shadow) drawRun(g, s, x, y, scale, shadowColor(color), 1);
        drawRun(g, s, x, y, scale, color, 0);
    }

    private static int shadowColor(int c) {
        return (c & 0xFF000000) | ((c >> 2) & 0x3F3F3F);
    }

    private static void drawRun(GuiGraphicsExtractor g, String s, float x, float y, float scale, int color, int shadowPx) {
        var pose = g.pose();
        float gs = guiScale();
        float m = pose.m00();
        Vector2f p = pose.transformPosition(new Vector2f(x, y));
        float linePx = LINE * scale * m * gs;
        int px = Math.max(5, Math.min(160, Math.round(linePx)));
        Atlas a = atlas(px);
        pose.pushMatrix();
        pose.identity();
        pose.scale(1f / gs, 1f / gs);
        float pen = Math.round(p.x * gs) + shadowPx;
        int top = Math.round(p.y * gs) + shadowPx;
        int baseline = top + Math.round(px * BASELINE);
        net.minecraft.client.gui.Font mc = Minecraft.getInstance().font;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Glyph gl = a.full ? a.glyphs.get(cp) : a.glyph(cp);
            if (gl == null) {
                // значок или символ вне шрифта — ванильным шрифтом того же размера
                String ch = new String(Character.toChars(cp));
                float k = px / LINE;
                pose.pushMatrix();
                pose.translate(Math.round(pen), top);
                pose.scale(k, k);
                g.text(mc, ch, 0, 0, color, false);
                pose.popMatrix();
                pen += mc.width(ch) * k;
                continue;
            }
            if (gl.w() > 0)
                g.blit(RenderPipelines.GUI_TEXTURED, a.id, Math.round(pen) + gl.ox(), baseline + gl.oy(), gl.u(), gl.v(), gl.w(), gl.h(), gl.w(), gl.h(), ATLAS, ATLAS, color);
            pen += gl.advance();
        }
        if (a.dirty) { a.tex.upload(); a.dirty = false; }
        pose.popMatrix();
    }
}
