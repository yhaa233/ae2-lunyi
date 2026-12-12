package com.dianzhong.lunyi.mixin;

import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CreativeModeTab.class)
public interface CreativeTabAccess {
    @Accessor("displayItemsGenerator")
    CreativeModeTab.DisplayItemsGenerator ae2lunyi$generator();
}
