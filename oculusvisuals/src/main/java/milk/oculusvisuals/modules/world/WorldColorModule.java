package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.WorldFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.MultiSelectSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.util.List;

/**
 * Цвет мира: подкрашивает небо, туман, облака, закат, воду и небесный свет через атрибуты окружения
 * камеры (как это делает сама игра для биомов) — без пост-обработки и без потерь в производительности.
 * Дальность тумана настраивает модуль «Туман», здесь только цвет.
 */
public class WorldColorModule extends Module {
    private static WorldColorModule instance;

    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFF9B7CFF, false));
    private final NumberSetting strength = add(new NumberSetting("Сила", "Насколько мир принимает цвет", 0.5, 0.05, 1.0, 0.05));
    private final MultiSelectSetting parts = add(new MultiSelectSetting("Что красить", "",
            List.of("Небо", "Туман", "Облака", "Закат", "Вода", "Свет"), "Небо", "Туман", "Облака", "Закат"));

    public WorldColorModule() {
        super("WorldColor", "Цвет мира", "Подкрашивает небо, туман, облака, закат, воду и свет", ModuleCategory.WORLD);
        instance = this;
    }

    public static Object attribute(EnvironmentAttribute<?> attribute, Object value) {
        WorldColorModule m = instance;
        if (m == null || !m.isEnabled() || !(value instanceof Integer c)) return value;
        float t = m.strength.getFloat();
        String part;
        if (attribute == EnvironmentAttributes.SKY_COLOR) part = "Небо";
        else if (attribute == EnvironmentAttributes.FOG_COLOR) part = "Туман";
        else if (attribute == EnvironmentAttributes.CLOUD_COLOR) part = "Облака";
        else if (attribute == EnvironmentAttributes.SUNRISE_SUNSET_COLOR) part = "Закат";
        else if (attribute == EnvironmentAttributes.WATER_FOG_COLOR) part = "Вода";
        else if (attribute == EnvironmentAttributes.SKY_LIGHT_COLOR) { part = "Свет"; t *= 0.6f; }
        else return value;
        if (!m.parts.has(part)) return value;
        return WorldFx.mixRgb(c, m.color.color(), t);
    }
}
