package milk.oculusvisuals.mixin;

import milk.oculusvisuals.core.util.ItemPhysicsState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemEntityRenderState.class)
public class ItemEntityRenderStateMixin implements ItemPhysicsState {
    @Unique private boolean oculusvisuals$ground;
    @Unique private float oculusvisuals$yawRad;

    @Override public boolean oculusvisuals$onGround() { return oculusvisuals$ground; }
    @Override public void oculusvisuals$setOnGround(boolean v) { oculusvisuals$ground = v; }
    @Override public float oculusvisuals$yaw() { return oculusvisuals$yawRad; }
    @Override public void oculusvisuals$setYaw(float v) { oculusvisuals$yawRad = v; }
}
