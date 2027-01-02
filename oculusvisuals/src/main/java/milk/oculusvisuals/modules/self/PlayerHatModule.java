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
import milk.oculusvisuals.core.util.Spring;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Новогодняя шапка на голове: меховой околыш по форме квадратной головы (суперэллипс), мягкий конус, кончик
 * которого свисает назад и пружинит при беге и поворотах, и помпон.
 */
public class PlayerHatModule extends Module implements BodyCosmetic {
    private static final int SIDES = 16, RINGS = 9;

    private final SelectSetting style = add(new SelectSetting("Стиль", "", "Санта", "Санта", "Эльф", "Тема", "Свой"));
    private final ColorSetting hat = add(new ColorSetting("Цвет шапки", "", 0xFFC8202A, false).visibleWhen(() -> style.is("Свой")));
    private final ColorSetting fur = add(new ColorSetting("Цвет меха", "", 0xFFF6F3EE, false).visibleWhen(() -> style.is("Свой")));
    private final NumberSetting height = add(new NumberSetting("Высота", "", 1.0, 0.5, 1.8, 0.05, "×"));
    private final NumberSetting droop = add(new NumberSetting("Свисание", "Насколько кончик свисает назад", 1.0, 0, 2, 0.05));
    private final BooleanSetting pompom = add(new BooleanSetting("Помпон", "", true));
    private final BooleanSetting hideWithHelmet = add(new BooleanSetting("Прятать под шлемом", "Не рисовать, если на голове шлем или голова моба", true));
    private final Wearers who = new Wearers(true).addTo(this::add);

    private final Map<Integer, HatState> states = new HashMap<>();
    private final Mesh mesh = new Mesh();

    public PlayerHatModule() {
        super("PlayerHat", "Новогодняя шапка", "Шапка Санты (или эльфа) с помпоном, который покачивается", ModuleCategory.VISUALS);
    }

    @Override public boolean wears(Player p) { return who.wears(p); }
    @Override public void onDisable() { states.clear(); }
    @Override public void onDisconnect() { states.clear(); }

    private int hatColor() {
        return switch (style.get()) {
            case "Эльф" -> 0xFF2E8B57;
            case "Тема" -> milk.oculusvisuals.core.theme.ThemeManager.current().accent | 0xFF000000;
            case "Свой" -> hat.color() | 0xFF000000;
            default -> 0xFFC8202A;
        };
    }

    private int furColor() {
        return switch (style.get()) {
            case "Эльф" -> 0xFFF2D46B;
            case "Свой" -> fur.color() | 0xFF000000;
            default -> 0xFFF6F3EE;
        };
    }

    @Override
    public void submitBody(BodyContext ctx) {
        if (hideWithHelmet.on() && (!ctx.state().headEquipment.isEmpty() || !ctx.state().headItem.isEmpty())) return;
        if (states.size() > 64) states.clear();
        HatState st = states.computeIfAbsent(ctx.player().getId(), id -> new HatState());
        float dt = st.motion.update(ctx.player(), ctx.partial());
        float base = 38f * droop.getFloat();
        float target = base + Math.max(0f, Math.min(8f, st.motion.forward)) * 3.5f - Math.max(-10f, Math.min(10f, st.motion.vertical)) * 1.5f;
        float latTarget = Math.max(-35f, Math.min(35f, st.motion.side * 4f + st.motion.yawRate * 0.05f));
        if (dt == 0f && st.bend.value == 0f) st.bend.snap(target);
        else st.bend.step(target, 55f, 4.5f, dt);
        st.lateral.step(latTarget, 45f, 4f, dt);

        ctx.toHead();
        int cHat = hatColor(), cFur = furColor();
        mesh.reset();
        // околыш: трубка вокруг суперэллипса чуть шире головы
        float bandY = 0.47f, bandR = 0.285f, tubeR = 0.055f;
        int around = 24, tubeSides = 6;
        for (int i = 0; i < around; i++) {
            for (int j = 0; j < tubeSides; j++) {
                Vector3f a = bandPoint(i, j, around, tubeSides, bandY, bandR, tubeR);
                Vector3f b = bandPoint(i + 1, j, around, tubeSides, bandY, bandR, tubeR);
                Vector3f c = bandPoint(i + 1, j + 1, around, tubeSides, bandY, bandR, tubeR);
                Vector3f d = bandPoint(i, j + 1, around, tubeSides, bandY, bandR, tubeR);
                float ny = (float) Math.sin((j + 0.5) * Math.PI * 2 / tubeSides);
                mesh.quad(a, b, c, d, ctx.lit(cFur, Shade.lambert(0f, ny, 0.2f)));
            }
        }
        // конус: хребет загибается назад (и вбок), радиус сужается
        float h = 0.55f * height.getFloat();
        Vector3f p = new Vector3f(0f, bandY + 0.02f, 0f);
        Vector3f[] spine = new Vector3f[RINGS + 1];
        float[] radius = new float[RINGS + 1];
        spine[0] = new Vector3f(p);
        radius[0] = 0.27f;
        for (int r = 0; r < RINGS; r++) {
            float t = (r + 1) / (float) RINGS;
            float bend = (float) Math.toRadians(st.bend.value * t * t * 1.6f);
            float lat = (float) Math.toRadians(st.lateral.value * t * t);
            float seg = h / RINGS;
            p.add((float) Math.sin(lat) * seg * 0.6f, (float) Math.cos(bend) * seg, (float) Math.sin(bend) * seg);
            spine[r + 1] = new Vector3f(p);
            radius[r + 1] = 0.27f * (1f - t) + 0.025f;
        }
        for (int r = 0; r < RINGS; r++) {
            for (int s = 0; s < SIDES; s++) {
                Vector3f a = conePoint(spine[r], radius[r], s, r == 0), b = conePoint(spine[r], radius[r], s + 1, r == 0);
                Vector3f c = conePoint(spine[r + 1], radius[r + 1], s + 1, false), d = conePoint(spine[r + 1], radius[r + 1], s, false);
                double ang = (s + 0.5) * Math.PI * 2 / SIDES;
                int col = ctx.lit(cHat, Shade.lambert((float) Math.cos(ang), 0.4f, (float) Math.sin(ang)));
                mesh.quad(a, b, c, d, col);
            }
        }
        if (pompom.on()) sphere(spine[RINGS], 0.075f, cFur, ctx);
        mesh.submit(ctx.collector(), ctx.ps(), CosmeticTypes.solid());
    }

    /** Точка суперэллипса (|x|^4 + |z|^4 = r^4) — повторяет квадратную голову со скруглением. */
    private static float[] superellipse(double a, float r) {
        double c = Math.cos(a), s = Math.sin(a);
        return new float[]{(float) (Math.signum(c) * Math.sqrt(Math.abs(c)) * r), (float) (Math.signum(s) * Math.sqrt(Math.abs(s)) * r)};
    }

    private static Vector3f bandPoint(int i, int j, int around, int sides, float y, float r, float tube) {
        double a = i * Math.PI * 2 / around, b = j * Math.PI * 2 / sides;
        float rr = r + (float) Math.cos(b) * tube;
        float[] xz = superellipse(a, rr);
        return new Vector3f(xz[0], y + (float) Math.sin(b) * tube, xz[1]);
    }

    private static Vector3f conePoint(Vector3f center, float r, int s, boolean squared) {
        double a = s * Math.PI * 2 / SIDES;
        if (squared) {
            float[] xz = superellipse(a, r);
            return new Vector3f(center.x + xz[0], center.y, center.z + xz[1]);
        }
        return new Vector3f(center.x + (float) Math.cos(a) * r, center.y, center.z + (float) Math.sin(a) * r);
    }

    private void sphere(Vector3f c, float r, int color, BodyContext ctx) {
        int lat = 6, lon = 10;
        for (int i = 0; i < lat; i++) {
            double t1 = Math.PI * i / lat - Math.PI / 2, t2 = Math.PI * (i + 1) / lat - Math.PI / 2;
            for (int j = 0; j < lon; j++) {
                double p1 = Math.PI * 2 * j / lon, p2 = Math.PI * 2 * (j + 1) / lon;
                Vector3f a = sp(c, r, t1, p1), b = sp(c, r, t1, p2), d = sp(c, r, t2, p2), e = sp(c, r, t2, p1);
                float ny = (float) Math.sin((t1 + t2) / 2);
                mesh.quad(a, b, d, e, ctx.lit(color, Shade.lambert(0.2f, ny, 0.2f)));
            }
        }
    }

    private static Vector3f sp(Vector3f c, float r, double theta, double phi) {
        return new Vector3f(c.x + (float) (Math.cos(theta) * Math.cos(phi) * r), c.y + (float) (Math.sin(theta) * r), c.z + (float) (Math.cos(theta) * Math.sin(phi) * r));
    }

    private static final class HatState {
        final BodyMotion motion = new BodyMotion();
        final Spring bend = new Spring(), lateral = new Spring();
    }
}
