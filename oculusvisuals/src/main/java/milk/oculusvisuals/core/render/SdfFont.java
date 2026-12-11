package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import milk.oculusvisuals.OculusVisuals;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.lwjgl.stb.STBTTFontinfo;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.stb.STBTruetype.*;

/**
 * Шрифт интерфейса на картах расстояний (SDF). Каждая буква один раз растеризуется stb_truetype в «карту расстояний
 * до контура» (крупно, 64 px на кегль) и кладётся в атлас; рисует её шейдер ov_text, который по карте восстанавливает
 * гладкий контур в любом размере — поэтому текст чёткий и ровный при любом масштабе GUI и меню, без мыла и лесенки.
 * Символов, которых нет в шрифте, касается ванильный шрифт (значки меню — векторные, см. core/ui/Icons).
 * Текст учитывает обрезку по скруглённой панели и общую прозрачность из Gfx (pushClip / pushAlpha).
 */
public final class SdfFont {
    private static final int ATLAS = 2048, RASTER = 64, PADDING = 8;
    /** Высота строки при масштабе 1 — как у ванильного шрифта (9 единиц), чтобы раскладка меню не съезжала. */
    public static final float LINE = 9f;
    private static final float EM = 9.4f;        // кегль при масштабе 1
    private static final float BASELINE = 7.1f;  // базовая линия от верха строки

    static final RenderPipeline TEXT = RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/text"))
            .withVertexShader(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "core/ov_text"))
            .withFragmentShader(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "core/ov_text"))
            .withSampler("Sampler0")
            .withBlend(BlendFunction.TRANSLUCENT)
            .withVertexFormat(Gfx.TEXT_FORMAT, VertexFormat.Mode.QUADS)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .build();

    private static final class Tex extends DynamicTexture {
        Tex(NativeImage img) {
            super(() -> "oculusvisuals sdf font", img);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }
    }

    /** Буква: advance — ширина в кеглях; w/h/xo/yo — в кеглях; u/v — в атласе (0..1). */
    private record Glyph(float advance, boolean bitmap, float xo, float yo, float w, float h, float u0, float v0, float u1, float v1) {}

    private static final Glyph MISSING = new Glyph(0, false, 0, 0, 0, 0, 0, 0, 0, 0);

    private static ByteBuffer data;
    private static STBTTFontinfo info;
    private static float unitScale;               // единицы шрифта → кегли
    private static boolean failed;
    private static Tex texture;
    private static NativeImage image;
    private static int penX = 1, penY = 1, rowH;
    private static boolean dirty, full;
    private static final Map<Integer, Glyph> GLYPHS = new HashMap<>();
    private static final Map<String, Float> WIDTHS = new LinkedHashMap<>(512, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Float> e) { return size() > 4096; }
    };

    private SdfFont() {}

    /** Шрифт загружен и работает. */
    public static boolean ready() {
        if (info != null) return true;
        if (failed) return false;
        try (InputStream in = SdfFont.class.getResourceAsStream("/assets/oculusvisuals/font/inter-medium.ttf")) {
            byte[] bytes = in.readAllBytes();
            data = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
            STBTTFontinfo fi = STBTTFontinfo.malloc();
            if (!stbtt_InitFont(fi, data)) throw new IllegalStateException("stbtt_InitFont");
            unitScale = stbtt_ScaleForMappingEmToPixels(fi, 1f);
            info = fi;
            return true;
        } catch (Throwable t) {
            failed = true;
            OculusVisuals.LOGGER.warn("SDF-шрифт не загружен, текст будет старым способом: {}", t.toString());
            return false;
        }
    }

    private static Glyph glyph(int cp) {
        Glyph g = GLYPHS.get(cp);
        if (g != null) return g;
        int index = stbtt_FindGlyphIndex(info, cp);
        if (index == 0 && cp != ' ') { GLYPHS.put(cp, MISSING); return MISSING; }
        int[] adv = new int[1], lsb = new int[1];
        stbtt_GetGlyphHMetrics(info, index, adv, lsb);
        float advance = adv[0] * unitScale;
        g = rasterize(index, advance);
        GLYPHS.put(cp, g);
        return g;
    }

    private static Glyph rasterize(int index, float advance) {
        if (full) return new Glyph(advance, false, 0, 0, 0, 0, 0, 0, 0, 0);
        int[] w = new int[1], h = new int[1], xo = new int[1], yo = new int[1];
        ByteBuffer sdf = stbtt_GetGlyphSDF(info, unitScale * RASTER, index, PADDING, (byte) 128, 128f / PADDING, w, h, xo, yo);
        if (sdf == null) return new Glyph(advance, false, 0, 0, 0, 0, 0, 0, 0, 0);   // пробел и пустые буквы
        try {
            int gw = w[0], gh = h[0];
            if (image == null) {
                image = new NativeImage(ATLAS, ATLAS, true);
                texture = new Tex(image);
                Minecraft.getInstance().getTextureManager().register(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "font/sdf_atlas"), texture);
            }
            if (penX + gw + 1 >= ATLAS) { penX = 1; penY += rowH + 1; rowH = 0; }
            if (penY + gh + 1 >= ATLAS) { full = true; return new Glyph(advance, false, 0, 0, 0, 0, 0, 0, 0, 0); }
            for (int y = 0; y < gh; y++)
                for (int x = 0; x < gw; x++) {
                    int d = sdf.get(y * gw + x) & 0xFF;
                    image.setPixel(penX + x, penY + y, (d << 24) | 0xFFFFFF);
                }
            float k = 1f / RASTER;
            Glyph g = new Glyph(advance, true, xo[0] * k, yo[0] * k, gw * k, gh * k,
                    penX / (float) ATLAS, penY / (float) ATLAS, (penX + gw) / (float) ATLAS, (penY + gh) / (float) ATLAS);
            penX += gw + 1;
            rowH = Math.max(rowH, gh);
            dirty = true;
            return g;
        } finally {
            stbtt_FreeSDF(sdf);
        }
    }

    /** Ширина строки в единицах GUI при масштабе 1 (символы вне шрифта — по ванильному). */
    public static float width(String s) {
        Float c = WIDTHS.get(s);
        if (c != null) return c;
        float total = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Glyph g = glyph(cp);
            total += g == MISSING ? Minecraft.getInstance().font.width(new String(Character.toChars(cp))) : g.advance * EM;
        }
        WIDTHS.put(s, total);
        return total;
    }

    /** Текст: (x, y) — верх строки в текущей матрице, scale — множитель размера. */
    public static void draw(GuiGraphics g, String s, float x, float y, float scale, int color, boolean shadow) {
        color = Gfx.applyAlpha(color);
        if (s == null || s.isEmpty() || (color >>> 24) == 0) return;
        if (shadow) run(g, s, x + 0.7f * scale, y + 0.7f * scale, scale, (color & 0xFF000000) | ((color >> 2) & 0x3F3F3F));
        run(g, s, x, y, scale, color);
    }

    private static void run(GuiGraphics g, String s, float x, float y, float scale, int color) {
        float em = EM * scale, base = y + BASELINE * scale, pen = x;
        List<float[]> quads = new ArrayList<>(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Glyph gl = glyph(cp);
            if (gl == MISSING) {
                // значок вне шрифта — ванильным шрифтом того же размера
                String ch = new String(Character.toChars(cp));
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(pen, y + (LINE * scale - LINE * scale) / 2f);
                pose.scale(scale, scale);
                g.drawString(Minecraft.getInstance().font, ch, 0, 0, color, false);
                pose.popMatrix();
                pen += Minecraft.getInstance().font.width(ch) * scale;
                continue;
            }
            if (gl.bitmap) {
                float x0 = pen + gl.xo * em, y0 = base + gl.yo * em;
                quads.add(new float[]{x0, y0, x0 + gl.w * em, y0 + gl.h * em, gl.u0, gl.v0, gl.u1, gl.v1});
            }
            pen += gl.advance * em;
        }
        if (dirty && texture != null) { texture.upload(); dirty = false; }
        if (quads.isEmpty() || texture == null) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        ScreenRectangle scissor = g.scissorStack.peek();
        int bx = (int) Math.floor(x - 2), by = (int) Math.floor(y - 2 * scale - 2);
        ScreenRectangle bounds = new ScreenRectangle(bx, by, (int) Math.ceil(pen + 2) - bx, (int) Math.ceil(y + LINE * scale * 1.5f + 2) - by).transformMaxBounds(pose);
        if (scissor != null) bounds = scissor.intersection(bounds);
        if (bounds == null) return;
        g.guiRenderState.submitGuiElement(new TextState(pose, quads, color,
                TextureSetup.singleTexture(texture.getTextureView(), texture.getSampler()), Gfx.currentClip(), scissor, bounds));
    }

    private record TextState(Matrix3x2f pose, List<float[]> quads, int color, TextureSetup textureSetup, float[] clip,
                             ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vc) {
            for (float[] q : quads) {
                vc.addVertexWith2DPose(pose, q[0], q[1]).setUv(q[4], q[5]).setColor(color);
                Gfx.putClip(vc, clip);
                vc.addVertexWith2DPose(pose, q[0], q[3]).setUv(q[4], q[7]).setColor(color);
                Gfx.putClip(vc, clip);
                vc.addVertexWith2DPose(pose, q[2], q[3]).setUv(q[6], q[7]).setColor(color);
                Gfx.putClip(vc, clip);
                vc.addVertexWith2DPose(pose, q[2], q[1]).setUv(q[6], q[5]).setColor(color);
                Gfx.putClip(vc, clip);
            }
        }

        @Override public RenderPipeline pipeline() { return TEXT; }
    }
}
