package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxPool;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Следы шагов: отпечатки подошвы и каблука по очереди слева / справа, повёрнутые по направлению шага,
 * медленно тают. На поверхности воды вместо следов расходятся круги.
 */
public class FootprintsModule extends Module {
    private static final int MAX = 600;

    private final NumberSetting lifetime = add(new NumberSetting("Время жизни", "", 20, 3, 120, 1, " с"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.5, 2.0, 0.05));
    private final NumberSetting stride = add(new NumberSetting("Шаг", "Расстояние между следами", 0.6, 0.3, 1.5, 0.05, " бл"));
    private final SelectSetting style = add(new SelectSetting("Стиль", "", "Вдавленные", "Вдавленные", "Цвет"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0x99D97757).visibleWhen(() -> style.is("Цвет")));
    private final NumberSetting depth = add(new NumberSetting("Глубина", "Насколько тёмные следы", 0.45, 0.1, 1.0, 0.05).visibleWhen(() -> style.is("Вдавленные")));
    private final BooleanSetting others = add(new BooleanSetting("Другим игрокам", "", true));
    private final BooleanSetting ripples = add(new BooleanSetting("Круги на воде", "", true));

    private static final class Track { double x, z; boolean left; boolean init; }

    private final FxPool prints = new FxPool(MAX);
    private final FxPool rings = new FxPool(200);
    private final Map<UUID, Track> tracks = new HashMap<>();
    private final Random rng = new Random();

    public FootprintsModule() {
        super("Footprints", "Следы", "Отпечатки шагов на земле и круги на воде", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisable() { prints.clear(); rings.clear(); tracks.clear(); }
    @Override public void onDisconnect() { onDisable(); }

    @Override
    public void onTick() {
        var level = mc().level;
        if (level == null) return;
        Set<UUID> seen = new HashSet<>();
        for (Player p : level.players()) {
            if (p != mc().player && !others.on()) continue;
            if (p.isSpectator() || p.isPassenger() || milk.oculusvisuals.core.util.Visibility.hidden(p)) continue;
            if (p != mc().player && p.distanceToSqr(mc().player) > 64 * 64) continue;
            seen.add(p.getUUID());
            Track t = tracks.computeIfAbsent(p.getUUID(), k -> new Track());
            if (!t.init) { t.x = p.getX(); t.z = p.getZ(); t.init = true; continue; }
            double dx = p.getX() - t.x, dz = p.getZ() - t.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            if (dist > 6) { t.x = p.getX(); t.z = p.getZ(); continue; } // телепорт
            boolean water = p.isInWater() && !p.isUnderWater();
            if (dist < stride.get() * (water ? 1.6 : 1)) continue;
            t.x = p.getX(); t.z = p.getZ();
            if (water) { if (ripples.on()) ripple(p); continue; }
            if (!p.onGround() || p.isCrouching() && dist < stride.get()) continue;
            BlockPos below = BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ());
            var state = level.getBlockState(below);
            if (state.isAir() || !state.getFluidState().isEmpty()) continue;
            float yaw = (float) Math.atan2(dz, dx);
            t.left = !t.left;
            double side = (t.left ? 0.13 : -0.13) * size.get();
            double nx = -Math.sin(yaw), nz = Math.cos(yaw);
            int i = prints.spawn(p.getX() + nx * side, p.getY() + 0.015 + rng.nextFloat() * 0.002, p.getZ() + nz * side, (float) (lifetime.get() * 20));
            if (i < 0) { prints.remove(0); i = prints.spawn(p.getX() + nx * side, p.getY() + 0.015, p.getZ() + nz * side, (float) (lifetime.get() * 20)); }
            if (i < 0) continue;
            prints.rot[i] = yaw;
            prints.state[i] = t.left ? 1 : 0;
        }
        tracks.keySet().retainAll(seen);
        for (int i = prints.count() - 1; i >= 0; i--) if (++prints.age[i] >= prints.life[i]) prints.remove(i);
        for (int i = rings.count() - 1; i >= 0; i--) if (++rings.age[i] >= rings.life[i]) rings.remove(i);
    }

    private void ripple(Player p) {
        var level = mc().level;
        BlockPos pos = BlockPos.containing(p.getX(), p.getY() + 0.5, p.getZ());
        // поверхность воды: ищем вверх последний блок воды
        int guard = 0;
        while (level.getFluidState(pos.above()).is(FluidTags.WATER) && guard++ < 3) pos = pos.above();
        if (!level.getFluidState(pos).is(FluidTags.WATER)) return;
        double y = pos.getY() + level.getFluidState(pos).getHeight(level, pos) + 0.02;
        int i = rings.spawn(p.getX(), y, p.getZ(), 30);
        if (i >= 0) rings.size[i] = 0.9f * size.getFloat();
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (prints.count() == 0 && rings.count() == 0) return;
        float pt = Render3D.partial();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx);
        float s = size.getFloat();
        int base = style.is("Цвет") ? color.color() : ColorUtil.withAlpha(0xFF1A140F, Math.round(255 * depth.getFloat()));
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        Vector3f a = new Vector3f(), b = new Vector3f();
        for (int i = 0; i < prints.count(); i++) {
            double x = prints.x[i], y = prints.y[i], z = prints.z[i];
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            float t = prints.t(i, pt);
            float alpha = t > 0.7f ? 1f - (t - 0.7f) / 0.3f : 1f;
            int c = ColorUtil.fade(base, alpha);
            float yaw = prints.rot[i];
            float fx = (float) Math.cos(yaw), fz = (float) Math.sin(yaw);
            // подошва — вытянутый диск по направлению шага, каблук — диск поменьше сзади
            a.set(fx, 0, fz).mul(0.11f * s);
            b.set(-fz, 0, fx).mul(0.055f * s);
            FxRender.disc(pose, vc, x + fx * 0.05 * s, y, z + fz * 0.05 * s, a, b, 1f, 12, c, ColorUtil.fade(c, 0.55f));
            a.set(fx, 0, fz).mul(0.05f * s);
            b.set(-fz, 0, fx).mul(0.045f * s);
            FxRender.disc(pose, vc, x - fx * 0.11 * s, y, z - fz * 0.11 * s, a, b, 1f, 10, c, ColorUtil.fade(c, 0.55f));
        }
        int ringColor = style.is("Цвет") ? color.color() : 0xB0E8F4FF;
        for (int i = 0; i < rings.count(); i++) {
            float t = rings.t(i, pt);
            float r = rings.size[i] * (0.15f + 0.85f * (float) Math.sqrt(t));
            int c = ColorUtil.fade(ringColor, (1f - t) * 0.8f);
            FxRender.ring(pose, vc, rings.x[i], rings.y[i], rings.z[i], FxRender.AXIS_X, FxRender.AXIS_Z, r * 0.88f, r, 24, ColorUtil.fade(c, 0.3f), c);
        }
        Render3D.end(ctx);
    }
}
