package milk.oculusvisuals.modules.other;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;

/** Растяжение картинки по горизонтали (как игра в 4:3 на широком экране). */
public class AspectRatioModule extends Module {
    private final NumberSetting stretch = add(new NumberSetting("Растяжение", "1 — без изменений, больше — шире", 1.33, 0.5, 2.0, 0.01));

    public AspectRatioModule() {
        super("AspectRatio", "Соотношение сторон", "Растягивает изображение мира по горизонтали", ModuleCategory.OTHER);
    }

    /** Ширина проекции мира: соотношение сторон × растяжение (то же, что scaleLocal(1 / k, 1, 1) у матрицы). */
    public float stretchWidth(float width) {
        return width * stretch.getFloat();
    }
}
