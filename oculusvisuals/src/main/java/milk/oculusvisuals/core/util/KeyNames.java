package milk.oculusvisuals.core.util;

import com.mojang.blaze3d.platform.InputConstants;

/** Человекочитаемые названия клавиш (скан-коды SDL, Minecraft 26.x). */
public final class KeyNames {
    private KeyNames() {}

    public static String name(int key) {
        if (key < 0) return "Нет";
        String n = switch (key) {
            case InputConstants.KEY_RSHIFT -> "RShift";
            case InputConstants.KEY_LSHIFT -> "LShift";
            case InputConstants.KEY_RCONTROL -> "RCtrl";
            case InputConstants.KEY_LCONTROL -> "LCtrl";
            case InputConstants.KEY_RALT -> "RAlt";
            case InputConstants.KEY_LALT -> "LAlt";
            case InputConstants.KEY_LGUI -> "LWin";
            case InputConstants.KEY_RGUI -> "RWin";
            case InputConstants.KEY_SPACE -> "Space";
            case InputConstants.KEY_TAB -> "Tab";
            case InputConstants.KEY_RETURN -> "Enter";
            case Keys.KP_ENTER -> "NumEnter";
            case InputConstants.KEY_BACKSPACE -> "Backspace";
            case InputConstants.KEY_ESCAPE -> "Esc";
            case InputConstants.KEY_CAPSLOCK -> "Caps";
            case InputConstants.KEY_UP -> "↑";
            case InputConstants.KEY_DOWN -> "↓";
            case InputConstants.KEY_LEFT -> "←";
            case InputConstants.KEY_RIGHT -> "→";
            case InputConstants.KEY_INSERT -> "Insert";
            case InputConstants.KEY_DELETE -> "Delete";
            case InputConstants.KEY_HOME -> "Home";
            case InputConstants.KEY_END -> "End";
            case InputConstants.KEY_PAGEUP -> "PgUp";
            case InputConstants.KEY_PAGEDOWN -> "PgDn";
            case InputConstants.KEY_GRAVE -> "`";
            case InputConstants.KEY_MINUS -> "-";
            case InputConstants.KEY_EQUALS -> "=";
            case InputConstants.KEY_LBRACKET -> "[";
            case InputConstants.KEY_RBRACKET -> "]";
            case InputConstants.KEY_SEMICOLON -> ";";
            case InputConstants.KEY_APOSTROPHE -> "'";
            case InputConstants.KEY_COMMA -> ",";
            case InputConstants.KEY_PERIOD -> ".";
            case InputConstants.KEY_SLASH -> "/";
            case InputConstants.KEY_BACKSLASH -> "\\";
            case 98 -> "Num0";
            default -> null;
        };
        if (n != null) return n;
        if (key >= InputConstants.KEY_F1 && key <= InputConstants.KEY_F1 + 11) return "F" + (key - InputConstants.KEY_F1 + 1);
        if (key >= 104 && key <= 115) return "F" + (key - 104 + 13);
        if (key >= 89 && key <= 97) return "Num" + (key - 88);
        if (key >= InputConstants.KEY_A && key <= InputConstants.KEY_A + 25) return String.valueOf((char) ('A' + key - InputConstants.KEY_A));
        if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_1 + 8) return String.valueOf((char) ('1' + key - InputConstants.KEY_1));
        if (key == InputConstants.KEY_0) return "0";
        return "Key" + key;
    }
}
