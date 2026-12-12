package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.WorldParams;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;

/** Каустика: пляшущая сетка света на всём под водой и покачивающиеся столбы света, когда камера под водой. */
public class CausticsModule extends WorldShaderModule {
    private final NumberSetting strength = add(new NumberSetting("Сила", "Яркость линий света", 1.0, 0.0, 3.0, 0.05));
    private final NumberSetting scale = add(new NumberSetting("Масштаб", "Насколько мелкий узор", 0.6, 0.15, 2.0, 0.05));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "Как быстро движется вода", 1.0, 0.1, 3.0, 0.05));
    private final NumberSetting shafts = add(new NumberSetting("Столбы света", "Лучи под водой, свисающие с поверхности", 0.6, 0.0, 2.0, 0.05));
    private final ColorSetting color = add(new ColorSetting("Цвет", "Цвет света под водой", 0xFFBFF6FF, false));

    public CausticsModule() {
        super("Caustics", "Каустика", "Пляшущий свет под водой и столбы света", "caustics", 4);
    }

    @Override public void postPrepare() { WorldParams.requestWater(); }

    @Override
    public void postParams(float[] out) {
        out[0] = strength.getFloat();
        out[1] = scale.getFloat();
        out[2] = speed.getFloat();
        out[3] = shafts.getFloat();
        putRgb(out, 4, color.color());
    }
}
