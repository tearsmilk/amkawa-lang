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
 * в инвизе — обычная табличка с ником и цветной кубик под ней. Наблюдателей не рисуем.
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
    private final BooleanSetting inviNames = add(new BooleanSetting("Ник невидимых", "Обычная табличка с ником (донат, ник, суффикс) у игроков в инвизе", true)
            .visibleWhen(Visibility::showInvisible));
    private final BooleanSetting halo = add(new BooleanSetting("Куб невидимых", "Вместо хитбокса — куб на месте головы (верхняя часть хитбокса)", true)
            .visibleWhen(Visibility::showInvisible));
    private final BooleanSetting haloRainbow = add(new BooleanSetting("Радужный куб", "", false)
            .visibleWhen(() -> Visibility.showInvisible() && halo.on()));
    private final ColorSetting haloColor = add(new ColorSetting("Цвет куба", "", 0xFFD97757)
            .visibleWhen(() -> Visibility.showInvisible() && halo.on() && !haloRainbow.on()));

    public HitboxesModule() {
        super("Hitboxes", "Хитбоксы", "Рамки вокруг сущностей с заливкой и линией взгляда", ModuleCategory.VISUALS);
        instance = this;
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
            if (Visibility.invisible(e)) {                      // у невидимых хитбокса нет: кубик под ванильным ником
                if (halo.on() && e instanceof Player && mc().player.hasLineOfSight(e)) drawCube(ps, quads, lines, e, partial);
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

    private static HitboxesModule instance;

    /** Показывать ванильную табличку с ником у игроков в инвизе (см. LivingEntityRendererMixin). */
    public static boolean invisibleNames() {
        HitboxesModule m = instance;
        return m != null && m.isEnabled() && m.inviNames.on() && Visibility.showInvisible();
    }

    /** Куб на месте головы: верхняя часть хитбокса, ширина и глубина — как у хитбокса, высота равна ширине. */
    private void drawCube(com.mojang.blaze3d.vertex.PoseStack ps, com.mojang.blaze3d.vertex.VertexConsumer quads,
                          com.mojang.blaze3d.vertex.VertexConsumer lines, Entity e, float partial) {
        AABB hb = Render3D.lerpBox(e, partial);
        double side = Math.min(hb.getXsize(), hb.getYsize());
        AABB box = new AABB(hb.minX, hb.maxY - side, hb.minZ, hb.maxX, hb.maxY, hb.maxZ);
        int c = haloColor(e);
        if (fill.on()) Render3D.filledBox(ps, quads, box, ColorUtil.withAlpha(c, fillAlpha.getInt()));
        Render3D.lineBox(ps, lines, box, ColorUtil.withAlpha(c, 235));
    }

    private boolean matches(Entity e) {
        if (e instanceof Player) return targets.has("Игроки");
        if (e instanceof LivingEntity) return targets.has("Мобы");
        if (e instanceof ItemEntity) return targets.has("Предметы");
        return targets.has("Остальное");
    }
}
