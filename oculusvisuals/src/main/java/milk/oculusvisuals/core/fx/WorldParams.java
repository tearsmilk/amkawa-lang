package milk.oculusvisuals.core.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.lang.ref.WeakReference;

/**
 * Общие данные мира для экранных эффектов (SSAO, отражения, лучи, каустика): матрицы камеры, солнце и луна,
 * погода, цвета неба и тумана и карта воды вокруг игрока. Всё лежит в таблице {@code world_params}
 * ({@link FloatTexture}), её читает {@code shaders/include/ov_world.glsl}. Позиции — относительно камеры, в блоках.
 * <p>
 * Раскладка (номер числа):
 * 0–15 обратная матрица вид×проекция, 16–31 прямая; 32 — глубина 0..1 (1) или −1..1 (0); 33 — время, с;
 * 34–36 направление на солнце; 37–39 на луну; 40 — ночь 0..1; 41 — дождь; 42 — камера под водой;
 * 43–45 позиция камеры (x и z по модулю 512); 46–47 угол карты воды относительно камеры (x, z); 48 — свет неба у камеры;
 * 49–51 цвет тумана; 52 — дальность прорисовки, блоки; 53 — измерение (0 верхний мир, 1 ад, 2 энд); 54–56 цвет неба;
 * 57–58 самая низкая и высокая вода относительно глаз (−9999 — нет); 59 — небо заменено неподвижным фоном;
 * 60 — небо заменено шейдером; 61 — вид от первого лица.
 * 64… — карта воды 64×64 колонки: высота поверхности относительно глаз или −9999.
 */
public final class WorldParams {
    public static final int WIDTH = 64;
    public static final int GRID = 64;
    public static final int WATER_BASE = 64;
    public static final float NO_WATER = -9999f;
    private static final int HEIGHT = 1 + GRID * GRID / WIDTH;
    private static final int WATER_SHIFT = 12;
    private static final int WATER_REFRESH_TICKS = 40;

    private static final FloatTexture TEXTURE = new FloatTexture("world_params", WIDTH, HEIGHT);
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final Matrix4f VIEW_PROJ = new Matrix4f();
    private static final Matrix4f INVERSE = new Matrix4f();
    private static final float[] COLUMN = new float[16];
    private static final float[] WATER = new float[GRID * GRID];
    private static boolean hasProjection;

    private static boolean waterWanted;
    private static WeakReference<ClientLevel> waterLevel;
    private static int waterOriginX, waterOriginZ, waterTick;
    private static float lowestWater = NO_WATER, highestWater = NO_WATER;
    private static double encodedEyeY = Double.NaN;
    private static boolean skyReplaced, skyFixed;

    private WorldParams() {}

    /** Матрица проекции мира с покачиванием камеры — ровно та, которой рисовалась глубина (из GameRendererMixin). */
    public static void captureProjection(Matrix4f projection) {
        PROJECTION.set(projection);
        hasProjection = true;
    }

    /** Эффекту в этом кадре нужна карта воды (отражения, каустика). */
    public static void requestWater() { waterWanted = true; }

    /** Что делает шейдерное небо: передаётся в эффекты, чтобы лучи не шли от нарисованного фона. */
    public static void sky(boolean replaced, boolean fixed) {
        skyReplaced = replaced;
        skyFixed = fixed;
    }

    public static void ensure() { TEXTURE.ensure(); }

    /** Проекция мира этого кадра (с покачиванием камеры); до первого кадра — проекция камеры. */
    public static Matrix4f projection(Matrix4f dest) {
        CameraRenderState cam = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        return dest.set(hasProjection ? PROJECTION : cam.projectionMatrix);
    }

    /** Вид×проекция относительно камеры для текущего кадра. */
    public static Matrix4f viewProjection(Matrix4f dest) {
        CameraRenderState cam = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        return projection(dest).mul(cam.viewRotationMatrix);
    }

    /** Собрать и загрузить таблицу. Вызывается из PostFx один раз за кадр, если активен эффект, которому она нужна. */
    public static void upload() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return;
        TEXTURE.ensure();
        CameraRenderState cam = mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        float partial = mc.gameRenderer.gameRenderState().levelRenderState.worldPartialTicks;
        Vec3 eye = cam.pos;
        Camera camera = mc.gameRenderer.mainCamera();

        viewProjection(VIEW_PROJ);
        VIEW_PROJ.invert(INVERSE);
        TEXTURE.putMatrix(0, INVERSE, COLUMN);
        TEXTURE.putMatrix(16, VIEW_PROJ, COLUMN);
        TEXTURE.put(32, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1 : 0);
        TEXTURE.put(33, (float) ((System.currentTimeMillis() % 3_600_000L) / 1000.0));

        var probe = camera.attributeProbe();
        float sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partial) * (float) (Math.PI / 180.0);
        float moonAngle = probe.getValue(EnvironmentAttributes.MOON_ANGLE, partial) * (float) (Math.PI / 180.0);
        float stars = probe.getValue(EnvironmentAttributes.STAR_BRIGHTNESS, partial);
        Vector3f sun = celestial(sunAngle);
        Vector3f moon = celestial(moonAngle);
        TEXTURE.putVec(34, sun.x, sun.y, sun.z);
        TEXTURE.putVec(37, moon.x, moon.y, moon.z);
        TEXTURE.put(40, FxMath.clamp01(Math.max(stars * 2f, (0.1f - sun.y) * 4f)));
        TEXTURE.put(41, level.getRainLevel(partial));
        TEXTURE.put(42, camera.getFluidInCamera() == FogType.WATER ? 1 : 0);
        TEXTURE.putVec(43, (float) (eye.x % 512.0), (float) eye.y, (float) (eye.z % 512.0));
        TEXTURE.put(48, level.getBrightness(LightLayer.SKY, BlockPos.containing(eye)) / 15f);
        Vector3fc fog = probe.getValue(EnvironmentAttributes.FOG_COLOR, partial);
        TEXTURE.putVec(49, fog.x(), fog.y(), fog.z());
        TEXTURE.put(52, mc.options.getEffectiveRenderDistance() * 16);
        TEXTURE.put(53, level.dimension() == Level.NETHER ? 1 : level.dimension() == Level.END ? 2 : 0);
        Vector3fc sky = probe.getValue(EnvironmentAttributes.SKY_COLOR, partial);
        TEXTURE.putVec(54, sky.x(), sky.y(), sky.z());
        TEXTURE.put(59, skyFixed ? 1 : 0);
        TEXTURE.put(60, skyReplaced ? 1 : 0);
        TEXTURE.put(61, mc.options.getCameraType().isFirstPerson() ? 1 : 0);

        boolean water = waterWanted;
        waterWanted = false;
        if (water) {
            refreshWater(level, mc.player.tickCount, eye);
            TEXTURE.put(46, (float) (waterOriginX - eye.x));
            TEXTURE.put(47, (float) (waterOriginZ - eye.z));
            TEXTURE.put(57, lowestWater == NO_WATER ? NO_WATER : (float) (lowestWater - eye.y));
            TEXTURE.put(58, highestWater == NO_WATER ? NO_WATER : (float) (highestWater - eye.y));
            if (encodedEyeY != eye.y) {
                for (int i = 0; i < WATER.length; i++) {
                    TEXTURE.put(WATER_BASE + i, WATER[i] == NO_WATER ? NO_WATER : (float) (WATER[i] - eye.y));
                }
                encodedEyeY = eye.y;
            }
        } else {
            waterLevel = null;
            TEXTURE.put(57, NO_WATER);
            TEXTURE.put(58, NO_WATER);
        }
        TEXTURE.upload();
    }

    /** Направление на светило, как его поворачивает ваниль: −90° вокруг Y, затем угол вокруг X. */
    static Vector3f celestial(float angle) {
        return new Matrix4f().rotateY((float) Math.toRadians(-90)).rotateX(angle).transformDirection(new Vector3f(0, 1, 0));
    }

    // ------------------------------------------------------------------------------------- карта воды

    private static void refreshWater(ClientLevel level, int tick, Vec3 eye) {
        boolean sameLevel = waterLevel != null && waterLevel.get() == level;
        boolean near = Math.abs(eye.x - (waterOriginX + GRID / 2.0)) < WATER_SHIFT && Math.abs(eye.z - (waterOriginZ + GRID / 2.0)) < WATER_SHIFT;
        if (sameLevel && near && tick >= waterTick && tick - waterTick < WATER_REFRESH_TICKS) return;
        if (!sameLevel) waterLevel = new WeakReference<>(level);
        waterTick = tick;
        scanWater(level, eye);
        encodedEyeY = Double.NaN;
    }

    /**
     * Верх воды над каждой колонкой квадрата 64×64 вокруг камеры: сначала по карте высот, а рядом с игроком — ещё
     * и сверху вниз от уровня глаз (вода в пещерах и под навесами).
     */
    private static void scanWater(ClientLevel level, Vec3 eye) {
        int cx = (int) Math.floor(eye.x), cy = (int) Math.floor(eye.y), cz = (int) Math.floor(eye.z);
        waterOriginX = cx - GRID / 2;
        waterOriginZ = cz - GRID / 2;
        float lowest = Float.POSITIVE_INFINITY, highest = Float.NEGATIVE_INFINITY;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int gz = 0; gz < GRID; gz++) {
            for (int gx = 0; gx < GRID; gx++) {
                int x = waterOriginX + gx, z = waterOriginZ + gz;
                float surface = NO_WATER;
                if (level.hasChunkAt(pos.set(x, cy, z))) {
                    int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                    surface = surfaceAt(level, pos.set(x, top, z));
                    boolean close = Math.abs(gx - GRID / 2) < 20 && Math.abs(gz - GRID / 2) < 20;
                    if (close && (surface == NO_WATER || top - cy > 12)) {
                        for (int y = Math.min(cy + 10, top); y >= cy - 14; y--) {
                            float found = surfaceAt(level, pos.set(x, y, z));
                            if (found != NO_WATER) { surface = found; break; }
                        }
                    }
                }
                WATER[gz * GRID + gx] = surface;
                if (surface != NO_WATER) {
                    lowest = Math.min(lowest, surface);
                    highest = Math.max(highest, surface);
                }
            }
        }
        lowestWater = Float.isFinite(lowest) ? lowest : NO_WATER;
        highestWater = Float.isFinite(highest) ? highest : NO_WATER;
    }

    /** Высота поверхности воды в блоке, если над ним уже не вода; иначе {@link #NO_WATER}. */
    private static float surfaceAt(Level level, BlockPos.MutableBlockPos pos) {
        FluidState fluid = level.getFluidState(pos);
        if (!fluid.is(FluidTags.WATER)) return NO_WATER;
        int y = pos.getY();
        boolean covered = level.getFluidState(pos.setY(y + 1)).is(FluidTags.WATER);
        pos.setY(y);
        return covered ? NO_WATER : y + fluid.getHeight(level, pos);
    }
}
