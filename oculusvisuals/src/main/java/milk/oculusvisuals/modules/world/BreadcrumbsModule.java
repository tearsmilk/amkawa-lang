package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * «Хлебные крошки»: светящаяся линия вдоль пройденного тобой пути (только свой путь).
 * Точки в кольцевом буфере фиксированного размера; старые части линии гаснут со временем,
 * у ног линия растворяется, чтобы не мешать. Видна только там, где её не загораживают блоки.
 */
public class BreadcrumbsModule extends Module {
    private static final int CAP = 4096;
    private static final double SPACING = 0.4;

    private final NumberSetting maxLength = add(new NumberSetting("Длина", "Сколько блоков пути помнить", 150, 20, 1000, 10, " бл"));
    private final NumberSetting lifetime = add(new NumberSetting("Время жизни", "Через сколько секунд часть линии гаснет", 120, 10, 900, 10, " с"));
    private final NumberSetting width = add(new NumberSetting("Толщина", "", 0.06, 0.02, 0.25, 0.01));
    private final NumberSetting lift = add(new NumberSetting("Высота", "Над ногами", 0.1, 0.0, 1.8, 0.05, " бл"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "Новая часть пути", 0xE6D97757));
    private final ColorSetting color2 = add(new ColorSetting("Цвет хвоста", "Старая часть пути", 0x80E8B84A));
    private final BooleanSetting glow = add(new BooleanSetting("Свечение", "Мягкий ореол вокруг линии", true));
    private final BooleanSetting dots = add(new BooleanSetting("Точки", "Светящиеся точки вдоль линии", false));

    private final double[] xs = new double[CAP], ys = new double[CAP], zs = new double[CAP];
    private final long[] times = new long[CAP];
    private final boolean[] breaks = new boolean[CAP]; // разрыв перед точкой (телепорт / смерть)
    private int head, size;

    public BreadcrumbsModule() {
        super("Breadcrumbs", "Хлебные крошки", "Светящаяся линия вдоль пройденного пути", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisable() { size = 0; }
    @Override public void onJoinWorld() { size = 0; }
    @Override public void onDisconnect() { size = 0; }

    private int index(int k) { return (head - size + k + CAP * 2) % CAP; } // k = 0 — самая старая точка

    @Override
    public void onTick() {
        var p = mc().player;
        if (p == null) return;
        long now = Util.getMillis();
        double y = p.getY() + lift.get();
        if (size > 0) {
            int last = index(size - 1);
            double dx = p.getX() - xs[last], dy = y - ys[last], dz = p.getZ() - zs[last];
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 < SPACING * SPACING) { trim(now); return; }
            push(p.getX(), y, p.getZ(), now, d2 > 16 * 16 || p.isDeadOrDying());
        } else push(p.getX(), y, p.getZ(), now, true);
        trim(now);
    }

    private void push(double x, double y, double z, long t, boolean brk) {
        xs[head] = x; ys[head] = y; zs[head] = z; times[head] = t; breaks[head] = brk;
        head = (head + 1) % CAP;
        if (size < CAP) size++;
    }

    private void trim(long now) {
        int maxPoints = (int) Math.min(CAP, maxLength.get() / SPACING);
        long life = (long) (lifetime.get() * 1000);
        while (size > 0 && (size > maxPoints || now - times[index(0)] > life)) size--;
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (size < 2) return;
        var p = mc().player;
        if (p == null) return;
        long now = Util.getMillis();
        float life = (float) (lifetime.get() * 1000);
        Vec3 cam = Render3D.cameraPos(ctx);
        Vec3 feet = Render3D.lerpPos(p, Render3D.partial());
        int c1 = color.color(), c2 = color2.color();
        float w = width.getFloat() * 0.5f;
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        drawRibbon(pose, vc, cam, feet, now, life, c1, c2, w, 1f);
        if (glow.on() || dots.on()) {
            VertexConsumer g = FxRender.glow(ctx); // закрывает пачку обычных квадов — дальше рисуем только свечение
            if (glow.on()) drawRibbon(pose, g, cam, feet, now, life, c1, c2, w * 4f, 0.22f);
            if (dots.on()) {
                Vector3f left = Render3D.left(ctx), up = Render3D.up(ctx);
                for (int k = 0; k < size; k += 5) {
                    int i = index(k);
                    float a = fade(i, k, now, life, feet);
                    if (a <= 0.02f) continue;
                    int c = ColorUtil.fade(ColorUtil.lerp(c2, c1, k / (float) size), a * 0.8f);
                    FxRender.billboard(pose, g, left, up, xs[i], ys[i], zs[i], w * 6, w * 6, 0.785f, c);
                }
            }
        }
        Render3D.end(ctx);
    }

    private float fade(int i, int k, long now, float life, Vec3 feet) {
        float age = (now - times[i]) / life;
        float a = 1f - FxMath.smoothstep(0.75f, 1f, age);
        double dx = xs[i] - feet.x, dz = zs[i] - feet.z;
        a *= FxMath.smoothstep(0.6f, 2.0f, (float) Math.sqrt(dx * dx + dz * dz)); // у ног растворяется
        a *= FxMath.smoothstep(0f, 8f, k); // мягкий конец хвоста
        return a;
    }

    /** Лента, развёрнутая к камере, с градиентом от хвоста к голове. */
    private void drawRibbon(PoseStack.Pose pose, VertexConsumer vc, Vec3 cam, Vec3 feet, long now, float life, int c1, int c2, float w, float alphaMul) {
        Vector3f seg = new Vector3f(), view = new Vector3f(), side = new Vector3f();
        for (int k = 0; k < size - 1; k++) {
            int i = index(k), j = index(k + 1);
            if (breaks[j]) continue;
            float ai = fade(i, k, now, life, feet) * alphaMul, aj = fade(j, k + 1, now, life, feet) * alphaMul;
            if (ai <= 0.01f && aj <= 0.01f) continue;
            seg.set((float) (xs[j] - xs[i]), (float) (ys[j] - ys[i]), (float) (zs[j] - zs[i]));
            view.set((float) (xs[i] - cam.x), (float) (ys[i] - cam.y), (float) (zs[i] - cam.z));
            seg.cross(view, side);
            if (side.lengthSquared() < 1e-10f) continue;
            side.normalize().mul(w);
            int ci = ColorUtil.fade(ColorUtil.lerp(c2, c1, k / (float) size), ai);
            int cj = ColorUtil.fade(ColorUtil.lerp(c2, c1, (k + 1) / (float) size), aj);
            vc.addVertex(pose, (float) xs[i] - side.x, (float) ys[i] - side.y, (float) zs[i] - side.z).setColor(ci);
            vc.addVertex(pose, (float) xs[i] + side.x, (float) ys[i] + side.y, (float) zs[i] + side.z).setColor(ci);
            vc.addVertex(pose, (float) xs[j] + side.x, (float) ys[j] + side.y, (float) zs[j] + side.z).setColor(cj);
            vc.addVertex(pose, (float) xs[j] - side.x, (float) ys[j] - side.y, (float) zs[j] - side.z).setColor(cj);
        }
    }
}
