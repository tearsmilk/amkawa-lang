package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Атмосферные звуки окружения — только ванильные звуки игры, переработанные высотой тона и громкостью
 * (свои аудиофайлы не нужны): порывы ветра на открытом месте и на высоте, шелест листвы у деревьев,
 * птичьи трели днём в лесу (попугай на высоком тоне), сверчки ночью в траве, плеск у воды, капель в пещерах,
 * шорох песка в пустыне. Каждый звук звучит из реальной точки рядом (лист, вода, потолок пещеры), поэтому
 * с «Звуком RTX» он ещё и отражается от окружения. По желанию — тихий щелчок при переключении модулей.
 */
public class SoundsModule extends Module {
    private static SoundsModule instance;

    private final NumberSetting volume = add(new NumberSetting("Громкость", "", 0.6, 0.05, 1.0, 0.05));
    private final NumberSetting frequency = add(new NumberSetting("Частота", "Как часто звучат звуки", 1.0, 0.3, 3.0, 0.1));
    private final BooleanSetting wind = add(new BooleanSetting("Ветер", "Порывы на открытом месте и на высоте", true));
    private final BooleanSetting leaves = add(new BooleanSetting("Листва", "Шелест у деревьев", true));
    private final BooleanSetting birds = add(new BooleanSetting("Птицы", "Трели днём в лесу и на лугах", true));
    private final BooleanSetting crickets = add(new BooleanSetting("Сверчки", "Ночью в траве", true));
    private final BooleanSetting water = add(new BooleanSetting("Вода", "Плеск у рек и озёр", true));
    private final BooleanSetting caves = add(new BooleanSetting("Пещеры", "Капель и гул под землёй", true));
    private final BooleanSetting desert = add(new BooleanSetting("Пустыня", "Шорох песка и сухой травы", true));
    private final BooleanSetting modules = add(new BooleanSetting("Щелчок модулей", "Тихий щелчок при включении и выключении модулей", false));

    private final RandomSource rng = RandomSource.create();
    private final int[] timers = new int[7];

    public SoundsModule() {
        super("Sounds", "Звуки окружения", "Ветер, листва, птицы, сверчки, вода и капель в пещерах из звуков игры", ModuleCategory.WORLD);
        instance = this;
    }

    /** Вызывается при переключении любого модуля (из Module.toggle). */
    public static void moduleToggled(Module m, boolean on) {
        SoundsModule s = instance;
        if (s == null || !s.isEnabled() || !s.modules.on() || m == s) return;
        var mc = mc();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), on ? 1.5f : 1.2f, 0.25f * s.volume.getFloat()));
    }

    @Override public void onEnable() { java.util.Arrays.fill(timers, 40); }

    @Override
    public void onTick() {
        var mc = mc();
        var level = mc.level;
        var p = mc.player;
        if (level == null || p == null || mc.isPaused()) return;
        BlockPos at = BlockPos.containing(mc.gameRenderer.mainCamera().position());
        if (p.isUnderWater()) return;
        int sky = level.getBrightness(LightLayer.SKY, at);
        boolean night = isNight(level);
        float rain = WorldFx.weather(1f);
        boolean outside = sky >= 12;
        boolean underground = sky <= 2 && at.getY() < level.getSeaLevel() - 4;

        if (wind.on() && outside && due(0, 160, 420)) {
            // выше над землёй и над морем — сильнее
            float height = Math.max(0f, Math.min(1f, (at.getY() - level.getSeaLevel()) / 60f));
            float gain = (0.10f + 0.25f * height + 0.15f * rain);
            double ang = rng.nextDouble() * Math.PI * 2;
            play(SoundEvents.ELYTRA_FLYING, at.getX() + Math.cos(ang) * 6, at.getY() + 2, at.getZ() + Math.sin(ang) * 6,
                    gain, 0.45f + rng.nextFloat() * 0.2f);
        }
        if (leaves.on() && due(1, 70, 200)) {
            BlockPos leaf = find(level, at, 7, s -> s.is(BlockTags.LEAVES), 14);
            if (leaf != null) play(SoundEvents.POPLAR_LEAVES_AMBIENT.value(), leaf, 0.35f + 0.25f * rain, 0.85f + rng.nextFloat() * 0.3f);
        }
        if (birds.on() && outside && !night && rain < 0.2f && due(2, 120, 360)) {
            BlockPos perch = find(level, at, 12, s -> s.is(BlockTags.LEAVES), 16);
            if (perch != null) {
                // короткая трель: два-три чириканья с разной высотой
                int notes = 2 + rng.nextInt(2);
                float base = 1.55f + rng.nextFloat() * 0.35f;
                for (int i = 0; i < notes; i++) play(SoundEvents.PARROT_AMBIENT, perch, 0.22f, base + i * 0.08f * (rng.nextBoolean() ? 1 : -1));
            }
        }
        if (crickets.on() && outside && night && rain < 0.3f && due(3, 50, 140)) {
            BlockPos grass = find(level, at, 10, s -> s.is(Blocks.SHORT_GRASS) || s.is(Blocks.TALL_GRASS) || s.is(Blocks.FERN), 18);
            if (grass != null) play(SoundEvents.FIREFLY_BUSH_IDLE, grass, 0.4f, 1.1f + rng.nextFloat() * 0.3f);
        }
        if (water.on() && due(4, 80, 220)) {
            BlockPos w = find(level, at, 9, s -> s.getFluidState().is(FluidTags.WATER) && s.getFluidState().isSource(), 16);
            if (w != null && level.getBlockState(w.above()).isAir()) play(SoundEvents.WATER_AMBIENT, w, 0.35f, 0.8f + rng.nextFloat() * 0.4f);
        }
        if (caves.on() && underground && due(5, 40, 160)) {
            BlockPos ceiling = ceiling(level, at);
            if (ceiling != null) play(SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, ceiling, 0.5f, 0.8f + rng.nextFloat() * 0.5f);
            if (rng.nextInt(12) == 0) play(SoundEvents.AMBIENT_CAVE.value(), at, 0.12f, 0.5f + rng.nextFloat() * 0.2f);
        }
        if (desert.on() && outside && due(6, 90, 260)) {
            BlockPos sand = find(level, at, 8, s -> s.is(BlockTags.SAND) || s.is(Blocks.DEAD_BUSH) || s.is(Blocks.SHORT_DRY_GRASS), 12);
            if (sand != null) {
                SoundEvent e = level.getBlockState(sand).is(BlockTags.SAND) ? SoundEvents.SAND_IDLE : SoundEvents.DRY_GRASS;
                play(e, sand, 0.4f, 0.9f + rng.nextFloat() * 0.2f);
            }
        }
    }

    private boolean due(int layer, int min, int max) {
        if (--timers[layer] > 0) return false;
        float f = frequency.getFloat();
        timers[layer] = Math.max(10, Math.round((min + rng.nextInt(max - min)) / f));
        return true;
    }

    private static boolean isNight(Level level) {
        long t = level.getOverworldClockTime() % 24000;
        return t > 13000 && t < 23000;
    }

    private interface Match { boolean test(BlockState s); }

    /** Случайная точка нужного вида вокруг (несколько попыток, без полного перебора). */
    private BlockPos find(Level level, BlockPos center, int r, Match match, int tries) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tries; i++) {
            m.set(center.getX() + rng.nextInt(r * 2 + 1) - r, center.getY() + rng.nextInt(r + 1) - r / 3, center.getZ() + rng.nextInt(r * 2 + 1) - r);
            if (!level.hasChunkAt(m)) continue;
            if (match.test(level.getBlockState(m))) return m.immutable();
        }
        return null;
    }

    /** Потолок пещеры над игроком (камень с воздухом под ним) в пределах 12 блоков. */
    private BlockPos ceiling(Level level, BlockPos center) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 6; i++) {
            m.set(center.getX() + rng.nextInt(13) - 6, center.getY(), center.getZ() + rng.nextInt(13) - 6);
            for (int dy = 1; dy < 12; dy++) {
                m.move(0, 1, 0);
                if (!level.getBlockState(m).isAir()) {
                    return dy > 2 ? m.below().immutable() : null;
                }
            }
        }
        return null;
    }

    private void play(SoundEvent event, BlockPos pos, float gain, float pitch) {
        play(event, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, gain, pitch);
    }

    private void play(SoundEvent event, double x, double y, double z, float gain, float pitch) {
        mc().getSoundManager().play(new SimpleSoundInstance(event, SoundSource.AMBIENT, gain * volume.getFloat(), pitch, rng, x, y, z));
    }
}
