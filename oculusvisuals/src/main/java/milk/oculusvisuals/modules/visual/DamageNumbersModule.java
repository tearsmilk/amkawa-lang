package milk.oculusvisuals.modules.visual;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Projection;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Crits;
import milk.oculusvisuals.core.util.DamageColors;
import milk.oculusvisuals.core.util.Targets;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Всплывающие числа урона и лечения над сущностями. */
public class DamageNumbersModule extends Module {
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 1.2, 0.4, 3.0, 0.1, " с"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.5, 2.5, 0.1));
    private final BooleanSetting healing = add(new BooleanSetting("Показывать лечение", "Зелёные числа при восстановлении здоровья", true));
    private final BooleanSetting self = add(new BooleanSetting("На себе", "Числа урона по своему игроку", false));
    private final SelectSetting style = add(new SelectSetting("Стиль", "Классика — аккуратные числа; крупные — жирные, с отскоком и обводкой, как в королевской битве",
            "Классика", "Классика", "Крупные"));
    private final BooleanSetting onlyMine = add(new BooleanSetting("Только свои удары", "Урон показывается только по тем, кого били вы", false));
    private final ColorSetting killColor = add(new ColorSetting("Цвет добивания", "Цвет числа удара, который убил", 0xFF4FC3FF));

    private record Num(double x, double y, double z, double dx, double dz, String text, int color, boolean crit, boolean kill, long start) {}

    private final List<Num> nums = new ArrayList<>();
    private final Map<Integer, Float> health = new HashMap<>();

    public DamageNumbersModule() {
        super("DamageNumbers", "Числа урона", "Всплывающий урон: золото — обычный, красный — крит, голубой — добивание, зелёный — лечение; классический или крупный стиль", ModuleCategory.VISUALS);
    }

    @Override
    public void onTick() {
        if (mc().level == null || mc().player == null) return;
        Map<Integer, Float> seen = new HashMap<>();
        for (Entity e : mc().level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity le) || milk.oculusvisuals.core.util.Visibility.hidden(e) || e.distanceToSqr(mc().player) > 48 * 48) continue;
            if (e == mc().player && !self.on()) continue;
            float h = le.getHealth();
            seen.put(e.getId(), h);
            Float prev = health.get(e.getId());
            if (prev == null) continue;
            float delta = h - prev;
            if (Math.abs(delta) < 0.05f || (delta > 0 && !healing.on())) continue;
            if (delta < 0 && le.isDeadOrDying() && h <= 0 && prev <= 0) continue;
            if (delta < 0 && onlyMine.on() && e != mc().player && !Targets.hitRecently(e.getId(), 1500)) continue;
            boolean crit = delta < 0 && Crits.recent(e.getId());
            boolean kill = delta < 0 && h <= 0.01f;
            var rnd = mc().level.getRandom();
            synchronized (nums) {
                nums.add(new Num(e.getX() + (rnd.nextDouble() - 0.5) * 0.5, e.getY() + e.getBbHeight() * 0.8, e.getZ() + (rnd.nextDouble() - 0.5) * 0.5,
                        (rnd.nextDouble() - 0.5) * 0.4, (rnd.nextDouble() - 0.5) * 0.4,
                        DamageColors.format(delta), kill ? killColor.color() : DamageColors.colorFor(delta, crit), crit, kill, System.currentTimeMillis()));
                if (nums.size() > 80) nums.remove(0);
            }
        }
        health.clear();
        health.putAll(seen);
    }

    @Override
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {
        List<Num> copy;
        long now = System.currentTimeMillis();
        double dur = duration.get() * 1000;
        synchronized (nums) {
            Iterator<Num> it = nums.iterator();
            while (it.hasNext()) if (now - it.next().start() > dur) it.remove();
            if (nums.isEmpty()) return;
            copy = new ArrayList<>(nums);
        }
        Vec3 cam = mc().gameRenderer.mainCamera().position();
        boolean big = style.is("Крупные");
        for (Num n : copy) {
            float t = (float) ((now - n.start()) / dur);
            float rise = Anim.easeOut(t);
            Vec3 p = new Vec3(n.x() + n.dx() * rise, n.y() + 0.9 * rise, n.z() + n.dz() * rise);
            float[] s = Projection.toScreen(p);
            if (s == null) continue;
            double dist = Math.max(1, p.distanceTo(cam));
            String text = n.crit() ? n.text() + "!" : n.text();
            if (big) { drawBig(g, n, text, s[0], s[1], t, (float) dur / 1000f); continue; }
            float pop = n.crit() ? 1f + 0.5f * (1f - Anim.easeOut(Math.min(1f, t * 4f))) : 1f;
            float sc = (float) Math.max(0.6, Math.min(2.2, 7.0 / dist)) * size.get().floatValue() * (n.crit() ? 1.35f : 1f) * pop;
            float alpha = t < 0.6f ? 1f : 1f - (t - 0.6f) / 0.4f;
            int c = ColorUtil.withAlpha(n.color(), Math.max(8, Math.round(255 * alpha)));
            float w = Render2D.width(text) * sc;
            Render2D.textScaled(g, text, s[0] - w / 2f, s[1] - 4 * sc, sc, c, true);
        }
    }

    /**
     * Крупный стиль: число выскакивает с перелётом размера (×1,55), оседает и чуть сжимается к концу; тёмная обводка
     * и тень, криты и добивание наклонены. Размер не зависит от расстояния — читается и издалека.
     */
    private void drawBig(GuiGraphicsExtractor g, Num n, String text, float x, float y, float t, float lifeSec) {
        float sec = t * lifeSec;
        float pop = sec < 0.08f ? sec / 0.08f * 1.55f : sec < 0.2f ? 1.55f - (sec - 0.08f) / 0.12f * 0.55f : 1f - (t - 0.18f) * 0.15f;
        float alpha = t > 0.72f ? 1f - (t - 0.72f) / 0.28f : 1f;
        float sc = (n.crit() || n.kill() ? 2.1f : 1.65f) * size.get().floatValue() * Math.max(0.01f, pop);
        float w = Render2D.widthF(text) * sc;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        if (n.crit() || n.kill()) g.pose().rotate((float) Math.toRadians(-6));
        float ox = -w / 2f, oy = -4.5f * sc;
        int shadow = ColorUtil.withAlpha(0xFF000000, 0.5f * alpha);
        int outline = ColorUtil.withAlpha(0xFF0B0B12, alpha);
        Render2D.textScaled(g, text, ox + sc * 0.9f, oy + sc * 1.1f, sc, shadow, false);
        float o = Math.max(0.6f, sc * 0.45f);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            Render2D.textScaled(g, text, ox + (float) Math.cos(a) * o, oy + (float) Math.sin(a) * o, sc, outline, false);
        }
        Render2D.textScaled(g, text, ox, oy, sc, ColorUtil.withAlpha(n.color(), Math.max(0.03f, alpha)), false);
        g.pose().popMatrix();
    }

    @Override public void onDisconnect() { synchronized (nums) { nums.clear(); } health.clear(); }
}
