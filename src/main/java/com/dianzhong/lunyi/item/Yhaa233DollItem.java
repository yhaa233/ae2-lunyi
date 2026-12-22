package com.dianzhong.lunyi.item;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * 作者玩偶（yhaa233）物品：可放置在方块上、佩戴在头部装备栏，或装入 Curios 饰品栏。
 * <p>
 * 轮椅强化版（{@code wheelchairBlessed == true}）继承轮椅同款无敌、增益、负面免疫与创造飞行，
 * 无论放在物品栏、头部装备栏还是 Curios 饰品栏均会生效。
 */
public final class Yhaa233DollItem extends BlockItem implements Equipable {
    private final boolean wheelchairBlessed;

    public Yhaa233DollItem(Block block) {
        this(block, false);
    }

    public Yhaa233DollItem(Block block, boolean wheelchairBlessed) {
        super(block, new Item.Properties().rarity(wheelchairBlessed ? Rarity.EPIC : Rarity.RARE));
        this.wheelchairBlessed = wheelchairBlessed;
    }

    public boolean isWheelchairBlessed() {
        return this.wheelchairBlessed;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return this.wheelchairBlessed || super.isFoil(stack);
    }

    @Override
    public EquipmentSlot getEquipmentSlot() {
        return EquipmentSlot.HEAD;
    }

    @Override
    public Holder<SoundEvent> getEquipSound() {
        return BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.WOOL_PLACE);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return this.swapWithEquipmentSlot(this, level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (this.wheelchairBlessed) {
            tooltip.add(Component.translatable("item.ae2_lunyi.yhaa233_wheelchair_doll.tooltip.power")
                    .withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("item.ae2_lunyi.yhaa233_wheelchair_doll.tooltip.slots")
                    .withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.add(Component.translatable("item.ae2_lunyi.yhaa233_doll.tooltip.wear")
                    .withStyle(ChatFormatting.AQUA));
        }
        tooltip.add(Component.translatable("item.ae2_lunyi.yhaa233_doll.tooltip.toggle")
                .withStyle(ChatFormatting.GRAY));
    }
}
