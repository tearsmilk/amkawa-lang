package milk.oculusvisuals.modules.visual;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.MultiSelectSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Friends;
import milk.oculusvisuals.core.util.Visibility;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Хитбоксы сущностей: рамка, заливка, линия взгляда. У невидимых (если их показывать) хитбокса нет: у игроков
 * в инвизе — только ник и цветной нимб над головой. Наблюдателей не рисуем.
 */
public class HitboxesModule extends Module {
    private final MultiSelectSetting targets = add(new MultiSelectSetting("Кого", "", List.of("Игроки", "Мобы", "Предметы", "Остальное"), "Игроки", "Мобы"));
    private final BooleanSetting fill = add(new BooleanSetting("Заливка", "", true));
    private final BooleanSetting eyeLine = add(new BooleanSetting("Линия взгляда", "", false));
    private final NumberSetting range = add(new NumberSetting("Дальность", "", 48, 8, 128, 1, " бл"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFFFFFFF));
    private final ColorSetting friendColor = add(new ColorSetting("Цвет друзей", "", 0xFF5FB36A));
    private final NumberSetting fillAlpha = add(new NumberSetting("Прозрачность заливки", "", 40, 0, 255, 1).visibleWhen(fill::on));
    /** Общая с модулем «Видимость» настройка: тот же объект, меняется в обоих местах сразу. */
    private final BooleanSetting showInvisible = add(Visibility.SHOW_INVISIBLE);
    private final BooleanSetting inviNames = add(new BooleanSetting("Ник невидимых", "Над игроком в инвизе — его ник (хитбокса у невидимых нет)", true)
            .visibleWhen(Visibility::showInvisible));
    private final BooleanSetting halo = add(new BooleanSetting("Нимб невидимых", "Цветной нимб над головой игрока в инвизе", true)
            .visibleWhen(Visibility::showInvisible));
    private final BooleanSetting haloRainbow = add(new BooleanSetting("Радужный нимб", "", false)
            .visibleWhen(() -> Visibility.showInvisible() && halo.on()));
    private final ColorSetting haloColor = add(new ColorSetting("Цвет нимба", "", 0xFFD97757)
            .visibleWhen(() -> Visibility.showInvisible() && halo.on() && !haloRainbow.on()));

    public HitboxesModule() {
        super("Hitboxes", "Хитбоксы", "Рамки вокруг сущностей с заливкой и линией взгляда", ModuleCategory.VISUALS);
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (mc().level == null || mc().player == null) return;
        float partial = Render3D.partial();
        double r2 = range.get() * range.get();
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        var lines = Render3D.lines(ctx);
        var quads = Render3D.quads(ctx);
        for (Entity e : mc().level.entitiesForRendering()) {
            if (e == mc().player && mc().options.getCameraType().isFirstPerson()) continue;
            if (!matches(e) || Visibility.hidden(e) || mc().player.distanceToSqr(e) > r2) continue;
            int c = Friends.isFriend(e) ? friendColor.color() : color.color();
            if (Visibility.invisible(e)) {                      // у невидимых хитбокс вырезан: только нимб у игроков
                if (halo.on() && e instanceof Player) drawHalo(ps, quads, lines, e, partial);
                continue;
            }
            AABB box = Render3D.lerpBox(e, partial);
            Render3D.lineBox(ps, lines, box, c);
            if (fill.on()) Render3D.filledBox(ps, quads, box, ColorUtil.withAlpha(c, fillAlpha.getInt()));
            if (eyeLine.on() && e instanceof LivingEntity le) {
                Vec3 eye = Render3D.lerpPos(e, partial).add(0, le.getEyeHeight(), 0);
                Vec3 look = le.getViewVector(partial).scale(2);
                Render3D.line(ps, lines, eye.x, eye.y, eye.z, eye.x + look.x, eye.y + look.y, eye.z + look.z, 0xFFE05A4F);
            }
        }
        Render3D.end(ctx);
    }

    private int haloColor(Entity e) {
        return haloRainbow.on() ? ColorUtil.rainbow(e.getId() * 0.37) : haloColor.color();
    }

    /** Нимб: горизонтальное светящееся кольцо чуть выше головы, слегка покачивается. */
    private void drawHalo(com.mojang.blaze3d.vertex.PoseStack ps, com.mojang.blaze3d.vertex.VertexConsumer quads,
                          com.mojang.blaze3d.vertex.VertexConsumer lines, Entity e, float partial) {
        Vec3 p = Render3D.lerpPos(e, partial);
        double bob = Math.sin((System.currentTimeMillis() % 100000L) / 400.0 + e.getId()) * 0.03;
        double y = p.y + e.getBbHeight() + 0.28 + bob;
        int c = haloColor(e);
        Render3D.filledRing(ps, quads, p.x, y, p.z, 0.24, 0.34, 32, ColorUtil.withAlpha(c, 0), ColorUtil.withAlpha(c, 150));
        Render3D.filledRing(ps, quads, p.x, y, p.z, 0.34, 0.42, 32, ColorUtil.withAlpha(c, 150), ColorUtil.withAlpha(c, 0));
        Render3D.circle(ps, lines, p.x, y, p.z, 0.34, 32, ColorUtil.withAlpha(c, 230));
    }

    /** Ник над игроком в инвизе (на экране, поверх мира). */
    @Override
    public void onRenderOverlay(net.minecraft.client.gui.GuiGraphicsExtractor g, net.minecraft.client.DeltaTracker delta) {
        if (!inviNames.on() || !Visibility.showInvisible() || mc().level == null || mc().player == null) return;
        if (!targets.has("Игроки")) return;
        float partial = Render3D.partial();
        double r2 = range.get() * range.get();
        Vec3 cam = mc().gameRenderer.mainCamera().position();
        for (Player pl : mc().level.players()) {
            if (pl == mc().player || Visibility.hidden(pl) || !Visibility.invisible(pl) || mc().player.distanceToSqr(pl) > r2) continue;
            Vec3 p = Render3D.lerpPos(pl, partial).add(0, pl.getBbHeight() + (halo.on() ? 0.62 : 0.4), 0);
            float[] s = milk.oculusvisuals.core.render.Projection.toScreen(p);
            if (s == null) continue;
            String name = pl.getName().getString();
            float sc = (float) Math.max(0.7, Math.min(1.3, 8.0 / Math.max(1, p.distanceTo(cam))));
            float w = milk.oculusvisuals.core.render.Render2D.widthF(name) * sc;
            int x = Math.round(s[0] - w / 2f - 4), y = Math.round(s[1] - 6 * sc - 2);
            milk.oculusvisuals.core.render.Render2D.roundedRect(g, x, y, Math.round(w + 8), Math.round(9 * sc + 4), 3, 0x99101014);
            int nameColor = Friends.isFriend(pl) ? friendColor.color() : (halo.on() ? haloColor(pl) : 0xFFFFFFFF);
            milk.oculusvisuals.core.render.Render2D.textScaled(g, name, s[0] - w / 2f, s[1] - 6 * sc + 0.5f, sc, nameColor, true);
        }
    }

    private boolean matches(Entity e) {
        if (e instanceof Player) return targets.has("Игроки");
        if (e instanceof LivingEntity) return targets.has("Мобы");
        if (e instanceof ItemEntity) return targets.has("Предметы");
        return targets.has("Остальное");
    }
}
