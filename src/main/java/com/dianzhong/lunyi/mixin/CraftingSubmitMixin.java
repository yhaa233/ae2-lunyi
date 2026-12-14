package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.service.CraftingService;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.AstralCpu;
import com.dianzhong.lunyi.compat.ae2.HolographicCoreAeNode;
import com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs;
import com.dianzhong.lunyi.compat.ae2.CraftExecutor;
import com.dianzhong.lunyi.compat.ae2.SubmitOutcome;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Unique;

/**
 * Routes jobs targeting the wheelchair crafting core to CraftExecutor,
 * which returns a SubmitOutcome this mixin switches on.
 */
@Mixin(value = CraftingService.class, priority = 2100)
public class CraftingSubmitMixin {
    @Shadow
    @Final
    private IGrid grid;

    @WrapMethod(method = "submitJob")
    private ICraftingSubmitResult ae2lunyi$routeJob(ICraftingPlan plan, ICraftingRequester requester, ICraftingCPU target,
            boolean prioritizePower, IActionSource src, Operation<ICraftingSubmitResult> original) {
        var lockedItem = ae2lunyi$findLockedResearchItem(plan, src);
        if (lockedItem != null) {
            if (src != null && src.player().orElse(null) instanceof ServerPlayer sp) {
                sp.displayClientMessage(Component.translatable(
                        "message.ae2_lunyi.astral.craft_research_locked", lockedItem.getDisplayName())
                        .withStyle(net.minecraft.ChatFormatting.RED), true);
            }
            ae2lunyi.LOGGER.info("Blocked AE2 crafting submission for research-locked item {}", lockedItem.getId());
            return CraftingSubmitResult.INCOMPLETE_PLAN;
        }
        var result = ae2lunyi$takeOver(plan, requester, target, src);
        return result != null ? result : original.call(plan, requester, target, prioritizePower, src);
    }

    @Unique
    @Nullable
    private appeng.api.stacks.AEItemKey ae2lunyi$findLockedResearchItem(@Nullable ICraftingPlan plan,
                                                                        @Nullable IActionSource src) {
        if (plan == null) {
            return null;
        }
        net.minecraft.world.level.Level level = null;
        if (src != null && src.player().orElse(null) instanceof ServerPlayer sp) {
            level = sp.serverLevel();
        } else if (this.grid != null && this.grid.getPivot() != null) {
            level = this.grid.getPivot().getLevel();
        }
        if (level == null) {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                level = server.overworld();
            }
        }
        var finalOut = plan.finalOutput();
        if (finalOut != null && finalOut.what() instanceof appeng.api.stacks.AEItemKey finalKey
                && AstralResearchData.isItemResearchLocked(level, finalKey.getId())) {
            return finalKey;
        }
        var patternTimes = plan.patternTimes();
        if (patternTimes != null) {
            for (var pattern : patternTimes.keySet()) {
                if (pattern == null) {
                    continue;
                }
                for (var out : pattern.getOutputs()) {
                    if (out != null && out.what() instanceof appeng.api.stacks.AEItemKey outKey
                            && AstralResearchData.isItemResearchLocked(level, outKey.getId())) {
                        return outKey;
                    }
                }
            }
        }
        return null;
    }

    @Unique
    private @Nullable ICraftingSubmitResult ae2lunyi$takeOver(ICraftingPlan plan, ICraftingRequester requester,
            ICraftingCPU target, IActionSource src) {
        if (target instanceof SplitCraftingJobs.Cluster child && child.ae2lunyi$isJob()) {
            return target.isBusy() ? CraftingSubmitResult.CPU_BUSY : CraftingSubmitResult.CPU_OFFLINE;
        }
        if (target instanceof AstralCpu astral) {
            if (!grid.getCraftingService().getCpus().contains(astral)) {
                return CraftingSubmitResult.CPU_OFFLINE;
            }
            if (astral.isBusy()) {
                return CraftingSubmitResult.CPU_BUSY;
            }
        }
        boolean hasAstral = HolographicCoreAeNode.hasActiveAstralCore(this.grid);
        if (!hasAstral && !Config.WHEELCHAIR_CPU_ENABLED.get()) return null;
        if (target instanceof WheelchairCpu split) {
            if (!Config.WHEELCHAIR_CPU_ENABLED.get()) return null;
            if (!grid.getCraftingService().getCpus().contains(split)) {
                return CraftingSubmitResult.CPU_OFFLINE;
            }
            if (split.isBusy()) {
                return CraftingSubmitResult.CPU_BUSY;
            }
        }
        boolean selectedAstral = target instanceof AstralCpu;
        boolean selectedUs = selectedAstral
                || target instanceof WheelchairCpu
                || com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.isOurCluster(grid, target);

        // Other CPUs' requests go through pushPattern validation
        if (target != null && !selectedUs) {
            return null;
        }

        ServerPlayer player = src.player().orElse(null) instanceof ServerPlayer sp ? sp : null;

        if (!selectedUs) {
            if (!com.dianzhong.lunyi.Config.AUTO_INTERCEPT_CRAFTING.get()) {
                return null;
            }
            boolean hasCore = Config.WHEELCHAIR_CPU_ENABLED.get() && !this.grid.getMachines(
                    com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.class).isEmpty();
            boolean hasWheelchair = Config.WHEELCHAIR_CPU_ENABLED.get() && !this.grid.getMachines(
                    com.dianzhong.lunyi.compat.ae2.WheelchairProvider.class).isEmpty();
            if (!hasAstral && !hasCore && !hasWheelchair) {
                return null;
            }
        }

        boolean useAstralCpu = selectedAstral || (target == null && hasAstral);

        // Extended backends may represent amounts above Long.MAX_VALUE or a preview without executable steps.
        if (plan.simulation()) {
            return selectedUs ? CraftingSubmitResult.INCOMPLETE_PLAN : null;
        }
        var service = (CraftingService) (Object) this;
        var corePatterns = com.dianzhong.lunyi.compat.ae2.planner.PatternIndex.forCorePlan(plan, service);
        if (corePatterns == null) {
            return ae2lunyi$submitNative(plan, requester, target, src, useAstralCpu);
        }

        SubmitOutcome outcome;
        try {
            outcome = CraftExecutor.execute(grid, plan.finalOutput(), player, plan.bytes(),
                    corePatterns, requester, useAstralCpu);
        } catch (RuntimeException e) {
            ae2lunyi.LOGGER.error("Wheelchair CPU failed to submit a crafting job", e);
            return CraftingSubmitResult.INCOMPLETE_PLAN;
        }

        switch (outcome) {
            case SubmitOutcome.InsufficientStorage insufficient -> {
                return CraftingSubmitResult.CPU_TOO_SMALL;
            }
            case SubmitOutcome.Busy busy -> {
                return CraftingSubmitResult.CPU_BUSY;
            }
            case SubmitOutcome.Success s -> {
                ae2lunyi.LOGGER.info("Wheelchair CPU: fast plan for {}", plan.finalOutput());
                return CraftingSubmitResult.successful(s.link());
            }
            case SubmitOutcome.MissingMaterials m -> {
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "轮椅合成核心：缺少 ").append(m.item().getDisplayName())
                            .append(" × " + (m.need() - m.have())), false);
                }
                return CraftingSubmitResult.missingIngredient(
                        new appeng.api.stacks.GenericStack(m.item(), m.need() - m.have()));
            }
            case SubmitOutcome.StalePattern st -> {
                if (player != null) {
                    player.displayClientMessage(Component.literal(
                            "该样板绑定的配方已变化，请重新编码这张样板后再下单"), false);
                }
                ae2lunyi.LOGGER.info("Wheelchair CPU blocked a job: pattern is stale ({})", st.item());
                return CraftingSubmitResult.INCOMPLETE_PLAN;
            }
            case SubmitOutcome.Unverifiable u -> { /* AE2 may have another provider. */ }
            case SubmitOutcome.Rejected r -> {
                ae2lunyi.LOGGER.info("Wheelchair CPU blocked a job: pattern is not a real recipe ({})",
                        r.item());
                return CraftingSubmitResult.INCOMPLETE_PLAN;
            }
            case SubmitOutcome.PlanFailed pf -> {
                // Details already sent to the client by CraftExecutor.publishPlan
                return CraftingSubmitResult.INCOMPLETE_PLAN;
            }
            default -> { /* NotOurs: fall through */ }
        }

        return ae2lunyi$submitNative(plan, requester, target, src, useAstralCpu);
    }

    @Unique
    private @Nullable ICraftingSubmitResult ae2lunyi$submitNative(ICraftingPlan plan, ICraftingRequester requester, ICraftingCPU target,
                                       IActionSource src, boolean useAstralCpu) {
        if (!(plan instanceof appeng.crafting.CraftingPlan)) {
            return target != null ? CraftingSubmitResult.INCOMPLETE_PLAN : null;
        }
        if (useAstralCpu) {
            HolographicCoreAeNode chosen = null;
            for (var core : grid.getActiveMachines(HolographicCoreAeNode.class)) {
                if (!core.isIntegrated()) continue;
                var node = core.getActionableNode();
                if (node == null || !node.isActive()) continue;
                if (chosen == null || core.isPrimaryCore()) {
                    chosen = core;
                    if (core.isPrimaryCore()) break;
                }
            }
            if (chosen != null) {
                var result = chosen.splitJobs().submit(grid, plan, src, requester);
                ae2lunyi.LOGGER.info("Astral CPU: AE2 split on {} for {}: {}", chosen.pos(), plan.finalOutput(), result.errorCode());
                return result;
            }
            if (target instanceof AstralCpu) {
                return CraftingSubmitResult.CPU_OFFLINE;
            }
        }
        if (target instanceof AstralCpu) {
            return CraftingSubmitResult.CPU_OFFLINE;
        }
        for (var core : grid.getActiveMachines(WheelchairCpuBlockEntity.class)) {
            var parent = core.getCluster();
            if (parent == null || parent.isDestroyed()) continue;
            if (target != null && !(target instanceof WheelchairCpu) && target != parent) continue;
            var result = core.splitJobs().submit(grid, plan, src, requester);
            ae2lunyi.LOGGER.info("Wheelchair CPU: AE2 split on {} for {}: {}", core.getBlockPos(), plan.finalOutput(), result.errorCode());
            return result;
        }
        return target != null ? CraftingSubmitResult.CPU_OFFLINE : null;
    }
}
