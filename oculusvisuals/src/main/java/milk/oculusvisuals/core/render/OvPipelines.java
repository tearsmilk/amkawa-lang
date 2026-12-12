package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import milk.oculusvisuals.OculusVisuals;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Все свои конвейеры рендера мода. В 26.x конвейер обязан быть зарегистрирован до загрузки шейдеров (его компилирует
 * ShaderManager при перезагрузке ресурсов), поэтому класс загружается в {@link #init()} при старте клиента.
 * Регистрируем как «необязательные»: если видеокарта не соберёт шейдер, игра не падает, а мод рисует по-старому
 * (см. {@link #ready(RenderPipeline)}).
 */
public final class OvPipelines {
    private OvPipelines() {}

    // ------------------------------------------------------------------------------------- форматы вершин
    /**
     * Фигуры Gfx: позиция, цвет, точка относительно центра (UV0) и параметры фигуры прямо в вершине —
     * OvRect / OvRadius / OvExtra / OvClip / OvClipStyle (по четыре float). Их пишет {@link Gfx} через BufferBuilderAccessor.
     */
    public static final VertexFormat SHAPE_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("OvRect", GpuFormat.RGBA32_FLOAT)
            .addAttribute("OvRadius", GpuFormat.RGBA32_FLOAT)
            .addAttribute("OvExtra", GpuFormat.RGBA32_FLOAT)
            .addAttribute("OvClip", GpuFormat.RGBA32_FLOAT)
            .addAttribute("OvClipStyle", GpuFormat.RGBA32_FLOAT)
            .build();

    /** Текст SdfFont: позиция / UV / цвет + та же обрезка по скруглённой панели. */
    public static final VertexFormat TEXT_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("OvClip", GpuFormat.RGBA32_FLOAT)
            .addAttribute("OvClipStyle", GpuFormat.RGBA32_FLOAT)
            .build();

    // ------------------------------------------------------------------------------------- интерфейс
    public static final RenderPipeline SHAPE = RenderPipelines.registerOptional(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(id("pipeline/shape"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexShader(id("core/ov_shape"))
            .withFragmentShader(id("core/ov_shape"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexBinding(0, SHAPE_FORMAT)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .build());

    public static final RenderPipeline TEXT = RenderPipelines.registerOptional(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
            .withLocation(id("pipeline/text"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withVertexShader(id("core/ov_text"))
            .withFragmentShader(id("core/ov_text"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withVertexBinding(0, TEXT_FORMAT)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .build());

    // ------------------------------------------------------------------------------------- мир
    /** Аддитивное свечение (как у молнии): без отсечения граней и без записи глубины. */
    public static final RenderPipeline GLOW = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(id("pipeline/glow"))
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .withCull(false)
            .build());

    /** Плотная косметика: пишет глубину, без отсечения граней. */
    public static final RenderPipeline COSMETIC_SOLID = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(id("pipeline/cosmetic_solid"))
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
            .withCull(false)
            .build());

    /** Светящаяся косметика: аддитивно, без записи глубины. */
    public static final RenderPipeline COSMETIC_GLOW = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(id("pipeline/cosmetic_glow"))
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
            .withCull(true)
            .build());

    // ------------------------------------------------------------------------------------- шейдерное небо
    /** Небо: угол экрана, луч взгляда + время, оттенок, направление на солнце + ночь, цвет тумана. */
    public static final VertexFormat SKY_FORMAT = VertexFormat.builder(0)
            .addAttribute("Corner", GpuFormat.RG32_FLOAT)
            .addAttribute("RayTime", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Tint", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Sun", GpuFormat.RGBA32_FLOAT)
            .addAttribute("Fog", GpuFormat.RGBA32_FLOAT)
            .build();

    /** Варианты неба модуля «Шейдерное небо» — по порядку SkyShaderModule.PRESETS (без «Обычного»). */
    public static final String[] SKY_SHADERS = {"atmosphere", "nebula", "nebula_warp", "plasma", "vortex"};
    public static final RenderPipeline[] SKY = sky();

    private static RenderPipeline[] sky() {
        RenderPipeline[] out = new RenderPipeline[SKY_SHADERS.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = RenderPipelines.registerOptional(RenderPipeline.builder()
                    .withLocation(id("pipeline/sky_" + SKY_SHADERS[i]))
                    .withVertexShader(id("core/ov_sky"))
                    .withFragmentShader(id("core/ov_sky_" + SKY_SHADERS[i]))
                    .withVertexBinding(0, SKY_FORMAT)
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .withCull(false)
                    .withColorTargetState(ColorTargetState.DEFAULT)
                    .build());
        }
        return out;
    }

    /** Загрузить класс (и зарегистрировать конвейеры) — вызывается из инициализации клиента. */
    public static void init() {}

    /** Конвейер собран и им можно рисовать (шейдер мог не собраться на этой видеокарте). */
    public static boolean ready(RenderPipeline pipeline) {
        try {
            return RenderSystem.getCompiledPipelineNullable(pipeline) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    static Identifier id(String path) { return Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, path); }
}
