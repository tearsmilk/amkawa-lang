package milk.oculusvisuals.modules.other;

import com.mojang.blaze3d.vertex.PoseStack;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.GroupSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.world.InteractionHand;

/** Положение, размер и скорость взмаха рук от первого лица. */
public class HandTweaksModule extends Module {
    private final NumberSetting mainX = new NumberSetting("X", "", 0, -1, 1, 0.01);
    private final NumberSetting mainY = new NumberSetting("Y", "", 0, -1, 1, 0.01);
    private final NumberSetting mainZ = new NumberSetting("Z", "", 0, -1, 1, 0.01);
    private final NumberSetting mainScale = new NumberSetting("Размер", "", 1, 0.3, 2, 0.05, "×");
    private final NumberSetting offX = new NumberSetting("X", "", 0, -1, 1, 0.01);
    private final NumberSetting offY = new NumberSetting("Y", "", 0, -1, 1, 0.01);
    private final NumberSetting offZ = new NumberSetting("Z", "", 0, -1, 1, 0.01);
    private final NumberSetting offScale = new NumberSetting("Размер", "", 1, 0.3, 2, 0.05, "×");
    // поворот руки (вид модели от первого лица, «ViewModel»)
    private final NumberSetting mainRotX = new NumberSetting("Наклон", "Поворот вокруг X: вперёд / назад", 0, -180, 180, 1, "°");
    private final NumberSetting mainRotY = new NumberSetting("Поворот", "Поворот вокруг Y: влево / вправо", 0, -180, 180, 1, "°");
    private final NumberSetting mainRotZ = new NumberSetting("Крен", "Поворот вокруг Z", 0, -180, 180, 1, "°");
    private final NumberSetting offRotX = new NumberSetting("Наклон", "Поворот вокруг X: вперёд / назад", 0, -180, 180, 1, "°");
    private final NumberSetting offRotY = new NumberSetting("Поворот", "Поворот вокруг Y: влево / вправо", 0, -180, 180, 1, "°");
    private final NumberSetting offRotZ = new NumberSetting("Крен", "Поворот вокруг Z", 0, -180, 180, 1, "°");
    private final BooleanSetting mirror = add(new BooleanSetting("Вторая как основная", "Вторая рука повторяет основную зеркально", false));
    private final GroupSetting main = add(new GroupSetting("Основная рука", "", mainX, mainY, mainZ, mainScale, mainRotX, mainRotY, mainRotZ));
    private final GroupSetting off = add(new GroupSetting("Вторая рука", "", offX, offY, offZ, offScale, offRotX, offRotY, offRotZ));
    private final BooleanSetting customSwing = add(new BooleanSetting("Своя скорость взмаха", "", true));
    private final NumberSetting swing = add(new NumberSetting("Длительность взмаха", "Тиков (ваниль — 6)", 4, 1, 20, 1).visibleWhen(customSwing::on));
    private final BooleanSetting swingTilt = add(new BooleanSetting("Наклон при взмахе", "Лёгкий поворот руки во время удара", false));

    public HandTweaksModule() {
        super("HandTweaks", "Руки", "Положение, поворот, размер и скорость взмаха рук", ModuleCategory.OTHER);
        off.visibleWhen(() -> !mirror.on());
    }

    public boolean customSwing() { return customSwing.on(); }
    public int swingDuration() { return swing.getInt(); }

    public void transform(PoseStack ps, InteractionHand hand, float swingProgress) {
        boolean mainHand = hand == InteractionHand.MAIN_HAND;
        boolean useMain = mainHand || mirror.on();
        // зеркало: для второй руки X и повороты вокруг Y / Z меняют знак
        float m = mainHand || !mirror.on() ? 1f : -1f;
        float x = (useMain ? mainX.getFloat() : offX.getFloat()) * m;
        float y = useMain ? mainY.getFloat() : offY.getFloat();
        float z = useMain ? mainZ.getFloat() : offZ.getFloat();
        float s = useMain ? mainScale.getFloat() : offScale.getFloat();
        float rx = useMain ? mainRotX.getFloat() : offRotX.getFloat();
        float ry = (useMain ? mainRotY.getFloat() : offRotY.getFloat()) * m;
        float rz = (useMain ? mainRotZ.getFloat() : offRotZ.getFloat()) * m;
        ps.translate(x, y, z);
        if (rx != 0f) ps.mulPose(new org.joml.Quaternionf().rotateX((float) Math.toRadians(rx)));
        if (ry != 0f) ps.mulPose(new org.joml.Quaternionf().rotateY((float) Math.toRadians(ry)));
        if (rz != 0f) ps.mulPose(new org.joml.Quaternionf().rotateZ((float) Math.toRadians(rz)));
        if (s != 1f) ps.scale(s, s, s);
        if (swingTilt.on() && swingProgress > 0) {
            float a = (float) Math.sin(swingProgress * Math.PI) * 25f;
            ps.mulPose(new org.joml.Quaternionf().rotateZ((float) Math.toRadians(mainHand ? -a : a)));
        }
    }
}
