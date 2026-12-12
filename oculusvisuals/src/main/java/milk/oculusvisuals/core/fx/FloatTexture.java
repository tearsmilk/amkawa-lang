package milk.oculusvisuals.core.fx;

import com.mojang.blaze3d.platform.NativeImage;
import milk.oculusvisuals.OculusVisuals;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Таблица чисел для шейдеров пост-эффектов: каждый пиксель RGBA8 хранит один float побитно
 * (a — старший байт, затем r, g, b). Шейдер читает её через texelFetch и uintBitsToFloat
 * (см. {@code ov_world.glsl}, функция {@code ovFloat}).
 * <p>
 * В JSON цепочки такая таблица подключается как текстура {@code "location": "oculusvisuals:<имя>"}:
 * ваниль ищет её в TextureManager под путём {@code textures/effect/<имя>.png} в момент загрузки цепочки,
 * поэтому {@link #ensure()} нужно вызвать раньше первого {@code getPostChain}.
 */
public final class FloatTexture {
    private final String name;
    private final Identifier location;
    private final int width;
    private final int height;
    private DynamicTexture texture;

    public FloatTexture(String name, int width, int height) {
        this.name = name;
        this.location = Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "textures/effect/" + name + ".png");
        this.width = width;
        this.height = height;
    }

    public int width() { return width; }
    public int height() { return height; }
    public int capacity() { return width * height; }

    /** Создать текстуру и зарегистрировать её (повторно — если менеджер текстур её потерял, например после F3+T). */
    public void ensure() {
        Minecraft mc = Minecraft.getInstance();
        if (texture == null) texture = new DynamicTexture(() -> "OculusVisuals " + name, width, height, true);
        if (mc.getTextureManager().getTexture(location) != texture) mc.getTextureManager().register(location, texture);
    }

    public void put(int index, float value) {
        if (texture == null || index < 0 || index >= width * height) return;
        NativeImage pixels = texture.getPixels();
        if (pixels != null) pixels.setPixel(index % width, index / width, Float.floatToRawIntBits(value));
    }

    public void putVec(int index, float x, float y, float z) {
        put(index, x);
        put(index + 1, y);
        put(index + 2, z);
    }

    /** Цвет 0xRRGGBB → три числа 0..1. */
    public void putRgb(int index, int rgb) {
        putVec(index, (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
    }

    /** Матрица по столбцам (как её читает GLSL mat4). */
    public void putMatrix(int index, org.joml.Matrix4fc m, float[] scratch) {
        m.get(scratch);
        for (int i = 0; i < 16; i++) put(index + i, scratch[i]);
    }

    public void upload() {
        if (texture != null) texture.upload();
    }
}
