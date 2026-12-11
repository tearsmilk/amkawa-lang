package milk.oculusvisuals.core.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;

/**
 * Всё, что нужно косметике на теле игрока в один кадр.
 *
 * @param light   яркость окружения 0.25..1 (наша геометрия рисуется без лайтмапа)
 * @param partial доля тика
 */
public record BodyContext(PoseStack ps, SubmitNodeCollector collector, AvatarRenderState state, PlayerModel model,
                          Player player, int packedLight, float light, float partial) {

    /** Система корпуса: начало у шеи, +Y вверх, +Z — назад (за спину), +X — левый бок, единица — блок. */
    public void toBody() {
        model.root().translateAndRotate(ps);
        model.body.translateAndRotate(ps);
        ps.scale(1f, -1f, 1f);
    }

    /** Система головы: начало у шеи (точка поворота головы), +Y вверх, +Z — затылок. */
    public void toHead() {
        model.root().translateAndRotate(ps);
        model.head.translateAndRotate(ps);
        ps.scale(1f, -1f, 1f);
    }

    /**
     * Та же система корпуса, но без зеркала (поворот на 180° вокруг Z вместо отражения по Y): +Y вверх, +Z назад,
     * +X — правый бок. Нужна для ванильных моделей (предметы), у которых отсекаются задние грани.
     */
    public void toBodyUnmirrored() {
        model.root().translateAndRotate(ps);
        model.body.translateAndRotate(ps);
        ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(180f));
    }

    /** Надето что-то на грудь (броня) — косметику на спине отодвигаем. */
    public boolean chestArmor() {
        return !state.chestEquipment.isEmpty() && !state.chestEquipment.has(DataComponents.GLIDER);
    }

    /** Надеты элитры. */
    public boolean elytra() { return state.chestEquipment.has(DataComponents.GLIDER); }

    /** Цвет с учётом освещения. */
    public int lit(int color) { return Shade.mul(color, light); }

    public int lit(int color, float extra) { return Shade.mul(color, light * extra); }
}
