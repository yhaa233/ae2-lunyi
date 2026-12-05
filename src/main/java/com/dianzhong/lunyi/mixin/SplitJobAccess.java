package com.dianzhong.lunyi.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ExecutingCraftingJob.class)
public interface SplitJobAccess {
    @Accessor("tasks") Map<IPatternDetails, SplitTaskAccess> ae2lunyi$tasks();
    @Accessor("waitingFor") ListCraftingInventory ae2lunyi$waitingFor();
    @Accessor("remainingAmount") long ae2lunyi$remainingAmount();
}
