package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Ночное небо: свои мерцающие звёзды разных цветов, Млечный путь, полярное сияние на севере
 * и падающие звёзды, плюс ярче ванильные звёзды и ночной оттенок неба. Звёзды вращаются вместе
 * с ванильным небом (атрибут STAR_ANGLE), рисуются аддитивно на «куполе» у края прорисовки,
 * поэтому рельеф их закрывает. Только в измерениях с обычным небом, только ночью.
 */
public class NightSkyModule extends Module {
    private static final int MAX_STARS = 3000;
    private static NightSkyModule instance;

    private final NumberSetting stars = add(new NumberSetting("Звёзды", "Сколько своих звёзд", 1200, 0, MAX_STARS, 50));
    private final NumberSetting brightness = add(new NumberSetting("Яркость", "", 1.0, 0.1, 2.0, 0.05));
    private final NumberSetting starSize = add(new NumberSetting("Размер звёзд", "", 1.0, 0.4, 3.0, 0.05));
    private final NumberSetting twinkle = add(new NumberSetting("Мерцание", "", 0.6, 0.0, 1.0, 0.05));
    private final BooleanSetting milkyWay = add(new BooleanSetting("Млечный путь", "Полоса из множества слабых звёзд", true));
    private final NumberSetting vanilla = add(new NumberSetting("Ванильные звёзды", "Множитель яркости ванильных звёзд", 1.6, 0.0, 3.0, 0.05));
    private final BooleanSetting aurora = add(new BooleanSetting("Полярное сияние", "Занавеси света на севере", true));
    private final NumberSetting auroraPower = add(new NumberSetting("Яркость сияния", "", 1.0, 0.1, 2.0, 0.05).visibleWhen(aurora::on));
    private final NumberSetting auroraSpeed = add(new NumberSetting("Скорость сияния", "", 0.6, 0.05, 2.0, 0.05).visibleWhen(aurora::on));
    private final ColorSetting auroraLow = add(new ColorSetting("Цвет сияния снизу", "", 0xFF3DFF9A).visibleWhen(aurora::on));
    private final ColorSetting auroraHigh = add(new ColorSetting("Цвет сияния сверху", "", 0xFFB45CFF).visibleWhen(aurora::on));
    private final BooleanSetting falling = add(new BooleanSetting("Падающие звёзды", "", true));
    private final NumberSetting tint = add(new NumberSetting("Ночной оттенок", "Насколько ночное небо уходит в цвет", 0.3, 0.0, 1.0, 0.05));
    private final ColorSetting tintColor = add(new ColorSetting("Цвет ночи", "", 0xFF101A3C, false).visibleWhen(() -> tint.get() > 0));

    // неподвижный «каталог» звёзд: направления, размеры, цвета, фазы
    private final float[] dir = new float[(MAX_STARS + 1500) * 3];
    private final float[] mag = new float[MAX_STARS + 1500];
    private final int[] col = new int[MAX_STARS + 1500];
    private final float[] phase = new float[MAX_STARS + 1500];

    private static final int METEORS = 4;
    private final float[][] meteor = new float[METEORS][8]; // dir xyz, move xyz, age, life
    private final Random rng = new Random();

    private float rawStars; // ванильная яркость звёзд до множителя — по ней понимаем, ночь ли
    private int ticks;

    public NightSkyModule() {
        super("NightSky", "Ночное небо", "Звёзды, Млечный путь, полярное сияние и падающие звёзды ночью", ModuleCategory.WORLD);
        instance = this;
        Random r = new Random(0x5EED5L);
        int n = MAX_STARS + 1500;
        Vector3f band = new Vector3f(0.3f, 0.85f, 0.42f).normalize(); // ось, перпендикулярная Млечному пути
        Vector3f t1 = new Vector3f(band).cross(0, 0, 1).normalize(), t2 = new Vector3f(band).cross(t1).normalize();
        for (int i = 0; i < n; i++) {
            float x, y, z;
            if (i < MAX_STARS) {
                // равномерно по сфере
                float u = r.nextFloat() * 2 - 1, a = r.nextFloat() * 6.2831855f, s = (float) Math.sqrt(1 - u * u);
                x = s * (float) Math.cos(a); y = u; z = s * (float) Math.sin(a);
                mag[i] = (float) Math.pow(r.nextFloat(), 3) * 0.8f + 0.2f;
                float hue = r.nextFloat();
                col[i] = hue < 0.15f ? 0xFFFFD9A8 : hue < 0.35f ? 0xFFBFD4FF : 0xFFF4F6FF;
            } else {
                // Млечный путь: около большого круга с гауссовым разбросом
                float a = r.nextFloat() * 6.2831855f, off = (float) r.nextGaussian() * 0.12f;
                Vector3f v = new Vector3f(t1).mul((float) Math.cos(a)).add(new Vector3f(t2).mul((float) Math.sin(a))).add(new Vector3f(band).mul(off)).normalize();
                x = v.x; y = v.y; z = v.z;
                mag[i] = 0.12f + r.nextFloat() * 0.3f;
                col[i] = r.nextFloat() < 0.5f ? 0xFFE6E0FF : 0xFFFFF2E0;
            }
            dir[i * 3] = x; dir[i * 3 + 1] = y; dir[i * 3 + 2] = z;
            phase[i] = r.nextFloat() * 100f;
        }
    }

    /** Подмена атрибутов камеры: яркость ванильных звёзд и ночной оттенок неба. */
    public static Object attribute(EnvironmentAttribute<?> attribute, Object value) {
        NightSkyModule m = instance;
        if (m == null) return value;
        if (attribute == EnvironmentAttributes.STAR_BRIGHTNESS && value instanceof Float f) {
            m.rawStars = f;
            if (m.isEnabled()) return Math.min(1f, f * m.vanilla.getFloat());
        } else if (m.isEnabled() && attribute == EnvironmentAttributes.SKY_COLOR && value instanceof Integer c && m.tint.get() > 0) {
            return WorldFx.mixRgb(c, m.tintColor.color(), m.night() * m.tint.getFloat());
        }
        return value;
    }

    private float night() { return FxMath.clamp01(rawStars / 0.5f); }

    @Override
    public void onTick() {
        ticks++;
        float n = night();
        for (float[] m : meteor) {
            if (m[7] > 0) { if (++m[6] >= m[7]) m[7] = 0; continue; }
            if (!falling.on() || n < 0.6f || rng.nextFloat() > 0.004f) continue;
            // старт в верхней полусфере, движение по касательной вниз
            float a = rng.nextFloat() * 6.2831855f, el = 0.35f + rng.nextFloat() * 0.5f;
            Vector3f d = new Vector3f((float) Math.cos(a) * (float) Math.cos(el), (float) Math.sin(el), (float) Math.sin(a) * (float) Math.cos(el));
            Vector3f mv = new Vector3f(rng.nextFloat() - 0.5f, -0.6f, rng.nextFloat() - 0.5f);
            mv.sub(new Vector3f(d).mul(mv.dot(d))).normalize().mul(0.012f + rng.nextFloat() * 0.01f);
            m[0] = d.x; m[1] = d.y; m[2] = d.z; m[3] = mv.x; m[4] = mv.y; m[5] = mv.z; m[6] = 0; m[7] = 14 + rng.nextInt(12);
        }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        var mc = mc();
        var level = mc.level;
        if (level == null || level.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) return;
        float pt = Render3D.partial();
        var camera = mc.gameRenderer.getMainCamera();
        camera.attributeProbe().getValue(EnvironmentAttributes.STAR_BRIGHTNESS, pt); // обновляет rawStars через хук
        float n = night() * (1f - level.getRainLevel(pt));
        if (n <= 0.01f) return;
        float starAngle = camera.attributeProbe().getValue(EnvironmentAttributes.STAR_ANGLE, pt) * (float) (Math.PI / 180.0);
        Quaternionf sky = new Quaternionf().rotateY((float) Math.toRadians(-90)).rotateX(starAngle);
        Vec3 cam = Render3D.cameraPos(ctx);
        float radius = Math.max(64f, mc.options.getEffectiveRenderDistance() * 16f - 8f);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        double time = ticks + pt;

        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer g = FxRender.glow(ctx);
        Vector3f v = new Vector3f();
        int count = stars.getInt() + (milkyWay.on() ? 1500 : 0);
        float bright = brightness.getFloat() * n, tw = twinkle.getFloat();
        float baseSize = radius * 0.0032f * starSize.getFloat();
        for (int k = 0; k < count; k++) {
            int i = k < stars.getInt() ? k : MAX_STARS + (k - stars.getInt());
            v.set(dir[i * 3], dir[i * 3 + 1], dir[i * 3 + 2]).rotate(sky);
            if (v.y < -0.05f || v.dot(fwd) < 0.2f) continue;
            float horizon = FxMath.smoothstep(-0.02f, 0.18f, v.y);
            float flick = 1f - tw * 0.5f * (1f + (float) Math.sin(time * (0.08 + (phase[i] % 1f) * 0.15) + phase[i]));
            float a = mag[i] * bright * horizon * flick;
            if (a <= 0.02f) continue;
            double x = cam.x + v.x * radius, y = cam.y + v.y * radius, z = cam.z + v.z * radius;
            float s = baseSize * (0.6f + mag[i]);
            FxRender.billboard(pose, g, left, up, x, y, z, s, s, 0.785f, ColorUtil.fade(col[i], FxMath.clamp01(a)));
            if (mag[i] > 0.75f) // самые яркие — с лёгким ореолом
                FxRender.billboard(pose, g, left, up, x, y, z, s * 3.5f, s * 3.5f, 0f, ColorUtil.fade(col[i], FxMath.clamp01(a) * 0.12f));
        }
        if (aurora.on()) drawAurora(pose, g, cam, radius * 0.92f, time, n);
        if (falling.on()) {
            for (float[] m : meteor) {
                if (m[7] <= 0) continue;
                float t = (m[6] + pt) / m[7];
                float a = (float) Math.sin(Math.PI * t) * n;
                Vector3f head = new Vector3f(m[0] + m[3] * (m[6] + pt), m[1] + m[4] * (m[6] + pt), m[2] + m[5] * (m[6] + pt)).normalize();
                Vector3f tail = new Vector3f(head).sub(new Vector3f(m[3], m[4], m[5]).mul(7f)).normalize();
                streak(pose, g, cam, head.mul(radius), tail.mul(radius), radius * 0.004f, ColorUtil.fade(0xFFF4F7FF, a), ColorUtil.fade(0xFFB8C8FF, 0f));
            }
        }
        Render3D.end(ctx);
    }

    /** Полоска от головы к хвосту, развёрнутая к камере, с градиентом. */
    private static void streak(PoseStack.Pose p, VertexConsumer vc, Vec3 cam, Vector3f head, Vector3f tail, float w, int cHead, int cTail) {
        Vector3f d = new Vector3f(head).sub(tail);
        Vector3f side = d.cross(head, new Vector3f());
        if (side.lengthSquared() < 1e-8f) return;
        side.normalize().mul(w);
        vc.addVertex(p, (float) cam.x + tail.x, (float) cam.y + tail.y, (float) cam.z + tail.z).setColor(cTail);
        vc.addVertex(p, (float) cam.x + head.x - side.x, (float) cam.y + head.y - side.y, (float) cam.z + head.z - side.z).setColor(cHead);
        vc.addVertex(p, (float) cam.x + head.x + side.x, (float) cam.y + head.y + side.y, (float) cam.z + head.z + side.z).setColor(cHead);
        vc.addVertex(p, (float) cam.x + tail.x, (float) cam.y + tail.y, (float) cam.z + tail.z).setColor(cTail);
    }

    /** Занавеси сияния: дуга над северным горизонтом из вертикальных полос с волнами по высоте и яркости. */
    private void drawAurora(PoseStack.Pose p, VertexConsumer vc, Vec3 cam, float radius, double time, float night) {
        int seg = 64;
        float sp = auroraSpeed.getFloat();
        float power = auroraPower.getFloat() * night;
        int low = auroraLow.color(), high = auroraHigh.color();
        float[] px = new float[seg + 1], pz = new float[seg + 1], h0 = new float[seg + 1], h1 = new float[seg + 1], br = new float[seg + 1];
        for (int k = 0; k <= seg; k++) {
            float u = k / (float) seg;
            double az = Math.toRadians(-75 + 150 * u) + 0.05 * Math.sin(time * 0.02 * sp + u * 9);
            // север = −Z; азимут отсчитываем от него
            float dx = (float) Math.sin(az), dz = (float) -Math.cos(az);
            float wave = (float) Math.sin(time * 0.03 * sp + u * 14) * 0.5f + (float) Math.sin(time * 0.017 * sp + u * 31 + 1.7) * 0.5f;
            float base = (float) Math.toRadians(10 + 3 * Math.sin(u * 5 + time * 0.01 * sp));
            float top = base + (float) Math.toRadians(16 + 9 * wave);
            px[k] = dx; pz[k] = dz; h0[k] = base; h1[k] = top;
            float edge = FxMath.smoothstep(0f, 0.15f, u) * FxMath.smoothstep(0f, 0.15f, 1 - u);
            br[k] = edge * (0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(time * 0.05 * sp + u * 23)));
        }
        for (int k = 0; k < seg; k++) {
            for (int part = 0; part < 2; part++) {
                // нижняя половина: яркая полоса цвета «снизу»; верхняя: переход в цвет «сверху» и в прозрачность
                float fa = part == 0 ? 0f : 0.35f, fb = part == 0 ? 0.35f : 1f;
                int ca0 = auroraColor(low, high, fa, br[k] * power), ca1 = auroraColor(low, high, fa, br[k + 1] * power);
                int cb0 = auroraColor(low, high, fb, br[k] * power), cb1 = auroraColor(low, high, fb, br[k + 1] * power);
                vertex(p, vc, cam, radius, px[k], pz[k], h0[k] + (h1[k] - h0[k]) * fa, ca0);
                vertex(p, vc, cam, radius, px[k + 1], pz[k + 1], h0[k + 1] + (h1[k + 1] - h0[k + 1]) * fa, ca1);
                vertex(p, vc, cam, radius, px[k + 1], pz[k + 1], h0[k + 1] + (h1[k + 1] - h0[k + 1]) * fb, cb1);
                vertex(p, vc, cam, radius, px[k], pz[k], h0[k] + (h1[k] - h0[k]) * fb, cb0);
            }
        }
    }

    private static int auroraColor(int low, int high, float f, float a) {
        float alpha = f < 0.35f ? FxMath.smoothstep(0f, 0.12f, f) * 0.5f + 0.5f : 1f - FxMath.smoothstep(0.35f, 1f, f);
        if (f == 0f) alpha = 0.15f;
        return ColorUtil.fade(ColorUtil.lerp(low, high, FxMath.smoothstep(0.2f, 1f, f)), FxMath.clamp01(alpha * a * 0.55f));
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer vc, Vec3 cam, float r, float dx, float dz, float elev, int color) {
        float c = (float) Math.cos(elev), s = (float) Math.sin(elev);
        vc.addVertex(p, (float) (cam.x + dx * c * r), (float) (cam.y + s * r), (float) (cam.z + dz * c * r)).setColor(color);
    }
}
