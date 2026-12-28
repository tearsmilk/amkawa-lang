package milk.oculusvisuals.core.module;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.GroupSetting;
import milk.oculusvisuals.core.setting.KeybindSetting;
import milk.oculusvisuals.core.setting.Setting;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

/** Модуль: имя, категория, набор настроек, клавиша и обработчики событий. */
public abstract class Module {
    private final String id;          // английское имя, ключ в конфиге
    private final String title;       // русское название
    private final String description;
    private final ModuleCategory category;
    private final List<Setting<?>> settings = new ArrayList<>();
    private boolean enabled;          // выбор игрока (он же уходит в профиль)
    private boolean blocked;          // запрещён сервером (Feature Control) — до выхода с сервера
    public final KeybindSetting bind = new KeybindSetting("Клавиша", "Клавиша включения модуля", KeybindSetting.NONE);
    public final BooleanSetting hideInList = new BooleanSetting("Скрыть в списке", "Не показывать в списке модулей", false);

    protected Module(String id, String title, String description, ModuleCategory category) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.category = category;
    }

    public String id() { return id; }
    public String title() { return title; }
    public String displayName() { return Language.english() ? id : title; }
    public String description() { return description; }
    public ModuleCategory category() { return category; }
    public List<Setting<?>> settings() { return settings; }
    /** Работает ли модуль сейчас: включён игроком и не запрещён сервером. */
    public boolean isEnabled() { return (enabled || alwaysOn()) && !blocked; }

    /**
     * Служебный модуль, который нельзя выключить (например, тема интерфейса): переключателя у него нет, бинд и
     * старый профиль с {@code enabled: false} его не выключают. Иначе выключенная «Тема» молча ломала меню:
     * размытие пропадало, а выбор стиля и акцента не применялся.
     */
    public boolean alwaysOn() { return false; }

    /** Модуль относится к HolyWorld — в меню он в своём разделе «HolyWorld», а не в общей категории. */
    public boolean holyWorld() { return false; }

    /**
     * Запрещён сервером (HolyWorld Feature Control): модуль не работает и полностью скрыт из меню, поиска, HUD,
     * редактора HUD, списка модулей и биндов. Выбор игрока при этом не трогаем — после выхода с сервера всё как было.
     */
    public boolean isBlocked() { return blocked; }

    /**
     * Отдельные функции (не модули), запрет которых прячет и этот модуль — например «Видимость» существует только
     * ради настройки «Показывать невидимых».
     */
    public List<String> requiredFeatures() { return List.of(); }

    /** Применить запрет сервера; onEnable / onDisable вызываются, только если модуль включён игроком. */
    public void setBlocked(boolean on) {
        if (blocked == on) return;
        boolean wasActive = isEnabled();
        blocked = on;
        boolean active = isEnabled();
        if (wasActive == active) return;
        try {
            if (active) onEnable(); else onDisable();
        } catch (Exception e) {
            OculusVisuals.LOGGER.error("Модуль {}: ошибка при {}", id, active ? "включении" : "выключении", e);
        }
    }

    protected <S extends Setting<?>> S add(S s) {
        settings.add(s);
        return s;
    }

    public static Minecraft mc() { return OculusVisuals.mc(); }

    protected static boolean inGame() {
        Minecraft mc = mc();
        return mc.player != null && mc.level != null;
    }

    public void setEnabled(boolean on) {
        if (alwaysOn()) on = true;
        if (enabled == on) return;
        enabled = on;
        // запрещённый сервером модуль только запоминает выбор (например, из загруженного профиля)
        if (blocked) return;
        if (on) milk.oculusvisuals.core.net.FeatureControl.get().noteUsed(id);
        try {
            if (on) onEnable(); else onDisable();
        } catch (Exception e) {
            OculusVisuals.LOGGER.error("Модуль {}: ошибка при {}", id, on ? "включении" : "выключении", e);
        }
    }

    public void toggle() {
        if (blocked || alwaysOn()) return;
        setEnabled(!enabled);
        milk.oculusvisuals.core.hud.Notifications.moduleToggled(this);
        milk.oculusvisuals.modules.world.SoundsModule.moduleToggled(this, enabled);
    }

    /** Включён ли модуль по умолчанию в новом профиле. */
    public boolean defaultEnabled() { return false; }

    // --- события -------------------------------------------------------------------------------------
    public void onEnable() {}
    public void onDisable() {}
    public void onTick() {}
    public void onRenderWorld(WorldRenderContext ctx) {}
    /** Отрисовка поверх HUD (не для HudModule, у тех свой renderHud с позицией). */
    public void onRenderOverlay(GuiGraphicsExtractor g, DeltaTracker delta) {}
    public void onAttack(Entity target) {}
    public void onTotemPop(LivingEntity entity) {}
    public void onDamage(LivingEntity entity) {}
    /** Сервер сообщил о смерти сущности (событие 3); вызывается до того, как тело начнёт падать. */
    public void onEntityDeath(LivingEntity entity) {}
    public void onJump(LivingEntity entity) {}
    public void onJoinWorld() {}
    public void onDisconnect() {}
    /** Нажатие клавиши в игре (не в меню). Вернуть true, чтобы поглотить. */
    public boolean onKey(int key) { return false; }

    // --- сериализация ----------------------------------------------------------------------------
    public JsonObject save() {
        JsonObject o = new JsonObject();
        o.addProperty("enabled", enabled);
        o.add("bind", bind.save());
        o.add("hide_in_list", hideInList.save());
        JsonObject s = new JsonObject();
        for (Setting<?> st : settings) s.add(st.key(), st.save());
        o.add("settings", s);
        saveExtra(o);
        return o;
    }

    public void load(JsonObject o) {
        if (o == null) return;
        if (o.has("bind")) bind.load(o.get("bind"));
        if (o.has("hide_in_list")) hideInList.load(o.get("hide_in_list"));
        if (o.has("settings") && o.get("settings").isJsonObject()) {
            JsonObject s = o.getAsJsonObject("settings");
            for (Setting<?> st : settings) {
                JsonElement e = s.get(st.key());
                if (e != null) st.load(e);
            }
        }
        loadExtra(o);
        setEnabled(o.has("enabled") && o.get("enabled").getAsBoolean());
    }

    protected void saveExtra(JsonObject o) {}
    protected void loadExtra(JsonObject o) {}

    public void resetSettings() {
        for (Setting<?> s : settings) s.reset();
        bind.reset();
        hideInList.reset();
    }

    /** Все настройки включая вложенные в группы — для поиска и проверки. */
    public List<Setting<?>> allSettings() {
        List<Setting<?>> out = new ArrayList<>();
        collect(settings, out);
        return out;
    }

    private static void collect(List<Setting<?>> in, List<Setting<?>> out) {
        for (Setting<?> s : in) {
            out.add(s);
            if (s instanceof GroupSetting g) collect(g.children(), out);
        }
    }

    @Override public String toString() { return id; }
}
