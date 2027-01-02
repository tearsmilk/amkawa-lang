package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Звук RTX: звуки мира ведут себя как в настоящем пространстве. Перед запуском звука из ушей
 * пускаются лучи по сфере Фибоначчи с отражениями (как у референса): прямой путь сквозь стены
 * приглушает звук и срезает высокие частоты, а найденные обходные пути (через проёмы, за углом) возвращают
 * часть громкости. Раз в полсекунды лучи «ощупывают» комнату вокруг: чем она замкнутее и больше,
 * тем сильнее и длиннее эхо (реверберация OpenAL EFX). Если звуковое устройство не умеет EFX — модуль молчит.
 * <p>
 * Визуализатор путей референса (линии к источникам звука сквозь стены) намеренно не перенесён:
 * он показывал бы, где шумят игроки за стенами, — это уже чит.
 */
public class RtxSoundsModule extends Module {
    private static final double MAX_DISTANCE = 32;
    private static final int BOUNCES = 3;
    private static volatile RtxSoundsModule instance;

    private final NumberSetting occlusion = add(new NumberSetting("Приглушение", "Насколько стены глушат звук", 1.0, 0.0, 2.0, 0.05));
    private final NumberSetting reverb = add(new NumberSetting("Эхо", "Сила реверберации в закрытых местах", 1.0, 0.0, 2.0, 0.05));
    private final NumberSetting tail = add(new NumberSetting("Длина эха", "", 1.0, 0.3, 2.0, 0.05));
    private final NumberSetting rays = add(new NumberSetting("Лучи", "Больше — точнее, но дороже", 24, 8, 48, 4));

    /** Обработка конкретного звука: прямое усиление, доля высоких, посыл в эхо. */
    record Treatment(float directGain, float directHigh, float send, long time) {}

    private static final Map<Long, Treatment> TREATMENTS = new ConcurrentHashMap<>();
    private static volatile float decay = 1f;
    private static volatile float reverbGain;
    private static volatile boolean efxFailed;
    private static boolean efxReady;
    private static long efxContext;
    private static int filter, sendFilter, slot, effect;
    private int roomTicks;

    public RtxSoundsModule() {
        super("RTXSounds", "Звук RTX", "Стены глушат звук, комнаты и пещеры дают эхо — по лучам из ушей", ModuleCategory.WORLD);
        instance = this;
    }

    @Override
    public void onDisable() {
        TREATMENTS.clear();
        reverbGain = 0f;
    }

    /** Ключ звука по позиции (шаг полблока): позиция в OpenAL совпадает с позицией звука. */
    static long key(double x, double y, double z) {
        long ix = Math.round(x * 2) & 0x1FFFFF;
        long iy = Math.round(y * 2) & 0x1FFFFF;
        long iz = Math.round(z * 2) & 0x1FFFFF;
        return ix | iy << 21 | iz << 42;
    }

    // ------------------------------------------------------------------------------------- клиентский поток
    public static void onSound(SoundInstance sound) {
        RtxSoundsModule m = instance;
        if (m == null || !m.isEnabled() || efxFailed) return;
        var mc = mc();
        if (mc.level == null || mc.player == null || !mc.isSameThread()) return;
        if (sound.isRelative() || sound.getAttenuation() == SoundInstance.Attenuation.NONE) return;
        Vec3 source = new Vec3(sound.getX(), sound.getY(), sound.getZ());
        Vec3 ears = mc.gameRenderer.mainCamera().position();
        double distance = source.distanceTo(ears);
        if (distance > MAX_DISTANCE || distance < 0.75) return;
        try {
            m.trace(mc.level, mc.player, ears, source);
        } catch (Throwable t) {
            OculusVisuals.LOGGER.debug("Звук RTX: трассировка не удалась", t);
        }
    }

    private void trace(ClientLevel level, Entity viewer, Vec3 ears, Vec3 source) {
        double wall = wallThickness(level, ears, source);
        boolean open = wall <= 0.01;
        int found = 0;
        int count = rays.getInt();
        double golden = Math.PI * (3 - Math.sqrt(5));
        double jitter = (source.x * 12.9898 + source.z * 78.233) % 1.0;
        for (int r = 0; r < count && !open; r++) {
            double y = 1 - (r + 0.5) / count * 2;
            double radius = Math.sqrt(1 - y * y);
            double theta = golden * r + jitter * 0.6;
            Vec3 dir = new Vec3(Math.cos(theta) * radius, y, Math.sin(theta) * radius);
            Vec3 from = ears;
            for (int b = 0; b < BOUNCES; b++) {
                BlockHitResult hit = level.clip(new ClipContext(from, from.add(dir.scale(MAX_DISTANCE)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
                if (hit.getType() != HitResult.Type.BLOCK) break;
                Direction face = hit.getDirection();
                Vec3 normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
                Vec3 bounce = hit.getLocation().add(normal.scale(0.05));
                if (level.clip(new ClipContext(bounce, source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer)).getType() == HitResult.Type.MISS) {
                    found++;
                    break;
                }
                dir = dir.subtract(normal.scale(2 * dir.dot(normal)));
                from = bounce;
            }
        }
        Treatment t = treatment(open, wall, found / (float) Math.max(1, count), occlusion.getFloat(), reverbGain * reverb.getFloat());
        TREATMENTS.put(key(source.x, source.y, source.z), t);
        if (TREATMENTS.size() > 256) {
            long now = System.currentTimeMillis();
            TREATMENTS.values().removeIf(e -> now - e.time() > 2000);
        }
    }

    /** Чистая математика обработки: толщина стен, доля обходных путей, сила приглушения и эха. */
    static Treatment treatment(boolean open, double wall, float aroundShare, float occ, float send) {
        float around = Math.min(1f, aroundShare * 3f);
        float high = open ? 1f : (float) Math.max(0.04, Math.exp(-wall * 0.9 * occ));
        float gain = open ? 1f : (float) Math.max(0.15, Math.exp(-wall * 0.35 * occ));
        if (!open) {
            high = Math.max(high, around * 0.55f);
            gain = Math.max(gain, 0.3f + around * 0.5f);
        }
        return new Treatment(Math.min(1f, gain), Math.min(1f, high), Math.max(0f, Math.min(1f, send)), System.currentTimeMillis());
    }

    /** Толщина препятствий на прямой: целый непрозрачный блок — 1, решётка / листва — 0.35. */
    private static double wallThickness(ClientLevel level, Vec3 from, Vec3 to) {
        double length = from.distanceTo(to);
        Vec3 step = to.subtract(from).normalize().scale(0.25);
        double thickness = 0;
        Vec3 at = from;
        BlockPos last = null;
        for (double d = 0; d < length - 0.5; d += 0.25) {
            at = at.add(step);
            BlockPos pos = BlockPos.containing(at);
            if (pos.equals(last)) continue;
            last = pos;
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.getCollisionShape(level, pos).isEmpty()) continue;
            thickness += state.canOcclude() ? 1 : 0.35;
        }
        return thickness;
    }

    @Override
    public void onTick() {
        var mc = mc();
        if (mc.level == null || mc.player == null || ++roomTicks < 10) return;
        roomTicks = 0;
        Vec3 ears = mc.gameRenderer.mainCamera().position();
        int hits = 0;
        double total = 0;
        int count = 32;
        double golden = Math.PI * (3 - Math.sqrt(5));
        for (int r = 0; r < count; r++) {
            double y = 1 - (r + 0.5) / count * 2;
            double radius = Math.sqrt(1 - y * y);
            Vec3 dir = new Vec3(Math.cos(golden * r) * radius, y, Math.sin(golden * r) * radius);
            BlockHitResult hit = mc.level.clip(new ClipContext(ears, ears.add(dir.scale(48)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK) {
                hits++;
                total += hit.getLocation().distanceTo(ears);
            }
        }
        float[] room = room(hits / (float) count, hits == 0 ? 48f : (float) (total / hits));
        reverbGain = room[0];
        decay = Math.clamp(room[1] * tail.getFloat(), 0.1f, 20f);
    }

    /** Замкнутость 0..1 и средний размер помещения → [сила эха, время затухания в секундах]. */
    static float[] room(float enclosed, float size) {
        float gain = (float) Math.pow(Math.max(0f, Math.min(1f, enclosed)), 1.6) * 0.55f;
        float time = Math.clamp(0.4f + size / 10f, 0.4f, 6f);
        return new float[]{gain, time};
    }

    // ------------------------------------------------------------------------------------- поток звука
    public static void onChannelPlay(int source) {
        if (efxFailed) return;
        RtxSoundsModule m = instance;
        boolean on = m != null && m.isEnabled();
        if (!on && !efxReady) return;
        try {
            if (efxReady && ALC10.alcGetCurrentContext() != efxContext) efxReady = false;
            if (!efxReady) {
                if (!on || !setUp()) return;
            }
            Treatment t = null;
            if (on && AL10.alGetSourcei(source, AL10.AL_SOURCE_RELATIVE) != AL10.AL_TRUE) {
                float[] x = new float[1], y = new float[1], z = new float[1];
                AL10.alGetSource3f(source, AL10.AL_POSITION, x, y, z);
                t = TREATMENTS.remove(key(x[0], y[0], z[0]));
            }
            if (t == null) {
                // источники OpenAL переиспользуются — снимаем фильтры, оставшиеся от прошлого звука
                AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
                AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
                return;
            }
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, t.directGain());
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, t.directHigh());
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
            EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, decay);
            EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
            EXTEfx.alFilterf(sendFilter, EXTEfx.AL_LOWPASS_GAIN, t.send());
            EXTEfx.alFilterf(sendFilter, EXTEfx.AL_LOWPASS_GAINHF, 0.7f);
            AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, sendFilter);
        } catch (Throwable e) {
            efxFailed = true;
            OculusVisuals.LOGGER.warn("Звук RTX выключен: звуковое устройство не поддерживает EFX", e);
        }
    }

    private static boolean setUp() {
        long context = ALC10.alcGetCurrentContext();
        if (context == 0) return false;
        long device = ALC10.alcGetContextsDevice(context);
        if (!ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
            efxFailed = true;
            OculusVisuals.LOGGER.warn("Звук RTX выключен: у звукового устройства нет EFX");
            return false;
        }
        filter = EXTEfx.alGenFilters();
        EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
        sendFilter = EXTEfx.alGenFilters();
        EXTEfx.alFilteri(sendFilter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
        effect = EXTEfx.alGenEffects();
        EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, 1f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, 0.9f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.7f);
        EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, 0.6f);
        slot = EXTEfx.alGenAuxiliaryEffectSlots();
        EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
        efxContext = context;
        efxReady = true;
        return true;
    }
}
