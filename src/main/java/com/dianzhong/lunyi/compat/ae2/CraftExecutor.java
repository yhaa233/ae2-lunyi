package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Executes a crafting request end-to-end:
 *   1. Throttle/runaway checks
 *   2. Use the core patterns selected for this order
 *   3. CraftPlanner2.plan()
 *   4. Transactional extract of base materials (rollback on failure)
 *   5. Queue all outputs in PendingDeliveries
 *
 * Returns a SubmitOutcome that CraftingSubmitMixin switches on; no ThreadLocals.
 */
public final class CraftExecutor {

    /** Call on server stop to release all grid references. */
    public static void clearAll() {
        REQUEST_BURST.clear();
        RECENTLY_BLOCKED.clear();
        RecipeValidator.clearCache();
        WheelchairCpu.clearPools();
        AstralCpu.clearPools();
    }

    // -----------------------------------------------------------------------
    // Runaway / recently-blocked protection  (ported from WheelchairCpu)
    // -----------------------------------------------------------------------

    private record RequestKey(IGrid grid, AEKey item) {}
    private record Burst(long startTick, int count) {}

    private static final Map<RequestKey, Burst> REQUEST_BURST = new ConcurrentHashMap<>();
    private static final int BURST_WINDOW_TICKS = 100;
    private static final int BURST_LIMIT = 4;

    private static final Map<RequestKey, Long> RECENTLY_BLOCKED = new ConcurrentHashMap<>();
    private static final int BLOCK_MEMORY_TICKS = 40;

    private static long currentTick() {
        var srv = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return srv == null ? 0L : srv.getTickCount();
    }

    private static boolean isRunawayRequest(RequestKey key) {
        long now = currentTick();
        Burst burst = REQUEST_BURST.compute(key, (ignored, previous) -> {
            if (previous == null || now < previous.startTick() || now - previous.startTick() >= BURST_WINDOW_TICKS) {
                return new Burst(now, 1);
            }
            return new Burst(previous.startTick(), Math.min(previous.count() + 1, BURST_LIMIT + 1));
        });
        return burst.count() > BURST_LIMIT;
    }

    private static boolean recentlyBlocked(RequestKey key) {
        Long at = RECENTLY_BLOCKED.get(key);
        if (at == null) return false;
        long age = currentTick() - at;
        if (age < 0 || age > BLOCK_MEMORY_TICKS) { RECENTLY_BLOCKED.remove(key, at); return false; }
        return true;
    }

    // -----------------------------------------------------------------------
    // Main entry point
    // -----------------------------------------------------------------------

    public static SubmitOutcome execute(IGrid grid, @Nullable GenericStack output,
                                        @Nullable ServerPlayer requester, long planBytes, PatternIndex index) {
        return execute(grid, output, requester, planBytes, index, null);
    }

    public static SubmitOutcome execute(IGrid grid, @Nullable GenericStack output, @Nullable ServerPlayer requester,
                                        long planBytes, PatternIndex index,
                                        @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        return execute(grid, output, requester, planBytes, index, machine, false);
    }

    public static SubmitOutcome execute(IGrid grid, @Nullable GenericStack output, @Nullable ServerPlayer requester,
                                        long planBytes, PatternIndex index,
                                        @Nullable appeng.api.networking.crafting.ICraftingRequester machine,
                                        boolean useAstralCpu) {
        if (output == null) return new SubmitOutcome.NotOurs();

        AEKey targetKey = output.what();
        RequestKey request = new RequestKey(grid, targetKey);

        if (recentlyBlocked(request)) {
            return new SubmitOutcome.Rejected(targetKey);
        }
        if (isRunawayRequest(request)) {
            ae2lunyi.LOGGER.warn("WheelchairCpu: request rate limit reached for {}", targetKey);
            return new SubmitOutcome.Busy();
        }

        // Resolve level
        Level level = levelOf(grid);
        if (level == null) {
            ae2lunyi.LOGGER.warn("WheelchairCpu: no level available for grid");
            return new SubmitOutcome.NotOurs();
        }

        MEStorage storage = grid.getStorageService().getInventory();
        IActionSource source = IActionSource.empty();
        MeInfiniteCellBridge.Session cellSession = MeInfiniteCellBridge.openSession(grid, storage, source);
        CraftPlanner2.BigStockView stockView = cellSession::queryStock;

        ae2lunyi.LOGGER.debug("WheelchairCpu: planning {} x{}", targetKey, output.amount());

        // ---- Plan ----------------------------------------------------------
        CraftPlan plan = CraftPlanner2.plan(
                output,
                output.amount(),
                stockView,
                index,
                level,
                CraftPlanner2.DEFAULT_NODE_LIMIT);

        if (!plan.success()) {
            ae2lunyi.LOGGER.info("WheelchairCpu: plan failed — {} missing, {} errors",
                    plan.missing().size(), plan.errors().size());
            publishPlan(output, plan, requester);
            // Surface the most specific outcome
            for (CraftPlan.PlanError err : plan.errors()) {
                String r = err.reason();
                if (r != null && r.contains("stale")) return new SubmitOutcome.StalePattern(err.item());
                if (r != null && r.contains("not a real recipe")) {
                    RECENTLY_BLOCKED.put(new RequestKey(grid, err.item()), currentTick());
                    return new SubmitOutcome.Rejected(err.item());
                }
                if (r != null && r.contains("could not be verified")) return new SubmitOutcome.Unverifiable(err.item());
            }
            if (!plan.missing().isEmpty()) {
                CraftPlan.Missing first = plan.missing().get(0);
                return new SubmitOutcome.MissingMaterials(first.item(), first.need(), first.have());
            }
            return new SubmitOutcome.PlanFailed(plan);
        }

        return submitPlanned(grid, output, planBytes, useAstralCpu, plan, cellSession, machine);
    }

    static SubmitOutcome submitPlanned(IGrid grid, GenericStack output, long planBytes, boolean useAstralCpu,
                                       CraftPlan plan, MeInfiniteCellBridge.Session cellSession,
                                       @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        return submitPlanned(grid, output, null, planBytes, useAstralCpu, plan, cellSession, machine);
    }

    static SubmitOutcome submitPlanned(IGrid grid, GenericStack output, @Nullable BigInteger exactAmount,
                                       long planBytes, boolean useAstralCpu,
                                       CraftPlan plan, MeInfiniteCellBridge.Session cellSession,
                                       @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        BigInteger requested = exactAmount != null && exactAmount.signum() > 0
                ? exactAmount
                : plan.bigDeliveries().getOrDefault(output.what(), BigInteger.valueOf(output.amount()));
        FastCraftJob job = useAstralCpu
                ? AstralCpu.pool(grid).reserve(output, requested, planBytes)
                : WheelchairCpu.pool(grid).reserve(output, requested, planBytes);
        boolean queued = false;
        try {
            SubmitOutcome result = extractAndQueue(grid, plan, cellSession, job, machine);
            queued = result instanceof SubmitOutcome.Success;
            return result;
        } finally {
            if (!queued) job.cancelJob();
        }
    }

    static SubmitOutcome submitPlannedHuge(IGrid grid, GenericStack output, HugeCount exactAmount,
                                           long planBytes, boolean useAstralCpu,
                                           HugeCraftPlan plan, MeInfiniteCellBridge.Session cellSession,
                                           @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        HugeCount requested = exactAmount != null && exactAmount.signum() > 0
                ? exactAmount
                : plan.deliveries().getOrDefault(output.what(), HugeCount.of(output.amount()));
        FastCraftJob job = useAstralCpu
                ? AstralCpu.pool(grid).reserveHuge(output, requested, planBytes)
                : WheelchairCpu.pool(grid).reserveHuge(output, requested, planBytes);
        boolean queued = false;
        try {
            SubmitOutcome result = extractAndQueueHuge(grid, plan, cellSession, job, machine);
            queued = result instanceof SubmitOutcome.Success;
            return result;
        } finally {
            if (!queued) job.cancelJob();
        }
    }

    private static SubmitOutcome extractAndQueueHuge(IGrid grid, HugeCraftPlan plan,
                                                     MeInfiniteCellBridge.Session cellSession,
                                                     FastCraftJob job,
                                                     @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        Map<AEKey, HugeCount> toExtract = plan.baseNeeds();
        Map<AEKey, HugeCount> extracted = new LinkedHashMap<>();

        for (Map.Entry<AEKey, HugeCount> entry : toExtract.entrySet()) {
            AEKey key = entry.getKey();
            HugeCount need = entry.getValue();
            if (need == null || need.signum() <= 0) continue;
            HugeCount got = cellSession.extractHuge(key, need);
            if (got.signum() > 0) extracted.put(key, got);
            if (got.compareTo(need) < 0) {
                for (Map.Entry<AEKey, HugeCount> rb : extracted.entrySet()) {
                    cellSession.rollbackHuge(rb.getKey(), rb.getValue());
                }
                ae2lunyi.LOGGER.warn("WheelchairCpu: huge extraction failed mid-transaction ({} need {} got {}), rolled back",
                        key, need.formatShort(), got.formatShort());
                return new SubmitOutcome.MissingMaterials(key, need.clampToLong(), got.clampToLong());
            }
        }

        long tick = currentTick();
        var link = machine == null ? null : job.connectRequester((appeng.me.service.CraftingService) grid.getCraftingService(), machine);
        PendingDeliveries.addJobHuge(grid, job, plan.deliveries(), tick);

        ae2lunyi.LOGGER.debug("WheelchairCpu: huge crafted {} x{} from {} ingredient types",
                plan.target().what(), plan.requestedAmount().formatShort(), toExtract.size());
        return new SubmitOutcome.Success(link);
    }

    private static SubmitOutcome extractAndQueue(IGrid grid, CraftPlan plan, MeInfiniteCellBridge.Session cellSession,
                                                  FastCraftJob job,
                                                  @Nullable appeng.api.networking.crafting.ICraftingRequester machine) {
        Map<AEKey, BigInteger> toExtract = plan.bigBaseNeeds();
        Map<AEKey, BigInteger> extracted = new LinkedHashMap<>();

        for (Map.Entry<AEKey, BigInteger> entry : toExtract.entrySet()) {
            AEKey key = entry.getKey();
            BigInteger need = entry.getValue();
            if (need == null || need.signum() <= 0) continue;
            BigInteger got = cellSession.extractBig(key, need);
            if (got.signum() > 0) extracted.put(key, got);
            if (got.compareTo(need) < 0) {
                // Roll back everything already extracted
                for (Map.Entry<AEKey, BigInteger> rb : extracted.entrySet()) {
                    cellSession.rollbackBig(rb.getKey(), rb.getValue());
                }
                String desc = key + " need " + need + " got " + got;
                ae2lunyi.LOGGER.warn("WheelchairCpu: extraction failed mid-transaction ({}), rolled back", desc);
                return new SubmitOutcome.MissingMaterials(key, CraftPlan.clampToLong(need), CraftPlan.clampToLong(got));
            }
        }

        // ---- Queue outputs -------------------------------------------------
        long tick = currentTick();
        var link = machine == null ? null : job.connectRequester((appeng.me.service.CraftingService) grid.getCraftingService(), machine);
        PendingDeliveries.addJobBig(grid, job, plan.bigDeliveries(), tick);

        ae2lunyi.LOGGER.debug("WheelchairCpu: crafted {} x{} from {} ingredient types",
                plan.target().what(), plan.requestedAmount(), toExtract.size());
        return new SubmitOutcome.Success(link);
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    @Nullable
    private static Level levelOf(IGrid grid) {
        Level astralLevel = HolographicCoreAeNode.levelOfAstralCore(grid);
        if (astralLevel != null) return astralLevel;
        for (WheelchairCpuBlockEntity core : grid.getMachines(WheelchairCpuBlockEntity.class)) {
            if (core.getLevel() != null) return core.getLevel();
        }
        for (WheelchairProvider w : grid.getMachines(WheelchairProvider.class)) {
            if (w.level() != null) return w.level();
        }
        return null;
    }

    private static void publishPlan(GenericStack output, CraftPlan plan,
                                    @Nullable ServerPlayer player) {
        if (player == null) return;
        try {
            List<com.dianzhong.lunyi.network.CraftPlanPayload.Entry> entries = new ArrayList<>();
            for (CraftPlan.Missing m : plan.missing()) {
                entries.add(new com.dianzhong.lunyi.network.CraftPlanPayload.Entry(
                        String.valueOf(m.item().getId()), m.need(), m.have(), ""));
            }
            for (CraftPlan.PlanError e : plan.errors()) {
                entries.add(new com.dianzhong.lunyi.network.CraftPlanPayload.Entry(
                        String.valueOf(e.item().getId()), 1L, 0L,
                        e.reason() == null ? "" : e.reason()));
            }
            if (entries.isEmpty()) return;
            var payload = new com.dianzhong.lunyi.network.CraftPlanPayload(
                    String.valueOf(output.what().getId()), output.amount(), entries);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("WheelchairCpu: failed to publish plan", t);
        }
    }

    private CraftExecutor() {}
}
