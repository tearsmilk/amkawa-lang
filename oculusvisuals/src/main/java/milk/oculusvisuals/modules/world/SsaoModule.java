package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;

/**
 * SSAO — мягкая тень окружающего света в углах, стыках блоков, под мобами и в узких щелях. Отсчёты в полусфере
 * над гранью сравниваются с глубиной, затем тень размывается по одной поверхности и накладывается на кадр.
 */
public class SsaoModule extends WorldShaderModule {
    private final NumberSetting strength = add(new NumberSetting("Сила", "Насколько тёмная тень", 0.7, 0.0, 2.0, 0.05));
    private final NumberSetting radius = add(new NumberSetting("Радиус", "Как далеко вокруг точки ищутся заслоняющие блоки", 1.0, 0.3, 3.0, 0.05, " бл."));
    private final SelectSetting quality = add(quality("Больше отсчётов — ровнее тень и дороже для видеокарты"));
    private final NumberSetting distance = add(new NumberSetting("Дальность", "Дальше этого тень плавно исчезает", 64, 16, 128, 4, " бл."));
    private final ColorSetting shade = add(new ColorSetting("Цвет тени", "Чёрный — обычное затемнение", 0xFF000000, false));

    public SsaoModule() {
        super("SSAO", "Затенение (SSAO)", "Мягкая тень в углах, стыках блоков и под предметами", "ssao", 1);
    }

    @Override
    public void postParams(float[] out) {
        out[0] = strength.getFloat();
        out[1] = radius.getFloat();
        out[2] = byQuality(quality, 8, 12, 18);
        out[3] = distance.getFloat();
        putRgb(out, 4, shade.color());
    }
}
