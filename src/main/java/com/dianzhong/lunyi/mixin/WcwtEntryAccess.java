package com.dianzhong.lunyi.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.lhy.wcwt.network.PatternProviderListPacket$Entry", remap = false)
public interface WcwtEntryAccess {
    @Accessor("providerId") long ae2lunyi$providerId();
    @Accessor("slots") Int2ObjectMap<ItemStack> ae2lunyi$slots();
}
