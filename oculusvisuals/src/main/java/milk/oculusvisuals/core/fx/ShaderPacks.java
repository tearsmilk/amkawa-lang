package milk.oculusvisuals.core.fx;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/**
 * Совместимость со сторонними шейдерами. Когда Iris (или его форк) рисует мир шейдерпаком, у него свои буферы
 * глубины, своё небо и свой свет — наши экранные эффекты мира (SSAO, отражения, лучи, небо, динамический свет)
 * в этот момент лишние и могут дать артефакты, поэтому они сами выключаются, пока шейдерпак включён.
 * Iris не нужен для сборки: его API вызывается через отражение.
 */
public final class ShaderPacks {
    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris")
            || FabricLoader.getInstance().isModLoaded("oculus");
    private static Object api;
    private static Method inUse;
    private static boolean failed;
    private static long checkedAt;
    private static boolean cached;

    private ShaderPacks() {}

    /** Включён ли сейчас шейдерпак (проверка не чаще раза в полсекунды). */
    public static boolean active() {
        if (!IRIS || failed) return false;
        long now = System.currentTimeMillis();
        if (now - checkedAt < 500) return cached;
        checkedAt = now;
        try {
            if (inUse == null) {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = c.getMethod("getInstance").invoke(null);
                inUse = c.getMethod("isShaderPackInUse");
            }
            cached = (Boolean) inUse.invoke(api);
        } catch (Throwable t) {
            failed = true; // другая версия API — считаем, что шейдерпака нет
            cached = false;
        }
        return cached;
    }
}
