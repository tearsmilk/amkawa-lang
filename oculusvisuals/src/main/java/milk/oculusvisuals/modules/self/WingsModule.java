package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.BodyContext;
import milk.oculusvisuals.core.render.BodyCosmetic;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Spring;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Крылья за спиной: перьевые («Ангел»), перепончатые («Демон») или «Бабочка». Каждое крыло — плоскость,
 * повёрнутая вокруг вертикальной оси у лопатки; взмах — синус, в воздухе чаще и шире, в полёте на элитрах крылья
 * раскрыты, при приседании сложены. Переходы сглажены.
 */
public class WingsModule extends Module implements BodyCosmetic {
    private final SelectSetting style = add(new SelectSetting("Стиль", "", "Ангел", "Ангел", "Демон", "Бабочка"));
    private final ColorSetting color = add(new ColorSetting("Основной цвет", "Перья / перепонка / крыло", 0xF2F4F0FF));
    private final ColorSetting edge = add(new ColorSetting("Цвет краёв", "Кончики перьев / кости / узор", 0xFFD97757));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.5, 1.8, 0.05, "×"));
    private final NumberSetting flap = add(new NumberSetting("Взмах", "Амплитуда взмахов", 1.0, 0, 2, 0.05));
    private final NumberSetting speed = add(new NumberSetting("Скорость взмаха", "", 1.0, 0.2, 3, 0.05, "×"));
    private final BooleanSetting glow = add(new BooleanSetting("Свечение", "Светящиеся края", true));
    private final BooleanSetting hideWithElytra = add(new BooleanSetting("Прятать с элитрами", "Не рисовать, если надеты элитры", true));
    private final Wearers who = new Wearers(true).addTo(this::add);

    private final Map<Integer, WingState> states = new HashMap<>();
    private final Mesh mesh = new Mesh(), shine = new Mesh();

    public WingsModule() {
        super("Wings", "Крылья", "Машущие крылья за спиной: ангел, демон или бабочка", ModuleCategory.VISUALS);
        edge.setMode(ColorSetting.Mode.THEME);
    }

    @Override public boolean wears(Player p) { return who.wears(p); }
    @Override public void onDisable() { states.clear(); }
    @Override public void onDisconnect() { states.clear(); }

    @Override
    public void submitBody(BodyContext ctx) {
        if (hideWithElytra.on() && ctx.elytra()) return;
        if (states.size() > 64) states.clear();
        WingState st = states.computeIfAbsent(ctx.player().getId(), id -> new WingState());
        long now = System.nanoTime();
        float dt = st.last == 0 ? 0f : Math.min((now - st.last) / 1.0e9f, 0.1f);
        st.last = now;

        Player p = ctx.player();
        boolean gliding = ctx.state().isFallFlying;
        boolean airborne = p.getAbilities().flying || !p.onGround() && !gliding && !p.isPassenger();
        boolean crouch = ctx.state().isCrouching;
        boolean butterfly = style.is("Бабочка");
        float targetSweep = gliding ? 4f : crouch ? 62f : butterfly ? 18f : 26f;
        float targetAmp = (gliding ? 3f : crouch ? 2f : airborne ? 34f : 11f) * flap.getFloat();
        float targetFreq = (gliding ? 6f : airborne ? 9f : 2.1f) * speed.getFloat() * (butterfly ? 1.4f : 1f);
        st.sweep = Spring.approach(st.sweep == 0 ? targetSweep : st.sweep, targetSweep, 6f, dt);
        st.amp = Spring.approach(st.amp, targetAmp, 4f, dt);
        st.freq = Spring.approach(st.freq == 0 ? targetFreq : st.freq, targetFreq, 3f, dt);
        st.phase += st.freq * dt;
        float beat = (float) Math.sin(st.phase);

        ctx.toBody();
        float zBack = ctx.chestArmor() ? 0.2f : 0.15f;
        float s = size.getFloat() * (butterfly ? 0.85f : 1f);
        int main = color.color(), rim = edge.color();
        mesh.reset();
        shine.reset();
        for (int side = -1; side <= 1; side += 2) {
            float sweep = (float) Math.toRadians(st.sweep + st.amp * beat);
            // u — вдоль крыла наружу (с заносом назад), v — вверх, w — нормаль к плоскости крыла
            Vector3f u = new Vector3f(side * (float) Math.cos(sweep), 0f, (float) Math.sin(sweep));
            Vector3f v = new Vector3f(0f, 1f, gliding ? 0.25f : 0.08f).normalize();
            Vector3f w = new Vector3f(u).cross(v).normalize();
            if (w.z < 0) w.negate(); // глубина слоёв — всегда наружу, от спины
            Vector3f root = new Vector3f(side * 0.05f, -0.24f, zBack);
            Plane pl = new Plane(root, u.mul(s), v.mul(s), w);
            switch (style.get()) {
                case "Демон" -> demon(pl, main, rim, ctx);
                case "Бабочка" -> butterfly(pl, main, rim, ctx);
                default -> angel(pl, main, rim, ctx);
            }
        }
        mesh.submit(ctx.collector(), ctx.ps(), CosmeticTypes.solid());
        if (glow.on() && !shine.isEmpty()) shine.submit(ctx.collector(), ctx.ps(), CosmeticTypes.glow());
    }

    // --- стили ---------------------------------------------------------------------------------------

    private static final float[][] BONE = {{0f, 0f}, {0.34f, 0.3f}, {0.74f, 0.44f}, {1.15f, 0.32f}};

    private void angel(Plane pl, int main, int rim, BodyContext ctx) {
        // три ряда: маховые (длинные, к кончику), второстепенные (к корню), кроющие (короткие поверх)
        row(pl, 10, 0.48f, 1.0f, 0.58f, 0.8f, -80f, -18f, 0.11f, 0.000f, main, rim, ctx, true);
        row(pl, 9, 0.0f, 0.55f, 0.46f, 0.56f, -98f, -82f, 0.12f, 0.006f, main, rim, ctx, false);
        row(pl, 12, 0.02f, 1.0f, 0.2f, 0.28f, -95f, -40f, 0.1f, 0.012f, ColorUtil.brighter(main, 0.1f), ColorUtil.lerp(main, rim, 0.35f), ctx, false);
        // плечевая кость поверх
        for (int i = 0; i < BONE.length - 1; i++) {
            strip(pl, BONE[i][0], BONE[i][1], BONE[i + 1][0], BONE[i + 1][1], 0.035f, 0.016f, ctx.lit(main, 0.92f));
        }
    }

    private void row(Plane pl, int count, float from, float to, float lenA, float lenB, float angA, float angB,
                     float width, float depth, int main, int rim, BodyContext ctx, boolean glowTips) {
        for (int i = 0; i < count; i++) {
            float t = count == 1 ? 0 : i / (float) (count - 1);
            float[] at = bone(from + (to - from) * t);
            float ang = (float) Math.toRadians(angA + (angB - angA) * t);
            float len = lenA + (lenB - lenA) * t;
            float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
            float nx = -dy, ny = dx;
            float ax = at[0], ay = at[1];
            Vector3f r = pl.at(ax, ay, depth);
            Vector3f l = pl.at(ax + dx * len * 0.45f + nx * width * 0.5f, ay + dy * len * 0.45f + ny * width * 0.5f, depth);
            Vector3f q = pl.at(ax + dx * len * 0.45f - nx * width * 0.5f, ay + dy * len * 0.45f - ny * width * 0.5f, depth);
            Vector3f tip = pl.at(ax + dx * len, ay + dy * len, depth);
            int cRoot = ctx.lit(main), cMid = ctx.lit(ColorUtil.lerp(main, rim, 0.25f)), cTip = ctx.lit(ColorUtil.lerp(main, rim, 0.85f));
            mesh.quad(r, l, tip, q, cRoot, cMid, cTip, cMid);
            if (glowTips) {
                int g = ColorUtil.withAlpha(rim, 70);
                shine.quad2(l, tip, tip, q, g & 0x00FFFFFF, g, g, g & 0x00FFFFFF);
            }
        }
    }

    /** Точка на «плечевой кости» по доле длины 0..1. */
    private static float[] bone(float t) {
        float seg = t * (BONE.length - 1);
        int i = Math.min(BONE.length - 2, (int) seg);
        float f = seg - i;
        return new float[]{BONE[i][0] + (BONE[i + 1][0] - BONE[i][0]) * f, BONE[i][1] + (BONE[i + 1][1] - BONE[i][1]) * f};
    }

    private void demon(Plane pl, int main, int rim, BodyContext ctx) {
        float[] elbow = {0.42f, 0.36f}, wrist = {0.8f, 0.58f};
        float[][] fingers = {{1.28f, 0.46f}, {1.18f, 0.02f}, {0.92f, -0.34f}, {0.5f, -0.48f}};
        float[] hip = {0.06f, -0.36f}, center = {0.55f, 0.06f};
        // контур перепонки: плечо → локоть → запястье → пальцы с провисанием → к телу
        java.util.List<float[]> outline = new java.util.ArrayList<>();
        outline.add(new float[]{0f, 0f});
        outline.add(elbow);
        outline.add(wrist);
        float[] prev = wrist;
        boolean first = true;
        for (float[] f : fingers) {
            if (!first) sag(outline, prev, f, wrist);
            outline.add(f);
            prev = f;
            first = false;
        }
        sag(outline, prev, hip, center);
        outline.add(hip);
        int mem = ctx.lit(main), memEdge = ctx.lit(ColorUtil.lerp(main, rim, 0.3f));
        Vector3f c = pl.at(center[0], center[1], 0f);
        for (int i = 0; i < outline.size(); i++) {
            float[] a = outline.get(i), b = outline.get((i + 1) % outline.size());
            mesh.tri(c, pl.at(a[0], a[1], 0f), pl.at(b[0], b[1], 0f), mem, memEdge, memEdge);
        }
        int boneC = ctx.lit(rim, 0.9f);
        strip(pl, 0f, 0f, elbow[0], elbow[1], 0.045f, 0.01f, boneC);
        strip(pl, elbow[0], elbow[1], wrist[0], wrist[1], 0.038f, 0.01f, boneC);
        for (float[] f : fingers) {
            strip(pl, wrist[0], wrist[1], f[0], f[1], 0.022f, 0.01f, boneC);
            if (glow.on()) {
                int g = ColorUtil.withAlpha(rim, 90);
                Vector3f tip = pl.at(f[0], f[1], 0.012f);
                shine.orb(tip.x, tip.y, tip.z, 0.05f * size.getFloat(), g, 8);
            }
        }
        // коготь на запястье
        Vector3f wr = pl.at(wrist[0], wrist[1], 0.01f), cl = pl.at(wrist[0] - 0.02f, wrist[1] + 0.14f, 0.01f), wr2 = pl.at(wrist[0] + 0.04f, wrist[1], 0.01f);
        mesh.tri(wr, cl, wr2, boneC, ctx.lit(0xFFF2EEE6), boneC);
    }

    /** Провисающий край перепонки между двумя пальцами: точки дуги, утянутые к центру. */
    private static void sag(java.util.List<float[]> out, float[] a, float[] b, float[] toward) {
        for (int j = 1; j <= 3; j++) {
            float t = j / 4f;
            float x = a[0] + (b[0] - a[0]) * t, y = a[1] + (b[1] - a[1]) * t;
            float k = 0.22f * (float) Math.sin(Math.PI * t);
            out.add(new float[]{x + (toward[0] - x) * k, y + (toward[1] - y) * k});
        }
    }

    private void butterfly(Plane pl, int main, int rim, BodyContext ctx) {
        lobe(pl, 0.5f, 0.36f, 0.52f, 0.4f, 28f, main, rim, ctx);
        lobe(pl, 0.34f, -0.22f, 0.34f, 0.3f, -22f, main, rim, ctx);
    }

    private void lobe(Plane pl, float cx, float cy, float rx, float ry, float rotDeg, int main, int rim, BodyContext ctx) {
        int segs = 18;
        float rot = (float) Math.toRadians(rotDeg);
        float cr = (float) Math.cos(rot), sr = (float) Math.sin(rot);
        Vector3f center = pl.at(cx * 0.6f, cy * 0.6f, 0f);
        int cIn = ctx.lit(ColorUtil.lerp(main, 0xFFFFFFFF, 0.15f)), cOut = ctx.lit(rim);
        Vector3f prev = null, prevRim = null;
        for (int i = 0; i <= segs; i++) {
            double a = i * Math.PI * 2 / segs;
            float ex = (float) Math.cos(a) * rx, ey = (float) Math.sin(a) * ry;
            float x = cx + ex * cr - ey * sr, y = cy + ex * sr + ey * cr;
            // край крыла немного волнистый
            float wav = 1f + 0.06f * (float) Math.sin(a * 5);
            Vector3f pt = pl.at(cx + (x - cx) * wav, cy + (y - cy) * wav, 0f);
            Vector3f inner = pl.at(cx + (x - cx) * 0.78f, cy + (y - cy) * 0.78f, 0.004f);
            if (prev != null) {
                mesh.quad(center, center, inner, prevRim, cIn, cIn, ctx.lit(main), ctx.lit(main));
                mesh.quad(prevRim, inner, pt, prev, ctx.lit(main), ctx.lit(main), cOut, cOut);
                if (glow.on()) {
                    int g = ColorUtil.withAlpha(rim, 60);
                    shine.quad2(prevRim, inner, pt, prev, g & 0x00FFFFFF, g & 0x00FFFFFF, g, g);
                }
            }
            prev = pt;
            prevRim = inner;
        }
    }

    /** Полоска-кость между двумя точками плоскости (чуть впереди перепонки). */
    private void strip(Plane pl, float x1, float y1, float x2, float y2, float width, float depth, int color) {
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-5f) return;
        float nx = -dy / len * width * 0.5f, ny = dx / len * width * 0.5f;
        mesh.quad(pl.at(x1 + nx, y1 + ny, depth), pl.at(x2 + nx * 0.6f, y2 + ny * 0.6f, depth),
                pl.at(x2 - nx * 0.6f, y2 - ny * 0.6f, depth), pl.at(x1 - nx, y1 - ny, depth), color);
    }

    /** Плоскость крыла: точка = корень + u·a + v·b + w·глубина. */
    private record Plane(Vector3f root, Vector3f u, Vector3f v, Vector3f w) {
        Vector3f at(float a, float b, float depth) {
            return new Vector3f(root).add(u.x * a + v.x * b + w.x * depth, u.y * a + v.y * b + w.y * depth, u.z * a + v.z * b + w.z * depth);
        }
    }

    private static final class WingState {
        long last;
        float sweep, amp, freq, phase;
    }
}
