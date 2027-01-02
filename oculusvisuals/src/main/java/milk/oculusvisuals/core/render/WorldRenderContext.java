package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/**
 * Кадр отрисовки мира для модулей. В 1.21.11 его давал Fabric API (WorldRenderContext с MultiBufferSource), в 26.x
 * мир рисуется через SubmitNodeCollector, поэтому контекст свой: та же матрица и «буферы» {@link Buffers}, которые
 * собирают вершины и в конце кадра отдают их игре одной отправкой на каждый тип отрисовки.
 */
public final class WorldRenderContext {
    private final PoseStack matrices;
    private final LevelRenderState worldState;
    private final Buffers consumers;

    public WorldRenderContext(PoseStack matrices, LevelRenderState worldState, Buffers consumers) {
        this.matrices = matrices;
        this.worldState = worldState;
        this.consumers = consumers;
    }

    public PoseStack matrices() { return matrices; }

    public LevelRenderState worldState() { return worldState; }

    public Buffers consumers() { return consumers; }
}
