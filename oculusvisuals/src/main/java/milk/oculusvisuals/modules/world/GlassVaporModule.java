package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.systems.RenderSystem;
import milk.oculusvisuals.core.fx.FloatTexture;
import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.fx.WorldParams;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Стеклянный пар: за идущим игроком из земли выдуваются стеклянные капли и, покачиваясь, поднимаются и тают.
 * Каждая капля — эллипсоид в мире; здесь он проецируется в эллипс на экране (две полуоси из производной проекции),
 * а шейдер {@code ov_glass_vapor} складывает эллипсы в одно поле, как метаболлы, и преломляет картинку под ним.
 * Таблица {@code glass_vapor}: строка на каплю, 16 чисел (см. шейдер).
 */
public class GlassVaporModule extends Module implements PostFx.Effect {
    private static final Identifier CHAIN = PostFx.id("glass_vapor");
    private static final int WIDTH = 16;
    private static final int MAX_DROPS = 96;
    private static final float RADIUS_SCALE = 1.85f;

    private final NumberSetting density = add(new NumberSetting("Плотность", "Как близко друг к другу появляются капли", 5, 1, 12, 1));
    private final NumberSetting rate = add(new NumberSetting("Капель в секунду", "", 12, 4, 30, 1));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 0.3, 0.15, 0.55, 0.01));
    private final NumberSetting rise = add(new NumberSetting("Высота подъёма", "Как высоко поднимаются капли", 1.6, 0.6, 3.0, 0.1, " бл."));
    private final NumberSetting life = add(new NumberSetting("Время жизни", "Сколько капля поднимается", 1600, 900, 3000, 50, " мс"));
    private final NumberSetting refraction = add(new NumberSetting("Преломление", "Насколько стекло искажает мир за ним", 1.0, 0.2, 3.0, 0.1));
    private final NumberSetting ripple = add(new NumberSetting("Рябь", "Мелкие волны по стеклу", 1.0, 0.0, 3.0, 0.1));
    private final NumberSetting rim = add(new NumberSetting("Ободок", "Светлый край капли", 0.7, 0.0, 1.5, 0.05));
    private final NumberSetting chroma = add(new NumberSetting("Расщепление цвета", "Радужный край за стеклом", 0.35, 0.0, 1.0, 0.05));
    private final ColorSetting color = add(new ColorSetting("Цвет", "Можно цвет темы или радугу", 0xFFA0DCFF, false));
    private final BooleanSetting gradient = add(new BooleanSetting("Градиент", "Капли переливаются между двумя цветами", true));
    private final ColorSetting color2 = add(new ColorSetting("Второй цвет", "", 0xFFFFB0CB, false).visibleWhen(gradient::get));
    private final NumberSetting tint = add(new NumberSetting("Сила оттенка", "", 45, 0, 100, 1, "%"));
    private final BooleanSetting hideBehindWalls = add(new BooleanSetting("Прятать за стенами", "Стена перед каплей закрывает её", true));

    private final FloatTexture table = new FloatTexture("glass_vapor", WIDTH, MAX_DROPS);
    private final List<Drop> drops = new ArrayList<>();
    private final float[] data = new float[WIDTH * MAX_DROPS];
    private final Matrix4f viewProj = new Matrix4f();
    private final Matrix4f proj = new Matrix4f();
    private final Vector4f centerClip = new Vector4f();
    private final Vector4f axisClip = new Vector4f();
    private final long start = System.currentTimeMillis();
    private Vec3 lastPos, lastSpawn;
    private long nextBurst, seq;
    private int count;
    private float cu, cv, cdist, axisV;
    private float depthA, depthB, far, time;

    public GlassVaporModule() {
        super("GlassVapor", "Стеклянный пар", "За идущим игроком поднимаются стеклянные капли, преломляющие мир", ModuleCategory.WORLD);
        PostFx.register(this);
    }

    @Override public void onEnable() { reset(); }
    @Override public void onDisable() { reset(); }
    @Override public void onJoinWorld() { reset(); }
    @Override public void onDisconnect() { reset(); }

    private void reset() {
        drops.clear();
        lastPos = lastSpawn = null;
        nextBurst = seq = 0;
        count = 0;
    }

    @Override public boolean postActive() { return postEnabled() && count > 0; }
    @Override public boolean postEnabled() { return isEnabled() && inGame(); }
    @Override public void postTextures() { table.ensure(); }
    @Override public Identifier postChain() { return CHAIN; }
    @Override public int postOrder() { return 25; }
    @Override public boolean postNeedsDepth() { return hideBehindWalls.get(); }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        Minecraft mc = mc();
        if (mc.player == null || mc.level == null) { reset(); return; }
        long now = System.currentTimeMillis();
        float partial = mc.gameRenderer.gameRenderState().levelRenderState.worldPartialTicks;
        Vec3 pos = mc.player.getPosition(partial);
        if (lastPos != null) {
            double dx = pos.x - lastPos.x, dz = pos.z - lastPos.z;
            if (mc.player.onGround() && dx * dx + dz * dz > 1.0e-6) spawn(pos, now);
        }
        lastPos = pos;
        drops.removeIf(d -> now - d.born >= d.delay + d.burst + d.riseMs);
        count = pack(mc, now);
    }

    @Override
    public void postPrepare() {
        table.ensure();
        for (int i = 0; i < count * WIDTH; i++) table.put(i, data[i]);
        table.upload();
    }

    @Override
    public void postParams(float[] out) {
        out[0] = 0.016f * refraction.getFloat();
        out[1] = rim.getFloat();
        out[2] = Mth.clamp(tint.getFloat() / 100f, 0f, 1f);
        out[3] = 0.008f * ripple.getFloat();
        out[4] = hideBehindWalls.get() ? 1 : 0;
        out[5] = chroma.getFloat() * 0.6f;
        out[6] = time % 1000f;
        out[7] = far;
        out[8] = depthA;
        out[9] = depthB;
        out[10] = count;
    }

    // ------------------------------------------------------------------------------------- капли

    private void spawn(Vec3 pos, long now) {
        float spacing = Mth.clamp(1.5f / Math.max(1f, density.getFloat()), 0.1f, 1.5f);
        if (lastSpawn != null && lastSpawn.distanceToSqr(pos) < spacing * spacing) return;
        lastSpawn = pos;
        long s = seq++;
        long minStep = (long) (1000 / Math.max(1f, rate.getFloat()));
        long burstAt = Math.max(now + (long) (40 + 160 * hash(s + 2)), nextBurst);
        if (burstAt - now > 350) return; // не копим очередь, если идём быстро
        nextBurst = burstAt + (long) (minStep * (0.85f + 0.3f * hash(s + 11)));
        Drop d = new Drop();
        d.x = pos.x + (hash(s) - 0.5f) * 0.9f;
        d.y = pos.y + 0.02;
        d.z = pos.z + (hash(s + 1) - 0.5f) * 0.9f;
        d.born = now;
        d.delay = burstAt - now;
        d.burst = 320 * (0.8f + 0.4f * hash(s + 3));
        d.riseMs = life.getFloat() * (0.85f + 0.3f * hash(s + 4));
        d.radius = size.getFloat() * (0.75f + 0.5f * hash(s + 6));
        d.colorPos = (s * 30 % 360) / 360f;
        d.riseMul = 0.85f + hash(s + 7) * 0.35f;
        d.wobAmp = 0.1f + hash(s + 8) * 0.12f;
        d.wobSpeed = 1.6f + hash(s + 9) * 1.8f;
        d.phase = hash(s + 10) * (float) (Math.PI * 2);
        drops.add(d);
        while (drops.size() > MAX_DROPS) drops.removeFirst();
    }

    /** Капли → эллипсы на экране в {@link #data}; возвращает их число. */
    private int pack(Minecraft mc, long now) {
        if (drops.isEmpty()) return 0;
        Vec3 cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
        WorldParams.viewProjection(viewProj);
        WorldParams.projection(proj);
        far = Math.max(192, (mc.options.getEffectiveRenderDistance() + 1) * 16f);
        time = (now - start) / 1000f;
        Arrays.fill(data, 0);
        int n = 0;
        for (int i = drops.size() - 1; i >= 0 && n < MAX_DROPS; i--) {
            Drop d = drops.get(i);
            float age = now - d.born;
            if (age < d.delay) continue;
            float rx, ry, h, env, wobble;
            if (age < d.delay + d.burst) {
                // выдувание: капля растёт из земли
                float b = smooth((age - d.delay) / d.burst);
                rx = d.radius * b;
                ry = rx * (0.55f + 0.3f * b);
                h = ry * 0.55f;
                env = smooth(Math.min(b * 2, 1));
                wobble = 0.15f * b;
            } else {
                // подъём: капля вытягивается, сжимается и тает к концу
                float r = (age - d.delay - d.burst) / d.riseMs;
                rx = d.radius * (1 - 0.45f * r);
                float stretch = (float) Math.sin(Math.PI * smooth(Math.min(r * 1.2f, 1)));
                ry = rx * (0.85f + 1.15f * stretch);
                h = d.radius * 0.85f * 0.55f + rise.getFloat() * d.riseMul * (float) Math.pow(r, 1.3);
                env = 1 - smooth(Mth.clamp((r - 0.72f) / 0.28f, 0, 1));
                wobble = 0.15f + 0.85f * r;
            }
            if (env <= 0.01f || rx <= 0.01f) continue;
            float wt = now * 0.001f;
            float wx = (float) (Math.sin(wt * d.wobSpeed + d.phase) * d.wobAmp * wobble);
            float wz = (float) (Math.cos(wt * d.wobSpeed * 0.83f + d.phase * 1.7f) * d.wobAmp * wobble);
            int c1 = color.color(d.colorPos);
            int rgb = gradient.get() ? ColorUtil.lerp(c1, color2.color(d.colorPos), 0.5f + 0.5f * (float) Math.sin(time * 0.8 + d.colorPos * 6.283)) : c1;
            rgb = ColorUtil.lerp(rgb, 0xFFFFFFFF, 0.2f);
            n = packEllipsoid(n, cam, d.x + wx, d.y + h, d.z + wz, rx * RADIUS_SCALE, ry * RADIUS_SCALE, env, d.phase, rgb);
        }
        // глубина = A + B / расстояние: из проекции (z_clip = m22·z + m32, w = −z)
        boolean zeroOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        depthA = zeroOne ? -proj.m22() : 0.5f - 0.5f * proj.m22();
        depthB = zeroOne ? proj.m32() : 0.5f * proj.m32();
        return n;
    }

    private int packEllipsoid(int n, Vec3 cam, double wx, double wy, double wz, float axz, float ay, float envIn, float phase, int rgb) {
        float x = (float) (wx - cam.x), y = (float) (wy - cam.y), z = (float) (wz - cam.z);
        float half = Math.max(axz, ay) * 0.55f;
        float env = envIn * smooth(Mth.clamp(((float) Math.sqrt(x * x + y * y + z * z) - half - 0.6f) / 0.75f, 0, 1));
        if (env <= 0.01f || !projectCenter(x, y, z)) return n;
        // три полуоси эллипсоида на экране; их сумма квадратов — матрица эллипса, её собственные векторы — оси
        float e1x = axisU(axz, 0, 0), e1y = axisV;
        float e2x = axisU(0, ay, 0), e2y = axisV;
        float e3x = axisU(0, 0, axz), e3y = axisV;
        float bxx = e1x * e1x + e2x * e2x + e3x * e3x;
        float bxy = e1x * e1y + e2x * e2y + e3x * e3y;
        float byy = e1y * e1y + e2y * e2y + e3y * e3y;
        float mid = 0.5f * (bxx + byy);
        float disc = (float) Math.sqrt(0.25f * (bxx - byy) * (bxx - byy) + bxy * bxy);
        float l1sq = mid + disc, l2sq = Math.max(mid - disc, 1e-12f);
        float l1 = (float) Math.sqrt(l1sq), l2 = (float) Math.sqrt(l2sq);
        if (l1 < 1e-5f || l2 < 1e-5f) return n;
        env *= 1 - smooth(Mth.clamp((Math.max(l1, l2) - 0.5f) / 0.35f, 0, 1)); // слишком большие на экране гаснут
        float ext = (l1 + l2) * 1.5f + 0.05f;
        if (env <= 0.01f || cu < -ext || cu > 1 + ext || cv < -ext || cv > 1 + ext) return n;
        float vx, vy;
        if (Math.abs(bxy) > 1e-10f) { vx = bxy; vy = l1sq - bxx; }
        else if (bxx >= byy) { vx = 1; vy = 0; }
        else { vx = 0; vy = 1; }
        float vl = (float) Math.sqrt(vx * vx + vy * vy);
        if (vl < 1e-12f) { vx = 1; vy = 0; vl = 1; }
        vx /= vl;
        vy /= vl;
        int b = n * WIDTH;
        data[b] = cu;
        data[b + 1] = cv;
        data[b + 2] = cdist;
        data[b + 3] = env;
        data[b + 4] = vx * l1;
        data[b + 5] = vy * l1;
        data[b + 6] = -vy * l2;
        data[b + 7] = vx * l2;
        data[b + 9] = phase;
        data[b + 10] = 0.1f;
        data[b + 11] = 1;
        data[b + 12] = ColorUtil.red(rgb) / 255f;
        data[b + 13] = ColorUtil.green(rgb) / 255f;
        data[b + 14] = ColorUtil.blue(rgb) / 255f;
        return n + 1;
    }

    private boolean projectCenter(float x, float y, float z) {
        centerClip.set(x, y, z, 1);
        viewProj.transform(centerClip);
        if (centerClip.w <= 0.05f || centerClip.w > far) return false;
        float iw = 1 / centerClip.w;
        cu = centerClip.x * iw * 0.5f + 0.5f;
        cv = centerClip.y * iw * 0.5f + 0.5f;
        cdist = centerClip.w;
        return true;
    }

    /** Экранная проекция смещения от центра (производная перспективы): u в ответе, v — в {@link #axisV}. */
    private float axisU(float ax, float ay, float az) {
        axisClip.set(ax, ay, az, 0);
        viewProj.transform(axisClip);
        float iw2 = 1 / (centerClip.w * centerClip.w);
        axisV = 0.5f * (axisClip.y * centerClip.w - centerClip.y * axisClip.w) * iw2;
        return 0.5f * (axisClip.x * centerClip.w - centerClip.x * axisClip.w) * iw2;
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    private static float hash(long v) {
        long n = (v ^ v >>> 33) * -336448155523654707L;
        n ^= n >>> 33;
        return (float) (n >>> 8 & 0xFFFFFFL) / 1.6777216E7f;
    }

    private static final class Drop {
        double x, y, z;
        long born;
        float delay, burst, riseMs, radius, colorPos, riseMul, wobAmp, wobSpeed, phase;
    }
}
