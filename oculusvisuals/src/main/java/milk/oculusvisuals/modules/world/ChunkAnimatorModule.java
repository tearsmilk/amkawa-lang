package milk.oculusvisuals.modules.world;

import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Анимация появления чанков: новые секции поднимаются из-под земли, опускаются сверху или
 * выезжают с края. Один @Redirect в LevelRenderer.prepareChunkRenders сдвигает только позицию
 * отрисовки секции — геометрия, коллизии и мир не меняются. С Sodium не работает (у него свой рендер).
 */
public class ChunkAnimatorModule extends Module {
    private static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    private static final int MAX_REMEMBERED = 65_536;
    private static final int NEAR = 24; // ближние секции не двигаем: при стройке рядом ничего не прыгает
    private static ChunkAnimatorModule instance;

    private final SelectSetting mode = add(new SelectSetting("Режим", "", "Подъём", "Подъём", "Падение", "Сдвиг"));
    private final SelectSetting easing = add(new SelectSetting("Кривая", "", "Плавно", "Плавно", "Пружина", "Отскок"));
    private final NumberSetting duration = add(new NumberSetting("Длительность", "", 0.8, 0.2, 3.0, 0.05, " с"));
    private final NumberSetting distance = add(new NumberSetting("Путь", "На сколько блоков едет секция", 16, 4, 64, 1, " бл"));

    /** Первая загрузка секции: перестройка той же секции (поставили блок) не анимируется заново. */
    private final Long2LongLinkedOpenHashMap firstUpload = new Long2LongLinkedOpenHashMap();

    public ChunkAnimatorModule() {
        super("ChunkAnimator", "Появление чанков", "Новые чанки плавно поднимаются, падают или выезжают на место"
                + (SODIUM ? " (не работает с Sodium)" : ""), ModuleCategory.WORLD);
        instance = this;
    }

    @Override public void onDisable() { firstUpload.clear(); }
    @Override public void onJoinWorld() { firstUpload.clear(); }
    @Override public void onDisconnect() { firstUpload.clear(); }

    /** Вызывается из миксина для каждой видимой секции каждый кадр. */
    public static BlockPos offset(BlockPos origin, long uploadedTime, long now) {
        ChunkAnimatorModule m = instance;
        if (m == null || !m.isEnabled() || uploadedTime == 0L) return origin;
        long key = origin.asLong();
        long first = m.firstUpload.get(key);
        if (first == 0L) {
            first = uploadedTime;
            m.firstUpload.put(key, first);
            if (m.firstUpload.size() > MAX_REMEMBERED) m.firstUpload.removeFirstLong();
        }
        int travel = FxMath.chunkTravel(now - first, (long) (m.duration.get() * 1000), m.distance.getFloat(), m.easing.get());
        if (travel == 0) return origin;
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double dx = origin.getX() + 8 - eye.x, dz = origin.getZ() + 8 - eye.z;
        if (dx * dx + dz * dz < NEAR * NEAR) return origin;
        return switch (m.mode.get()) {
            case "Падение" -> origin.offset(0, travel, 0);
            case "Сдвиг" -> {
                double len = Math.sqrt(dx * dx + dz * dz);
                yield origin.offset((int) Math.round(dx / len * travel), 0, (int) Math.round(dz / len * travel));
            }
            default -> origin.offset(0, -travel, 0);
        };
    }
}
