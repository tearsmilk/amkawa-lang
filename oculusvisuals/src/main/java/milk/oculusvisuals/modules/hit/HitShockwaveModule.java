package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Crits;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Ударная волна из точки удара: светящаяся оболочка-сфера (ярче по краю, как рябь воздуха), кольцо, повёрнутое к
 * камере, и волна по земле. Крит — крупнее и своим цветом. Объединяет «рябь» и «ударную волну»: одна настройка формы.
 */
public class HitShockwaveModule extends Module {
    private final SelectSetting shape = add(new SelectSetting("Форма", "Сфера — объёмная рябь; кольцо — плоская волна к камере", "Сфера и кольцо", "Сфера и кольцо", "Сфера", "Кольцо"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFF8FD8FF));
    private final ColorSetting critColor = add(new ColorSetting("Цвет крита", "", 0xFFFF5A7A));
    private final NumberSetting size = add(new NumberSetting("Размер", "Радиус волны в блоках", 2.5, 0.8, 8.0, 0.1, " бл"));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 0.6, 0.2, 2.0, 0.05, " с"));
    private final NumberSetting strength = add(new NumberSetting("Яркость", "", 1.0, 0.1, 2.5, 0.05));
    private final BooleanSetting ground = add(new BooleanSetting("Волна по земле", "Кольцо расходится по земле у ног цели", true));
    private final BooleanSetting critOnly = add(new BooleanSetting("Только криты", "Волна только от критических ударов", false));

    private record Wave(Vec3 center, Vec3 feet, long start, boolean crit) {}

    private final List<Wave> waves = new ArrayList<>();

    public HitShockwaveModule() {
        super("HitShockwave", "Ударная волна", "Светящаяся волна-рябь расходится из точки удара", ModuleCategory.VISUALS);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override
    public void onAttack(Entity e) {
        if (!(e instanceof LivingEntity)) return;
        boolean crit = Crits.recent(e.getId());
        if (critOnly.on() && !crit) return;
        if (waves.size() >= 4) waves.remove(0);
        waves.add(new Wave(e.getBoundingBox().getCenter(), e.position().add(0, 0.05, 0), System.currentTimeMillis(), crit));
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (waves.isEmpty()) return;
        long now = System.currentTimeMillis();
        float life = duration.getFloat() * 1000;
        waves.removeIf(w -> now - w.start() > life);
        if (waves.isEmpty()) return;
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        var glow = Fx3D.glow(ctx);
        Vec3 cam = Render3D.cameraPos(ctx);
        var left = Render3D.left(ctx);
        var up = Render3D.up(ctx);
        boolean sphere = !shape.is("Кольцо"), ring = !shape.is("Сфера");
        for (Wave w : waves) {
            float t = Math.min(1, (now - w.start()) / life);
            float power = w.crit() ? 1.5f : 1f;
            float grow = 1 - (1 - t) * (1 - t) * (1 - t);
            double r = 0.25 + size.get() * power * grow;
            float fade = (float) Math.min(1, strength.get() * (1 - t) * (1 - t) * 0.7 * (w.crit() ? 1.2 : 1));
            int c = ColorUtil.withAlpha(w.crit() ? critColor.color() : color.color(), fade);
            if (sphere) Fx3D.shell(ps, glow, cam, w.center(), r, c, 10, 20);
            if (ring) Fx3D.ringFacing(ps, glow, left, up, w.center(), r * 0.9, 0.05 + 0.08 * (1 - t), c, 48);
            if (ground.on()) Fx3D.ringFlat(ps, glow, w.feet().x, w.feet().y, w.feet().z, r * 1.1, 0.12 * (1 - t) + 0.03, c, 48);
        }
        Render3D.end(ctx);
    }

    @Override public void onDisable() { waves.clear(); }
    @Override public void onDisconnect() { waves.clear(); }
}
