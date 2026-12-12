package milk.oculusvisuals.music;

import com.mojang.blaze3d.platform.NativeImage;
import milk.oculusvisuals.music.api.Http;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Обложки: загрузка по требованию в сетевом пуле, декодирование JPEG / PNG (ImageIO), уменьшение до 256 px,
 * одна текстура на обложку, LRU на 64 штуки — вытесненные текстуры освобождаются. Из рендера — только чтение готового.
 */
public final class CoverCache {
    public static final class Cover {
        public volatile Identifier texture;
        /** Та же обложка, вырезанная кругом (для винилового диска). */
        public volatile Identifier round;
        public volatile int color = 0xFF2A2420;   // средний насыщенный цвет — для подкраски интерфейса
        public volatile boolean failed;
        public final long requested = System.currentTimeMillis();
        public volatile long readyAt;
    }

    private static final int MAX = 64, SIZE = 256;
    private static final Map<String, Cover> CACHE = new LinkedHashMap<>(64, 0.75f, true);
    private static int counter;

    private CoverCache() {}

    /** Обложка по адресу (null-адрес → null). Пока грузится, texture == null. */
    public static Cover get(String url) {
        if (url == null || url.isBlank()) return null;
        synchronized (CACHE) {
            Cover c = CACHE.get(url);
            if (c != null) return c;
            c = new Cover();
            CACHE.put(url, c);
            evict();
            fetch(url, c);
            return c;
        }
    }

    private static void evict() {
        if (CACHE.size() <= MAX) return;
        Iterator<Map.Entry<String, Cover>> it = CACHE.entrySet().iterator();
        while (CACHE.size() > MAX && it.hasNext()) {
            Cover old = it.next().getValue();
            it.remove();
            Identifier tex = old.texture, rnd = old.round;
            if (tex != null) Minecraft.getInstance().execute(() -> Minecraft.getInstance().getTextureManager().release(tex));
            if (rnd != null) Minecraft.getInstance().execute(() -> Minecraft.getInstance().getTextureManager().release(rnd));
        }
    }

    private static void fetch(String url, Cover c) {
        if (url.startsWith("id3:") || url.startsWith("file:")) {
            Http.POOL.execute(() -> {
                try {
                    byte[] bytes = LocalLibrary.coverBytes(url);
                    if (bytes == null) { c.failed = true; return; }
                    decode(bytes, c);
                } catch (Exception e) { c.failed = true; }
            });
            return;
        }
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).header("User-Agent", Http.UA).GET().build();
        } catch (IllegalArgumentException e) { c.failed = true; return; }
        Http.CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray()).thenAcceptAsync(resp -> {
            if (resp.statusCode() >= 300) { c.failed = true; return; }
            decode(resp.body(), c);
        }, Http.POOL).exceptionally(t -> { c.failed = true; return null; });
    }

    private static void decode(byte[] bytes, Cover c) {
            try {
                BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
                if (src == null) { c.failed = true; return; }
                // квадрат по центру (обложки YouTube 16:9) → SIZE×SIZE
                int side = Math.min(src.getWidth(), src.getHeight());
                BufferedImage sq = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = sq.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, SIZE, SIZE, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2,
                        (src.getWidth() + side) / 2, (src.getHeight() + side) / 2, null);
                g.dispose();
                NativeImage img = new NativeImage(SIZE, SIZE, false);
                NativeImage rimg = new NativeImage(SIZE, SIZE, false);
                long r = 0, gr = 0, b = 0, n = 0;
                for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                    int argb = sq.getRGB(x, y) | 0xFF000000;
                    img.setPixel(x, y, argb);
                    // круг со сглаженным краем на один пиксель
                    float dx = x + 0.5f - SIZE / 2f, dy = y + 0.5f - SIZE / 2f;
                    float cov = Math.max(0f, Math.min(1f, SIZE / 2f - (float) Math.sqrt(dx * dx + dy * dy)));
                    rimg.setPixel(x, y, (Math.round(cov * 255) << 24) | (argb & 0xFFFFFF));
                    if ((x & 3) == 0 && (y & 3) == 0) {
                        int cr = (argb >> 16) & 0xFF, cg = (argb >> 8) & 0xFF, cb = argb & 0xFF;
                        int sat = Math.max(cr, Math.max(cg, cb)) - Math.min(cr, Math.min(cg, cb));
                        int w = 1 + sat / 16;   // насыщенные пиксели весят больше — цвет «характерный», не серый
                        r += (long) cr * w; gr += (long) cg * w; b += (long) cb * w; n += w;
                    }
                }
                int avg = 0xFF000000 | (int) (r / n) << 16 | (int) (gr / n) << 8 | (int) (b / n);
                Minecraft.getInstance().execute(() -> {
                    Identifier id = Identifier.fromNamespaceAndPath("oculusvisuals", "music/cover_" + (counter++));
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "oculusvisuals cover", img));
                    Identifier rid = Identifier.fromNamespaceAndPath("oculusvisuals", "music/cover_round_" + (counter++));
                    Minecraft.getInstance().getTextureManager().register(rid, new DynamicTexture(() -> "oculusvisuals cover round", rimg));
                    c.round = rid;
                    c.color = avg;
                    c.texture = id;
                    c.readyAt = System.currentTimeMillis();
                });
            } catch (Exception e) {
                c.failed = true;
            }
    }
}
