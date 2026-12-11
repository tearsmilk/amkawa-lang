package milk.oculusvisuals.modules.self;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.BodyContext;
import milk.oculusvisuals.core.render.BodyCosmetic;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.core.component.DataComponents;

/**
 * Лучшее оружие и лук/арбалет из инвентаря висят крест-накрест за спиной, пока они не в руках. Только на своём
 * персонаже: чужой инвентарь клиенту не виден. Инвентарь просматривается раз в тик, не в кадр.
 */
public class BackItemModule extends Module implements BodyCosmetic {
    private final BooleanSetting weapon = add(new BooleanSetting("Оружие", "Лучший меч, топор, копьё, булава или трезубец", true));
    private final BooleanSetting ranged = add(new BooleanSetting("Лук / арбалет", "", true));
    private final BooleanSetting sway = add(new BooleanSetting("Покачивание", "Предметы слегка качаются при ходьбе", true));
    private final NumberSetting scale = add(new NumberSetting("Размер", "", 1.0, 0.5, 1.6, 0.05, "×"));

    private ItemStack melee = ItemStack.EMPTY, bow = ItemStack.EMPTY;
    private final ItemStackRenderState meleeState = new ItemStackRenderState(), bowState = new ItemStackRenderState();

    public BackItemModule() {
        super("BackItem", "Предмет за спиной", "Оружие и лук висят за спиной, пока не в руках", ModuleCategory.VISUALS);
    }

    @Override public boolean wears(Player p) { return p == mc().player; }

    @Override
    public void onTick() {
        Player p = mc().player;
        if (p == null) { melee = bow = ItemStack.EMPTY; return; }
        Inventory inv = p.getInventory();
        ItemStack bestMelee = ItemStack.EMPTY, bestBow = ItemStack.EMPTY;
        double bestDamage = -1;
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || s == main || s == off) continue;
            if (isMelee(s)) {
                double dmg = s.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
                        .compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND);
                if (dmg > bestDamage) { bestDamage = dmg; bestMelee = s; }
            } else if (bestBow.isEmpty() && (s.is(Items.BOW) || s.is(Items.CROSSBOW))) {
                bestBow = s;
            } else if (s.is(Items.BOW) && bestBow.is(Items.CROSSBOW)) {
                bestBow = s;
            }
        }
        melee = bestMelee;
        bow = bestBow;
    }

    private static boolean isMelee(ItemStack s) {
        return s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(ItemTags.SPEARS) || s.is(Items.MACE) || s.is(Items.TRIDENT);
    }

    @Override public void onDisable() { melee = bow = ItemStack.EMPTY; }

    @Override
    public void submitBody(BodyContext ctx) {
        boolean drawMelee = weapon.on() && !melee.isEmpty(), drawBow = ranged.on() && !bow.isEmpty();
        if (!drawMelee && !drawBow) return;
        PoseStack ps = ctx.ps();
        ctx.toBodyUnmirrored();
        float z = (ctx.chestArmor() ? 0.2f : 0.15f);
        float swing = 0f;
        if (sway.on()) {
            swing = (float) Math.sin(ctx.state().walkAnimationPos * 0.6662f) * Math.min(1f, ctx.state().walkAnimationSpeed) * 6f;
        }
        float s = 0.8f * scale.getFloat();
        int seed = ctx.player().getId();
        if (drawBow) {
            item(ctx, bowState, bow, seed + 1, 0.02f, -0.36f, z + 0.035f, -45f + swing * 0.6f, s * 0.9f);
        }
        if (drawMelee) {
            item(ctx, meleeState, melee, seed, -0.02f, -0.36f, z, 45f + 180f + swing, s);
        }
    }

    private void item(BodyContext ctx, ItemStackRenderState state, ItemStack stack, int seed, float x, float y, float z, float roll, float s) {
        PoseStack ps = ctx.ps();
        mc().getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.FIXED, ctx.player().level(), ctx.player(), seed);
        if (state.isEmpty()) return;
        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(Axis.ZP.rotationDegrees(roll));
        ps.scale(s, s, s);
        state.submit(ps, ctx.collector(), ctx.packedLight(), OverlayTexture.NO_OVERLAY, ctx.state().outlineColor);
        ps.popPose();
    }
}
