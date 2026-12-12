package milk.oculusvisuals.mixin;

import milk.oculusvisuals.modules.hit.DeathScreenModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.DeathScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** «Экран смерти» рисует свой фон вместо красной заливки; кнопки и надписи остаются ванильными поверх. */
@Mixin(DeathScreen.class)
public abstract class DeathScreenMixin {
    @Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
    private void oculusvisuals$background(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial, CallbackInfo ci) {
        DeathScreen self = (DeathScreen) (Object) this;
        if (DeathScreenModule.renderBackground(g, self.width, self.height)) ci.cancel();
    }
}
