package milk.oculusvisuals.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import milk.oculusvisuals.core.fx.TerrainPacks;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Подставляет настройки модулей в шейдеры встроенных ресурспаков (ветер) при загрузке. */
@Mixin(ShaderManager.class)
public abstract class ShaderSourceMixin {
    @ModifyExpressionValue(method = "loadShader", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/packs/resources/Resource;readAllAsString()Ljava/lang/String;"))
    private static String oculusvisuals$patchSource(String source, Identifier location) {
        return TerrainPacks.patch(location, source);
    }
}
