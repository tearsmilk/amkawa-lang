package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.particle.ParticleSystem;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;

/**
 * Волна при входе в мир: от игрока по земле разлетаются пунктирное и сплошное кольца,
 * вверх бьёт столб света, поднимается сканирующее кольцо и по спирали взлетают искры.
 * Эффект привязан к точке входа и длится заданное время.
 */
public class JoinWaveModule extends Module {
    private final NumberSetting size = add(new NumberSetting("Размер", "Как далеко разлетаются кольца", 5, 1.5, 12, 0.1, " бл"));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 2.4, 0.8, 6, 0.1, " с"));
    private final NumberSetting dashes = add(new NumberSetting("Штрихи", "Сколько штрихов в пунктирном кольце", 24, 8, 64, 1));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFD97757));
    private final ColorSetting color2 = add(new ColorSetting("Цвет 2", "", 0xFFFFE2B8));
    private final BooleanSetting beam = add(new BooleanSetting("Столб света", "", true));
    private final BooleanSetting scan = add(new BooleanSetting("Сканирующее кольцо", "", true));
    private final BooleanSetting sparks = add(new BooleanSetting("Искры", "", true));
    private final BooleanSetting respawn = add(new BooleanSetting("При возрождении", "Играть и после смерти / смены измерения", true));

    private Level lastLevel;
    private int lastPlayerId = Integer.MIN_VALUE;
    private long start = -1;
    private double ox, oy, oz;

    public JoinWaveModule() {
        super("JoinWave", "Волна входа", "Кольца света и искры, когда заходишь в мир", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisconnect() { lastLevel = null; lastPlayerId = Integer.MIN_VALUE; start = -1; }

    @Override
    public void onTick() {
        var p = mc().player;
        var level = mc().level;
        if (p == null || level == null) return;
        boolean joined = lastLevel == null;
        boolean changed = level != lastLevel || p.getId() != lastPlayerId;
        lastLevel = level;
        lastPlayerId = p.getId();
        if (changed && (joined || respawn.on())) play(p.getX(), p.getY(), p.getZ());
    }

    /** Запустить волну в точке (вызывается и вручную при включении модуля в мире). */
    private void play(double x, double y, double z) {
        start = Util.getMillis();
        ox = x; oy = y; oz = z;
        if (!sparks.on()) return;
        var rng = ParticleSystem.random();
        int c1 = color.color(), c2 = color2.color();
        for (int k = 0; k < 40; k++) {
            double a = k / 40.0 * Math.PI * 4 + rng.nextDouble() * 0.3;
            double r = 0.4 + rng.nextDouble() * 0.5;
            var pt = ParticleSystem.spawn(x + Math.cos(a) * r, y + 0.1 + k * 0.03, z + Math.sin(a) * r,
                    Math.cos(a + 1.4) * 0.09, 0.12 + rng.nextDouble() * 0.12, Math.sin(a + 1.4) * 0.09,
                    0.1f + rng.nextFloat() * 0.08f, ColorUtil.lerp(c1, c2, rng.nextFloat()), 30 + rng.nextInt(25), ParticleSystem.Shape.STAR);
            pt.gravity = 0.006f;
            pt.drag = 0.94f;
        }
    }

    @Override
    public void onEnable() {
        var p = mc().player;
        if (p != null) { lastLevel = mc().level; lastPlayerId = p.getId(); play(p.getX(), p.getY(), p.getZ()); }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (start < 0) return;
        float t = (Util.getMillis() - start) / (float) (duration.get() * 1000);
        if (t >= 1f) { start = -1; return; }
        int c1 = color.color(), c2 = color2.color();
        float r = size.getFloat();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer g = FxRender.glow(ctx);
        double y = oy + 0.04;

        // главное кольцо — пунктир, вылетает с замедлением
        float t1 = FxMath.clamp01(t / 0.7f);
        float r1 = 0.3f + FxMath.outCubic(t1) * r;
        float a1 = 1f - FxMath.smoothstep(0.5f, 1f, t1);
        int n = dashes.getInt();
        float spin = t * 0.8f;
        for (int k = 0; k < n; k++) {
            double a0 = spin + k * Math.PI * 2 / n, aEnd = a0 + Math.PI * 2 / n * 0.55;
            arc(pose, g, ox, y, oz, r1 - 0.07f, r1 + 0.07f, a0, aEnd, 3, ColorUtil.fade(c1, a1));
        }
        // второе кольцо — тонкое сплошное, с задержкой
        float t2 = FxMath.clamp01((t - 0.12f) / 0.75f);
        if (t2 > 0) {
            float r2 = 0.2f + FxMath.outCubic(t2) * r * 0.75f;
            int c = ColorUtil.fade(c2, (1f - t2) * 0.8f);
            FxRender.ring(pose, g, ox, y, oz, FxRender.AXIS_X, FxRender.AXIS_Z, r2 - 0.03f, r2 + 0.03f, 48, c, c);
            // мягкая заливка внутри кольца
            FxRender.ring(pose, g, ox, y - 0.005, oz, FxRender.AXIS_X, FxRender.AXIS_Z, 0f, r2, 48, ColorUtil.fade(c1, 0f), ColorUtil.fade(c1, (1f - t2) * 0.18f));
        }
        // столб света: два перекрещенных вертикальных градиента, сужаются и гаснут
        if (beam.on()) {
            float tb = FxMath.clamp01(t / 0.8f);
            float h = 2f + FxMath.outCubic(tb) * 10f, w = 0.45f * (1f - tb * 0.7f);
            float ab = (1f - tb) * 0.55f;
            for (int k = 0; k < 2; k++) {
                float ax = k == 0 ? w : 0, az = k == 0 ? 0 : w;
                int bottom = ColorUtil.fade(c2, ab), top = ColorUtil.fade(c1, 0f);
                g.addVertex(pose, (float) (ox - ax), (float) oy, (float) (oz - az)).setColor(bottom);
                g.addVertex(pose, (float) (ox + ax), (float) oy, (float) (oz + az)).setColor(bottom);
                g.addVertex(pose, (float) (ox + ax * 0.3), (float) (oy + h), (float) (oz + az * 0.3)).setColor(top);
                g.addVertex(pose, (float) (ox - ax * 0.3), (float) (oy + h), (float) (oz - az * 0.3)).setColor(top);
            }
        }
        // сканирующее кольцо поднимается вдоль игрока
        if (scan.on()) {
            float ts = FxMath.clamp01((t - 0.05f) / 0.6f);
            if (ts > 0 && ts < 1) {
                double sy = oy + FxMath.outCubic(ts) * 2.4;
                float rs = 0.8f;
                int c = ColorUtil.fade(c1, (float) Math.sin(Math.PI * ts) * 0.9f);
                for (int k = 0; k < 16; k++) {
                    double a0 = -t * 3 + k * Math.PI * 2 / 16;
                    arc(pose, g, ox, sy, oz, rs - 0.04f, rs + 0.04f, a0, a0 + Math.PI * 2 / 16 * 0.6, 2, c);
                }
            }
        }
        Render3D.end(ctx);
    }

    /** Горизонтальная дуга кольца от угла a0 до a1. */
    private static void arc(PoseStack.Pose p, VertexConsumer vc, double cx, double cy, double cz, float inner, float outer,
                            double a0, double a1, int steps, int color) {
        for (int s = 0; s < steps; s++) {
            double b0 = a0 + (a1 - a0) * s / steps, b1 = a0 + (a1 - a0) * (s + 1) / steps;
            float c0 = (float) Math.cos(b0), s0 = (float) Math.sin(b0), c1 = (float) Math.cos(b1), s1 = (float) Math.sin(b1);
            vc.addVertex(p, (float) (cx + c0 * inner), (float) cy, (float) (cz + s0 * inner)).setColor(color);
            vc.addVertex(p, (float) (cx + c0 * outer), (float) cy, (float) (cz + s0 * outer)).setColor(color);
            vc.addVertex(p, (float) (cx + c1 * outer), (float) cy, (float) (cz + s1 * outer)).setColor(color);
            vc.addVertex(p, (float) (cx + c1 * inner), (float) cy, (float) (cz + s1 * inner)).setColor(color);
        }
    }
}
