package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.TerrainFx;
import milk.oculusvisuals.core.fx.TerrainPacks;
import milk.oculusvisuals.core.hud.Notifications;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.NumberSetting;

/**
 * Ветер в траве: трава, листва и лианы качаются, по ним бегут широкие волны порывов.
 * Как у референса — встроенный ресурспак «Ветер» с подменой ванильного {@code terrain.vsh}
 * (включение и смена настроек — одна перезагрузка ресурсов после закрытия меню).
 * Когда работают «Снежный покров» или «Мокрый мир», ландшафт рисуют наши конвейеры — им сила ветра
 * передаётся униформой сразу. С Sodium недоступно (у него свои шейдеры чанков).
 */
public class GrassWindModule extends Module {
    private final NumberSetting strength = add(new NumberSetting("Сила", "Насколько сильно качаются растения", 1.0, 0.2, 3.0, 0.05)
            .onChange(v -> push()));
    private final NumberSetting speed = add(new NumberSetting("Скорость", "Как быстро бегут порывы", 1.0, 0.3, 3.0, 0.05)
            .onChange(v -> push()));

    public GrassWindModule() {
        super("GrassWind", "Ветер в траве", "Трава и листва качаются на ветру (один раз перезагружает ресурсы)", ModuleCategory.WORLD);
    }

    private void push() {
        TerrainPacks.wind(isEnabled(), strength.getFloat(), speed.getFloat());
        TerrainFx.PARAMS.windStrength = isEnabled() && TerrainFx.supported() ? strength.getFloat() : 0f;
        TerrainFx.PARAMS.windSpeed = speed.getFloat();
    }

    @Override
    public void onEnable() {
        push();
        if (!TerrainFx.supported()) {
            Notifications.push("Ветер в траве", "С Sodium / Iris недоступно: у них свои шейдеры чанков", Notifications.Type.WARNING);
        }
    }

    @Override
    public void onDisable() { push(); }

    @Override
    public void onTick() { push(); }
}
