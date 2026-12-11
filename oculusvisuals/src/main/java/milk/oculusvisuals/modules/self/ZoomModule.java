package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.OculusVisualsClient;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.KeybindSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.util.ZoomMath;
import milk.oculusvisuals.core.util.Keys;

/**
 * Плавное приближение камеры, пока зажата клавиша (как у OptiFine): кратность меняется колесом мыши,
 * чувствительность мыши снижается, по желанию включается «кинематографичная» камера. Только поле зрения —
 * мир не подсвечивается и не просвечивается.
 */
public class ZoomModule extends Module {
    private final KeybindSetting key = add(new KeybindSetting("Клавиша приближения", "Зажмите, чтобы приблизить", Keys.C));
    private final NumberSetting factor = add(new NumberSetting("Кратность", "Во сколько раз ближе", 4, 1.5, 20, 0.5, "×"));
    private final BooleanSetting scroll = add(new BooleanSetting("Колесо мыши", "Колесо меняет кратность, пока зажата клавиша", true));
    private final NumberSetting smooth = add(new NumberSetting("Скорость анимации", "", 12, 3, 40, 1));
    private final BooleanSetting sensitivity = add(new BooleanSetting("Меньше чувствительность", "Мышь медленнее при приближении", true));
    private final BooleanSetting cinematic = add(new BooleanSetting("Плавная камера", "Кинематографичная мышь во время приближения", false));

    private float current = 1f, level;
    private boolean wasActive, turnedSmooth;
    private long lastNanos;

    public ZoomModule() {
        super("Zoom", "Приближение", "Плавное приближение на зажатую клавишу, кратность — колесом", ModuleCategory.VISUALS);
    }

    /** Зажата ли клавиша сейчас (в игре, без открытого экрана). */
    public boolean active() {
        return isEnabled() && mc().gui.screen() == null && mc().player != null && OculusVisualsClient.isKeyDown(key.get());
    }

    @Override
    public void onDisable() {
        restoreSmooth();
        current = 1f;
        wasActive = false;
    }

    private void restoreSmooth() {
        if (turnedSmooth) mc().options.smoothCamera = false;
        turnedSmooth = false;
    }

    /** Вызывается из GameRenderer.getFov (для мира). Обновляет анимацию по реальному времени. */
    public float apply(float fov) {
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0f : Math.min((now - lastNanos) / 1.0e9f, 0.1f);
        lastNanos = now;
        boolean on = active();
        if (on && !wasActive) {
            level = factor.getFloat();
            if (cinematic.on() && !mc().options.smoothCamera) { mc().options.smoothCamera = true; turnedSmooth = true; }
        } else if (!on && wasActive) {
            restoreSmooth();
        }
        wasActive = on;
        if (!isEnabled() && current == 1f) return fov;
        current = ZoomMath.step(current, on ? level : 1f, smooth.getFloat(), dt);
        return ZoomMath.fov(fov, current);
    }

    /** Колесо мыши: true — событие поглощено (слот хотбара не меняется). */
    public boolean onScroll(double wheel) {
        if (!scroll.on() || !active() || wheel == 0) return false;
        level = ZoomMath.scroll(level, wheel);
        return true;
    }

    /** Множитель для движения мыши. */
    public double mouseFactor() {
        return isEnabled() && sensitivity.on() ? ZoomMath.sensitivity(current) : 1.0;
    }

    public static ZoomModule get() { return ModuleRegistry.get(ZoomModule.class); }
}
