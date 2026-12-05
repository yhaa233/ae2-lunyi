package com.dianzhong.lunyi.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.crafting.execution.ExecutingCraftingJob$TaskProgress")
public interface SplitTaskAccess {
    @Accessor("value") long ae2lunyi$count();
    @Accessor("value") void ae2lunyi$count(long count);
}
