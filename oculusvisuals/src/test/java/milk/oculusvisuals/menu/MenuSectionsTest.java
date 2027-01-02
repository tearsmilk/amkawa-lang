package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Разделы главного меню (карточки на главной) и «несгибаемые» служебные модули — без игры. */
class MenuSectionsTest {
    static class Stub extends Module {
        Stub(String id, ModuleCategory c) { super(id, id, "", c); }
    }

    static final class Holy extends Stub {
        Holy() { super("HolyWorld", ModuleCategory.HUD); }
        @Override public boolean holyWorld() { return true; }
    }

    static final class Always extends Stub {
        int disables;
        Always() { super("Theme", ModuleCategory.CLIENT); }
        @Override public boolean alwaysOn() { return true; }
        @Override public void onDisable() { disables++; }
    }

    @AfterEach
    void cleanup() {
        ModuleRegistry.clear();
        MenuState.section = MenuState.Section.HOME;
        MenuState.selected = null;
        MenuState.page = MenuState.Page.MODULES;
    }

    @Test
    void modulesGoToTheirSections() {
        Stub island = ModuleRegistry.register(new Stub("Island", ModuleCategory.HUD));
        Stub wings = ModuleRegistry.register(new Stub("Wings", ModuleCategory.VISUALS));
        Stub weather = ModuleRegistry.register(new Stub("Weather", ModuleCategory.WORLD));
        Stub sparks = ModuleRegistry.register(new Stub("Sparks", ModuleCategory.PARTICLES));
        Stub disc = ModuleRegistry.register(new Stub("Discord", ModuleCategory.OTHER));
        Holy holy = ModuleRegistry.register(new Holy());

        assertEquals(List.of(island), MenuState.Section.INTERFACE.modules(), "HolyWorld — не в «Интерфейсе»");
        assertEquals(List.of(wings), MenuState.Section.VISUALS.modules(), "мир больше не в «Визуалах»");
        assertEquals(List.of(weather), MenuState.Section.SKY.modules());
        assertEquals(List.of(sparks), MenuState.Section.EFFECTS.modules());
        assertEquals(List.of(holy), MenuState.Section.HOLYWORLD.modules());
        assertEquals(List.of(disc), MenuState.Section.SETTINGS.modules());
        assertEquals(6, MenuState.Section.HOME.modules().size(), "на главной ищем по всем");
        assertEquals(MenuState.Section.HOLYWORLD, MenuState.Section.of(holy));
        assertEquals(MenuState.Section.SKY, MenuState.Section.of(weather));
        for (MenuState.Section s : MenuState.Section.values())
            assertEquals(s != MenuState.Section.HOME && s != MenuState.Section.SETTINGS, s.onHome, s.name());
    }

    @Test
    void blockedSectionFallsBackHome() {
        Holy holy = ModuleRegistry.register(new Holy());
        MenuState.section = MenuState.Section.HOLYWORLD;
        MenuState.selected = holy;
        ModuleRegistry.applyBlocklist(f -> f.equals("holyworld"));
        assertTrue(MenuState.Section.HOLYWORLD.modules().isEmpty(), "запрещённый сервером модуль не виден в разделе");
        MenuState.dropBlocked();
        assertNull(MenuState.selected);
        assertEquals(MenuState.Section.HOME, MenuState.section, "пустой раздел — обратно на главную");
        ModuleRegistry.applyBlocklist(f -> false);
    }

    @Test
    void alwaysOnModuleCannotBeTurnedOff() {
        Always theme = ModuleRegistry.register(new Always());
        assertTrue(theme.isEnabled(), "тема работает и до загрузки профиля");
        theme.setEnabled(false); // старый профиль с "enabled": false
        assertTrue(theme.isEnabled());
        theme.toggle();
        assertTrue(theme.isEnabled(), "ни бинд, ни меню не выключают тему");
        assertEquals(0, theme.disables);
        ModuleRegistry.applyBlocklist(f -> f.equals("theme"));
        assertFalse(theme.isEnabled(), "запрет сервера сильнее");
        ModuleRegistry.applyBlocklist(f -> false);
        assertTrue(theme.isEnabled());
    }
}
