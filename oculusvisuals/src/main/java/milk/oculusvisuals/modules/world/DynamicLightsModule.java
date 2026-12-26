package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.FloatTexture;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.cubemob.MagmaCube;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Динамический свет: факел, фонарь, лава или светящийся блок в руке (своей и чужой) светит вокруг, как и
 * горящие мобы, ифриты, магмовые кубы и светящиеся предметы на земле; светящиеся блоки рядом дают цветной свет.
 * Источники собираются на стороне клиента и уходят в шейдер таблицей {@code dynamic_lights}; шейдер освещает
 * пиксели по глубине, не пускает свет сквозь стены (марш по глубине), добавляет блики и свечение воздуха.
 * Это только картинка: ванильный свет блоков и спавн мобов не меняются.
 */
public class DynamicLightsModule extends WorldShaderModule {
    private static final int MAX_LIGHTS = 48;
    private static final int MAX_EXTRA = 64;

    /** Источник света: позиция в мире, радиус в блоках, цвет 0xRRGGBB и сила 0..1. */
    public record Light(Vec3 pos, float radius, int rgb, float strength) {}

    private final NumberSetting intensity = add(new NumberSetting("Яркость", "", 1.0, 0.0, 3.0, 0.05));
    private final NumberSetting range = add(new NumberSetting("Радиус поиска", "Как далеко вокруг ищутся светящиеся блоки", 16, 8, 32, 1, " бл."));
    private final NumberSetting maxLights = add(new NumberSetting("Источников", "Сколько ближайших источников учитывать", 24, 8, MAX_LIGHTS, 1));
    private final NumberSetting gloss = add(new NumberSetting("Блики", "Отражение источников на гладких поверхностях", 0.6, 0.0, 2.0, 0.05));
    private final NumberSetting air = add(new NumberSetting("Свечение воздуха", "Ореол вокруг источников", 0.3, 0.0, 1.0, 0.05));
    private final BooleanSetting shadows = add(new BooleanSetting("Тени", "Свет огибает блоки и не проходит сквозь стены", true));
    private final SelectSetting quality = add(quality("Шагов на источник: больше — чище тени и дороже").visibleWhen(shadows::get));
    private final BooleanSetting blocks = add(new BooleanSetting("Блоки", "Факелы, фонари, лава и другие светящиеся блоки рядом", true));
    private final BooleanSetting held = add(new BooleanSetting("Предметы в руках", "Светящиеся предметы в руках — своих и чужих", true));
    private final BooleanSetting entities = add(new BooleanSetting("Сущности", "Горящие мобы, ифриты, светящиеся предметы на земле", true));

    private static DynamicLightsModule instance;
    private static final List<Light> EXTRA = new ArrayList<>();

    private final FloatTexture table = new FloatTexture("dynamic_lights", 64, 7);
    private final List<Light> frame = new ArrayList<>();
    private List<Light> blockLights = List.of();
    private int scanTicks;

    public DynamicLightsModule() {
        super("DynamicLights", "Динамический свет", "Свет от факелов и светящихся предметов в руках, на земле и от горящих мобов", "dynamic_lights", 2);
        instance = this;
    }

    /** Добавить источник на один кадр (для визуальных эффектов других модулей). */
    public static void addLight(Vec3 pos, int rgb, float radius, float strength) {
        DynamicLightsModule m = instance;
        if (m == null || !m.isEnabled() || EXTRA.size() >= MAX_EXTRA) return;
        EXTRA.add(new Light(pos, radius, rgb, strength));
    }

    @Override
    public void onDisable() {
        blockLights = List.of();
        frame.clear();
        EXTRA.clear();
    }

    @Override public void onDisconnect() { blockLights = List.of(); }

    @Override
    public void onTick() {
        Minecraft mc = mc();
        if (mc.level == null || mc.player == null) return;
        if (++scanTicks >= 10) {
            scanTicks = 0;
            blockLights = blocks.get() ? scanBlocks(mc.level, mc.player.blockPosition(), range.getInt()) : List.of();
        }
    }

    /** Источники кадра собираются во время сбора отрисовки мира — до пост-эффектов этого же кадра. */
    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        Minecraft mc = mc();
        frame.clear();
        if (mc.level == null || mc.player == null) return;
        var state = mc.gameRenderer.gameRenderState().levelRenderState;
        frame.addAll(blockLights);
        entityLights(mc, state.worldPartialTicks, state.cameraRenderState.pos, frame);
    }

    @Override public void postTextures() { table.ensure(); }

    @Override protected boolean wanted() { return !frame.isEmpty() || !EXTRA.isEmpty(); }

    @Override
    public void postPrepare() {
        Minecraft mc = mc();
        Vec3 eye = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
        frame.addAll(EXTRA);
        EXTRA.clear();
        frame.sort(Comparator.comparingDouble(l -> l.pos.distanceTo(eye) - l.radius * 0.5));
        int count = Math.min(frame.size(), maxLights.getInt());
        table.ensure();
        for (int i = 0; i < count; i++) {
            Light l = frame.get(i);
            int b = i * 8;
            table.putVec(b, (float) (l.pos.x - eye.x), (float) (l.pos.y - eye.y), (float) (l.pos.z - eye.z));
            table.put(b + 3, l.radius);
            table.putRgb(b + 4, l.rgb);
            table.put(b + 7, l.strength);
        }
        table.upload();
        while (frame.size() > count) frame.removeLast();
    }

    @Override
    public void postParams(float[] out) {
        out[0] = intensity.getFloat();
        out[1] = gloss.getFloat();
        out[2] = shadows.get() ? byQuality(quality, 4, 6, 10) : 0;
        out[3] = air.getFloat();
        out[4] = frame.size();
        out[5] = Math.max(48f, range.getFloat() * 4f);
    }

    // ------------------------------------------------------------------------------------- источники

    /** Светящиеся блоки в кубе вокруг игрока; секции без источников света пропускаются сразу. */
    private static List<Light> scanBlocks(ClientLevel level, BlockPos center, int radius) {
        List<Light> found = new ArrayList<>();
        int minY = Math.max(level.getMinY(), center.getY() - radius);
        int maxY = Math.min(level.getMaxY(), center.getY() + radius);
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++) {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();
                for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                    int index = level.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= sections.length) continue;
                    LevelChunkSection section = sections[index];
                    if (section.hasOnlyAir() || !section.maybeHas(s -> s.getLightEmission() > 0)) continue;
                    for (int y = 0; y < 16; y++) {
                        int wy = (sy << 4) + y;
                        if (wy < minY || wy > maxY) continue;
                        for (int z = 0; z < 16; z++) {
                            int wz = (cz << 4) + z;
                            if (Math.abs(wz - center.getZ()) > radius) continue;
                            for (int x = 0; x < 16; x++) {
                                int wx = (cx << 4) + x;
                                if (Math.abs(wx - center.getX()) > radius) continue;
                                BlockState st = section.getBlockState(x, y, z);
                                int emission = st.getLightEmission();
                                if (emission <= 0) continue;
                                String name = BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
                                double up = name.contains("lava") ? 0.9 : name.contains("torch") ? 0.65 : 0.5;
                                found.add(new Light(new Vec3(wx + 0.5, wy + up, wz + 0.5), 1.5f + emission * 0.55f, colorOf(name), emission / 15f));
                            }
                        }
                    }
                }
            }
        }
        return found;
    }

    /** Цвет света по имени блока: душевный огонь голубой, редстоун красный, лава оранжевая и т. д. */
    static int colorOf(String name) {
        if (name.contains("soul")) return 0x4FD8FF;
        if (name.contains("redstone")) return 0xFF2A1A;
        if (name.contains("sea_lantern") || name.contains("beacon") || name.contains("end_rod") || name.contains("conduit")) return 0xCFEFFF;
        if (name.contains("ochre_froglight")) return 0xFFE2A0;
        if (name.contains("verdant_froglight")) return 0xA8FFB0;
        if (name.contains("pearlescent_froglight")) return 0xFFB8F0;
        if (name.contains("amethyst")) return 0xB070FF;
        if (name.contains("crying_obsidian") || name.contains("respawn_anchor") || name.contains("portal") || name.contains("ender_chest")) return 0x9A3CFF;
        if (name.contains("glow_lichen") || name.contains("cave_vines") || name.contains("glow_berries")) return 0xA8FFCF;
        if (name.contains("sculk")) return 0x2AD8D0;
        if (name.contains("lava") || name.contains("magma")) return 0xFF6A20;
        if (name.contains("candle")) return 0xFFB060;
        if (name.contains("glowstone") || name.contains("shroomlight") || name.contains("lamp") || name.contains("jack_o_lantern")) return 0xFFC66A;
        if (name.contains("torch") || name.contains("lantern") || name.contains("fire") || name.contains("furnace") || name.contains("smoker")) return 0xFF9A3C;
        return 0xFFC07A;
    }

    /** Сколько света даёт предмет (блоки — как в мире, плюс ведро лавы, огненный стержень и подобное). */
    static int emissionOf(ItemStack stack) {
        if (stack.isEmpty()) return 0;
        Item item = stack.getItem();
        if (item instanceof BlockItem block) return block.getBlock().defaultBlockState().getLightEmission();
        if (item == Items.LAVA_BUCKET) return 15;
        if (item == Items.BLAZE_ROD || item == Items.BLAZE_POWDER || item == Items.FIRE_CHARGE) return 10;
        if (item == Items.NETHER_STAR || item == Items.END_CRYSTAL) return 12;
        if (item == Items.GLOWSTONE_DUST || item == Items.GLOW_INK_SAC || item == Items.GLOW_BERRIES) return 8;
        if (item == Items.SPECTRAL_ARROW || item == Items.MAGMA_CREAM) return 6;
        return 0;
    }

    private static String lightName(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof BlockItem block) return BuiltInRegistries.BLOCK.getKey(block.getBlock()).getPath();
        if (item == Items.LAVA_BUCKET || item == Items.MAGMA_CREAM) return "lava";
        if (item == Items.BLAZE_ROD || item == Items.BLAZE_POWDER || item == Items.FIRE_CHARGE) return "fire";
        if (item == Items.GLOW_INK_SAC || item == Items.GLOW_BERRIES) return "glow_lichen";
        if (item == Items.NETHER_STAR || item == Items.END_CRYSTAL || item == Items.SPECTRAL_ARROW) return "end_rod";
        return "glowstone";
    }

    private void entityLights(Minecraft mc, float partial, Vec3 eye, List<Light> out) {
        double reach = range.get() * 1.5;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (milk.oculusvisuals.core.util.Visibility.hidden(entity)) continue;
            Vec3 at = entity.getPosition(partial);
            if (at.distanceToSqr(eye) > reach * reach) continue;
            boolean self = entity == mc.player;
            if (held.get() && entity instanceof LivingEntity living) {
                for (int hand = 0; hand < 2; hand++) {
                    ItemStack stack = hand == 0 ? living.getMainHandItem() : living.getOffhandItem();
                    int emission = emissionOf(stack);
                    if (emission <= 0) continue;
                    // источник у руки: чуть впереди и сбоку от тела
                    double yaw = Math.toRadians(living.getViewYRot(partial));
                    boolean right = (hand == 0) == (living.getMainArm() == HumanoidArm.RIGHT);
                    Vec3 forward = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
                    Vec3 side = new Vec3(-forward.z, 0, forward.x);
                    Vec3 pos = at.add(0, living.getBbHeight() * (self ? 0.72 : 0.55), 0).add(forward.scale(0.45)).add(side.scale(right ? -0.35 : 0.35));
                    out.add(new Light(pos, 1.5f + emission * 0.55f, colorOf(lightName(stack)), emission / 15f));
                }
            }
            if (!entities.get() || self) continue;
            Vec3 mid = at.add(0, entity.getBbHeight() * 0.5, 0);
            if (entity instanceof ItemEntity item) {
                int emission = emissionOf(item.getItem());
                if (emission > 0) out.add(new Light(mid.add(0, 0.2, 0), 1 + emission * 0.4f, colorOf(lightName(item.getItem())), emission / 15f * 0.8f));
            } else if (entity instanceof Blaze) {
                out.add(new Light(mid, 8, 0xFF8A2A, 0.9f));
            } else if (entity instanceof MagmaCube) {
                out.add(new Light(mid, 5, 0xFF5A1A, 0.6f));
            } else if (entity.isOnFire()) {
                out.add(new Light(mid, 7, 0xFF8A30, 0.85f));
            }
        }
    }
}
