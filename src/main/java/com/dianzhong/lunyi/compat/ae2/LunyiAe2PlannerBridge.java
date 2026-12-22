package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.crafting.CraftingPlan;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/**
 * 将 AE2 {@code CraftingService#beginCraftingCalculation} 桥接到 Lunyi 规划器。
 * <p>
 * 当网络存在活跃的星渊仪 / 轮椅合成核心 / 轮椅，且目标物品可由本模组样板规划时：
 * <ul>
 *   <li>直接用 {@link CraftPlanner2} 规划（无节点/深度/大数计算上限，支持自递归与多步循环配方，
 *       适配 ME 网络中的各类无限元件与超大数存储元件）；</li>
 *   <li>若缺料项可由外部非本模组机器/发射器提供，则平滑回退给原版 AE2 规划器（混合任务不破坏）；</li>
 *   <li>对递归/循环配方缺料时直接返回精确缺料预览（避免原版 AE2 误报整批种子缺失）。</li>
 * </ul>
 */
public final class LunyiAe2PlannerBridge {
    private static final BigInteger MAX_SAFE_BYTES = BigInteger.valueOf(Long.MAX_VALUE / 4L);

    private LunyiAe2PlannerBridge() {}

    // Keep AE2's concrete CraftingPlan intact. The completed job identifies its planner
    // even when the user has not selected a CPU yet.
    private static final class LunyiJob extends CompletableFuture<ICraftingPlan> {
        LunyiJob(CraftPlan plan, boolean simulation) {
            complete(toAe2Plan(plan, simulation));
        }
    }

    public static boolean isLunyiJob(Future<ICraftingPlan> job) {
        return job instanceof LunyiJob;
    }

    public static @Nullable Future<ICraftingPlan> tryPlan(
            IGrid grid,
            CraftingService service,
            @Nullable Level level,
            @Nullable ICraftingSimulationRequester simRequester,
            @Nullable AEKey what,
            long amount,
            CalculationStrategy strategy
    ) {
        if (grid == null || service == null || level == null || what == null || amount <= 0L) {
            return null;
        }
        if (!hasActiveLunyiHost(grid)) {
            return null;
        }

        PatternIndex index = PatternIndex.fromGridCoreProviders(grid, service);
        if (index == null || !index.containsOutput(what)) {
            return null;
        }

        MEStorage storage = grid.getStorageService().getInventory();
        IActionSource source = simRequester != null && simRequester.getActionSource() != null
                ? simRequester.getActionSource()
                : IActionSource.empty();
        MeInfiniteCellBridge.Session cellSession = MeInfiniteCellBridge.openSession(grid, storage, source);
        CraftPlanner2.BigStockView stockView = cellSession::queryStock;

        try {
            CraftPlan plan = CraftPlanner2.plan(
                    new GenericStack(what, amount),
                    amount,
                    stockView,
                    index,
                    level,
                    CraftPlanner2.DEFAULT_NODE_LIMIT
            );

            if (plan.success()) {
                return new LunyiJob(plan, false);
            }

            // If any missing item can be crafted or emitted by a non-Lunyi external provider
            // (or by a local substitution pattern excluded from PatternIndex), let vanilla AE2 build the plan.
            if (hasExternalAlternative(service, index, what, plan)) {
                return null;
            }

            // Support CRAFT_LESS strategy via binary search when pure-Lunyi order is short on base materials.
            if (strategy == CalculationStrategy.CRAFT_LESS
                    && plan.errors().isEmpty()
                    && !plan.missing().isEmpty()
                    && amount > 1L) {
                CraftPlan best = binarySearchCraftLess(what, amount, stockView, index, level);
                if (best != null && best.success()) {
                    return new LunyiJob(best, false);
                }
            }

            // For recursive/cyclic pure-Lunyi orders that are missing materials, return the exact
            // simulation preview instead of letting vanilla AE2 report bogus non-recursive deficits.
            if (plan.hasCycleOrRecursion() && !plan.missing().isEmpty()) {
                return new LunyiJob(plan, true);
            }

            return null;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("LunyiAe2PlannerBridge falling back to vanilla AE2 calculation for {}", what, t);
            return null;
        }
    }

    private static boolean hasActiveLunyiHost(IGrid grid) {
        if (HolographicCoreAeNode.hasActiveAstralCore(grid)) {
            return true;
        }
        if (!Config.WHEELCHAIR_CPU_ENABLED.get()) {
            return false;
        }
        return !grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()
                || !grid.getMachines(WheelchairProvider.class).isEmpty();
    }

    private static boolean hasExternalAlternative(CraftingService service, PatternIndex index,
                                                  AEKey target, CraftPlan plan) {
        if (!plan.errors().isEmpty()) {
            for (CraftPlan.PlanError err : plan.errors()) {
                if (hasExternalProviderOrEmitter(service, index, err.item())) {
                    return true;
                }
            }
            if (hasExternalProviderOrEmitter(service, index, target)) {
                return true;
            }
        }
        for (CraftPlan.Missing m : plan.missing()) {
            if (hasExternalProviderOrEmitter(service, index, m.item())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasExternalProviderOrEmitter(CraftingService service, PatternIndex index, AEKey key) {
        if (key == null) return false;
        if (service.canEmitFor(key)) return true;
        var craftPatterns = service.getCraftingFor(key);
        if (!craftPatterns.isEmpty() && !index.containsOutput(key)) {
            return true;
        }
        for (IPatternDetails pattern : craftPatterns) {
            for (ICraftingProvider provider : service.getProviders(pattern)) {
                if (!PatternIndex.isLocalProvider(provider)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable CraftPlan binarySearchCraftLess(
            AEKey what,
            long maxAmount,
            CraftPlanner2.BigStockView stockView,
            PatternIndex index,
            Level level
    ) {
        long lo = 1L;
        long hi = maxAmount - 1L;
        CraftPlan best = null;
        while (lo <= hi) {
            long mid = lo + ((hi - lo) >>> 1);
            CraftPlan candidate = CraftPlanner2.plan(
                    new GenericStack(what, mid),
                    mid,
                    stockView,
                    index,
                    level,
                    CraftPlanner2.DEFAULT_NODE_LIMIT
            );
            if (candidate.success()) {
                best = candidate;
                lo = mid + 1L;
            } else {
                hi = mid - 1L;
            }
        }
        return best;
    }

    static CraftingPlan toAe2Plan(CraftPlan plan, boolean simulation) {
        KeyCounter usedItems = new KeyCounter();
        KeyCounter emittedItems = new KeyCounter();
        KeyCounter missingItems = new KeyCounter();
        Map<IPatternDetails, Long> patternTimes = new LinkedHashMap<>();

        BigInteger byteEstimate = BigInteger.valueOf(Math.max(1L, plan.steps().size() * 8L));

        if (simulation) {
            Map<AEKey, Long> missingByKey = new LinkedHashMap<>();
            for (CraftPlan.Missing m : plan.missing()) {
                long shortage = Math.max(1L, m.need() - m.have());
                missingItems.add(m.item(), shortage);
                missingByKey.merge(m.item(), shortage, Long::sum);
                if (m.have() > 0L) {
                    usedItems.add(m.item(), m.have());
                }
                byteEstimate = byteEstimate.add(BigInteger.valueOf(shortage));
            }
            for (Map.Entry<AEKey, BigInteger> e : plan.bigBaseNeeds().entrySet()) {
                if (missingByKey.containsKey(e.getKey())) continue;
                long amt = CraftPlan.clampToLong(e.getValue());
                if (amt > 0L) {
                    usedItems.add(e.getKey(), amt);
                    byteEstimate = byteEstimate.add(e.getValue());
                }
            }
        } else {
            for (Map.Entry<AEKey, BigInteger> e : plan.bigBaseNeeds().entrySet()) {
                long amt = CraftPlan.clampToLong(e.getValue());
                if (amt > 0L) {
                    usedItems.add(e.getKey(), amt);
                    byteEstimate = byteEstimate.add(e.getValue());
                }
            }
        }

        for (Map.Entry<IPatternDetails, BigInteger> e : plan.patternCrafts().entrySet()) {
            long cnt = CraftPlan.clampToLong(e.getValue());
            if (cnt > 0L) {
                patternTimes.put(e.getKey(), cnt);
                byteEstimate = byteEstimate.add(e.getValue());
            }
        }

        long bytes = byteEstimate.min(MAX_SAFE_BYTES).max(BigInteger.ONE).longValue();
        GenericStack finalOutput = plan.target() != null
                ? new GenericStack(plan.target().what(), Math.max(1L, plan.requestedAmount()))
                : null;
        return new CraftingPlan(
                finalOutput,
                bytes,
                simulation,
                false,
                usedItems,
                emittedItems,
                missingItems,
                patternTimes
        );
    }
}
