package milk.oculusvisuals.core.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/**
 * Клавиша — скан-код SDL Minecraft 26.x (-1 — не назначена). Мышь кодируется как -100 - кнопка (кнопки SDL с единицы).
 * Профили 0.x (Minecraft 1.21.11) хранили коды GLFW: пока {@link #legacyGlfw} включён, значения переводятся при загрузке.
 */
public class KeybindSetting extends Setting<Integer> {
    public static final int NONE = -1;
    /** Загружается профиль 0.x с кодами GLFW. */
    public static boolean legacyGlfw;

    public KeybindSetting(String name, String description, int defaultKey) {
        super(name, description, defaultKey);
    }

    public boolean isBound() { return value != NONE; }
    public boolean isMouse() { return value <= -100; }
    public int mouseButton() { return -100 - value; }
    public static int ofMouse(int button) { return -100 - button; }

    public String display() {
        if (!isBound()) return "Нет";
        if (isMouse()) return "Мышь " + mouseButton();
        return milk.oculusvisuals.core.util.KeyNames.name(value);
    }

    @Override public JsonElement save() { return new JsonPrimitive(value); }

    @Override public void load(JsonElement json) {
        if (json != null && json.isJsonPrimitive() && json.getAsJsonPrimitive().isNumber()) set(legacyGlfw ? milk.oculusvisuals.core.util.Keys.fromGlfw(json.getAsInt()) : json.getAsInt());
    }
}
