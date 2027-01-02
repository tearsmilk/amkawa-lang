package milk.oculusvisuals.modules.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.FxPool;
import milk.oculusvisuals.core.fx.FxRender;
import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Сезоны: листва и трава перекрашиваются под время года (поверх биомного цвета), весной часть рощ цветёт
 * вишней и в траве появляются цветы, летом — папоротники; с деревьев падают осенние листья, весенние
 * лепестки, летом в воздухе плавает пух. Перекраска и растения — при сборке чанков (миксины
 * {@code SeasonTintMixin} / {@code SeasonPlantsMixin}), при смене сезона чанки пересобираются один раз.
 * Только внешний вид: блоки мира и коллизии не меняются.
 */
public class AmbientSeasonsModule extends Module {
    public enum Season { SPRING, SUMMER, AUTUMN, WINTER }

    private static final int MAX = 900;
    /** Отдельный класс — блоки загружаются только при сборке чанков (и не нужны тестам). */
    private static final class Plants {
        static final Block[] SPRING_FLOWERS = { Blocks.OXEYE_DAISY, Blocks.PINK_TULIP, Blocks.ALLIUM, Blocks.AZURE_BLUET };
    }
    private static final Map<BlockState, List<BlockTintSource>> TINTS = new ConcurrentHashMap<>();

    /** Текущий сезон для потоков сборки чанков; null — модуль выключен. */
    private static volatile Season palette;
    private static volatile float tintStrength = 0.8f;
    private static volatile boolean plantsOn = true;

    private final SelectSetting season = add(new SelectSetting("Сезон", "«Авто» — по календарю", "Авто", "Авто", "Весна", "Лето", "Осень", "Зима"));
    private final NumberSetting tint = add(new NumberSetting("Перекраска", "Насколько листва и трава окрашиваются в цвет сезона", 0.8, 0.0, 1.0, 0.05));
    private final BooleanSetting plants = add(new BooleanSetting("Растения", "Весной — вишнёвые рощи и цветы, летом — папоротники", true));
    private final BooleanSetting falling = add(new BooleanSetting("Падающие листья", "Осенью листья, весной лепестки, летом пух", true));
    private final NumberSetting amount = add(new NumberSetting("Количество", "", 1.0, 0.2, 3.0, 0.1).visibleWhen(falling::on));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "", 20, 8, 48, 1, " бл").visibleWhen(falling::on));
    private final SelectSetting colors = add(new SelectSetting("Цвет листьев", "", "Сезон", "Сезон", "Свой").visibleWhen(falling::on));
    private final ColorSetting color = add(new ColorSetting("Свой цвет", "", 0xFFE58E39, false).visibleWhen(() -> falling.on() && colors.is("Свой")));

    private final FxPool pool = new FxPool(MAX);
    private final Random rng = new Random();
    private double acc;
    private int ticks;
    private Season applied;
    private float appliedTint = -1f;
    private boolean appliedPlants;
    private int calm;

    public AmbientSeasonsModule() {
        super("AmbientSeasons", "Сезоны", "Листва и трава в цветах сезона, вишнёвые рощи весной, падающие листья осенью", ModuleCategory.WORLD);
    }

    /** Активный сезон или null (модуль выключен). */
    public static Season current() { return palette; }

    /** Сезон по месяцу (1..12): зима — декабрь..февраль и т. д. */
    public static Season seasonOfMonth(int month) {
        return switch (month) {
            case 3, 4, 5 -> Season.SPRING;
            case 6, 7, 8 -> Season.SUMMER;
            case 9, 10, 11 -> Season.AUTUMN;
            default -> Season.WINTER;
        };
    }

    private Season wanted() {
        return switch (season.get()) {
            case "Весна" -> Season.SPRING;
            case "Лето" -> Season.SUMMER;
            case "Осень" -> Season.AUTUMN;
            case "Зима" -> Season.WINTER;
            default -> seasonOfMonth(LocalDate.now().getMonthValue());
        };
    }

    @Override public void onEnable() { calm = 0; }

    @Override
    public void onDisable() {
        pool.clear();
        applied = null;
        apply(null, tintStrength, plantsOn);
    }

    @Override public void onDisconnect() { pool.clear(); }

    // ------------------------------------------------------------------------------------- перекраска и растения
    /** Цвет сезона, к которому тянем биомный: [листва, трава]. */
    static int[] seasonTint(Season s) {
        return switch (s) {
            case SPRING -> new int[]{0xFFF0AAAF, 0xFFA7CB61};
            case SUMMER -> new int[]{0xFF69BB40, 0xFF86D34D};
            case AUTUMN -> new int[]{0xFFD3742E, 0xFFADA059};
            case WINTER -> new int[]{0xFFB0C8CF, 0xFFD4E5EA};
        };
    }

    /** Доля смешивания с цветом сезона при перекраске 1: [листва, трава]. */
    static float[] seasonMix(Season s) {
        return switch (s) {
            case SPRING -> new float[]{0.86f, 0.58f};
            case SUMMER -> new float[]{0.7f, 0.7f};
            case AUTUMN -> new float[]{0.87f, 0.72f};
            case WINTER -> new float[]{0.88f, 0.88f};
        };
    }

    public static List<BlockTintSource> tintSources(BlockState state, List<BlockTintSource> sources) {
        Season s = palette;
        float k = tintStrength;
        if (s == null || k <= 0.001f || sources.isEmpty()) return sources;
        boolean leaves = state.is(BlockTags.LEAVES);
        if (!leaves && !state.is(Blocks.GRASS_BLOCK) && !state.is(Blocks.SHORT_GRASS) && !state.is(Blocks.TALL_GRASS)
                && !state.is(Blocks.FERN) && !state.is(Blocks.LARGE_FERN) && !state.is(Blocks.VINE)) return sources;
        return TINTS.computeIfAbsent(state, ignored -> {
            int target = seasonTint(s)[leaves ? 0 : 1];
            float mix = seasonMix(s)[leaves ? 0 : 1] * k;
            return sources.stream().map(src -> (BlockTintSource) new BlockTintSource() {
                @Override public int color(BlockState block) { return src.color(block); }

                @Override
                public int colorInWorld(BlockState block, BlockAndTintGetter level, BlockPos pos) {
                    return ColorUtil.lerp(src.colorInWorld(block, level, pos) | 0xFF000000, target, mix);
                }

                @Override
                public int colorAsTerrainParticle(BlockState block, BlockAndTintGetter level, BlockPos pos) {
                    return ColorUtil.lerp(src.colorAsTerrainParticle(block, level, pos) | 0xFF000000, target, mix);
                }

                @Override public java.util.Set<net.minecraft.world.level.block.state.properties.Property<?>> relevantProperties() {
                    return src.relevantProperties();
                }
            }).toList();
        });
    }

    /** Модель, которой рисовать блок при сборке чанка (сам блок в мире не меняется). */
    public static BlockState renderPlant(BlockState state, BlockPos pos) {
        Season s = palette;
        if (s == null || !plantsOn || (s != Season.SPRING && s != Season.SUMMER)) return state;
        if (s == Season.SPRING && (state.is(Blocks.OAK_LEAVES) || state.is(Blocks.BIRCH_LEAVES)) && state.getFluidState().isEmpty()) {
            // рощи выбираются по клеткам 8×8 — соседние кроны цветут вместе
            int grove = Long.hashCode(Mth.getSeed(pos.getX() >> 3, 0, pos.getZ() >> 3));
            if ((grove & 3) < 2) return Blocks.CHERRY_LEAVES.defaultBlockState();
            return state;
        }
        if (!state.is(Blocks.SHORT_GRASS)) return state;
        int patch = Long.hashCode(Mth.getSeed(pos.getX() >> 2, 0, pos.getZ() >> 2));
        int plant = Long.hashCode(Mth.getSeed(pos.getX(), pos.getY(), pos.getZ()));
        if (s == Season.SPRING && (patch & 3) != 0 && (plant & 7) < 3) return Plants.SPRING_FLOWERS[(patch >>> 4) & 3].defaultBlockState();
        if (s == Season.SUMMER && (patch & 3) == 0 && (plant & 7) < 3) return Blocks.FERN.defaultBlockState();
        return state;
    }

    /** Смена сезона / силы / растений: сбрасываем кэш цветов и пересобираем чанки. */
    private static void apply(Season s, float strength, boolean withPlants) {
        palette = s;
        tintStrength = strength;
        plantsOn = withPlants;
        TINTS.clear();
        var mc = mc();
        if (mc.level != null) mc.levelExtractor.allChanged();
    }

    // ------------------------------------------------------------------------------------- тик
    @Override
    public void onTick() {
        Season want = wanted();
        float k = tint.getFloat();
        boolean pl = plants.on();
        if (want != applied || k != appliedTint || pl != appliedPlants) {
            // ждём, пока ползунок отпустят, чтобы не пересобирать чанки на каждый шаг
            if (++calm >= 10 || applied == null) {
                calm = 0;
                applied = want;
                appliedTint = k;
                appliedPlants = pl;
                apply(want, k, pl);
            }
        }

        var level = mc().level;
        var p = mc().player;
        if (level == null || p == null) return;
        if (palette == null) return;
        ticks++;
        updateFalling(level, p.getX(), p.getY(), p.getZ());
        if (!falling.on()) return;
        double rate = switch (palette) {
            case SPRING -> 14;
            case SUMMER -> 5;
            case AUTUMN -> 20;
            case WINTER -> 0;
        };
        float rain = WorldFx.weather(1f);
        acc += rate * amount.get() * (1 - rain * 0.7) / 20.0;
        int guard = 0;
        while (acc >= 1 && guard++ < 16) {
            acc -= 1;
            spawn(level, p.getX(), p.getY(), p.getZ());
        }
        if (acc > 1) acc = 0;
    }

    private void updateFalling(net.minecraft.world.level.Level level, double px, double py, double pz) {
        float gust = (float) Math.max(0, Math.sin(ticks * 0.013) * Math.sin(ticks * 0.0053 + 1.7)) * 2f;
        float w = 0.5f + gust;
        double r = radius.get() * 1.5;
        for (int i = pool.count() - 1; i >= 0; i--) {
            if (pool.state[i] == 1) { // лежит на земле и тает
                pool.px[i] = pool.x[i]; pool.py[i] = pool.y[i]; pool.pz[i] = pool.z[i];
                if (++pool.age[i] >= pool.life[i]) pool.remove(i);
                continue;
            }
            float s = pool.seed[i];
            boolean pollen = pool.color[i] >>> 24 == 0xC0;
            if (pollen) {
                // пух плавает почти без веса
                pool.vx[i] = 0.012f * w + (float) Math.sin((ticks + s * 200) * 0.031) * 0.01f;
                pool.vz[i] = 0.006f * w + (float) Math.cos((ticks + s * 170) * 0.027) * 0.01f;
                pool.vy[i] = (float) Math.sin((ticks + s * 90) * 0.045) * 0.006f - 0.002f;
            } else {
                float glide = (float) Math.sin((ticks + s * 100) * 0.11) * 0.035f;
                pool.vx[i] = 0.024f * w + glide;
                pool.vz[i] = 0.012f * w + (float) Math.cos((ticks + s * 80) * 0.09) * 0.022f;
                pool.vy[i] = -0.03f - s * 0.015f + Math.abs(glide) * 0.35f;
            }
            pool.step(i);
            pool.age[i]++;
            if ((i + ticks) % 6 == 0) pool.extra[i] = WorldFx.groundY(level, pool.x[i], pool.z[i]);
            double dx = pool.x[i] - px, dz = pool.z[i] - pz;
            if (pool.y[i] <= pool.extra[i] + 0.01) {
                if (pollen) { pool.remove(i); continue; }
                pool.state[i] = 1; pool.age[i] = 0; pool.life[i] = 100 + rng.nextInt(120);
                pool.y[i] = pool.py[i] = pool.extra[i] + 0.012 + rng.nextFloat() * 0.003;
            } else if (pool.age[i] > pool.life[i] || dx * dx + dz * dz > r * r || pool.y[i] < py - 40) {
                pool.remove(i);
            }
        }
    }

    private void spawn(net.minecraft.world.level.Level level, double px, double py, double pz) {
        double rad = radius.get();
        double ang = rng.nextDouble() * Math.PI * 2, d = Math.sqrt(rng.nextDouble()) * rad;
        double x = px + Math.cos(ang) * d, z = pz + Math.sin(ang) * d;
        int ground = WorldFx.groundY(level, x, z);
        if (ground > py + 24 || ground < py - 24) return;
        boolean summer = palette == Season.SUMMER;
        double y;
        if (summer) {
            y = ground + 0.5 + rng.nextDouble() * 4;
        } else {
            boolean canopy = level.getBlockState(BlockPos.containing(x, ground - 1, z)).is(BlockTags.LEAVES);
            if (canopy) y = ground - 1.6 + rng.nextDouble() * 1.4; // из-под кроны
            else if (rng.nextFloat() < 0.35f) y = Math.max(py, ground) + 6 + rng.nextDouble() * 10; // ветер несёт издалека
            else return;
        }
        int i = pool.spawn(x, y, z, summer ? 260 + rng.nextInt(200) : 1400);
        if (i < 0) return;
        pool.seed[i] = rng.nextFloat();
        pool.rot[i] = rng.nextFloat() * 6.28f;
        pool.rotSpeed[i] = (rng.nextFloat() - 0.5f) * 0.14f;
        pool.extra[i] = ground;
        if (summer) {
            pool.size[i] = 0.05f + rng.nextFloat() * 0.04f;
            pool.color[i] = ColorUtil.withAlpha(colors.is("Свой") ? color.color() : 0xFFFFF4C8, 0xC0);
        } else {
            pool.size[i] = (palette == Season.AUTUMN ? 0.26f : 0.16f) * (0.7f + rng.nextFloat() * 0.6f);
            pool.color[i] = ColorUtil.withAlpha(pick(), 0xF5);
        }
    }

    private int pick() {
        if (colors.is("Свой")) return ColorUtil.lerp(color.color(), ColorUtil.darker(color.color(), 0.75f), rng.nextFloat());
        return switch (palette) {
            case AUTUMN -> {
                int[] maple = {0xFFD8692A, 0xFFC4442A, 0xFFE8A23A, 0xFFB5832F};
                yield ColorUtil.lerp(maple[rng.nextInt(maple.length)], 0xFFF2C14E, rng.nextFloat() * 0.3f);
            }
            default -> ColorUtil.lerp(0xFFFFB7CE, 0xFFFFE6EE, rng.nextFloat());
        };
    }

    // ------------------------------------------------------------------------------------- отрисовка
    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (pool.count() == 0) return;
        float pt = Render3D.partial();
        float light = FxRender.ambient();
        Vec3 cam = Render3D.cameraPos(ctx);
        Vector3f fwd = FxRender.forward(ctx), left = Render3D.left(ctx), up = Render3D.up(ctx);
        Quaternionf q = new Quaternionf();
        Vector3f u = new Vector3f(), v = new Vector3f();
        Render3D.begin(ctx);
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer vc = Render3D.quads(ctx);
        boolean anyPollen = false;
        for (int i = 0; i < pool.count(); i++) {
            if (pool.color[i] >>> 24 == 0xC0) { anyPollen = true; continue; }
            double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
            if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
            double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
            if (dx * dx + dy * dy + dz * dz < 0.09) continue;
            boolean lying = pool.state[i] == 1;
            float a = lying ? 1f - FxMath.smoothstep(0.6f, 1f, pool.t(i, pt)) : FxMath.clamp01((pool.age[i] + pt) / 20f);
            if (a <= 0.02f) continue;
            float s = pool.size[i], time = pool.age[i] + pt;
            float yaw = pool.rot[i] + (lying ? 0 : pool.rotSpeed[i] * time);
            float tilt = lying ? 1.5708f : 1.5708f + (float) Math.sin(time * 0.13f + pool.seed[i] * 9) * 1.2f;
            q.identity().rotateY(yaw).rotateX(tilt);
            u.set(1, 0, 0).rotate(q).mul(s * 0.36f);
            v.set(0, 1, 0).rotate(q).mul(s * 0.5f);
            int c = FxRender.lit(ColorUtil.fade(pool.color[i], a), light);
            int vein = ColorUtil.darker(c, 0.78f);
            leaf(pose, vc, x, y, z, u, v, c, vein, palette == Season.AUTUMN);
        }
        if (anyPollen) {
            VertexConsumer g = FxRender.glow(ctx);
            for (int i = 0; i < pool.count(); i++) {
                if (pool.color[i] >>> 24 != 0xC0) continue;
                double x = pool.ix(i, pt), y = pool.iy(i, pt), z = pool.iz(i, pt);
                if (!FxRender.visible(cam, fwd, x, y, z, 1)) continue;
                float a = FxMath.fadeInOut(pool.t(i, pt), 0.15f, 0.25f);
                if (a <= 0.02f) continue;
                int c = ColorUtil.fade(ColorUtil.withAlpha(pool.color[i], 255), a * 0.5f * light);
                FxRender.billboard(pose, g, left, up, x, y, z, pool.size[i] * 2.2f, pool.size[i] * 2.2f, 0f, ColorUtil.fade(c, 0.35f));
                FxRender.billboard(pose, g, left, up, x, y, z, pool.size[i], pool.size[i], 0.785f, c);
            }
        }
        Render3D.end(ctx);
    }

    /** Лист: ромб-«змей», у кленового — два боковых лепестка; прожилка темнее. */
    private static void leaf(PoseStack.Pose p, VertexConsumer vc, double x, double y, double z, Vector3f u, Vector3f v,
                             int c, int vein, boolean maple) {
        float fx = (float) x, fy = (float) y, fz = (float) z;
        vc.addVertex(p, fx + v.x, fy + v.y, fz + v.z).setColor(c);
        vc.addVertex(p, fx + u.x + v.x * 0.15f, fy + u.y + v.y * 0.15f, fz + u.z + v.z * 0.15f).setColor(c);
        vc.addVertex(p, fx - v.x * 0.8f, fy - v.y * 0.8f, fz - v.z * 0.8f).setColor(vein);
        vc.addVertex(p, fx - u.x + v.x * 0.15f, fy - u.y + v.y * 0.15f, fz - u.z + v.z * 0.15f).setColor(c);
        if (!maple) return;
        for (int side = -1; side <= 1; side += 2) {
            float sx = u.x * side, sy = u.y * side, sz = u.z * side;
            vc.addVertex(p, fx + sx * 1.35f + v.x * 0.45f, fy + sy * 1.35f + v.y * 0.45f, fz + sz * 1.35f + v.z * 0.45f).setColor(c);
            vc.addVertex(p, fx + sx * 0.9f - v.x * 0.25f, fy + sy * 0.9f - v.y * 0.25f, fz + sz * 0.9f - v.z * 0.25f).setColor(c);
            vc.addVertex(p, fx - v.x * 0.2f, fy - v.y * 0.2f, fz - v.z * 0.2f).setColor(vein);
            vc.addVertex(p, fx + sx * 0.3f + v.x * 0.4f, fy + sy * 0.3f + v.y * 0.4f, fz + sz * 0.3f + v.z * 0.4f).setColor(c);
        }
    }
}
