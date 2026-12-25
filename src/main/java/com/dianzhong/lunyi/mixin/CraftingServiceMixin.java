package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import appeng.crafting.CraftingLink;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.dianzhong.lunyi.compat.ae2.LunyiAe2PlannerBridge;
import com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs;
import net.minecraft.world.level.Level;
import java.util.concurrent.Future;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.AstralCpu;
import com.dianzhong.lunyi.compat.ae2.HolographicCoreAeNode;
import com.dianzhong.lunyi.compat.ae2.WheelchairProvider;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;
import com.google.common.collect.ImmutableSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让 AE2 的 CPU 列表里多出一条「轮椅合成核心」。
 * <p>
 * 只有在配置开启、且这张网络上真的有核心方块或停稳的轮椅时才会添加。
 */
@Mixin(value = CraftingService.class, priority = 10000)
public abstract class CraftingServiceMixin {
    @Shadow public abstract void addLink(CraftingLink link);
    @Shadow
    @Final
    private IGrid grid;

    @Shadow
    @Final
    private java.util.Set<appeng.me.cluster.implementations.CraftingCPUCluster> craftingCPUClusters;

    /**
     * AE2 每次 CPU 增删都会清空列表并从方块重建，我们的集成方块不在它的扫描结果里，
     * 于是会在合成卡 / ME 请求器触发变更时消失。这里在重建后立刻把它加回去。
     */
    @Inject(method = "updateCPUClusters", at = @At("TAIL"))
    private void ae2lunyi(CallbackInfo ci) {
        for (var core : grid.getMachines(WheelchairCpuBlockEntity.class)) {
            var cpu = core.getCluster();
            if (cpu != null && !cpu.isDestroyed()) {
                this.craftingCPUClusters.add(cpu);
            }
            core.splitJobs().forEach(child -> {
                craftingCPUClusters.add(child);
                if (child.craftingLogic.getLastLink() instanceof CraftingLink link) addLink(link);
            });
        }
        for (var astralCore : grid.getMachines(HolographicCoreAeNode.class)) {
            if (!astralCore.isIntegrated()) continue;
            astralCore.splitJobs().forEach(child -> {
                craftingCPUClusters.add(child);
                if (child.craftingLogic.getLastLink() instanceof CraftingLink link) addLink(link);
            });
        }
    }

    @Inject(method = "onServerEndTick", at = @At("TAIL"))
    private void ae2lunyi$releaseFinishedJobs(CallbackInfo ci) {
        for (var core : grid.getMachines(WheelchairCpuBlockEntity.class)) core.splitJobs().prune();
        for (var astralCore : grid.getMachines(HolographicCoreAeNode.class)) astralCore.splitJobs().prune();
    }

    // Decorate the completed list, including early returns from other installed CPU extensions.
    @WrapMethod(method = "getCpus()Lcom/google/common/collect/ImmutableSet;")
    private ImmutableSet<ICraftingCPU> ae2lunyi$addWheelchairCpu(Operation<ImmutableSet<ICraftingCPU>> getCpus) {
        var original = getCpus.call();
        boolean hasCore = !this.grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty();
        boolean hasWheelchair = !this.grid.getMachines(WheelchairProvider.class).isEmpty();
        boolean hasAstral = HolographicCoreAeNode.hasActiveAstralCore(this.grid);

        boolean addWheelchair = Config.WHEELCHAIR_CPU_ENABLED.get() && (hasCore || hasWheelchair);
        if (!addWheelchair && !hasAstral) {
            return original;
        }

        var result = ImmutableSet.<ICraftingCPU>builder();
        for (ICraftingCPU cpu : original) {
            if (cpu instanceof SplitCraftingJobs.Cluster child && child.ae2lunyi$isJob() && !cpu.isBusy()) continue;
            if (addWheelchair) {
                if (cpu.isBusy() || !WheelchairCpuBlockEntity.isOurCluster(grid, cpu)) result.add(cpu);
            } else {
                result.add(cpu);
            }
        }
        if (addWheelchair) {
            var pool = WheelchairCpu.pool(grid);
            result.addAll(pool.jobs());
            result.add(pool.available());
        }
        if (hasAstral) {
            var astralPool = AstralCpu.pool(grid);
            result.addAll(astralPool.jobs());
            result.add(astralPool.available());
        }
        return result.build();
    }

    @WrapMethod(method = "beginCraftingCalculation")
    private Future<ICraftingPlan> ae2lunyi$planWithLunyi(
            Level level,
            ICraftingSimulationRequester simRequester,
            AEKey what,
            long amount,
            CalculationStrategy strategy,
            Operation<Future<ICraftingPlan>> original) {
        Future<ICraftingPlan> fast = LunyiAe2PlannerBridge.tryPlan(
                this.grid, (CraftingService) (Object) this, level, simRequester, what, amount, strategy);
        return fast != null ? fast : original.call(level, simRequester, what, amount, strategy);
    }

    @Inject(method = "hasCpu", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$hasSplitCpu(ICraftingCPU cpu, CallbackInfoReturnable<Boolean> cir) {
        if (cpu instanceof AstralCpu astral) {
            cir.setReturnValue(HolographicCoreAeNode.hasActiveAstralCore(this.grid)
                    && AstralCpu.pool(this.grid).contains(astral));
            return;
        }
        if (cpu instanceof WheelchairCpu split) {
            cir.setReturnValue(Config.WHEELCHAIR_CPU_ENABLED.get()
                    && (!grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()
                        || !grid.getMachines(WheelchairProvider.class).isEmpty())
                    && WheelchairCpu.pool(grid).contains(split));
        }
    }
}
