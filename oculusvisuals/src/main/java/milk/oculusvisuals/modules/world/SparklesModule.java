package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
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
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Блёстки: короткие четырёхлучевые искорки, вспыхивающие на поверхности земли вокруг игрока
 * (как искрящийся снег или песок на солнце) или в воздухе. Рисуются аддитивно и мерцают.
 * В отличие от «Атмосферы» (плавающие частицы) это вспышки на месте с лучами.
 */
public class SparklesModule extends Module {
    private static final int MAX = 600;

    private final SelectSetting where = add(new SelectSetting("Где", "", "На земле", "На земле", "В воздухе", "Везде"));
    private final NumberSetting amount = add(new NumberSetting("Количество", "Искр в секунду", 16, 2, 80, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 8, 2, 24, 1, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 0.22, 0.05, 0.8, 0.01));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "Сколько живёт искра", 1.2, 0.3, 4.0, 0.1, " с"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFEAF0FF));
    private final BooleanSetting rainbow = add(new BooleanSetting("Разноцветные", "Каждая искра своего оттенка", false));
    private final BooleanSetting nightOnly = add(new BooleanSetting("Только ночью", "", false));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private double acc;

    public SparklesModule() {
        super("Sparkles", "Блёстки", "Мерцающие искорки на земле и в воздухе вокруг игрока", ModuleCategory.WORLD);
    }

    @Override public void onDisable() { pool.clear(); }
    @Override public void onDisconnect() { pool.clear(); }

    @Override
    public void onTick() {
        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return;
        for (int i = pool.count() - 1; i >= 0; i--) {
            pool.step(i);
            if (++pool.age[i] >= pool.life[i]) pool.remove(i);
        }
        if (nightOnly.on() && FxRender.ambient() > 0.6f) return;
        acc += amount.get() / 20.0;
        int tries = 0;
        while (acc >= 1 && tries++ < 40) {
            double r = radius.get();
            double x = p.getX() + (rng.nextDouble() * 2 - 1) * r, z = p.getZ() + (rng.nextDouble() * 2 - 1) * r;
            boolean ground = where.is("На земле") || where.is("Везде") && rng.nextBoolean();
            double y;
            if (ground) {
                // сверху вниз от уровня головы ищем твёрдый блок с воздухом над ним
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos((int) Math.floor(x), (int) Math.floor(p.getY() + 3), (int) Math.floor(z));
                y = Double.NaN;
                for (int k = 0; k < 8; k++) {
                    var below = level.getBlockState(pos.below());
                    if (level.getBlockState(pos).isAir() && !below.isAir() && below.getFluidState().isEmpty()
                            && below.isCollisionShapeFullBlock(level, pos.below())) { y = pos.getY() + 0.03; break; }
                    pos.move(0, -1, 0);
                }
                if (Double.isNaN(y)) continue;
            } else {
                y = p.getY() + rng.nextDouble() * 3.5;
                if (!level.getBlockState(BlockPos.containing(x, y, z)).isAir()) continue;
            }
            acc -= 1;
            int i = pool.spawn(x, y, z, (float) (duration.get() * 20 * (0.6 + rng.nextDouble() * 0.8)));
            if (i < 0) break;
            pool.size[i] = size.getFloat() * (0.5f + rng.nextFloat());
            pool.seed[i] = rng.nextFloat();
            pool.rot[i] = rng.nextFloat() * 0.6f - 0.3f;
            pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.02f;
            pool.color[i] = rainbow.on() ? ColorUtil.hsv(rng.nextFloat(), 0.45f, 1f) : 0;
            if (!ground) pool.vy[i] = 0.004f;
        }
        if (acc > 4) acc = 4;
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        long time = mc().level == null ? 0 : mc().level.getGameTime();
        int base = color.color();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = FxRender.glow(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            float t = pool.t(i, pt);
            float pulse = (float) Math.sin(Math.PI * t);
            float twinkle = 0.65f + 0.35f * (float) Math.sin((time + pt) * (0.6 + pool.seed[i]) + pool.seed[i] * 20);
            float a = pulse * pulse * twinkle;
            if (a <= 0.02f) continue;
            int col = pool.color[i] != 0 ? ColorUtil.withAlpha(pool.color[i], ColorUtil.alpha(base)) : base;
            int c = ColorUtil.fade(col, a);
            float s = pool.size[i] * (0.6f + 0.4f * pulse);
            float rot = pool.rot[i] + pool.rotSpeed[i] * (pool.age[i] + pt);
            // лучи — два вытянутых тонких ромба крест-накрест, длинный и короткий, плюс ядро
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.09f, s, rot, c);
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.09f, s * 0.75f, rot + 1.5708f, c);
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.05f, s * 0.4f, rot + 0.785f, ColorUtil.fade(c, 0.6f));
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.05f, s * 0.4f, rot - 0.785f, ColorUtil.fade(c, 0.6f));
            FxRender.billboard(pose, vc, left, up, x, y, z, s * 0.22f, s * 0.22f, 0.785f, ColorUtil.fade(c, FxMath.clamp01(a * 1.2f)));
        }
        Render3D.end(ctx);
    }
}
