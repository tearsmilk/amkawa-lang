package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.ui.Icons.Icon;

import java.util.ArrayList;
import java.util.List;

/** Состояние меню между открытиями: раздел, выбранный модуль, страница. */
public final class MenuState {
    public static Module selected;
    public static Page page = Page.MODULES;
    public static Section section = Section.HOME;

    public enum Page { MODULES, FRIENDS, PROFILES, MUSIC, HOLYWORLD }

    /** Страница «HolyWorld»: вкладка (0 — «Сделки по API», 1 — «Настройки модуля»), окно графика, Lite / Prime (null — как панель). */
    public static int hwTab;
    public static int coinsWindow = 1;
    public static Boolean coinsPrime;

    /**
     * Разделы со списками модулей. HOME — главная с карточками разделов (и поиск по всем модулям);
     * карточки на главной — у разделов с {@code onHome}, «Настройки» — отдельным пунктом бокового меню.
     */
    public enum Section {
        HOME("Главная", "Все разделы OculusVisuals", Icon.HOME, false),
        VISUALS("Визуалы", "Графика игрока, руки, предметы и эффекты", Icon.SPARKLES, true, ModuleCategory.VISUALS),
        INTERFACE("Интерфейс", "HUD, остров и виджеты на экране", Icon.MONITOR, true, ModuleCategory.HUD),
        EFFECTS("Эффекты", "Частицы, удары и свечение", Icon.PARTICLES, true, ModuleCategory.PARTICLES),
        SKY("Небо", "Погода, небо, свет, сезоны и шейдеры мира", Icon.CLOUD, true, ModuleCategory.WORLD),
        HOLYWORLD("HolyWorld", "Сделки по API, события и голосования сервера", Icon.CROWN, true),
        SETTINGS("Настройки", "Тема, клиент и прочее", Icon.GEAR, false, ModuleCategory.CLIENT, ModuleCategory.OTHER);

        public final String title, subtitle;
        public final Icon icon;
        /** Есть карточка на главной (и кнопка «Назад» на главную внутри раздела). */
        public final boolean onHome;
        public final ModuleCategory[] categories;

        Section(String title, String subtitle, Icon icon, boolean onHome, ModuleCategory... categories) {
            this.title = title; this.subtitle = subtitle; this.icon = icon; this.onHome = onHome; this.categories = categories;
        }

        /** Модуль в этом разделе. HolyWorld-модули — только в «HolyWorld»; на главной — все. */
        public boolean has(Module m) {
            if (this == HOME) return true;
            if (this == HOLYWORLD) return m.holyWorld();
            if (m.holyWorld()) return false;
            for (ModuleCategory k : categories) if (k == m.category()) return true;
            return false;
        }

        /** Модули раздела, которые игрок может видеть (запрещённые сервером скрыты — Feature Control). */
        public List<Module> modules() {
            List<Module> out = new ArrayList<>();
            for (Module m : ModuleRegistry.visible()) if (has(m)) out.add(m);
            return out;
        }

        public static Section of(Module m) {
            for (Section s : values()) if (s != HOME && s.has(m)) return s;
            return HOME;
        }
    }

    /** Сервер запретил открытый модуль (Feature Control) — страницу его настроек закрываем, возвращаемся к списку. */
    public static void dropBlocked() {
        if (selected != null && selected.isBlocked()) selected = null;
        // раздел, в котором не осталось ни одного разрешённого модуля (например, «HolyWorld»), — обратно на главную
        if (selected == null && page == Page.MODULES && section.onHome && section.modules().isEmpty()) section = Section.HOME;
        if (page == Page.HOLYWORLD && Section.HOLYWORLD.modules().isEmpty()) { page = Page.MODULES; section = Section.HOME; }
    }

    private MenuState() {}
}
