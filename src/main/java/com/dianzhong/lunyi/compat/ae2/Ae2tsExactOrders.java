package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class Ae2tsExactOrders {
    private Ae2tsExactOrders() {}

    public static ICraftingSubmitResult submit(ICraftingCPU cpu, IGrid grid, Object exactPlan, IActionSource source,
            @Nullable ICraftingRequester requester, Function<ICraftingCPU, ICraftingSubmitResult> submitToAe2ts) {
        if (cpu.isBusy()) return CraftingSubmitResult.CPU_BUSY;
        boolean astral = cpu instanceof AstralCpu;
        if (cpu != (astral ? AstralCpu.pool(grid).available() : WheelchairCpu.pool(grid).available())
                || !grid.getCraftingService().getCpus().contains(cpu)) {
            return CraftingSubmitResult.CPU_OFFLINE;
        }

        SplitCraftingJobs jobs = null;
        Level level = null;
        if (astral) {
            var host = HolographicCoreAeNode.activeJobHost(grid);
            if (host != null) {
                jobs = host.splitJobs();
                level = host.level();
            }
        } else {
            for (var core : grid.getActiveMachines(WheelchairCpuBlockEntity.class)) {
                if (core.getCluster() == null || core.getCluster().isDestroyed()) continue;
                jobs = core.splitJobs();
                level = core.getLevel();
                break;
            }
            if (jobs == null) {
                for (var chair : grid.getActiveMachines(WheelchairProvider.class)) {
                    level = chair.level();
                    break;
                }
            }
        }
        if (level == null) return CraftingSubmitResult.CPU_OFFLINE;

        try {
            var type = exactPlan.getClass();
            var output = (AEKey) type.getMethod("output").invoke(exactPlan);
            var tasks = (Map<?, ?>) type.getMethod("tasks").invoke(exactPlan);
            if ((boolean) type.getMethod("simulation").invoke(exactPlan) || locked(level, output)) {
                return CraftingSubmitResult.INCOMPLETE_PLAN;
            }
            for (var key : tasks.keySet()) {
                for (var stack : ((IPatternDetails) key).getOutputs()) {
                    if (locked(level, stack.what())) return CraftingSubmitResult.INCOMPLETE_PLAN;
                }
            }
            if (requester == null && ((Map<?, ?>) type.getMethod("emitted").invoke(exactPlan)).isEmpty()) {
                var order = Order.read(exactPlan, output, tasks);
                var local = order.tryLocal(grid, level, source, astral);
                if (local != null) return local;
            }
        } catch (ReflectiveOperationException e) {
            ae2lunyi.LOGGER.debug("Using AE2TS ledger for an unexpandable exact order", e);
        }
        // Keep the original ExactCount, schedule, source and requester intact for mixed orders.
        return jobs == null ? CraftingSubmitResult.CPU_OFFLINE : jobs.submitExact(submitToAe2ts);
    }

    private static boolean locked(Level level, AEKey key) {
        return key instanceof AEItemKey item && AstralResearchData.isItemResearchLocked(level, item.getId());
    }

    // Only the optional AE2TS adapter touches ExactCount. No decimal strings or long conversions.
    record Order(AEKey output, BigInteger amount, Map<IPatternDetails, BigInteger> tasks,
                 Map<AEKey, BigInteger> used, Set<?> infinite) {
        static Order read(Object plan, AEKey output, Map<?, ?> tasks) throws ReflectiveOperationException {
            var type = plan.getClass();
            return new Order(output,
                    expand(type.getMethod("amount").invoke(plan)),
                    counts(tasks, IPatternDetails.class),
                    counts(type.getMethod("used").invoke(plan), AEKey.class),
                    (Set<?>) type.getMethod("infiniteKeys").invoke(plan));
        }

        private static BigInteger expand(Object count) throws ReflectiveOperationException {
            // AE2TS 2.8's maximum expansion bound. Symbolic orders stay on its native ledger.
            return (BigInteger) count.getClass().getMethod("toBigInteger", int.class).invoke(count, 20_000);
        }

        private static <K> Map<K, BigInteger> counts(Object raw, Class<K> keyType) throws ReflectiveOperationException {
            var result = new LinkedHashMap<K, BigInteger>();
            for (var entry : ((Map<?, ?>) raw).entrySet()) {
                result.put(keyType.cast(entry.getKey()), expand(entry.getValue()));
            }
            return result;
        }

        @Nullable ICraftingSubmitResult tryLocal(IGrid grid, Level level, IActionSource source, boolean astral) {
            if (tasks.isEmpty() || !(grid.getCraftingService() instanceof CraftingService service)) return null;
            for (var pattern : tasks.keySet()) {
                boolean local = false;
                for (var provider : service.getProviders(pattern)) {
                    if (PatternIndex.isLocalProvider(provider)) {
                        local = true;
                        break;
                    }
                }
                if (!local) return null;
            }
            var index = PatternIndex.ofPatterns(tasks.keySet());
            if (!index.containsOutput(output)) return null;
            var cells = MeInfiniteCellBridge.openSession(grid, grid.getStorageService().getInventory(), source);
            // Only use inputs the player confirmed. Check the full task counts before extracting anything.
            CraftPlanner2.BigStockView stock = key -> {
                var available = cells.queryStock(key);
                if (infinite.contains(key)) return available;
                var allowed = used.getOrDefault(key, BigInteger.ZERO);
                return available == null ? allowed : allowed.min(available);
            };
            var display = new GenericStack(output, CraftPlan.clampToLong(amount));
            var plan = CraftPlanner2.planBig(display, amount, stock, index, level, CraftPlanner2.DEFAULT_NODE_LIMIT);
            if (!plan.success() || !tasks.equals(plan.patternCrafts())) return null;
            var result = CraftExecutor.submitPlanned(grid, display, Long.MAX_VALUE, astral, plan, cells, null);
            if (result instanceof SubmitOutcome.Success success) return CraftingSubmitResult.successful(success.link());
            if (result instanceof SubmitOutcome.MissingMaterials missing) {
                return CraftingSubmitResult.missingIngredient(new GenericStack(missing.item(),
                        Math.max(1, missing.need() - missing.have())));
            }
            return CraftingSubmitResult.INCOMPLETE_PLAN;
        }
    }
}
