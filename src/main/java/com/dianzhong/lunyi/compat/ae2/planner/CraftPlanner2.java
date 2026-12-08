package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;

import java.util.*;

/**
 * Two-phase planner replacing the old recursive CraftPlanner.
 *
 * <p>Phase 1 – Graph: CraftGraph.build() selects one validated pattern per item
 * and returns a topological node list (deepest dependency first, target last).
 *
 * <p>Phase 2 – Quantities: walk nodes in reverse-topological order
 * (target first, leaves last).  For each node:
 *   1. Consume from the surplus pool first (byproducts / leftovers from earlier crafts).
 *   2. For ingredients, use available stock before scheduling more crafts.
 *   3. Remaining demand → craft: craftCount = ceil(remaining / perCraftYield).
 *   4. Distribute input demands to dependencies.
 *   5. Register byproduct outputs in the surplus pool.
 *
 * <p>This means intermediate items are used from stock before being crafted,
 * and shared sub-recipes are computed only once after all parent demands have
 * been aggregated (diamond-dependency correctness).
 */
public final class CraftPlanner2 {

    public static final int DEFAULT_NODE_LIMIT = CraftGraph.DEFAULT_NODE_LIMIT;
    private static final int MAX_CYCLE_SIM_STEPS = 8192;

    @FunctionalInterface
    public interface StockView {
        /** Return how many of {@code key} are available in storage (simulate-extract). */
        long count(AEKey key);
    }

    private CraftPlanner2() {}

    // -----------------------------------------------------------------------

    /**
     * Build a complete crafting plan.
     *
     * @param target    the item being requested
     * @param amount    how many of {@code target} to produce
     * @param stock     storage query (simulate, no side effects)
     * @param index     patterns selected for this order
     * @param level     server level (for recipe validation)
     * @param nodeLimit abort with a failure plan if the graph grows beyond this
     */
    public static CraftPlan plan(
            GenericStack target,
            long amount,
            StockView stock,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        if (target == null || amount <= 0) {
            return CraftPlan.failure(target, amount, List.of(), List.of());
        }

        try {
            List<CraftGraph.Node> nodes = CraftGraph.build(target.what(), index, RecipeValidator.Check.OK, level, nodeLimit);
            return calculateQuantities(target, amount, stock, nodes);
        } catch (CraftGraph.TooComplexException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage());
            return CraftPlan.failure(target, amount, List.of(), List.of(err));
        } catch (ArithmeticException e) {
            var err = new CraftPlan.PlanError(target.what(), "quantity overflow");
            return CraftPlan.failure(target, amount, List.of(), List.of(err));
        }
    }

    private static CraftPlan calculateQuantities(GenericStack target, long amount, StockView stock,
                                                 List<CraftGraph.Node> nodes) {
        int nodeCount = nodes.size();
        // Precompute transitive input dependencies per node (nodes are already in topological order).
        Map<AEKey, Integer> indexByItem = new HashMap<>(nodeCount * 2);
        List<Set<AEKey>> deps = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) {
            CraftGraph.Node n = nodes.get(i);
            indexByItem.put(n.item(), i);
            Set<AEKey> d = new HashSet<>();
            for (CraftGraph.InputEdge edge : n.inputs()) {
                d.add(edge.item());
                Integer depIdx = indexByItem.get(edge.item());
                if (depIdx != null) {
                    d.addAll(deps.get(depIdx));
                }
            }
            deps.add(d);
        }

        // required[item] = total gross demand aggregated from all parents
        Map<AEKey, Long> required = new LinkedHashMap<>();
        // surplus pool: acyclic byproducts + leftover yield + net cyclic returns
        Map<AEKey, Long> surplusPool = new LinkedHashMap<>();
        // cyclicReturns[item] = total quantity returned by ancestors that transitively depend on item
        Map<AEKey, Long> cyclicReturns = new LinkedHashMap<>();
        // initialSupplied[item] = quantity satisfied before crafting (acyclic surplus + storage stock)
        Map<AEKey, Long> initialSupplied = new LinkedHashMap<>();
        // Output maps
        Map<AEKey, Long> craftCounts = new LinkedHashMap<>();
        Map<AEKey, Long> baseNeeds = new LinkedHashMap<>();
        Map<AEKey, Long> catalysts = new LinkedHashMap<>();
        List<CraftPlan.Missing> missing = new ArrayList<>();
        List<CraftPlan.PlanError> errors = new ArrayList<>();
        List<CraftPlan.Step> steps = new ArrayList<>();

        // Seed demand for the target
        required.put(target.what(), amount);

        // Walk in REVERSE topological order: target first, deepest deps last
        for (int i = nodeCount - 1; i >= 0; i--) {
            CraftGraph.Node node = nodes.get(i);
            AEKey item = node.item();

            long grossDemand = required.getOrDefault(item, 0L);
            long totalCyclicReturn = cyclicReturns.getOrDefault(item, 0L);
            if (grossDemand <= 0) {
                if (totalCyclicReturn > 0) {
                    surplusPool.merge(item, totalCyclicReturn, Math::addExact);
                }
                continue;
            }

            long demand = grossDemand;
            long leftoverReturned = 0L;
            if (totalCyclicReturn > 0) {
                demand = computeCyclicWorkingCapital(item, i, nodes, deps, craftCounts, initialSupplied);
                // Conservation of mass: ending surplus = initial seed supplied + returned - gross consumed.
                leftoverReturned = Math.subtractExact(Math.addExact(demand, totalCyclicReturn), grossDemand);
            }

            if (demand > 0) {
                // --- Consume surplus pool first ---
                long fromSurplus = Math.min(demand, surplusPool.getOrDefault(item, 0L));
                if (fromSurplus > 0) {
                    surplusPool.merge(item, -fromSurplus, Long::sum);
                    demand -= fromSurplus;
                }

                // --- Then consume stock ---
                // A crafting order requests new output. Only ingredients can come from storage.
                long fromStock = 0L;
                if (demand > 0) {
                    long stockAvail = item.equals(target.what()) ? 0L : stock.count(item);
                    fromStock = Math.min(demand, stockAvail);
                    if (fromStock > 0) {
                        demand -= fromStock;
                        // Record how much of this item we need from storage
                        baseNeeds.merge(item, fromStock, Long::sum);
                    }
                }

                long suppliedBeforeCraft = Math.addExact(fromSurplus, fromStock);
                if (suppliedBeforeCraft > 0) {
                    initialSupplied.put(item, suppliedBeforeCraft);
                }

                if (demand <= 0) {
                    if (fromStock > 0) {
                        steps.add(new CraftPlan.Step(item, 0, fromStock,
                                node.pattern() == null ? "stock" : node.pattern().getClass().getSimpleName()));
                    }
                } else if (node.pattern() == null) {
                    // Base material – record as missing if not enough in stock
                    baseNeeds.merge(item, demand, Math::addExact);
                    long have = fromStock; // already the full available amount
                    missing.add(new CraftPlan.Missing(item, Math.addExact(demand, fromStock), have));
                    // Collect reject reason as a plan error if set
                    if (node.rejectReason() != null) {
                        errors.add(new CraftPlan.PlanError(item, node.rejectReason()));
                    }
                } else {
                    long perYield = node.perCraftYield();
                    long craftCount = Math.ceilDiv(demand, perYield);

                    craftCounts.merge(item, craftCount, Math::addExact);
                    node.retained().forEach((key, qty) -> catalysts.merge(key, qty, Math::max));

                    long produced = Math.multiplyExact(craftCount, perYield);
                    long leftover = produced - demand;
                    if (leftover > 0) {
                        surplusPool.merge(item, leftover, Math::addExact);
                    }

                    // Distribute input demands
                    for (CraftGraph.InputEdge edge : node.inputs()) {
                        long need = Math.multiplyExact(craftCount, edge.amountPerCraft());
                        required.merge(edge.item(), need, Math::addExact);
                    }

                    // Side outputs (byproducts + container remainders): cyclic returns are reconciled
                    // when the walk reaches their target node; acyclic ones enter surplusPool now.
                    Set<AEKey> nodeDeps = deps.get(i);
                    for (Map.Entry<AEKey, Long> out : node.sideOutputs().entrySet()) {
                        long outAmt = Math.multiplyExact(out.getValue(), craftCount);
                        if (nodeDeps.contains(out.getKey())) {
                            cyclicReturns.merge(out.getKey(), outAmt, Math::addExact);
                        } else {
                            surplusPool.merge(out.getKey(), outAmt, Math::addExact);
                        }
                    }

                    steps.add(new CraftPlan.Step(item, craftCount, fromStock,
                            node.pattern().getClass().getSimpleName()));
                }
            }

            // Deliver net cyclic remainders AFTER satisfying `demand`, so this node never self-consumes them.
            if (leftoverReturned > 0) {
                surplusPool.merge(item, leftoverReturned, Math::addExact);
            }
        }

        // One set of catalysts can be used for every run of the same job.
        catalysts.forEach((key, quantity) -> {
            long needed = baseNeeds.merge(key, quantity, Math::addExact);
            long have = stock.count(key);
            if (needed > have) missing.add(new CraftPlan.Missing(key, needed, have));
            surplusPool.merge(key, quantity, Math::addExact);
        });
        boolean success = missing.isEmpty() && errors.isEmpty();
        Map<AEKey, Long> deliveries = Map.of();
        if (success) {
            surplusPool.values().removeIf(quantity -> quantity == 0L);
            surplusPool.merge(target.what(), amount, Math::addExact);
            deliveries = Collections.unmodifiableMap(surplusPool);
        }
        return new CraftPlan(success, target, amount,
                Collections.unmodifiableMap(craftCounts),
                Collections.unmodifiableMap(baseNeeds),
                deliveries,
                Collections.unmodifiableList(missing),
                Collections.unmodifiableList(errors),
                Collections.unmodifiableList(steps));
    }

    /**
     * Computes the minimum initial quantity (working capital) of {@code targetW} needed to execute
     * all scheduled crafts that depend on {@code targetW} when one or more ancestors return
     * {@code targetW} as a container remainder or byproduct.
     *
     * <p>Simulates a greedy harvest schedule with exact period fast-forwarding so arbitrarily large
     * craft counts resolve in O(period) steps while never underestimating required seed items.
     */
    private static long computeCyclicWorkingCapital(
            AEKey targetW,
            int wIdx,
            List<CraftGraph.Node> nodes,
            List<Set<AEKey>> deps,
            Map<AEKey, Long> craftCounts,
            Map<AEKey, Long> initialSupplied
    ) {
        List<CraftGraph.Node> sub = new ArrayList<>();
        List<Set<AEKey>> subDeps = new ArrayList<>();
        for (int j = wIdx + 1; j < nodes.size(); j++) {
            CraftGraph.Node n = nodes.get(j);
            if (craftCounts.getOrDefault(n.item(), 0L) > 0 && deps.get(j).contains(targetW)) {
                sub.add(n);
                subDeps.add(deps.get(j));
            }
        }
        int m = sub.size();
        if (m == 0) return 0L;

        Map<AEKey, Integer> subIdx = new HashMap<>(m * 2);
        for (int a = 0; a < m; a++) {
            subIdx.put(sub.get(a).item(), a);
        }

        long[] rem = new long[m];
        long[] inv = new long[m];
        long[] yield = new long[m];
        long[] needW = new long[m];
        long[] retW = new long[m];
        int[][] inIdx = new int[m][];
        long[][] inAmt = new long[m][];
        int[][] sideIdx = new int[m][];
        long[][] sideAmt = new long[m][];
        boolean[] isConsumedInSub = new boolean[m];

        for (int a = 0; a < m; a++) {
            CraftGraph.Node n = sub.get(a);
            rem[a] = craftCounts.get(n.item());
            inv[a] = initialSupplied.getOrDefault(n.item(), 0L);
            yield[a] = n.perCraftYield();
            retW[a] = n.sideOutputs().getOrDefault(targetW, 0L);

            List<Integer> depIndices = new ArrayList<>();
            List<Long> depAmounts = new ArrayList<>();
            for (CraftGraph.InputEdge edge : n.inputs()) {
                if (edge.item().equals(targetW)) {
                    needW[a] = Math.addExact(needW[a], edge.amountPerCraft());
                } else {
                    Integer idx = subIdx.get(edge.item());
                    if (idx != null) {
                        depIndices.add(idx);
                        depAmounts.add(edge.amountPerCraft());
                        isConsumedInSub[idx] = true;
                    }
                }
            }
            inIdx[a] = depIndices.stream().mapToInt(Integer::intValue).toArray();
            inAmt[a] = depAmounts.stream().mapToLong(Long::longValue).toArray();

            List<Integer> cycSideIndices = new ArrayList<>();
            List<Long> cycSideAmounts = new ArrayList<>();
            Set<AEKey> nodeDeps = subDeps.get(a);
            for (Map.Entry<AEKey, Long> out : n.sideOutputs().entrySet()) {
                if (out.getKey().equals(targetW)) continue;
                Integer idx = subIdx.get(out.getKey());
                if (idx != null && nodeDeps.contains(out.getKey())) {
                    cycSideIndices.add(idx);
                    cycSideAmounts.add(out.getValue());
                }
            }
            sideIdx[a] = cycSideIndices.stream().mapToInt(Integer::intValue).toArray();
            sideAmt[a] = cycSideAmounts.stream().mapToLong(Long::longValue).toArray();
        }

        // For each node a, precompute which higher nodes r return targetW and depend on sub[a].
        int[][] returnersAbove = new int[m][];
        for (int a = 0; a < m; a++) {
            AEKey itemA = sub.get(a).item();
            List<Integer> above = new ArrayList<>();
            for (int r = a + 1; r < m; r++) {
                if (retW[r] > 0 && subDeps.get(r).contains(itemA)) {
                    above.add(r);
                }
            }
            returnersAbove[a] = above.stream().mapToInt(Integer::intValue).toArray();
        }

        int trackedCount = 0;
        for (boolean b : isConsumedInSub) {
            if (b) trackedCount++;
        }
        int[] tracked = new int[trackedCount];
        for (int a = 0, p = 0; a < m; a++) {
            if (isConsumedInSub[a]) tracked[p++] = a;
        }

        long balW = 0L;
        long minBalW = 0L;

        // Harvest any targetW immediately available from intermediates already in stock/surplus.
        balW = drainNonConsuming(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

        Map<StateKey, Integer> seen = new HashMap<>();
        List<StepRecord> history = new ArrayList<>();

        int stepsRun = 0;
        while (true) {
            int chosen = -1;
            // Priority 1: ready w-consuming node that directly returns targetW (highest first).
            for (int a = m - 1; a >= 0; a--) {
                if (needW[a] > 0 && retW[a] > 0 && maxFirable(a, rem, inv, inIdx, inAmt) > 0) {
                    chosen = a;
                    break;
                }
            }
            // Priority 2: ready w-consuming node that feeds a remaining returner of targetW (highest first).
            if (chosen < 0) {
                for (int a = m - 1; a >= 0; a--) {
                    if (needW[a] > 0 && feedsRemainingReturner(a, returnersAbove, rem)
                            && maxFirable(a, rem, inv, inIdx, inAmt) > 0) {
                        chosen = a;
                        break;
                    }
                }
            }
            if (chosen < 0) {
                // No remaining returner can be fed; all remaining w-consuming crafts are pure consumption.
                for (int a = 0; a < m; a++) {
                    if (rem[a] > 0 && needW[a] > 0) {
                        balW = Math.subtractExact(balW, Math.multiplyExact(rem[a], needW[a]));
                        minBalW = Math.min(minBalW, balW);
                        rem[a] = 0;
                    }
                }
                break;
            }

            StateKey stateKey = snapshotState(tracked, inv, chosen);
            Integer prevIdx = seen.get(stateKey);
            if (prevIdx != null) {
                StepRecord prev = history.get(prevIdx);
                long jumpPeriods = Long.MAX_VALUE;
                long[] periodCrafts = new long[m];
                for (int a = 0; a < m; a++) {
                    long used = prev.remSnapshot[a] - rem[a];
                    periodCrafts[a] = used;
                    if (used > 0) {
                        // Leave at least 1 craft of every active node so the tail runs step-by-step.
                        long safePeriods = rem[a] > 0 ? (rem[a] - 1) / used : 0L;
                        jumpPeriods = Math.min(jumpPeriods, safePeriods);
                    }
                }
                if (jumpPeriods > 0 && jumpPeriods < Long.MAX_VALUE) {
                    long periodMinBal = prev.balBefore;
                    for (int h = prevIdx; h < history.size(); h++) {
                        periodMinBal = Math.min(periodMinBal, history.get(h).minBalDuring);
                    }
                    long periodDip = periodMinBal - prev.balBefore;
                    long deltaW = balW - prev.balBefore;
                    long worst = deltaW >= 0
                            ? Math.addExact(balW, periodDip)
                            : Math.addExact(balW, Math.addExact(Math.multiplyExact(jumpPeriods - 1, deltaW), periodDip));
                    minBalW = Math.min(minBalW, worst);
                    balW = Math.addExact(balW, Math.multiplyExact(jumpPeriods, deltaW));
                    for (int a = 0; a < m; a++) {
                        if (periodCrafts[a] > 0) {
                            rem[a] -= Math.multiplyExact(jumpPeriods, periodCrafts[a]);
                        }
                    }
                    seen.clear();
                    history.clear();
                    continue;
                }
            }

            if (stepsRun >= MAX_CYCLE_SIM_STEPS) {
                // Conservative fallback: never underestimate working capital if a period is huge.
                for (int a = 0; a < m; a++) {
                    if (rem[a] > 0 && needW[a] > 0) {
                        balW = Math.subtractExact(balW, Math.multiplyExact(rem[a], needW[a]));
                        minBalW = Math.min(minBalW, balW);
                    }
                }
                break;
            }
            stepsRun++;

            long balBefore = balW;
            long[] remBefore = rem.clone();

            long fire = retW[chosen] >= needW[chosen]
                    ? maxFirable(chosen, rem, inv, inIdx, inAmt)
                    : 1L;
            rem[chosen] -= fire;
            for (int k = 0; k < inIdx[chosen].length; k++) {
                inv[inIdx[chosen][k]] -= Math.multiplyExact(fire, inAmt[chosen][k]);
            }
            long stepDip = Math.subtractExact(balW, needW[chosen]);
            minBalW = Math.min(minBalW, stepDip);
            long netPerCraft = Math.subtractExact(retW[chosen], needW[chosen]);
            balW = Math.addExact(balW, Math.multiplyExact(fire, netPerCraft));
            inv[chosen] = Math.addExact(inv[chosen], Math.multiplyExact(fire, yield[chosen]));
            for (int k = 0; k < sideIdx[chosen].length; k++) {
                inv[sideIdx[chosen][k]] = Math.addExact(inv[sideIdx[chosen][k]], Math.multiplyExact(fire, sideAmt[chosen][k]));
            }

            balW = drainNonConsuming(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

            seen.put(stateKey, history.size());
            history.add(new StepRecord(balBefore, stepDip, remBefore));
        }

        return Math.negateExact(minBalW);
    }

    private static long drainNonConsuming(
            long balW,
            int m,
            long[] rem,
            long[] inv,
            long[] yield,
            long[] needW,
            long[] retW,
            int[][] inIdx,
            long[][] inAmt,
            int[][] sideIdx,
            long[][] sideAmt
    ) {
        boolean progressed = true;
        int guard = 0;
        while (progressed && guard < MAX_CYCLE_SIM_STEPS) {
            progressed = false;
            guard++;
            for (int a = 0; a < m; a++) {
                if (needW[a] != 0 || rem[a] <= 0) continue;
                long fire = maxFirable(a, rem, inv, inIdx, inAmt);
                if (fire <= 0) continue;
                rem[a] -= fire;
                for (int k = 0; k < inIdx[a].length; k++) {
                    inv[inIdx[a][k]] -= Math.multiplyExact(fire, inAmt[a][k]);
                }
                inv[a] = Math.addExact(inv[a], Math.multiplyExact(fire, yield[a]));
                for (int k = 0; k < sideIdx[a].length; k++) {
                    inv[sideIdx[a][k]] = Math.addExact(inv[sideIdx[a][k]], Math.multiplyExact(fire, sideAmt[a][k]));
                }
                if (retW[a] > 0) {
                    balW = Math.addExact(balW, Math.multiplyExact(fire, retW[a]));
                }
                progressed = true;
            }
        }
        return balW;
    }

    private static long maxFirable(int a, long[] rem, long[] inv, int[][] inIdx, long[][] inAmt) {
        long max = rem[a];
        if (max <= 0) return 0L;
        int[] depsA = inIdx[a];
        long[] amtsA = inAmt[a];
        for (int k = 0; k < depsA.length; k++) {
            long byInput = inv[depsA[k]] / amtsA[k];
            if (byInput < max) {
                max = byInput;
                if (max == 0) return 0L;
            }
        }
        return max;
    }

    private static boolean feedsRemainingReturner(int a, int[][] returnersAbove, long[] rem) {
        for (int r : returnersAbove[a]) {
            if (rem[r] > 0) return true;
        }
        return false;
    }

    private static StateKey snapshotState(int[] tracked, long[] inv, int chosen) {
        long[] snap = new long[tracked.length];
        for (int i = 0; i < tracked.length; i++) {
            snap[i] = inv[tracked[i]];
        }
        return new StateKey(chosen, snap);
    }

    private record StepRecord(long balBefore, long minBalDuring, long[] remSnapshot) {}

    private static final class StateKey {
        private final int chosen;
        private final long[] inv;
        private final int hash;

        private StateKey(int chosen, long[] inv) {
            this.chosen = chosen;
            this.inv = inv;
            this.hash = 31 * chosen + Arrays.hashCode(inv);
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof StateKey other && chosen == other.chosen && Arrays.equals(inv, other.inv));
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
