package milk.oculusvisuals.core.fx;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.mixin.PostChainAccessor;
import milk.oculusvisuals.mixin.PostPassAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Пост-эффекты поверх кадра мира (после контуров сущностей, до интерфейса).
 * Цепочки — ванильные PostChain из {@code assets/oculusvisuals/post_effect/*.json}.
 * Параметры передаются через блок {@code OvFx} (4 × vec4): ваниль хранит такие блоки как неизменяемые
 * буферы, поэтому при первом использовании буфер заменяется своим, доступным для записи, и
 * перезаписывается каждый кадр.
 */
public final class PostFx {
    public static final String BLOCK = "OvFx";
    private static final int BLOCK_SIZE = 64;

    /** Эффект: активен ли, какой цепочкой рисуется и какие 16 чисел передать шейдеру. */
    public interface Effect {
        boolean postActive();
        Identifier postChain();
        int postOrder();
        void postParams(float[] out);

        /** Читает глубину мира: тогда руку рисуют в отдельную глубину и глубина мира к пост-эффектам приходит целой. */
        default boolean postNeedsDepth() { return false; }

        /** Читает общую таблицу {@link WorldParams} (матрицы камеры, солнце, вода). */
        default boolean postNeedsWorld() { return false; }

        /** Подготовка перед кадром (свои таблицы, запрос карты воды) — до загрузки цепочки и таблицы мира. */
        default void postPrepare() {}

        /** Модуль включён, даже если в этом кадре рисовать нечего (нет капель, нет источников света). */
        default boolean postEnabled() { return postActive(); }

        /** Зарегистрировать свои таблицы-текстуры: ваниль ищет их при загрузке цепочки. */
        default void postTextures() {}
    }

    private static final List<Effect> EFFECTS = new ArrayList<>();
    private static final Set<Identifier> BROKEN = new HashSet<>();
    private static final float[] PARAMS = new float[16];
    private static boolean warmup = true;

    private PostFx() {}

    public static void register(Effect e) {
        EFFECTS.add(e);
        EFFECTS.sort(Comparator.comparingInt(Effect::postOrder));
    }

    public static Identifier id(String name) { return Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, name); }

    /** Вызывается из GameRenderer.render после отрисовки мира. */
    public static void renderAll(GraphicsResourceAllocator pool) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || EFFECTS.isEmpty()) return;
        if (warmup) warmup(mc);
        boolean worldReady = false;
        for (Effect e : EFFECTS) {
            if (!e.postActive()) continue;
            Identifier id = e.postChain();
            if (BROKEN.contains(id)) continue;
            try {
                e.postPrepare();
                if (e.postNeedsWorld() && !worldReady) {
                    WorldParams.upload();
                    worldReady = true;
                }
                PostChain chain = mc.getShaderManager().getPostChain(id, LevelTargetBundle.MAIN_TARGETS);
                if (chain == null) { fail(id, null); continue; } // ShaderManager уже записал причину в лог
                java.util.Arrays.fill(PARAMS, 0f);
                e.postParams(PARAMS);
                upload(chain, PARAMS);
                chain.process(mc.gameRenderer.mainRenderTarget(), pool);
            } catch (Exception ex) {
                fail(id, ex);
            }
        }
    }

    /** Цепочка не загрузилась или упала: выключаем её до следующего входа в мир (или F3+T) и пишем в лог. */
    private static void fail(Identifier id, Exception ex) {
        BROKEN.add(id);
        if (ex != null) OculusVisuals.LOGGER.error("Пост-эффект {} отключён из-за ошибки", id, ex);
        else OculusVisuals.LOGGER.warn("Пост-эффект {} не загрузился и отключён до следующего входа в мир", id);
        milk.oculusvisuals.core.hud.Notifications.push("Шейдер выключен", id.getPath() + ": ошибка загрузки, подробности в логе",
                milk.oculusvisuals.core.hud.Notifications.Type.WARNING);
    }

    /**
     * Нужна ли в этом кадре целая глубина мира. Без ванильных пост-эффектов игра рисует руку прямо в глубину
     * мира, предварительно очистив её; с этим флагом рука уходит в отдельную глубину (как при ванильных цепочках).
     */
    public static boolean needsDepth() {
        if (Minecraft.getInstance().level == null) return false;
        for (Effect e : EFFECTS) {
            if (e.postNeedsDepth() && e.postActive() && !BROKEN.contains(e.postChain())) return true;
        }
        return false;
    }

    /** Цепочку уже отключили из-за ошибки (модулю можно показать это в описании). */
    public static boolean broken(Identifier id) { return BROKEN.contains(id); }

    /** При входе в мир даём сломанным цепочкам ещё шанс. */
    public static void resetBroken() {
        BROKEN.clear();
        warmup = true;
    }

    /**
     * Первый кадр в мире: заранее загружаем цепочки всех включённых эффектов — ошибка шейдера сразу видна в логе
     * и в уведомлении, а не в момент, когда эффект впервые понадобится (и без рывка в этот момент).
     */
    private static void warmup(Minecraft mc) {
        warmup = false;
        for (Effect e : EFFECTS) {
            Identifier id = e.postChain();
            if (BROKEN.contains(id)) continue;
            try {
                if (!e.postEnabled()) continue;
                if (e.postNeedsWorld()) WorldParams.ensure();
                e.postTextures();
                if (mc.getShaderManager().getPostChain(id, LevelTargetBundle.MAIN_TARGETS) == null) fail(id, null);
            } catch (Exception ex) {
                fail(id, ex);
            }
        }
    }

    private static void upload(PostChain chain, float[] p) {
        var device = RenderSystem.getDevice();
        var encoder = device.createCommandEncoder();
        for (PostPass pass : ((PostChainAccessor) chain).oculusvisuals$passes()) {
            Map<String, GpuBuffer> uniforms = ((PostPassAccessor) pass).oculusvisuals$customUniforms();
            GpuBuffer buf = uniforms.get(BLOCK);
            if (buf == null) continue;
            if ((buf.usage() & GpuBuffer.USAGE_COPY_DST) == 0) {
                GpuBuffer own = device.createBuffer(() -> "OculusVisuals " + BLOCK, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, Math.max(BLOCK_SIZE, buf.size()));
                buf.close();
                uniforms.put(BLOCK, own);
                buf = own;
            }
            try (MemoryStack stack = MemoryStack.stackPush()) {
                Std140Builder b = Std140Builder.onStack(stack, BLOCK_SIZE);
                for (int i = 0; i < 16; i += 4) b.putVec4(p[i], p[i + 1], p[i + 2], p[i + 3]);
                encoder.writeToBuffer(buf.slice(0, BLOCK_SIZE), b.get());
            }
        }
    }
}
