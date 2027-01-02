package milk.oculusvisuals.core.fx;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.render.OvPipelines;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.lwjgl.system.MemoryStack;

/**
 * Свои шейдеры ландшафта: снежный покров, мокрый мир и ветер в траве поверх обычных блоков.
 * Как у референса (подмена конвейера слоя чанков): для непрозрачного слоя и слоя с вырезом игра
 * рисует чанки нашими конвейерами {@code oculusvisuals:core/ov_terrain} — та же вершинная раскладка
 * и те же блоки униформ, плюс свой блок {@code OvTerrain} с живыми параметрами модулей (без перезагрузки ресурсов).
 * Полупрозрачный слой (вода, стекло) не трогаем.
 * <p>
 * Sodium рисует чанки своими шейдерами — с ним эффекты ландшафта выключены ({@link #supported()}).
 */
public final class TerrainFx {
    private TerrainFx() {}

    /** Блок униформ: 5 × vec4 (см. {@code ov_terrain_params.glsl}). */
    public static final String BLOCK = "OvTerrain";
    private static final int BLOCK_SIZE = 5 * 16;

    public static final BindGroupLayout LAYOUT = BindGroupLayout.builder().withUniform(BLOCK, UniformType.UNIFORM_BUFFER).build();

    public static final RenderPipeline SOLID = pipeline(RenderPipelines.TERRAIN_SNIPPET, "ov_solid_terrain", true);
    public static final RenderPipeline SOLID_MULTIDRAW = pipeline(RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET, "ov_solid_terrain_multidraw", true);
    public static final RenderPipeline CUTOUT = pipeline(RenderPipelines.TERRAIN_SNIPPET, "ov_cutout_terrain", false);
    public static final RenderPipeline CUTOUT_MULTIDRAW = pipeline(RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET, "ov_cutout_terrain_multidraw", false);

    private static RenderPipeline pipeline(RenderPipeline.Snippet snippet, String name, boolean solid) {
        RenderPipeline.Builder b = RenderPipeline.builder(snippet)
                .withLocation(OculusVisuals.id("pipeline/" + name))
                .withVertexShader(OculusVisuals.id("core/ov_terrain"))
                .withFragmentShader(OculusVisuals.id("core/ov_terrain"))
                .withBindGroupLayout(LAYOUT)
                .withColorTargetState(ColorTargetState.DEFAULT);
        if (solid) b.withShaderDefine("OV_SOLID");
        else b.withShaderDefine("ALPHA_CUTOUT", 0.5F);
        return RenderPipelines.registerOptional(b.build());
    }

    /** Загрузить класс (и зарегистрировать конвейеры) до первой загрузки шейдеров. */
    public static void init() {}

    // ------------------------------------------------------------------------------------- параметры модулей
    /** Параметры ландшафта, которые выставляют модули в своём тике (0 — эффект выключен). */
    public static final class Params {
        public float windStrength, windSpeed = 1f;
        public float snow, snowEdge, snowSparkle;
        public int snowColor = 0xFFF4F8FF;
        public float wet, puddles, reflections, ripples;
        public float rain;

        public boolean any() { return windStrength > 0.001f || snow > 0.001f || wet > 0.001f; }
        /** Нужны ли свои конвейеры (ветер без снега и луж рисует встроенный ресурспак). */
        public boolean needsPipelines() { return snow > 0.001f || wet > 0.001f; }
    }

    public static final Params PARAMS = new Params();
    private static GpuBuffer buffer;
    private static boolean active;
    private static boolean failed;
    private static final long START = System.nanoTime();
    private static Boolean sodium;

    /** Работают ли эффекты ландшафта в этой сборке игры (Sodium / Iris рисуют чанки сами). */
    public static boolean supported() {
        if (sodium == null) {
            FabricLoader l = FabricLoader.getInstance();
            sodium = l.isModLoaded("sodium") || l.isModLoaded("embeddium") || l.isModLoaded("iris");
        }
        return !sodium;
    }

    private static boolean ready() {
        return OvPipelines.ready(SOLID) && OvPipelines.ready(SOLID_MULTIDRAW) && OvPipelines.ready(CUTOUT) && OvPipelines.ready(CUTOUT_MULTIDRAW);
    }

    /** Время шейдера в секундах (с переносом раз в 40 минут — float не теряет точность). */
    public static float time() { return (float) (((System.nanoTime() - START) / 1.0e9) % 2400.0); }

    /** Перед отрисовкой уровня (вне проходов рендера): решаем, подменять ли конвейеры, и пишем блок униформ. */
    public static void beforeLevel() {
        active = false;
        if (failed || !supported() || !PARAMS.needsPipelines() || !ready()) return;
        try {
            var device = RenderSystem.getDevice();
            if (buffer == null) {
                buffer = device.createBuffer(() -> "OculusVisuals " + BLOCK, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BLOCK_SIZE);
            }
            Params p = PARAMS;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                Std140Builder b = Std140Builder.onStack(stack, BLOCK_SIZE);
                b.putVec4(p.windStrength, p.windSpeed, time(), 0f);
                b.putVec4(p.snow, p.snowEdge, p.snowSparkle, 0f);
                b.putVec4(ColorUtil.red(p.snowColor) / 255f, ColorUtil.green(p.snowColor) / 255f, ColorUtil.blue(p.snowColor) / 255f, 0f);
                b.putVec4(p.wet, p.puddles, p.reflections, p.ripples);
                b.putVec4(p.rain, 0f, 0f, 0f);
                device.createCommandEncoder().writeToBuffer(buffer.slice(0, BLOCK_SIZE), b.get());
            }
            active = true;
        } catch (Throwable t) {
            failed = true;
            OculusVisuals.LOGGER.error("Эффекты ландшафта отключены из-за ошибки", t);
        }
    }

    /**
     * Конвейер вместо ванильного для слоя чанков; null — оставить как есть.
     * Отладочный каркас и прозрачный слой не подменяем.
     */
    public static RenderPipeline override(ChunkSectionLayer layer, RenderPass pass, boolean multidraw) {
        if (!active || layer.translucent()) return null;
        pass.setUniform(BLOCK, buffer.slice(0, BLOCK_SIZE));
        if (layer == ChunkSectionLayer.SOLID) return multidraw ? SOLID_MULTIDRAW : SOLID;
        return multidraw ? CUTOUT_MULTIDRAW : CUTOUT;
    }
}
