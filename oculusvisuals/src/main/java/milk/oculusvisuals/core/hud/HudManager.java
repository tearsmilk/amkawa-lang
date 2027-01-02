package milk.oculusvisuals.core.hud;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.module.ModuleRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Рисует все включённые HUD-модули одним элементом Fabric HUD. */
public final class HudManager {
    private HudManager() {}

    public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.player == null) return;
        if (mc.gui.screen() instanceof HudEditorScreen) return; // редактор рисует сам
        // за главным меню HUD мода не нужен: сквозь стекло окна он просвечивал резким пятном (панель HolyWorld и т. п.)
        if (mc.gui.screen() instanceof milk.oculusvisuals.menu.OculusMenuScreen) return;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        for (HudModule m : ModuleRegistry.hudModules()) {
            if (!m.isEnabled()) continue;
            try {
                m.render(g, partial, false);
            } catch (Exception e) {
                OculusVisuals.LOGGER.error("HUD {}: ошибка отрисовки", m.id(), e);
            }
        }
        ModuleRegistry.renderOverlay(g, delta);
    }
}
