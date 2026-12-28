package milk.oculusvisuals.modules.client;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.util.Visibility;

/**
 * Видимость: показывать ли визуалы на игроках в инвизе. Сама настройка общая (Visibility.SHOW_INVISIBLE, она же
 * в «Хитбоксах») и действует всегда — модуль лишь место в меню, где её найти.
 */
public class VisibilityModule extends Module {
    private final BooleanSetting showInvisible = add(Visibility.SHOW_INVISIBLE);

    public VisibilityModule() {
        super("Visibility", "Видимость", "Визуалы на невидимых игроках (наблюдатели скрыты всегда); настройка действует всегда", ModuleCategory.CLIENT);
    }

    @Override public boolean defaultEnabled() { return true; }

    public boolean showInvisible() { return showInvisible.on(); }
}
