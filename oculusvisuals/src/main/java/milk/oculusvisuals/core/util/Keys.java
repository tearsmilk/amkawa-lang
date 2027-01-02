package milk.oculusvisuals.core.util;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.sdl.SDLMouse;

/**
 * Клавиши и кнопки мыши Minecraft 26.x. Игра перешла с GLFW на SDL3: клавиши — это скан-коды SDL
 * ({@link InputConstants#KEY_A} = 4 …), кнопки мыши нумеруются с единицы (левая 1, средняя 2, правая 3).
 * Мышь в настройках мода по-прежнему кодируется как -100 - кнопка. Профили 0.x хранили коды GLFW — их переводит
 * {@link #fromGlfw(int)} при загрузке.
 */
public final class Keys {
    private Keys() {}

    public static final int ESCAPE = InputConstants.KEY_ESCAPE, ENTER = InputConstants.KEY_RETURN, KP_ENTER = 88,
            TAB = InputConstants.KEY_TAB, BACKSPACE = InputConstants.KEY_BACKSPACE, DELETE = InputConstants.KEY_DELETE,
            INSERT = InputConstants.KEY_INSERT, HOME = InputConstants.KEY_HOME, END = InputConstants.KEY_END,
            PAGE_UP = InputConstants.KEY_PAGEUP, PAGE_DOWN = InputConstants.KEY_PAGEDOWN,
            LEFT = InputConstants.KEY_LEFT, RIGHT = InputConstants.KEY_RIGHT, UP = InputConstants.KEY_UP, DOWN = InputConstants.KEY_DOWN,
            SPACE = InputConstants.KEY_SPACE, CAPS_LOCK = InputConstants.KEY_CAPSLOCK,
            LEFT_SHIFT = InputConstants.KEY_LSHIFT, RIGHT_SHIFT = InputConstants.KEY_RSHIFT,
            LEFT_CONTROL = InputConstants.KEY_LCONTROL, RIGHT_CONTROL = InputConstants.KEY_RCONTROL,
            LEFT_ALT = InputConstants.KEY_LALT, RIGHT_ALT = InputConstants.KEY_RALT,
            LEFT_SUPER = InputConstants.KEY_LGUI, RIGHT_SUPER = InputConstants.KEY_RGUI,
            A = InputConstants.KEY_A, C = InputConstants.KEY_C, V = InputConstants.KEY_V, Z = InputConstants.KEY_Z,
            F1 = InputConstants.KEY_F1;

    public static final int MOUSE_LEFT = InputConstants.MOUSE_BUTTON_LEFT, MOUSE_MIDDLE = InputConstants.MOUSE_BUTTON_MIDDLE,
            MOUSE_RIGHT = InputConstants.MOUSE_BUTTON_RIGHT;

    public static final int MOD_SHIFT = InputConstants.MOD_SHIFT, MOD_CONTROL = InputConstants.MOD_CONTROL,
            MOD_ALT = InputConstants.MOD_ALT, MOD_SUPER = InputConstants.MOD_SUPER;

    /** Зажата ли кнопка мыши (номер SDL, с единицы). */
    public static boolean mouseDown(int button) {
        if (button < 1 || button > 32) return false;
        return (SDLMouse.SDL_GetMouseState(null, null) & (1 << (button - 1))) != 0;
    }

    /** Перевести клавишу из профиля 0.x (код GLFW, мышь -100 - кнопка GLFW) в код 26.x; -1 — не назначена. */
    public static int fromGlfw(int glfw) {
        if (glfw == -1) return -1;
        if (glfw <= -100) {
            int b = -100 - glfw;                      // GLFW: 0 левая, 1 правая, 2 средняя, 3.. боковые
            int sdl = switch (b) { case 0 -> 1; case 1 -> 3; case 2 -> 2; default -> b + 1; };
            return -100 - sdl;
        }
        if (glfw >= 'A' && glfw <= 'Z') return InputConstants.KEY_A + (glfw - 'A');
        if (glfw >= '1' && glfw <= '9') return InputConstants.KEY_1 + (glfw - '1');
        if (glfw == '0') return InputConstants.KEY_0;
        if (glfw >= 290 && glfw <= 301) return InputConstants.KEY_F1 + (glfw - 290);   // F1..F12
        if (glfw >= 302 && glfw <= 313) return 104 + (glfw - 302);                       // F13..F24
        if (glfw >= 321 && glfw <= 329) return 89 + (glfw - 321);                        // Num1..Num9
        return switch (glfw) {
            case 32 -> InputConstants.KEY_SPACE;
            case 39 -> InputConstants.KEY_APOSTROPHE;
            case 44 -> InputConstants.KEY_COMMA;
            case 45 -> InputConstants.KEY_MINUS;
            case 46 -> InputConstants.KEY_PERIOD;
            case 47 -> InputConstants.KEY_SLASH;
            case 59 -> InputConstants.KEY_SEMICOLON;
            case 61 -> InputConstants.KEY_EQUALS;
            case 91 -> InputConstants.KEY_LBRACKET;
            case 92 -> InputConstants.KEY_BACKSLASH;
            case 93 -> InputConstants.KEY_RBRACKET;
            case 96 -> InputConstants.KEY_GRAVE;
            case 256 -> InputConstants.KEY_ESCAPE;
            case 257 -> InputConstants.KEY_RETURN;
            case 258 -> InputConstants.KEY_TAB;
            case 259 -> InputConstants.KEY_BACKSPACE;
            case 260 -> InputConstants.KEY_INSERT;
            case 261 -> InputConstants.KEY_DELETE;
            case 262 -> InputConstants.KEY_RIGHT;
            case 263 -> InputConstants.KEY_LEFT;
            case 264 -> InputConstants.KEY_DOWN;
            case 265 -> InputConstants.KEY_UP;
            case 266 -> InputConstants.KEY_PAGEUP;
            case 267 -> InputConstants.KEY_PAGEDOWN;
            case 268 -> InputConstants.KEY_HOME;
            case 269 -> InputConstants.KEY_END;
            case 280 -> InputConstants.KEY_CAPSLOCK;
            case 281 -> InputConstants.KEY_SCROLLLOCK;
            case 282 -> InputConstants.KEY_NUMLOCK;
            case 283 -> InputConstants.KEY_PRINTSCREEN;
            case 284 -> InputConstants.KEY_PAUSE;
            case 320 -> 98;                                   // Num0
            case 330 -> 99;                                   // Num .
            case 331 -> 84;                                   // Num /
            case 332 -> 85;                                   // Num *
            case 333 -> 86;                                   // Num -
            case 334 -> 87;                                   // Num +
            case 335 -> KP_ENTER;
            case 340 -> InputConstants.KEY_LSHIFT;
            case 341 -> InputConstants.KEY_LCONTROL;
            case 342 -> InputConstants.KEY_LALT;
            case 343 -> InputConstants.KEY_LGUI;
            case 344 -> InputConstants.KEY_RSHIFT;
            case 345 -> InputConstants.KEY_RCONTROL;
            case 346 -> InputConstants.KEY_RALT;
            case 347 -> InputConstants.KEY_RGUI;
            default -> -1;
        };
    }
}
