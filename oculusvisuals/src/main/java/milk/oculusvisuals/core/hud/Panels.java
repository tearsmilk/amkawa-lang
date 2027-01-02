package milk.oculusvisuals.core.hud;

import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Единый стиль плашек HUD: скруглённая панель темы с рамкой. */
public final class Panels {
    private Panels() {}

    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
        Theme t = ThemeManager.current();
        Render2D.roundedRect(g, x, y, w, h, 5, ColorUtil.withAlpha(t.panel, Math.round(255 * alpha)));
        Render2D.roundedOutline(g, x, y, w, h, 5, ColorUtil.withAlpha(t.border, Math.round(255 * alpha)));
    }

    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        Render2D.roundedRect(g, x, y, w, h, 5, color);
    }

    public static int text() { return ThemeManager.current().text; }
    public static int muted() { return ThemeManager.current().textMuted; }
    public static int accent() { return ThemeManager.current().accent; }
}
