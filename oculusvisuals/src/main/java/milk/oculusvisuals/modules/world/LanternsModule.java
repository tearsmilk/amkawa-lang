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
import milk.oculusvisuals.core.render.WorldRenderContext;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Random;
import java.util.SplittableRandom;

/**
 * Небесные фонарики: бумажные фонари поднимаются в небо, покачиваясь на ветру; внутри
 * мерцает огонёк, вокруг — тёплый ореол. Корпус — усечённая четырёхгранная «бумага» с градиентом,
 * ореол и пламя — аддитивные билборды. Количество ограничено, далёкие рисуются проще.
 * <p>
 * Садовые фонари (режим «Садовые» / «Оба», как у референса): каменные торо стоят в загруженных чанках
 * под открытым небом на твёрдой земле. Место выбирается детерминированно по координатам чанка, поэтому
 * фонари не «прыгают» при перезаходе. В сумерках и ночью в окошках теплится свеча. Только внешний вид.
 */
public class LanternsModule extends Module {
    private static final int MAX = 120;

    private final NumberSetting count = add(new NumberSetting("Количество", "Фонариков одновременно", 24, 2, MAX, 1));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 28, 8, 64, 1, " бл"));
    private final NumberSetting size = add(new NumberSetting("Размер", "", 1.0, 0.4, 2.5, 0.05));
    private final NumberSetting rise = add(new NumberSetting("Скорость подъёма", "", 1.0, 0.2, 3.0, 0.05));
    private final SelectSetting mode = add(new SelectSetting("Режим", "Небесные фонарики, садовые фонари в чанках или оба", "Небесные",
            "Небесные", "Садовые", "Оба"));
    private final SelectSetting style = add(new SelectSetting("Стиль", "", "Бумажные", "Бумажные", "Цвет", "Радуга"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFFFB35C).visibleWhen(() -> style.is("Цвет")));
    private final BooleanSetting glow = add(new BooleanSetting("Ореол", "", true));
    private final BooleanSetting nightOnly = add(new BooleanSetting("Только ночью", "", true));
    private final NumberSetting gardenChance = add(new NumberSetting("Садовых фонарей", "Доля чанков с садовым фонарём", 0.12, 0.02, 0.6, 0.01)
            .visibleWhen(() -> !mode.is("Небесные")));
    private final NumberSetting gardenRadius = add(new NumberSetting("Радиус садовых", "", 80, 24, 192, 8, " бл")
            .visibleWhen(() -> !mode.is("Небесные")));
    private final NumberSetting gardenSize = add(new NumberSetting("Размер садовых", "", 1.0, 0.6, 1.8, 0.05)
            .visibleWhen(() -> !mode.is("Небесные")));

    /** Садовый фонарь: точка на земле и фаза мерцания свечи. */
    private record Garden(double x, double y, double z, float phase) {}
    private final Long2ObjectOpenHashMap<Garden> garden = new Long2ObjectOpenHashMap<>();
    /** Чанки, которые уже проверены (с фонарём или без). */
    private final LongOpenHashSet gardenChecked = new LongOpenHashSet();
    private double placedChance = -1;

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private int ticks;

    public LanternsModule() {
        super("Lanterns", "Фонарики", "Небесные фонарики поднимаются в небо вокруг игрока", ModuleCategory.WORLD);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public void onDisable() { pool.clear(); clearGarden(); }
    @Override public void onDisconnect() { pool.clear(); clearGarden(); }

    private void clearGarden() {
        garden.clear();
        gardenChecked.clear();
    }

    private boolean sky() { return !mode.is("Садовые"); }
    private boolean gardens() { return !mode.is("Небесные"); }

    @Override
    public void onTick() {
        var p = mc().player;
        if (p == null) return;
        ticks++;
        for (int i = pool.count() - 1; i >= 0; i--) {
            float s = pool.seed[i];
            pool.vx[i] = (float) Math.sin((ticks + s * 300) * 0.021) * 0.012f + 0.006f;
            pool.vz[i] = (float) Math.cos((ticks + s * 250) * 0.017) * 0.012f + 0.003f;
            pool.step(i);
            double dx = pool.x[i] - p.getX(), dz = pool.z[i] - p.getZ();
            double r = radius.get() * 1.6;
            if (++pool.age[i] >= pool.life[i] || dx * dx + dz * dz > r * r) pool.remove(i);
        }
        boolean allowed = sky() && (!nightOnly.on() || isNight());
        if (allowed && pool.count() < count.getInt() && rng.nextFloat() < 0.25f) spawn(p.getX(), p.getY(), p.getZ());
        if (gardens()) { if (ticks % 20 == 0) updateGarden(mc().level, p.getX(), p.getZ()); }
        else if (!garden.isEmpty()) clearGarden();
    }

    // ------------------------------------------------------------------------------------- садовые фонари
    private void updateGarden(Level level, double px, double pz) {
        if (level == null) return;
        if (placedChance != gardenChance.get()) { clearGarden(); placedChance = gardenChance.get(); }
        int r = (int) Math.ceil(gardenRadius.get() / 16.0);
        int pcx = ((int) Math.floor(px)) >> 4, pcz = ((int) Math.floor(pz)) >> 4;
        // забываем далёкие и выгруженные чанки, фонари без опоры (землю сломали)
        gardenChecked.removeIf(key -> Math.abs(ChunkPos.getX(key) - pcx) > r + 2 || Math.abs(ChunkPos.getZ(key) - pcz) > r + 2
                || !level.hasChunk(ChunkPos.getX(key), ChunkPos.getZ(key)));
        garden.keySet().retainAll(gardenChecked);
        garden.values().removeIf(g -> !hasSupport(level, BlockPos.containing(g.x(), g.y(), g.z())));
        int budget = 48;
        for (int dx = -r; dx <= r && budget > 0; dx++) {
            for (int dz = -r; dz <= r && budget > 0; dz++) {
                int cx = pcx + dx, cz = pcz + dz;
                long key = ChunkPos.pack(cx, cz);
                if (gardenChecked.contains(key) || !level.hasChunk(cx, cz)) continue;
                gardenChecked.add(key);
                budget--;
                SplittableRandom seed = new SplittableRandom(key ^ 0x432190DF2C4F975CL);
                if (seed.nextDouble() >= gardenChance.get()) continue;
                for (int attempt = 0; attempt < 5; attempt++) {
                    int x = (cx << 4) + seed.nextInt(2, 14), z = (cz << 4) + seed.nextInt(2, 14);
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.canSeeSky(pos) || !hasSupport(level, pos)) continue;
                    garden.put(key, new Garden(x + 0.5, y, z + 0.5, (float) seed.nextDouble(100)));
                    break;
                }
            }
        }
    }

    private static boolean hasSupport(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).isAir()) return false;
        BlockPos below = pos.below();
        var ground = level.getBlockState(below);
        return ground.getFluidState().isEmpty() && !ground.is(BlockTags.LEAVES) && ground.isFaceSturdy(level, below, Direction.UP);
    }

    /** Насколько горит свеча: ночью полностью, в сумерках разгорается, днём едва теплится. */
    private float dusk() {
        var level = mc().level;
        if (level == null) return 0f;
        long t = level.getOverworldClockTime() % 24000;
        if (t >= 13000 && t <= 23000) return 1f;
        if (t > 11500 && t < 13000) return 0.15f + 0.85f * (t - 11500) / 1500f;
        if (t > 23000) return 1f - 0.85f * (t - 23000) / 1000f;
        return 0.15f;
    }

    private void renderGarden(WorldRenderContext ctx, Vec3 cam, Vector3f fwd, Vector3f left, Vector3f up, long time, float pt) {
        if (garden.isEmpty()) return;
        float light = milk.oculusvisuals.core.fx.FxRender.ambient();
        float dusk = dusk();
        double maxD = gardenRadius.get() + 16;
        float s = gardenSize.getFloat();
        int stone = FxRender.lit(0xFF8A8478, Math.max(light, 0.35f));
        int stoneDark = FxRender.lit(0xFF6E685E, Math.max(light, 0.35f));
        int roof = FxRender.lit(0xFF5F5A52, Math.max(light, 0.35f));
        int flame = paperColor(-1);
        Render3D.begin(ctx);
        var ps = ctx.matrices();
        VertexConsumer vc = Render3D.quads(ctx);
        for (Garden g : garden.values()) {
            double dx = g.x() - cam.x, dz = g.z() - cam.z;
            if (dx * dx + dz * dz > maxD * maxD || !FxRender.visible(cam, fwd, g.x(), g.y() + 0.6, g.z(), 1.5)) continue;
            double x = g.x(), y = g.y(), z = g.z();
            float f = (float) (0.8 + 0.12 * Math.sin((time + pt) * 0.53 + g.phase()) + 0.08 * Math.sin((time + pt) * 0.89 + g.phase() * 3));
            int window = ColorUtil.lerp(stoneDark, ColorUtil.withAlpha(flame, 255), Math.min(1f, dusk * f));
            box(ps, vc, x, y, z, 0.20 * s, 0.00, 0.10 * s, stoneDark, stone);        // основание
            box(ps, vc, x, y, z, 0.09 * s, 0.10 * s, 0.44 * s, stoneDark, stone);    // стойка
            box(ps, vc, x, y, z, 0.22 * s, 0.44 * s, 0.50 * s, stone, stone);        // полка
            box(ps, vc, x, y, z, 0.17 * s, 0.50 * s, 0.74 * s, window, window);      // фонарная камера
            box(ps, vc, x, y, z, 0.20 * s, 0.50 * s, 0.53 * s, stone, stone);        // нижняя рамка
            box(ps, vc, x, y, z, 0.29 * s, 0.74 * s, 0.80 * s, roof, roof);          // крыша
            box(ps, vc, x, y, z, 0.17 * s, 0.80 * s, 0.86 * s, roof, roof);
            box(ps, vc, x, y, z, 0.05 * s, 0.86 * s, 0.94 * s, roof, stone);         // навершие
        }
        if (glow.on() && dusk > 0.2f) {
            VertexConsumer gl = FxRender.glow(ctx);
            PoseStack.Pose pose = ps.last();
            for (Garden g : garden.values()) {
                double dx = g.x() - cam.x, dz = g.z() - cam.z;
                if (dx * dx + dz * dz > maxD * maxD || !FxRender.visible(cam, fwd, g.x(), g.y() + 0.6, g.z(), 1.5)) continue;
                float f = (float) (0.8 + 0.12 * Math.sin((time + pt) * 0.53 + g.phase()) + 0.08 * Math.sin((time + pt) * 0.89 + g.phase() * 3));
                double cy = g.y() + 0.62 * s;
                FxRender.billboard(pose, gl, left, up, g.x(), cy, g.z(), 1.8f * s, 1.8f * s, 0f, ColorUtil.fade(flame, 0.13f * dusk * f));
                FxRender.billboard(pose, gl, left, up, g.x(), cy, g.z(), 0.5f * s, 0.5f * s, 0.785f, ColorUtil.fade(0xFFFFF1B0, 0.3f * dusk * f));
            }
        }
        Render3D.end(ctx);
    }

    /** Квадратный в плане блок фонаря от высоты y0 до y1 (в долях размера). */
    private static void box(PoseStack ps, VertexConsumer vc, double x, double y, double z, double half, double y0, double y1, int bottom, int top) {
        Render3D.gradientBox(ps, vc, new AABB(x - half, y + y0, z - half, x + half, y + y1, z + half), bottom, top);
    }

    private boolean isNight() {
        var level = mc().level;
        if (level == null) return false;
        long t = level.getOverworldClockTime() % 24000;
        return t > 12500 && t < 23500;
    }

    private void spawn(double px, double py, double pz) {
        double ang = rng.nextDouble() * Math.PI * 2, d = 5 + rng.nextDouble() * (radius.get() - 5);
        double x = px + Math.cos(ang) * d, z = pz + Math.sin(ang) * d;
        double y = py - 2 + rng.nextDouble() * 10;
        int i = pool.spawn(x, y, z, 600 + rng.nextInt(500));
        if (i < 0) return;
        pool.seed[i] = rng.nextFloat();
        pool.vy[i] = (0.025f + rng.nextFloat() * 0.025f) * rise.getFloat();
        pool.size[i] = size.getFloat() * (0.75f + rng.nextFloat() * 0.5f);
        pool.rot[i] = rng.nextFloat() * 6.28f;
        pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.01f;
        pool.color[i] = switch (style.get()) {
            case "Радуга" -> ColorUtil.hsv(rng.nextFloat(), 0.55f, 1f);
            case "Цвет" -> 0;
            default -> ColorUtil.lerp(0xFFFFC46B, 0xFFFF8A4C, rng.nextFloat() * 0.6f);
        };
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        float pt = Render3D.partial();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        long time = mc().level == null ? 0 : mc().level.getGameTime();
        if (gardens()) renderGarden(ctx, cam, fwd, left, up, time, pt);
        if (pool.count() == 0) return;
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        for (int i = 0; i < pool.count(); i++) {
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
            float a = alpha(i, pt);
            if (a <= 0.02f) continue;
            int paper = paperColor(i);
            float s = pool.size[i];
            float flick = flicker(i, time, pt);
            int bottom = ColorUtil.fade(ColorUtil.brighter(paper, 0.3f * flick), a * 0.95f);
            int top = ColorUtil.fade(ColorUtil.darker(paper, 0.72f), a * 0.9f);
            body(pose, vc, x, y, z, s * 0.18f, s * 0.24f, s * 0.55f, pool.rot[i] + pool.rotSpeed[i] * (pool.age[i] + pt), bottom, top);
        }
        if (glow.on()) {
            VertexConsumer g = FxRender.glow(ctx);
            for (int i = 0; i < pool.count(); i++) {
                double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
                if (!FxRender.visible(cam, fwd, x, y, z, 2)) continue;
                float a = alpha(i, pt);
                if (a <= 0.02f) continue;
                float s = pool.size[i], flick = flicker(i, time, pt);
                int paper = paperColor(i);
                double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
                boolean near = dx * dx + dy * dy + dz * dz < 40 * 40;
                FxRender.billboard(pose, g, left, up, x, y + s * 0.05, z, s * 1.9f, s * 1.9f, 0.785f, ColorUtil.fade(paper, a * 0.10f * flick));
                if (near) FxRender.billboard(pose, g, left, up, x, y + s * 0.1, z, s * 1.0f, s * 1.0f, 0f, ColorUtil.fade(paper, a * 0.16f * flick));
                FxRender.billboard(pose, g, left, up, x, y - s * 0.2, z, s * 0.12f, s * 0.2f, 0f, ColorUtil.fade(0xFFFFF1B0, a * flick));
            }
        }
        Render3D.end(ctx);
    }

    private float alpha(int i, float pt) {
        return FxMath.fadeInOut(pool.t(i, pt), 0.06f, 0.15f);
    }

    private float flicker(int i, long time, float pt) {
        float s = pool.seed[i];
        double tt = time + pt;
        return 0.8f + 0.12f * (float) Math.sin(tt * 0.9 + s * 40) + 0.08f * (float) Math.sin(tt * 2.3 + s * 13);
    }

    /** Цвет бумаги фонарика i; i = -1 — цвет пламени садового фонаря (стиль «Цвет» берёт цвет из настройки / темы). */
    private int paperColor(int i) {
        if (i < 0) return style.is("Цвет") ? ColorUtil.withAlpha(color.color(), 255) : 0xFFFFC46B;
        return pool.color[i] != 0 ? pool.color[i] : ColorUtil.withAlpha(color.color(), 255);
    }

    /** Корпус: четыре боковые грани от широкого верха к узкому низу, с градиентом; верх закрыт. */
    private static void body(PoseStack.Pose p, VertexConsumer vc, double x, double y, double z, float rBottom, float rTop, float h,
                             float yaw, int cBottom, int cTop) {
        float y0 = (float) (y - h * 0.5), y1 = (float) (y + h * 0.5);
        float[] bx = new float[4], bz = new float[4], tx = new float[4], tz = new float[4];
        for (int k = 0; k < 4; k++) {
            double a = yaw + k * Math.PI / 2;
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            bx[k] = (float) x + c * rBottom; bz[k] = (float) z + s * rBottom;
            tx[k] = (float) x + c * rTop; tz[k] = (float) z + s * rTop;
        }
        for (int k = 0; k < 4; k++) {
            int n = (k + 1) & 3;
            vc.addVertex(p, bx[k], y0, bz[k]).setColor(cBottom);
            vc.addVertex(p, bx[n], y0, bz[n]).setColor(cBottom);
            vc.addVertex(p, tx[n], y1, tz[n]).setColor(cTop);
            vc.addVertex(p, tx[k], y1, tz[k]).setColor(cTop);
        }
        vc.addVertex(p, tx[0], y1, tz[0]).setColor(cTop);
        vc.addVertex(p, tx[1], y1, tz[1]).setColor(cTop);
        vc.addVertex(p, tx[2], y1, tz[2]).setColor(cTop);
        vc.addVertex(p, tx[3], y1, tz[3]).setColor(cTop);
    }
}
