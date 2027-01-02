package milk.oculusvisuals.modules.client;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;

/** Тема интерфейса: палитра, свой акцент, размытие и затемнение за меню. */
public class ThemeModule extends Module {
    private final SelectSetting theme = add(new SelectSetting("Тема окна", "", Theme.GLASS.name(), Theme.ALL.stream().map(Theme::name).toArray(String[]::new)).onChange(v -> refresh()));
    private final BooleanSetting prettyFont = add(new BooleanSetting("Шрифт Comfortaa", "Гладкий шрифт интерфейса вместо пиксельного майнкрафтовского", true)
            .onChange(v -> milk.oculusvisuals.core.render.Render2D.prettyFont = v));
    private final BooleanSetting customAccent = add(new BooleanSetting("Свой акцент", "", false).onChange(v -> refresh()));
    private final ColorSetting accent = add(new ColorSetting("Акцент", "", 0xFFD97757, false).visibleWhen(customAccent::on).onChange(v -> refresh()));
    private final NumberSetting opacity = add(new NumberSetting("Прозрачность меню", "Непрозрачность панелей меню, %", 92, 10, 100, 1).onChange(v -> refresh()));
    private final BooleanSetting blur = add(new BooleanSetting("Размытие", "Размывать мир за меню", true));
    private final NumberSetting blurStrength = add(new NumberSetting("Сила размытия", "", 10, 1, 10, 1).visibleWhen(blur::on));
    private final NumberSetting dim = add(new NumberSetting("Затемнение", "Затемнение мира за меню", 64, 0, 200, 5));
    private int savedBlurriness = -1;

    public ThemeModule() {
        super("Theme", "Тема", "Палитра интерфейса, акцентный цвет, размытие и затемнение за меню", ModuleCategory.CLIENT);
    }

    @Override public boolean defaultEnabled() { return true; }
    @Override public boolean alwaysOn() { return true; }
    @Override public void onEnable() { refresh(); }
    @Override public void onDisable() { ThemeManager.set(Theme.GLASS); }

    private void refresh() {
        milk.oculusvisuals.core.render.Render2D.prettyFont = prettyFont.on();
        if (!isEnabled()) return;
        Theme t = Theme.byName(theme.get());
        if (customAccent.on()) t = t.withAccent(accent.get() | 0xFF000000);
        ThemeManager.set(t.withOpacity(opacity.getInt() / 100f));
    }

    public String themeName() { return theme.get(); }
    public void setTheme(String name) { theme.set(name); refresh(); }
    /** Свой акцент или null (акцент темы). */
    public Integer accentOverride() { return customAccent.on() ? accent.get() | 0xFF000000 : null; }
    public void setAccent(Integer argb) {
        if (argb == null) customAccent.set(false);
        else { accent.set(argb | 0xFF000000); customAccent.set(true); }
        refresh();
    }

    public boolean blur() { return isEnabled() && blur.on(); }
    public int dim() { return isEnabled() ? dim.getInt() : 64; }

    // настройки для правой панели меню («Окно»): рисуются там же, где стиль и акцент
    public BooleanSetting blurSetting() { return blur; }
    public NumberSetting blurStrengthSetting() { return blurStrength; }
    public NumberSetting opacitySetting() { return opacity; }

    /**
     * Сила размытия меню — это ванильная настройка «Размытие фона меню» (её читает шейдер blur). Сверяем каждый
     * кадр, пока меню открыто, чтобы слайдер «Размытие» действовал сразу, без переоткрытия меню.
     */
    public void syncBlur() {
        if (savedBlurriness < 0) return;
        var opt = mc().options.menuBackgroundBlurriness();
        int want = blur() ? blurStrength.getInt() : 0;
        if (opt.get() != want) opt.set(want);
    }

    /** Меню открылось: временно выставляем ванильную силу размытия под свою настройку. */
    public void onMenuOpen() {
        refresh();
        var opt = mc().options.menuBackgroundBlurriness();
        if (savedBlurriness < 0) savedBlurriness = opt.get();
        opt.set(blur() ? blurStrength.getInt() : 0);
    }

    public void onMenuClose() {
        if (savedBlurriness >= 0) { mc().options.menuBackgroundBlurriness().set(savedBlurriness); savedBlurriness = -1; }
    }
}
