package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.ShaderPacks;
import milk.oculusvisuals.core.fx.WorldParams;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.render.OvPipelines;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Optional;

/**
 * Шейдерное небо: вместо ванильного неба рисуется фон из шейдера — один треугольник на весь экран в проходе неба
 * (SkyRendererMixin), до ландшафта, облаков и частиц. Варианты: атмосфера (рассеяние по настоящему солнцу, звёзды,
 * облака), туманность, искажённая туманность, плазма, вихрь. Без анимации фон неподвижен (вид меняется только
 * поворотом камеры), тогда объёмный свет не пускает лучи от нарисованного неба.
 */
public class SkyShaderModule extends Module {
    public static final String[] PRESETS = {"Атмосфера", "Туманность", "Искажённая туманность", "Плазма", "Вихрь"};
    private static final float STILL_TIME = 12f;
    private static final int VERTEX_BYTES = 18 * Float.BYTES;

    private final SelectSetting preset = add(new SelectSetting("Вариант", "Какое небо рисовать", "Атмосфера", PRESETS));
    private final BooleanSetting animation = add(new BooleanSetting("Анимация", "Небо движется само по себе", true));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "", 1.0, 0.1, 3.0, 0.05).visibleWhen(animation::get));
    private final ColorSetting tint = add(new ColorSetting("Оттенок", "Цвет, которым окрашивается небо (можно цвет темы)", 0xFFFFFFFF, false));
    private final BooleanSetting overworldOnly = add(new BooleanSetting("Только верхний мир", "В энде оставить его собственное небо", true));

    private static boolean failed;
    private final long start = System.nanoTime();

    public SkyShaderModule() {
        super("SkyShader", "Шейдерное небо", "Небо из шейдера: атмосфера, туманности, плазма, вихрь", ModuleCategory.WORLD);
    }

    private static SkyShaderModule active() {
        SkyShaderModule m = ModuleRegistry.get(SkyShaderModule.class);
        return m != null && m.isEnabled() && !failed && !ShaderPacks.active() ? m : null;
    }

    @Override public void onJoinWorld() { failed = false; }

    @Override
    public void onTick() {
        boolean on = active() != null;
        WorldParams.sky(on, on && !animation.get());
    }

    @Override
    public void onDisable() {
        WorldParams.sky(false, false);
    }

    /** Из SkyRendererMixin: нарисовать фон; true — ванильное небо не нужно. */
    public static boolean draw(RenderTarget target, SkyRenderState state) {
        SkyShaderModule m = active();
        if (m == null || target == null) return false;
        boolean overworld = state.skybox == DimensionType.Skybox.OVERWORLD;
        if (!overworld && (m.overworldOnly.get() || state.skybox != DimensionType.Skybox.END)) return false;
        var pipeline = OvPipelines.SKY[Math.max(0, m.preset.index())];
        try {
            var compiled = RenderSystem.getCompiledPipelineNullable(pipeline);
            if (compiled == null) {
                failed = true;
                OculusVisuals.LOGGER.warn("Шейдерное небо «{}» не собралось — модуль молчит до следующего входа в мир", m.preset.get());
                return false;
            }
            m.render(target, compiled);
            return true;
        } catch (Exception e) {
            failed = true;
            OculusVisuals.LOGGER.error("Шейдерное небо отключено из-за ошибки", e);
            return false;
        }
    }

    private void render(RenderTarget target, com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline compiled) {
        Minecraft mc = Minecraft.getInstance();
        CameraRenderState cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        float partial = mc.gameRenderer.gameRenderState().levelRenderState.worldPartialTicks;
        // проекция камеры без покачивания: небо не трясётся при ходьбе
        Matrix4f inverse = new Matrix4f(cam.projectionMatrix).mul(cam.viewRotationMatrix).invert();
        float time = animation.get() ? (float) ((System.nanoTime() - start) / 1.0e9 % 3600.0) * speed.getFloat() : STILL_TIME;
        var probe = mc.gameRenderer.mainCamera().attributeProbe();
        float sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial) * (float) (Math.PI / 180.0);
        float stars = probe.getValue(EnvironmentAttributes.STAR_BRIGHTNESS, partial);
        Vector3f sun = new Matrix4f().rotateY((float) Math.toRadians(-90)).rotateX(sunAngle).transformDirection(new Vector3f(0, 1, 0));
        float night = FxMath.clamp01(Math.max(stars * 2f, (0.1f - sun.y) * 4f));
        int c = tint.color();
        org.joml.Vector3fc fog = probe.getValue(EnvironmentAttributes.FOG_COLOR, partial);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(3 * VERTEX_BYTES);
            vertex(data, inverse, -1, -1, time, c, sun, night, fog);
            vertex(data, inverse, 3, -1, time, c, sun, night, fog);
            vertex(data, inverse, -1, 3, time, c, sun, night, fog);
            var vertices = encoder.transientMemory().uploadGpu(data.flip(), 16, GpuBuffer.USAGE_VERTEX);
            try (var pass = encoder.createRenderPass(() -> "OculusVisuals sky", target.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(compiled);
                pass.setVertexBuffer(0, vertices);
                pass.draw(3, 1, 0, 0);
            }
        }
    }

    /** Вершина: угол экрана, луч взгляда (разность точек на двух глубинах) + время, оттенок, солнце + ночь, туман. */
    private static void vertex(ByteBuffer b, Matrix4f inverse, float x, float y, float time, int c, Vector3f sun, float night, org.joml.Vector3fc fog) {
        Vector3f near = inverse.transformProject(new Vector3f(x, y, 0.75f));
        Vector3f ray = inverse.transformProject(new Vector3f(x, y, 0.25f)).sub(near);
        b.putFloat(x).putFloat(y);
        b.putFloat(ray.x).putFloat(ray.y).putFloat(ray.z).putFloat(time);
        b.putFloat(ColorUtil.red(c) / 255f).putFloat(ColorUtil.green(c) / 255f).putFloat(ColorUtil.blue(c) / 255f).putFloat(1f);
        b.putFloat(sun.x).putFloat(sun.y).putFloat(sun.z).putFloat(night);
        b.putFloat(fog.x()).putFloat(fog.y()).putFloat(fog.z()).putFloat(1f);
    }
}
