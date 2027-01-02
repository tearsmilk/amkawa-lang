package milk.oculusvisuals.core.fx;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.hud.Notifications;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Встроенные ресурспаки мода (папка {@code resourcepacks/<имя>} в jar), которые включают модули.
 * Пак «Ветер» подменяет ванильный {@code terrain.vsh}: трава и листва качаются на ветру.
 * Выбор пака хранится в options.txt, поэтому каждый тик сверяем его с состоянием модуля и, если нужно,
 * перезагружаем ресурсы — один раз и только когда закрыто меню (чтобы несколько переключений дали одну перезагрузку).
 * Настройки модуля подставляются в шейдер пака при загрузке ({@link #patch}).
 */
public final class TerrainPacks {
    private TerrainPacks() {}

    public static final String WIND = "wind";
    /** Маркер в шейдере пака: строка {@code #define OV_WIND_PACK_STRENGTH 1.0} заменяется настройками. */
    private static final String STRENGTH_MARK = "#define OV_WIND_PACK_STRENGTH 1.0";
    private static final String SPEED_MARK = "#define OV_WIND_PACK_SPEED 1.0";

    private static boolean registered;
    /** Что хочет модуль «Ветер в траве» и с какими настройками. */
    private static volatile boolean windWanted;
    private static volatile float windStrength = 1f, windSpeed = 1f;
    /** С какими настройками шейдер пака загружен сейчас. */
    private static volatile float loadedStrength = Float.NaN, loadedSpeed = Float.NaN;
    private static boolean reloadPending;
    private static int calm;

    public static void register() {
        Identifier id = OculusVisuals.id(WIND);
        FabricLoader.getInstance().getModContainer(OculusVisuals.MOD_ID).ifPresent(mod ->
                registered = ResourceLoader.registerBuiltinPack(id, mod, Component.literal("OculusVisuals: ветер в траве"), PackActivationType.NORMAL));
    }

    /** Модуль сообщает желаемое состояние (вызывается каждый тик модуля и при выключении). */
    public static void wind(boolean on, float strength, float speed) {
        windWanted = on && TerrainFx.supported();
        windStrength = strength;
        windSpeed = speed;
    }

    /** Загружен ли сейчас пак ветра (его шейдер действует на ванильные конвейеры ландшафта). */
    public static boolean windLoaded() { return !Float.isNaN(loadedStrength); }

    /** Каждый тик клиента: сверяем выбор пака и настройки с модулем. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!registered || mc.gui.overlay() != null) return;
        PackRepository repo = mc.getResourcePackRepository();
        String id = packId(repo, WIND);
        if (id == null) return;
        boolean selected = repo.getSelectedIds().contains(id);
        boolean settingsChanged = windWanted && selected && (windStrength != loadedStrength || windSpeed != loadedSpeed);
        if (selected != windWanted || settingsChanged) {
            // ждём, пока меню закроют и ползунок отпустят
            if (mc.gui.screen() != null) { calm = 0; return; }
            if (++calm < 10) return;
            calm = 0;
            if (selected != windWanted) {
                List<String> ids = new ArrayList<>(repo.getSelectedIds());
                if (windWanted) ids.add(id); else ids.remove(id);
                repo.setSelected(ids);
            }
            reloadPending = true;
        }
        if (reloadPending) {
            reloadPending = false;
            if (!windWanted) loadedStrength = loadedSpeed = Float.NaN;
            Notifications.push("Ландшафт", "Перезагрузка ресурсов для ветра в траве", Notifications.Type.INFO);
            mc.reloadResourcePacks();
        } else if (!selected) {
            loadedStrength = loadedSpeed = Float.NaN;
        }
    }

    private static String packId(PackRepository repo, String name) {
        for (String id : repo.getAvailableIds()) {
            if (id.contains(OculusVisuals.MOD_ID) && id.endsWith(name)) return id;
        }
        return null;
    }

    /** Подстановка настроек в исходник шейдера при загрузке ресурсов. */
    public static String patch(Identifier location, String source) {
        if (!location.getNamespace().equals("minecraft") || !location.getPath().equals("shaders/core/terrain.vsh")) return source;
        if (!source.contains(STRENGTH_MARK)) return source;
        loadedStrength = windStrength;
        loadedSpeed = windSpeed;
        return source.replace(STRENGTH_MARK, "#define OV_WIND_PACK_STRENGTH " + glsl(windStrength))
                .replace(SPEED_MARK, "#define OV_WIND_PACK_SPEED " + glsl(windSpeed));
    }

    static String glsl(float v) {
        if (!Float.isFinite(v)) v = 0f;
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
