package milk.oculusvisuals.modules.hit;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Fx3D;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Projection;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Хлопок тотема: вспышка у груди, два кольца бегут по земле, третье поднимается по телу, искры взлетают и падают;
 * над головой — «POP ×N», где N — сколько тотемов этот игрок сломал с последней смерти. Дополняет «Частицы тотема»
 * (салют) кольцами, искрами-следами и счётчиком.
 */
public class TotemPopFxModule extends Module {
    private static final float LIFE = 1.8f;
    private static final int GOLD = 0xFFFFD34D, GREEN = 0xFF7CFF6B, SPARKS = 32;

    private final SelectSetting style = add(new SelectSetting("Палитра", "Тотем — золото и зелень, как у самого тотема", "Тотем", "Тотем", "Свой"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFFFB0CB).visibleWhen(() -> style.is("Свой")));
    private final NumberSetting scale = add(new NumberSetting("Размер", "", 1.0, 0.5, 2.0, 0.05));
    private final BooleanSetting label = add(new BooleanSetting("Надпись", "«POP ×N» над головой", true));
    private final BooleanSetting sparks = add(new BooleanSetting("Искры", "", true));
    private final BooleanSetting self = add(new BooleanSetting("Свои тотемы", "Показывать и для своих тотемов", true));
    private final BooleanSetting onlyPlayers = add(new BooleanSetting("Только игроки", "Не показывать для мобов с тотемом", true));

    private record Pop(int entity, Vec3 at, float height, long start, int count, long seed) {}

    private final List<Pop> pops = new ArrayList<>();
    private final Map<Integer, Integer> counts = new HashMap<>();
    private final long epoch = System.currentTimeMillis();

    public TotemPopFxModule() {
        super("TotemPopFx", "Хлопок тотема", "Вспышка, кольца, искры и надпись «POP ×N», когда тотем спасает игрока", ModuleCategory.VISUALS);
    }

    @Override
    public void onTotemPop(LivingEntity e) {
        if (e == mc().player && !self.on()) return;
        if (onlyPlayers.on() && !(e instanceof Player)) return;
        int n = counts.merge(e.getId(), 1, Integer::sum);
        if (pops.size() > 8) pops.remove(0);
        pops.add(new Pop(e.getId(), e.position(), e.getBbHeight(), System.currentTimeMillis(), n, e.getId() * 7919L + n));
    }

    @Override public void onEntityDeath(LivingEntity e) { counts.remove(e.getId()); }

    private int tint(float position) {
        float time = (System.currentTimeMillis() - epoch) / 1000f;
        if (style.is("Свой")) return ColorUtil.lerp(color.color(), 0xFFFFFFFF, 0.25f * (0.5f + 0.5f * (float) Math.sin((position + time * 0.4f) * Math.PI * 2)));
        float wave = 0.5f + 0.5f * (float) Math.sin((position + time * 0.4f) * Math.PI * 2);
        return ColorUtil.lerp(GOLD, GREEN, wave * 0.55f);
    }

    private Vec3 anchor(Pop p, float partial) {
        Entity e = mc().level == null ? null : mc().level.getEntity(p.entity());
        return e != null ? e.getPosition(partial) : p.at();
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pops.isEmpty()) return;
        long now = System.currentTimeMillis();
        pops.removeIf(p -> (now - p.start()) / 1000f > LIFE);
        if (pops.isEmpty()) return;
        float partial = Render3D.partial();
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        var glow = Fx3D.glow(ctx);
        Vec3 cam = Render3D.cameraPos(ctx);
        double s = scale.get();
        for (Pop p : pops) {
            float t = (now - p.start()) / 1000f / LIFE;
            Vec3 feet = anchor(p, partial);
            Vec3 chest = feet.add(0, p.height() * 0.55, 0);
            float fade = 1 - t;
            float flash = Math.max(0, 1 - t * 5);
            Fx3D.glowDot(ps, glow, ctx, chest.x, chest.y, chest.z, (0.6 + 1.6 * (1 - flash)) * s, ColorUtil.withAlpha(ColorUtil.lerp(tint(0), 0xFFFFFFFF, 0.5f), flash * 0.9f));
            for (int r = 0; r < 2; r++) {
                float rt = Math.max(0, Math.min(1, (t - r * 0.12f) / 0.7f));
                if (rt <= 0 || rt >= 1) continue;
                double eased = 1 - Math.pow(1 - rt, 3);
                Fx3D.ringFlat(ps, glow, feet.x, feet.y + 0.03, feet.z, (0.3 + 2.4 * eased) * s, 0.09 * s, ColorUtil.withAlpha(tint(r * 0.5f), (1 - rt) * 0.9f), 64);
            }
            float climb = Math.min(1, t / 0.6f);
            if (climb < 1) {
                double eased = 1 - Math.pow(1 - climb, 2);
                Fx3D.ringFlat(ps, glow, feet.x, feet.y + p.height() * eased * 1.15, feet.z, (0.45 + 0.35 * eased) * s, 0.06 * s, ColorUtil.withAlpha(tint(0.25f), (1 - climb) * 0.95f), 48);
            }
            if (!sparks.on()) continue;
            Random rnd = new Random(p.seed());
            float seconds = t * LIFE;
            for (int i = 0; i < SPARKS; i++) {
                double a = rnd.nextDouble() * Math.PI * 2, out = (1.4 + rnd.nextDouble() * 2.2) * s, up = (2.8 + rnd.nextDouble() * 3.2) * s;
                double st = Math.max(0, seconds - rnd.nextDouble() * 0.12);
                if (st <= 0) continue;
                Vec3 head = sparkAt(chest, a, out, up, st, s), tail = sparkAt(chest, a, out, up, Math.max(0, st - 0.05), s);
                int c = tint(i / (float) SPARKS);
                Fx3D.streak(ps, glow, cam, tail, head, 0.05 * s, ColorUtil.withAlpha(c, 0), ColorUtil.withAlpha(c, fade));
            }
        }
        Render3D.end(ctx);
    }

    /** Искра с сопротивлением воздуха: скорость спадает экспонентой, гравитация тянет вниз. */
    private static Vec3 sparkAt(Vec3 from, double angle, double out, double up, double t, double s) {
        double drag = (1 - Math.exp(-t * 2.2)) / 2.2;
        return from.add(Math.cos(angle) * out * drag, up * drag - 2.25 * t * t * s, Math.sin(angle) * out * drag);
    }

    @Override
    public void onRenderOverlay(GuiGraphics g, DeltaTracker delta) {
        if (!label.on() || pops.isEmpty()) return;
        long now = System.currentTimeMillis();
        float partial = delta.getGameTimeDeltaPartialTick(false);
        for (Pop p : pops) {
            float t = (now - p.start()) / 1000f / LIFE;
            if (t >= 1) continue;
            float[] at = Projection.toScreen(anchor(p, partial).add(0, p.height() + 0.45 + t * 0.6, 0));
            if (at == null) continue;
            float pop01 = Math.min(1, t * LIFE / 0.18f);
            float bounce = pop01 < 1 ? 0.4f + (float) Math.sin(pop01 * Math.PI * 0.75) : 1;
            float alpha = t > 0.7f ? 1 - (t - 0.7f) / 0.3f : 1;
            float sc = 1.4f * scale.getFloat() * bounce;
            String text = "POP ×" + p.count();
            float w = Render2D.widthF(text) * sc, hgt = 9 * sc;
            int c = tint(0);
            Gfx.shadow(g, at[0] - w / 2 - 6, at[1] - hgt / 2 - 2, w + 12, hgt + 4, hgt / 2, 10, ColorUtil.withAlpha(c, 0.3f * alpha));
            Render2D.textScaled(g, text, at[0] - w / 2 + sc * 0.6f, at[1] - hgt / 2 + sc * 0.6f, sc, ColorUtil.withAlpha(0xFF1A1206, alpha * 0.8f), false);
            Render2D.textScaled(g, text, at[0] - w / 2, at[1] - hgt / 2, sc, ColorUtil.withAlpha(c, alpha), false);
        }
    }

    @Override public void onDisable() { pops.clear(); counts.clear(); }
    @Override public void onDisconnect() { onDisable(); }
}
