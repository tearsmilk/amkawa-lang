package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.HashSet;
import java.util.Set;

/**
 * Слой рендера игрока: раздаёт кадр модулям-косметике ({@link BodyCosmetic}). Регистрируется через Fabric API
 * для всех рендереров аватаров; рисуется только когда рисуется сам игрок (от первого лица свой персонаж не виден,
 * зато виден в инвентаре и от третьего лица).
 */
public final class CosmeticsLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static final Set<String> FAILED = new HashSet<>();

    public CosmeticsLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack ps, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
        if (state.isInvisible || state.isSpectator) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Entity e = mc.level.getEntity(state.id);
        if (!(e instanceof Player player)) return;
        BodyContext ctx = null;
        for (Module m : ModuleRegistry.all()) {
            if (!(m instanceof BodyCosmetic c) || !m.isEnabled() || !c.wears(player)) continue;
            if (ctx == null) {
                float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                ctx = new BodyContext(ps, collector, state, getParentModel(), player, light,
                        Shade.light(light, mc.level.getSkyDarken()), partial);
            }
            ps.pushPose();
            try {
                c.submitBody(ctx);
            } catch (Exception ex) {
                if (FAILED.add(m.id())) OculusVisuals.LOGGER.error("Косметика {}: ошибка отрисовки", m.id(), ex);
            } finally {
                ps.popPose();
            }
        }
    }
}
