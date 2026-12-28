package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.ui.Icons.Icon;

/** Состояние меню между открытиями: категория, выбранный модуль, прокрутка. */
public final class MenuState {
    public static ModuleCategory category = ModuleCategory.HUD;
    public static Module selected;
    public static Page page = Page.MODULES;
    public static Section section = Section.HOME;

    public enum Page { MODULES, FRIENDS, PROFILES, MUSIC }

    /** Разделы боковой панели со списками модулей. */
    public enum Section {
        HOME("Главная", Icon.HOME),
        VISUALS("Визуалы", Icon.SPARKLES, ModuleCategory.VISUALS, ModuleCategory.WORLD),
        INTERFACE("Интерфейс", Icon.MONITOR, ModuleCategory.HUD),
        EFFECTS("Эффекты", Icon.PARTICLES, ModuleCategory.PARTICLES),
        SETTINGS("Настройки", Icon.GEAR, ModuleCategory.CLIENT, ModuleCategory.OTHER);

        public final String title;
        public final Icon icon;
        public final ModuleCategory[] categories;

        Section(String title, Icon icon, ModuleCategory... categories) { this.title = title; this.icon = icon; this.categories = categories; }

        public boolean has(ModuleCategory c) {
            if (categories.length == 0) return true;
            for (ModuleCategory k : categories) if (k == c) return true;
            return false;
        }

        public static Section of(ModuleCategory c) {
            for (Section s : values()) if (s.categories.length > 0 && s.has(c)) return s;
            return HOME;
        }
    }

    /** Сервер запретил открытый модуль (Feature Control) — страницу его настроек закрываем, возвращаемся к списку. */
    public static void dropBlocked() {
        if (selected != null && selected.isBlocked()) selected = null;
    }

    private MenuState() {}
}
