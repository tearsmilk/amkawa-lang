package milk.oculusvisuals.modules.self;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Свой вид взмаха руки с предметом от первого лица. Заменяет только анимацию (поворот/сдвиг предмета в кадре);
 * скорость удара, дальность и всё остальное не меняются. Скорость взмаха настраивается в модуле «Руки».
 */
public class SwingAnimationModule extends Module {
    private final SelectSetting mode = add(new SelectSetting("Анимация", "", "Плавная",
            "Плавная", "Рубящая", "Укол", "Вращение", "Вертушка", "Нырок", "Наклон"));
    private final NumberSetting strength = add(new NumberSetting("Размах", "Сила движения", 1.0, 0.2, 2, 0.05, "×"));
    private final BooleanSetting onlyWeapons = add(new BooleanSetting("Только оружие", "Остальные предметы машут как обычно", false));

    /** Предмет, который сейчас рисуется в руке (выставляет миксин перед взмахом). */
    private ItemStack current = ItemStack.EMPTY;

    public SwingAnimationModule() {
        super("SwingAnimation", "Анимация взмаха", "Другие анимации удара от первого лица: рубящая, укол, вращение…", ModuleCategory.VISUALS);
    }

    public void setCurrent(ItemStack stack) { current = stack == null ? ItemStack.EMPTY : stack; }

    private static boolean weapon(ItemStack s) {
        return s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(ItemTags.SPEARS) || s.is(Items.MACE) || s.is(Items.TRIDENT);
    }

    /**
     * Применяет свою анимацию вместо ванильной. f — прогресс взмаха 0..1, side — +1 правая рука, −1 левая.
     * Все повороты равны нулю при f = 0 и f = 1, чтобы не было рывка в начале и конце.
     */
    public boolean apply(PoseStack ps, float f, int side) {
        if (onlyWeapons.on() && !weapon(current)) return false;
        float k = strength.getFloat();
        float s1 = (float) Math.sin(f * Math.PI);            // мягкая «горка»
        float s2 = (float) Math.sin(Math.sqrt(f) * Math.PI); // быстрый старт, долгий возврат
        float i = side;
        switch (mode.get()) {
            case "Рубящая" -> {
                ps.translate(i * -0.08f * s1 * k, 0.12f * s1 * k, -0.14f * s2 * k);
                ps.mulPose(Axis.XP.rotationDegrees((45f * s1 - 125f * s2 * s2) * k));
                ps.mulPose(Axis.ZP.rotationDegrees(i * 18f * s1 * k));
            }
            case "Укол" -> {
                ps.translate(i * -0.06f * s1 * k, 0.06f * s1 * k, -0.55f * s2 * k);
                ps.mulPose(Axis.XP.rotationDegrees(-18f * s1 * k));
                ps.mulPose(Axis.YP.rotationDegrees(i * 12f * s1 * k));
            }
            case "Вращение" -> {
                ps.translate(i * -0.1f * s1 * k, 0.05f * s1 * k, -0.18f * s1 * k);
                ps.mulPose(Axis.YP.rotationDegrees(i * 360f * f));
                ps.mulPose(Axis.XP.rotationDegrees(-25f * s1 * k));
            }
            case "Вертушка" -> {
                ps.translate(i * -0.05f * s1 * k, 0.1f * s1 * k, -0.15f * s1 * k);
                ps.mulPose(Axis.ZP.rotationDegrees(i * -360f * f));
                ps.mulPose(Axis.XP.rotationDegrees(-35f * s2 * k));
            }
            case "Нырок" -> {
                ps.translate(i * 0.05f * s1 * k, -0.32f * s1 * k, -0.06f * s2 * k);
                ps.mulPose(Axis.XP.rotationDegrees(40f * s1 * k - 30f * s2 * s2 * k));
                ps.mulPose(Axis.ZP.rotationDegrees(i * -15f * s1 * k));
            }
            case "Наклон" -> {
                ps.translate(i * -0.3f * s2 * k, 0.15f * s1 * k, -0.18f * s1 * k);
                ps.mulPose(Axis.ZP.rotationDegrees(i * 55f * s1 * k));
                ps.mulPose(Axis.XP.rotationDegrees(-35f * s2 * k));
            }
            default -> { // «Плавная»
                ps.translate(i * -0.12f * s2 * k, 0.04f * s1 * k, -0.12f * s2 * k);
                ps.mulPose(Axis.YP.rotationDegrees(i * 25f * s1 * k));
                ps.mulPose(Axis.ZP.rotationDegrees(i * -20f * s2 * k));
                ps.mulPose(Axis.XP.rotationDegrees(-65f * s2 * k));
            }
        }
        return true;
    }
}
