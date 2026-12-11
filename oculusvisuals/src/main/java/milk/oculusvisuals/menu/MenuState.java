package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;

/** Состояние меню между открытиями: категория, выбранный модуль, прокрутка. */
public final class MenuState {
    public static ModuleCategory category = ModuleCategory.HUD;
    public static Module selected;
    public static Page page = Page.MODULES;
    public static Section section = Section.HOME;

    public enum Page { MODULES, FRIENDS, PROFILES, MUSIC }

    /** Разделы боковой панели со списками модулей. */
    public enum Section {
        HOME("Главная", "⌂"),
        VISUALS("Визуалы", "✦", ModuleCategory.VISUALS, ModuleCategory.WORLD),
        INTERFACE("Интерфейс", "▣", ModuleCategory.HUD),
        EFFECTS("Эффекты", "✧", ModuleCategory.PARTICLES),
        SETTINGS("Настройки", "⚙", ModuleCategory.CLIENT, ModuleCategory.OTHER);

        public final String title, icon;
        public final ModuleCategory[] categories;

        Section(String title, String icon, ModuleCategory... categories) { this.title = title; this.icon = icon; this.categories = categories; }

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

    private MenuState() {}
}
