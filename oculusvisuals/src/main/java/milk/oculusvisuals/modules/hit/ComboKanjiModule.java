package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Projection;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Kanji;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Счёт серии ударов иероглифами над целью: 一, 二, 三 連撃 … Цвет «накаляется» от белого к цвету серии с каждым ударом,
 * вокруг цели вспыхивает кольцо, по желанию — нота, которая поднимается с каждым ударом.
 */
public class ComboKanjiModule extends Module {
    private static final int[] SCALE = {0, 2, 4, 5, 7, 9, 11, 12}; // мажорная гамма в полутонах

    private final NumberSetting window = add(new NumberSetting("Окно серии", "Сколько секунд можно не бить, чтобы серия не прервалась", 1.6, 0.6, 4.0, 0.1, " с"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.5, 2.5, 0.05));
    private final NumberSetting minCombo = add(new NumberSetting("С какого удара", "Первые удары серии можно не показывать", 1, 1, 5, 1));
    private final BooleanSetting rings = add(new BooleanSetting("Кольца", "С каждым ударом вокруг цели вспыхивает кольцо", true));
    private final BooleanSetting sound = add(new BooleanSetting("Нота", "С каждым ударом звучит нота на ступень выше", false));
    private final ColorSetting hot = add(new ColorSetting("Цвет серии", "Цвет, к которому накаляется длинная серия", 0xFFFF3B4A));

    private record Flash(Vec3 center, double radius, int combo, long start) {}

    private LivingEntity target;
    private long lastHit;
    private int combo;
    private long popStart;
    private final List<Flash> flashes = new ArrayList<>();

    public ComboKanjiModule() {
        super("ComboKanji", "Комбо-иероглифы", "Серия ударов по одной цели считается иероглифами над её головой", ModuleCategory.VISUALS);
    }

    /** Белый → розовый → цвет серии к десятому удару. */
    private int heat(int n) {
        float t = Math.min(1f, (n - 1) / 9f);
        int pink = ColorUtil.lerp(0xFFFFFFFF, 0xFFFFB3C8, Math.min(1f, t * 2f));
        return ColorUtil.lerp(pink, ColorUtil.withAlpha(hot.color(), 255), Math.max(0f, t * 2f - 1f));
    }

    @Override
    public void onAttack(Entity e) {
        if (!(e instanceof LivingEntity le)) return;
        long now = System.currentTimeMillis();
        combo = le == target && now - lastHit < window.get() * 1000 ? combo + 1 : 1;
        target = le;
        lastHit = now;
        popStart = now;
        if (combo < minCombo.getInt()) return;
        if (rings.on()) {
            if (flashes.size() > 6) flashes.remove(0);
            flashes.add(new Flash(le.getBoundingBox().getCenter(), Math.max(0.6, le.getBbWidth()), combo, now));
        }
        if (sound.on()) {
            int step = (combo - 1) % SCALE.length;
            float pitch = (float) Math.pow(2, (SCALE[step] - 12) / 12.0);
            mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), pitch, 0.35f));
        }
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (flashes.isEmpty()) return;
        long now = System.currentTimeMillis();
        flashes.removeIf(f -> now - f.start() > 450);
        if (flashes.isEmpty()) return;
        Render3D.begin(ctx);
        var glow = Fx3D.glow(ctx);
        var left = Render3D.left(ctx);
        var up = Render3D.up(ctx);
        for (Flash f : flashes) {
            float t = (now - f.start()) / 450f;
            float eased = 1 - (1 - t) * (1 - t);
            int c = ColorUtil.withAlpha(heat(f.combo()), 0.85f * (1 - t));
            Fx3D.ringFacing(ctx.matrices(), glow, left, up, f.center(), f.radius() * (0.6 + 0.9 * eased), 0.06 * (1 - t) + 0.015, c, 40);
        }
        Render3D.end(ctx);
    }

    @Override
    public void onRenderOverlay(GuiGraphics g, DeltaTracker delta) {
        if (target == null || combo < minCombo.getInt()) return;
        long now = System.currentTimeMillis();
        float t = (now - popStart) / 1000f;
        float life = window.getFloat() + 0.3f;
        if (t > life || target.isRemoved()) { if (t > life) target = null; return; }
        float partial = delta.getGameTimeDeltaPartialTick(false);
        float rise = Math.min(t, 0.3f) * 0.6f;
        Vec3 head = target.getPosition(partial).add(0, target.getBbHeight() + 0.7 + rise, 0);
        float[] s = Projection.toScreen(head);
        if (s == null) return;
        double dist = Math.max(1, head.distanceTo(mc().gameRenderer.getMainCamera().position()));
        float pop = t < 0.14f ? 1.8f - 0.8f * t / 0.14f : 1f;
        float alpha = t > life - 0.3f ? (life - t) / 0.3f : 1f;
        float sc = (float) Math.max(0.8, Math.min(3.0, 10.0 / dist)) * size.getFloat() * (1f + Math.min(0.5f, combo * 0.04f)) * pop;
        String text = Kanji.number(combo) + (combo >= 3 ? " 連撃" : "");
        int color = ColorUtil.withAlpha(heat(combo), Math.max(0.03f, alpha));
        var font = mc().font;
        float w = font.width(text) * sc;
        g.pose().pushMatrix();
        g.pose().translate(s[0] - w / 2f, s[1] - font.lineHeight * sc / 2f);
        g.pose().scale(sc, sc);
        // тёмная подложка-обводка, чтобы иероглифы читались на небе и на снегу
        int shade = ColorUtil.withAlpha(0xFF120A0C, 0.6f * alpha);
        g.drawString(font, text, -1, 0, shade, false);
        g.drawString(font, text, 1, 0, shade, false);
        g.drawString(font, text, 0, -1, shade, false);
        g.drawString(font, text, 0, 1, shade, false);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    @Override public void onDisable() { flashes.clear(); target = null; combo = 0; }
    @Override public void onDisconnect() { onDisable(); }
}
