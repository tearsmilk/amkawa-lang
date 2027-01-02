package milk.oculusvisuals.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Отключает миксины, которые конфликтуют с Sodium (он заменяет отрисовку чанков). */
public class OculusMixinPlugin implements IMixinConfigPlugin {
    private static final Set<String> NOT_WITH_SODIUM = Set.of("ChunkAnimatorMixin", "RenderSectionAccessor", "TerrainLayerMixin", "SeasonPlantsMixin");
    private boolean sodium;

    @Override public void onLoad(String mixinPackage) {
        FabricLoader l = FabricLoader.getInstance();
        sodium = l.isModLoaded("sodium") || l.isModLoaded("embeddium") || l.isModLoaded("iris");
    }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!sodium) return true;
        return !NOT_WITH_SODIUM.contains(mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
