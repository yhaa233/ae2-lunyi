package com.dianzhong.lunyi.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.SplitBatchCrafting;
import com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CraftingCpuLogic.class)
public class CraftingCpuLogicMixin {
    @Shadow @Final private CraftingCPUCluster cluster;
    @Shadow private ExecutingCraftingJob job;

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$batchLocalStep(int budget, CraftingService service, IEnergyService energy, Level level,
                                        CallbackInfoReturnable<Integer> result) {
        if (budget > 0 && job != null && ((SplitCraftingJobs.Cluster) (Object) cluster).ae2lunyi$isJob()
                && SplitBatchCrafting.run((CraftingCpuLogic) (Object) this, (SplitJobAccess) (Object) job,
                        service, energy, level)) {
            cluster.markDirty();
            result.setReturnValue(1);
        }
    }
}
