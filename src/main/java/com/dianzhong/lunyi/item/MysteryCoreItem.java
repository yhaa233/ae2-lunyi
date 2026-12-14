package com.dianzhong.lunyi.item;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;

public final class MysteryCoreItem extends Item {
    public static final int MULTIPLIER = 10_000;
    private static final int[] COLORS = {0xff91cc,0xffa99e,0xffd081,0xffec94,0xccffad,0x8dffda,
            0x79ebff,0x8bcaff,0xafabff,0xd29aff,0xf799e9};

    public MysteryCoreItem() {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var text = Component.translatable("item.ae2_lunyi.mystery_core.lore").getString();
        var lore = Component.empty();
        int[] chars = text.codePoints().toArray();
        for (int i=0; i<chars.length; i++) {
            int color = COLORS[i*COLORS.length/chars.length];
            lore.append(Component.literal(Character.toString(chars[i])).withColor(color));
        }
        lines.add(lore);
        lines.add(Component.translatable("item.ae2_lunyi.mystery_core.effect").withStyle(ChatFormatting.GOLD));
    }
}
