package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.BodyContext;
import milk.oculusvisuals.core.render.BodyCosmetic;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.render.Shade;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.BodyMotion;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Spring;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Лисьи хвосты (кицунэ): веер пушистых хвостов-трубок у поясницы. Каждый хвост — цепочка сегментов, у каждого
 * сегмента две пружины (подъём и отклонение в сторону). Цель пружин зависит от бега, прыжка/падения и поворота
 * корпуса, а следующий сегмент получает «запаздывание» предыдущего — так по хвосту бежит волна.
 */
public class KitsuneTailsModule extends Module implements BodyCosmetic {
    private static final int SEGMENTS = 10;
    private static final int SIDES = 8;

    private final SelectSetting fur = add(new SelectSetting("Мех", "Готовая окраска или свои цвета", "Кицунэ",
            "Кицунэ", "Сиро", "Куро", "Тема", "Свой"));
    private final ColorSetting body = add(new ColorSetting("Цвет меха", "", 0xFFE8913A, false).visibleWhen(() -> fur.is("Свой")));
    private final ColorSetting tip = add(new ColorSetting("Цвет кончиков", "", 0xFFFFF6EA, false).visibleWhen(() -> fur.is("Свой") || fur.is("Тема")));
    private final NumberSetting count = add(new NumberSetting("Хвостов", "", 9, 1, 9, 1));
    private final NumberSetting length = add(new NumberSetting("Длина", "", 1.0, 0.4, 1.8, 0.05));
    private final NumberSetting fluff = add(new NumberSetting("Пушистость", "Толщина хвостов", 1.0, 0.5, 1.8, 0.05));
    private final NumberSetting sway = add(new NumberSetting("Покачивание", "Движение хвостов стоя", 1.0, 0, 2, 0.05));
    private final NumberSetting bounce = add(new NumberSetting("Упругость", "Насколько хвосты пружинят при движении", 1.0, 0.2, 2, 0.05));
    private final BooleanSetting foxfire = add(new BooleanSetting("Лисьи огоньки", "Маленькие огоньки кицунэ-би на кончиках", true));
    private final Wearers who = new Wearers(true).addTo(this::add);

    private final Map<Integer, TailState> states = new HashMap<>();
    private final Mesh mesh = new Mesh(), glow = new Mesh();
    private final long start = System.nanoTime();

    public KitsuneTailsModule() {
        super("KitsuneTails", "Лисьи хвосты", "Пушистые хвосты кицунэ с пружинной физикой", ModuleCategory.VISUALS);
        body.setMode(ColorSetting.Mode.CUSTOM);
    }

    @Override public boolean wears(Player p) { return who.wears(p); }

    @Override public void onDisable() { states.clear(); }
    @Override public void onDisconnect() { states.clear(); }

    private int bodyColor() {
        return switch (fur.get()) {
            case "Сиро" -> 0xFFF5F1EC;
            case "Куро" -> 0xFF2A2630;
            case "Тема" -> ColorUtil.withAlpha(milk.oculusvisuals.core.theme.ThemeManager.current().accent, 255);
            case "Свой" -> body.color() | 0xFF000000;
            default -> 0xFFE8913A;
        };
    }

    private int tipColor() {
        return switch (fur.get()) {
            case "Сиро" -> 0xFFFFB6CE;
            case "Куро" -> 0xFFC09AFF;
            case "Тема", "Свой" -> tip.color() | 0xFF000000;
            default -> 0xFFFFF6EA;
        };
    }

    private int fireColor() {
        return switch (fur.get()) {
            case "Сиро" -> 0xFFFF9EC4;
            case "Куро" -> 0xFFA27BFF;
            case "Тема", "Свой" -> tip.color() | 0xFF000000;
            default -> 0xFF7FD4FF;
        };
    }

    @Override
    public void submitBody(BodyContext ctx) {
        if (states.size() > 64) states.clear();
        int n = count.getInt();
        TailState st = states.computeIfAbsent(ctx.player().getId(), id -> new TailState());
        st.ensure(n);
        float dt = st.motion.update(ctx.player(), ctx.partial());
        float time = (System.nanoTime() - start) / 1.0e9f;

        boolean crouch = ctx.state().isCrouching;
        boolean flying = ctx.state().isFallFlying || ctx.state().isVisuallySwimming;
        float run = clamp(st.motion.forward / 6f, -1f, 1f);
        float fall = clamp(-st.motion.vertical / 10f, -1f, 1f);
        if (flying) { run = 1f; fall = 0f; }
        float lateral = clamp(st.motion.side * 4f + st.motion.yawRate * 0.06f, -50f, 50f);
        float k0 = 95f * bounce.getFloat();

        ctx.toBody();
        float zBack = ctx.chestArmor() ? 0.19f : 0.14f;
        Vector3f base = new Vector3f(0f, crouch ? -0.66f : -0.70f, zBack);
        double spread = Math.toRadians(n == 1 ? 0 : Math.min(160, 25 + 15 * n));
        float segLen = length.getFloat() * 0.85f / SEGMENTS;
        float radius = length.getFloat() * fluff.getFloat() * 0.105f;
        int cBody = bodyColor(), cTip = tipColor();

        mesh.reset();
        glow.reset();
        Vector3f[] spine = new Vector3f[SEGMENTS + 1];
        for (int k = 0; k < n; k++) {
            double fan = n == 1 ? 0 : (k / (double) (n - 1) - 0.5) * spread;
            float centrality = n == 1 ? 1f : 1f - (float) Math.abs(fan) / (float) (spread / 2);
            float phase = k * 1.37f;
            Spring[] ps = st.pitch[k], ys = st.yaw[k];
            float prevRestP = 0, prevRestY = 0;
            Vector3f p = new Vector3f(base);
            spine[0] = new Vector3f(p);
            float accPitch = 0, accYaw = 0;
            for (int i = 0; i < SEGMENTS; i++) {
                float t = i / (float) SEGMENTS;
                // поза покоя: сначала вниз-назад, затем загиб вверх; на бегу хвосты вытягиваются назад
                float restP = (i == 0 ? -40f + 18f * centrality + 22f * run : 0f)
                        + (9f + 4f * centrality) * (1f - 0.65f * Math.abs(run)) * (i == 0 ? 0f : 1f)
                        + 28f * fall * t;
                float restY = (i == 0 ? (float) Math.toDegrees(fan) * (0.85f - 0.25f * run) : 0f)
                        + (float) Math.sin(time * 1.7f + phase + i * 0.55f) * 4.5f * sway.getFloat() * t
                        - lateral * 0.12f * (0.4f + t);
                restP += (float) Math.sin(time * 1.3f + phase * 0.7f + i * 0.4f) * 2.0f * sway.getFloat() * t;
                // запаздывание: отклонение предыдущего сегмента от его покоя передаётся дальше
                float targetP = restP, targetY = restY;
                if (i > 0) {
                    targetP += 0.55f * (ps[i - 1].value - prevRestP);
                    targetY += 0.55f * (ys[i - 1].value - prevRestY);
                }
                float stiff = k0 * (1f - 0.55f * t);
                float d = Spring.criticalDamping(stiff) * 0.45f;
                if (dt == 0f && ps[i].value == 0f && ys[i].value == 0f) { ps[i].snap(targetP); ys[i].snap(targetY); }
                else { ps[i].step(targetP, stiff, d, dt); ys[i].step(targetY, stiff, d, dt); }
                prevRestP = restP;
                prevRestY = restY;
                accPitch += ps[i].value;
                accYaw += ys[i].value;
                float pitch = (float) Math.toRadians(clamp(accPitch, -85f, 110f));
                float yaw = (float) Math.toRadians(accYaw);
                float cp = (float) Math.cos(pitch);
                Vector3f dir = new Vector3f((float) Math.sin(yaw) * cp, (float) Math.sin(pitch), (float) Math.cos(yaw) * cp);
                p.add(dir.mul(segLen));
                // не даём хвосту залезть в тело (корпус — до z ≈ 0.13)
                if (p.z < zBack - 0.02f) p.z = zBack - 0.02f;
                spine[i + 1] = new Vector3f(p);
            }
            tube(spine, radius * (0.8f + 0.2f * centrality), cBody, cTip, ctx);
            if (foxfire.on()) {
                Vector3f tipPos = spine[SEGMENTS];
                float flicker = 0.75f + 0.25f * (float) Math.sin(time * 9f + phase * 3f);
                glow.orb(tipPos.x, tipPos.y + 0.05f, tipPos.z, 0.09f * flicker, ColorUtil.withAlpha(fireColor(), 200), 10);
                glow.orb(tipPos.x, tipPos.y + 0.05f, tipPos.z, 0.035f, 0xC8FFFFFF, 6);
            }
        }
        mesh.submit(ctx.collector(), ctx.ps(), CosmeticTypes.solid());
        if (!glow.isEmpty()) glow.submit(ctx.collector(), ctx.ps(), CosmeticTypes.glow());
    }

    /** Трубка вдоль хребта: кольца по SIDES вершин, радиус — пушистый профиль с острым кончиком. */
    private void tube(Vector3f[] spine, float radius, int cBody, int cTip, BodyContext ctx) {
        int m = spine.length;
        Vector3f[][] rings = new Vector3f[m][SIDES];
        Vector3f[][] normals = new Vector3f[m][SIDES];
        Vector3f prevN = null;
        for (int i = 0; i < m; i++) {
            Vector3f tan = new Vector3f(spine[Math.min(m - 1, i + 1)]).sub(spine[Math.max(0, i - 1)]);
            if (tan.lengthSquared() < 1e-8f) tan.set(0, 0, 1);
            tan.normalize();
            Vector3f nrm = prevN != null ? new Vector3f(prevN) : new Vector3f(1, 0, 0);
            // перенос рамки вдоль кривой — без закручивания трубки
            nrm.sub(new Vector3f(tan).mul(nrm.dot(tan)));
            if (nrm.lengthSquared() < 1e-6f) nrm.set(0, 1, 0).sub(new Vector3f(tan).mul(tan.y));
            nrm.normalize();
            prevN = nrm;
            Vector3f bin = new Vector3f(tan).cross(nrm).normalize();
            float t = i / (float) (m - 1);
            float r = radius * (0.1f + 0.9f * (float) Math.max(0, Math.sin(Math.PI * (0.16 + 0.84 * t)))) + 0.006f;
            if (i == m - 1) r = 0.004f;
            for (int s = 0; s < SIDES; s++) {
                double a = s * Math.PI * 2 / SIDES;
                Vector3f off = new Vector3f(nrm).mul((float) Math.cos(a)).add(new Vector3f(bin).mul((float) Math.sin(a)));
                normals[i][s] = off;
                rings[i][s] = new Vector3f(off).mul(r).add(spine[i]);
            }
        }
        for (int i = 0; i < m - 1; i++) {
            float t1 = i / (float) (m - 1), t2 = (i + 1) / (float) (m - 1);
            int c1 = ColorUtil.lerp(cBody, cTip, smooth((t1 - 0.62f) / 0.3f));
            int c2 = ColorUtil.lerp(cBody, cTip, smooth((t2 - 0.62f) / 0.3f));
            for (int s = 0; s < SIDES; s++) {
                int s2 = (s + 1) % SIDES;
                mesh.quad(rings[i][s], rings[i][s2], rings[i + 1][s2], rings[i + 1][s],
                        shade(c1, normals[i][s], ctx), shade(c1, normals[i][s2], ctx),
                        shade(c2, normals[i + 1][s2], ctx), shade(c2, normals[i + 1][s], ctx));
            }
        }
    }

    private static int shade(int c, Vector3f n, BodyContext ctx) {
        return ctx.lit(c, Shade.lambert(n.x, n.y, -n.z));
    }

    private static float smooth(float x) {
        x = clamp(x, 0f, 1f);
        return x * x * (3 - 2 * x);
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    /** Пружины всех хвостов одного игрока. */
    private static final class TailState {
        final BodyMotion motion = new BodyMotion();
        Spring[][] pitch = new Spring[0][], yaw = new Spring[0][];

        void ensure(int n) {
            if (pitch.length == n) return;
            pitch = new Spring[n][SEGMENTS];
            yaw = new Spring[n][SEGMENTS];
            for (int k = 0; k < n; k++) for (int i = 0; i < SEGMENTS; i++) { pitch[k][i] = new Spring(); yaw[k][i] = new Spring(); }
        }
    }
}
