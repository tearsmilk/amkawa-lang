package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.FxMath;
import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.minecraft.resources.Identifier;

/**
 * Сезонный грейдинг: цветокоррекция всего кадра мира пост-эффектом (экспозиция, контраст,
 * насыщенность, температура, оттенок, подъём теней, виньетка). Пресеты сезонов или свои значения.
 * Интерфейс не затрагивается — эффект применяется до отрисовки HUD.
 */
public class SeasonGradeModule extends Module implements PostFx.Effect {
    private static final Identifier CHAIN = PostFx.id("grade");

    private final SelectSetting preset = add(new SelectSetting("Пресет", "", "Осень",
            "Весна", "Лето", "Осень", "Зима", "Закат", "Кино", "Нуар", "Свой"));
    private final NumberSetting strength = add(new NumberSetting("Сила", "Смешивание с исходной картинкой", 0.8, 0.0, 1.0, 0.05));
    private final NumberSetting exposure = add(custom(new NumberSetting("Экспозиция", "", 1.0, 0.5, 1.6, 0.01)));
    private final NumberSetting contrast = add(custom(new NumberSetting("Контраст", "", 1.05, 0.5, 1.6, 0.01)));
    private final NumberSetting saturation = add(custom(new NumberSetting("Насыщенность", "", 1.1, 0.0, 2.0, 0.01)));
    private final NumberSetting temperature = add(custom(new NumberSetting("Температура", "Холоднее ← → теплее", 0.1, -1.0, 1.0, 0.01)));
    private final NumberSetting tint = add(custom(new NumberSetting("Оттенок", "Зеленее ← → пурпурнее", 0.0, -1.0, 1.0, 0.01)));
    private final NumberSetting lift = add(custom(new NumberSetting("Тени", "Подъём тёмных участков", 0.02, 0.0, 0.3, 0.01)));
    private final NumberSetting vignette = add(new NumberSetting("Виньетка", "", 0.3, 0.0, 1.0, 0.05));

    public SeasonGradeModule() {
        super("SeasonGrade", "Грейдинг", "Цветокоррекция мира: сезоны, кино, нуар или свои настройки", ModuleCategory.WORLD);
        PostFx.register(this);
    }

    private NumberSetting custom(NumberSetting s) { return s.visibleWhen(() -> preset.is("Свой")); }

    @Override public boolean postActive() { return isEnabled(); }
    @Override public Identifier postChain() { return CHAIN; }
    @Override public int postOrder() { return 20; }

    @Override
    public void postParams(float[] out) {
        float[] p = preset.is("Свой")
                ? new float[]{exposure.getFloat(), contrast.getFloat(), saturation.getFloat(), temperature.getFloat(), tint.getFloat(), 0f, lift.getFloat()}
                : FxMath.gradePreset(preset.get());
        out[0] = p[0]; out[1] = p[1]; out[2] = p[2]; out[3] = strength.getFloat();
        out[4] = p[3]; out[5] = p[4]; out[6] = vignette.getFloat(); out[7] = p[6];
    }
}
