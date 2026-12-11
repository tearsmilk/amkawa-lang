package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import milk.oculusvisuals.OculusVisuals;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

/**
 * Типы отрисовки косметики (позиция + цвет, ванильный шейдер position_color):
 * <ul>
 *   <li>{@link #solid()} — плотная геометрия (хвосты, плащ, крылья, шапка): пишет глубину, чтобы вода и другие
 *   прозрачные вещи за ней не рисовались поверх; без отсечения граней — видно с обеих сторон;</li>
 *   <li>{@link #glow()} — аддитивное свечение без записи глубины. Рисуется в основной буфер (ванильная «молния»
 *   уходит в буфер погоды, а в превью инвентаря его нет).</li>
 * </ul>
 */
public final class CosmeticTypes {
    private CosmeticTypes() {}

    private static final RenderPipeline SOLID_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/cosmetic_solid"))
            .withDepthWrite(true)
            .withCull(false)
            .build();

    private static final RenderPipeline GLOW_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(OculusVisuals.MOD_ID, "pipeline/cosmetic_glow"))
            .withBlend(BlendFunction.LIGHTNING)
            .withDepthWrite(false)
            .build();

    private static final RenderType SOLID = RenderType.create("oculusvisuals_cosmetic_solid",
            RenderSetup.builder(SOLID_PIPELINE).sortOnUpload().createRenderSetup());
    private static final RenderType GLOW = RenderType.create("oculusvisuals_cosmetic_glow",
            RenderSetup.builder(GLOW_PIPELINE).sortOnUpload().createRenderSetup());

    public static RenderType solid() { return SOLID; }

    /** Свечение: грани отсекаются, поэтому геометрию для него строим двусторонней ({@link Mesh#quad2}). */
    public static RenderType glow() { return GLOW; }
}
