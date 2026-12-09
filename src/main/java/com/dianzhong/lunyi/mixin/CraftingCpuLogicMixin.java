package com.dianzhong.lunyi.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.SplitBatchCrafting;
import com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CraftingCpuLogic.class)
public class CraftingCpuLogicMixin {
    /**
     * AE2 的 {@code tickCraftingLogic} 用 {@code int} 计算 {@code getCoProcessors() + 1 - (usedOps[0]+usedOps[1]+usedOps[2])}。
     * 当并发线程设到 {@link Integer#MAX_VALUE} 时 {@code + 1} 会直接溢出成负数导致 0 推送；
     * 这里把单 tick 原生推送预算钳制在 {@code (1 << 28) - 1}（2.68 亿/tick），既避免 int 溢出又足够跑满任意物理机器。
     */
    @Unique
    private static final int AE2LUNYI_SAFE_TICK_OPS_CAP = (1 << 28) - 1;

    @Shadow @Final private CraftingCPUCluster cluster;
    @Shadow private ExecutingCraftingJob job;

    @WrapOperation(
            method = "tickCraftingLogic",
            at = @At(value = "INVOKE", target = "Lappeng/me/cluster/implementations/CraftingCPUCluster;getCoProcessors()I")
    )
    private int ae2lunyi$clampTickOpsBudget(CraftingCPUCluster instance, Operation<Integer> original) {
        return Math.min(original.call(instance), AE2LUNYI_SAFE_TICK_OPS_CAP);
    }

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
