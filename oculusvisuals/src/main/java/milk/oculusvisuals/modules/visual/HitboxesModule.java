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
 * Хитбоксы сущностей: рамка, заливка, линия взгляда. Невидимые (если их показывать) — полупрозрачные и пунктиром,
 * как подсказка «игрок в инвизе»; ванильный F3+B тоже рисует их хитбоксы. Наблюдателей не рисуем.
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
    private final BooleanSetting dashInvisible = add(new BooleanSetting("Пунктир невидимых", "Игроки в инвизе — полупрозрачной пунктирной рамкой", true)
            .visibleWhen(Visibility::showInvisible));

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
            boolean ghost = dashInvisible.on() && Visibility.invisible(e);
            AABB box = Render3D.lerpBox(e, partial);
            if (ghost) {
                c = ColorUtil.withAlpha(c, 0.55f);
                dashedBox(ps, lines, box, c);
            } else Render3D.lineBox(ps, lines, box, c);
            if (fill.on()) Render3D.filledBox(ps, quads, box, ColorUtil.withAlpha(c, ghost ? fillAlpha.getInt() / 2 : fillAlpha.getInt()));
            if (eyeLine.on() && e instanceof LivingEntity le) {
                Vec3 eye = Render3D.lerpPos(e, partial).add(0, le.getEyeHeight(), 0);
                Vec3 look = le.getViewVector(partial).scale(2);
                Render3D.line(ps, lines, eye.x, eye.y, eye.z, eye.x + look.x, eye.y + look.y, eye.z + look.z, 0xFFE05A4F);
            }
        }
        Render3D.end(ctx);
    }

    private static final double DASH = 0.12;

    /** Рамка пунктиром: каждое из 12 рёбер — чередование штрихов и пропусков по DASH блока. */
    private static void dashedBox(com.mojang.blaze3d.vertex.PoseStack ps, com.mojang.blaze3d.vertex.VertexConsumer vc, AABB b, int c) {
        double[] xs = {b.minX, b.maxX}, ys = {b.minY, b.maxY}, zs = {b.minZ, b.maxZ};
        for (double y : ys) for (double z : zs) dashed(ps, vc, b.minX, y, z, b.maxX, y, z, c);
        for (double x : xs) for (double z : zs) dashed(ps, vc, x, b.minY, z, x, b.maxY, z, c);
        for (double x : xs) for (double y : ys) dashed(ps, vc, x, y, b.minZ, x, y, b.maxZ, c);
    }

    private static void dashed(com.mojang.blaze3d.vertex.PoseStack ps, com.mojang.blaze3d.vertex.VertexConsumer vc,
                               double x1, double y1, double z1, double x2, double y2, double z2, int c) {
        double len = Math.sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) + (z2 - z1) * (z2 - z1));
        int n = Math.max(1, (int) Math.round(len / DASH));
        if (n % 2 == 0) n++;                                   // нечётное число частей — штрихи на обоих концах
        for (int i = 0; i < n; i += 2) {
            double a = i / (double) n, e = (i + 1) / (double) n;
            Render3D.line(ps, vc, x1 + (x2 - x1) * a, y1 + (y2 - y1) * a, z1 + (z2 - z1) * a,
                    x1 + (x2 - x1) * e, y1 + (y2 - y1) * e, z1 + (z2 - z1) * e, c);
        }
    }

    private boolean matches(Entity e) {
        if (e instanceof Player) return targets.has("Игроки");
        if (e instanceof LivingEntity) return targets.has("Мобы");
        if (e instanceof ItemEntity) return targets.has("Предметы");
        return targets.has("Остальное");
    }
}
