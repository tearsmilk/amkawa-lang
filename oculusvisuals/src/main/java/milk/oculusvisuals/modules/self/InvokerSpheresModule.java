package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Светящиеся сферы, кружащие вокруг головы (как у заклинателя): орбита слегка наклонена и покачивается, у каждой
 * сферы мягкий ореол, яркое ядро и хвост. Состояния нет — положение считается от времени, хвост тоже.
 */
public class InvokerSpheresModule extends Module {
    private static final int[] ELEMENTS = {0xFF8FE3FF, 0xFFD27CFF, 0xFFFF9A3C}; // лёд, буря, огонь

    private final SelectSetting style = add(new SelectSetting("Стиль", "Стихии — лёд, буря и огонь по очереди", "Стихии", "Стихии", "Тема", "Свой"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFFFB0CB).visibleWhen(() -> style.is("Свой")));
    private final ColorSetting color2 = add(new ColorSetting("Цвет 2", "Градиент между сферами", 0xFFFFF0F5).visibleWhen(() -> style.is("Свой")));
    private final NumberSetting count = add(new NumberSetting("Количество", "", 3, 1, 6, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "Насколько далеко от головы", 0.65, 0.3, 1.5, 0.05));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "Оборотов в секунду", 0.45, 0.05, 2, 0.05));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.4, 2.5, 0.05, "×"));
    private final BooleanSetting trail = add(new BooleanSetting("Хвост", "След за сферами", true));
    private final BooleanSetting core = add(new BooleanSetting("Ядро", "Вращающийся символ внутри сферы", true));
    private final Wearers who = new Wearers(false).addTo(this::add);

    private final Mesh mesh = new Mesh();
    private final long start = System.nanoTime();

    public InvokerSpheresModule() {
        super("InvokerSpheres", "Сферы", "Светящиеся сферы со следом кружат вокруг головы", ModuleCategory.VISUALS);
    }

    private int orbColor(int k, int n) {
        return switch (style.get()) {
            case "Тема" -> milk.oculusvisuals.core.theme.ThemeManager.current().accent | 0xFF000000;
            case "Свой" -> ColorUtil.lerp(color.color(), color2.color(), n <= 1 ? 0f : k / (float) (n - 1));
            default -> ELEMENTS[k % ELEMENTS.length];
        };
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (mc().level == null) return;
        float partial = Render3D.partial();
        float time = (System.nanoTime() - start) / 1.0e9f;
        Vector3fc left = Render3D.left(ctx), up = Render3D.up(ctx);
        mesh.reset();
        for (Player p : mc().level.players()) {
            if (!who.wearsVisible(p) || milk.oculusvisuals.core.util.Visibility.hidden(p)) continue;
            Vec3 pos = Render3D.lerpPos(p, partial);
            Vec3 center = pos.add(0, p.getEyeHeight() + 0.05, 0);
            int n = count.getInt();
            for (int k = 0; k < n; k++) {
                int c = orbColor(k, n);
                float r = 0.11f * size.getFloat();
                if (trail.on()) {
                    for (int i = 10; i >= 1; i--) {
                        Vector3f tp = orbit(center, time - i * 0.035f, k, n);
                        float f = 1f - i / 11f;
                        mesh.glow(tp.x, tp.y, tp.z, left, up, r * (0.35f + 0.5f * f), ColorUtil.withAlpha(c, Math.round(90 * f)), 8);
                    }
                }
                Vector3f op = orbit(center, time, k, n);
                mesh.glow(op.x, op.y, op.z, left, up, r * 2.1f, ColorUtil.withAlpha(c, 70), 14);
                mesh.glow(op.x, op.y, op.z, left, up, r, ColorUtil.withAlpha(c, 200), 12);
                mesh.glow(op.x, op.y, op.z, left, up, r * 0.45f, ColorUtil.withAlpha(ColorUtil.lerp(c, 0xFFFFFFFF, 0.7f), 235), 10);
                if (core.on()) glyph(op, left, up, r * 0.55f, time * 3f + k, ColorUtil.withAlpha(ColorUtil.lerp(c, 0xFFFFFFFF, 0.4f), 220));
            }
        }
        if (mesh.isEmpty()) return;
        Render3D.begin(ctx);
        mesh.emit(ctx.matrices().last(), ctx.consumers().getBuffer(CosmeticTypes.glow()));
        Render3D.end(ctx);
    }

    /** Положение сферы k в момент t: наклонённая покачивающаяся орбита плюс подпрыгивание. */
    private Vector3f orbit(Vec3 c, float t, int k, int n) {
        double a = t * speed.get() * Math.PI * 2 + k * Math.PI * 2 / n;
        double tilt = Math.toRadians(18 + 8 * Math.sin(t * 0.7));
        double spin = t * 0.25;
        double rr = radius.get();
        double x = Math.cos(a) * rr, z = Math.sin(a) * rr;
        double y = z * Math.sin(tilt) + Math.sin(t * 2.2 + k * 1.7) * 0.06;
        z = z * Math.cos(tilt);
        double rx = x * Math.cos(spin) - z * Math.sin(spin), rz = x * Math.sin(spin) + z * Math.cos(spin);
        return new Vector3f((float) (c.x + rx), (float) (c.y + y), (float) (c.z + rz));
    }

    /** Вращающийся ромб-символ в плоскости экрана. */
    private void glyph(Vector3f c, Vector3fc left, Vector3fc up, float r, float ang, int color) {
        Vector3f[] pts = new Vector3f[4];
        for (int i = 0; i < 4; i++) {
            double a = ang + i * Math.PI / 2;
            float rad = r * (i % 2 == 0 ? 1f : 0.45f);
            float cu = (float) Math.cos(a) * rad, sv = (float) Math.sin(a) * rad;
            pts[i] = new Vector3f(c.x + left.x() * cu + up.x() * sv, c.y + left.y() * cu + up.y() * sv, c.z + left.z() * cu + up.z() * sv);
        }
        mesh.quad2(pts[0], pts[1], pts[2], pts[3], color, color, color, color);
    }
}
