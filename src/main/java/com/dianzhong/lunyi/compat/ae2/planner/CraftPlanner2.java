package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.*;

/**
 * Two-phase arbitrary-precision planner for Lunyi crafting cores.
 *
 * <p>Phase 1 – Graph: {@link CraftGraph#build} selects validated patterns with unlimited graph size
 * by default, recognizing direct self-recursive amplifying recipes ({@code n A + X -> m A}, {@code m > n}),
 * multi-step amplifying cycles ({@code prod(out) > prod(in)}), and optional non-cyclic seed recipes.
 *
 * <p>Phase 2 – Quantities: walks condensed nodes in reverse-topological order using {@link BigInteger}
 * arithmetic (no {@code long} overflow, no arbitrary step limit) with full support for ME infinite cells
 * via {@link BigStockView}.
 */
public final class CraftPlanner2 {

    public static final int DEFAULT_NODE_LIMIT = CraftGraph.DEFAULT_NODE_LIMIT;
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);
    private static final int MAX_STATE_CACHE_GUARD = 1_000_000;

    @FunctionalInterface
    public interface StockView {
        /** Return how many of {@code key} are available in storage (simulate-extract). */
        long count(AEKey key);
    }

    /**
     * Extended stock view supporting exact {@link BigInteger} balances and truly infinite supply
     * (e.g. ExtendedAE ME infinite cells, AE2 creative cells, Void Phase O).
     */
    public interface BigStockView extends StockView {
        /**
         * Return exact available stock, or {@code null} if supply is infinite.
         */
        @Nullable BigInteger countBig(AEKey key);

        @Override
        default long count(AEKey key) {
            BigInteger big = countBig(key);
            if (big == null) return Long.MAX_VALUE;
            return CraftPlan.clampToLong(big);
        }
    }

    /**
     * Extended stock view supporting truly unbounded {@link HugeCount} balances and truly infinite supply
     * (e.g. Void Phase O, ExtendedAE ME infinite cells, AE2 creative cells, Galaxy Heart huge tier).
     */
    public interface HugeStockView extends BigStockView {
        /**
         * Return exact available stock, or {@code null} if supply is infinite.
         */
        @Nullable HugeCount countHuge(AEKey key);

        @Override
        default @Nullable BigInteger countBig(AEKey key) {
            HugeCount huge = countHuge(key);
            if (huge == null) return null;
            BigInteger expanded = huge.toBigIntegerOrNull(200_000);
            return expanded != null ? expanded : BigInteger.valueOf(Long.MAX_VALUE);
        }
    }

    private CraftPlanner2() {}

    // -----------------------------------------------------------------------

    public static CraftPlan plan(
            GenericStack target,
            long amount,
            StockView stock,
            PatternIndex index,
            Level level
    ) {
        return plan(target, amount, stock, index, level, DEFAULT_NODE_LIMIT);
    }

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
        return planBig(target, BigInteger.valueOf(amount), stock, index, level, nodeLimit);
    }

    public static CraftPlan planBig(
            GenericStack target,
            BigInteger amount,
            StockView stock,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        if (target == null || amount == null || amount.signum() <= 0) {
            return CraftPlan.failure(target, amount == null ? 0L : CraftPlan.clampToLong(amount),
                    List.of(), List.of());
        }

        long requestedLong = CraftPlan.clampToLong(amount);
        try {
            CraftGraph.BuildResult graph = CraftGraph.build(
                    target.what(), index, RecipeValidator.Check.OK, level, nodeLimit);
            return calculateQuantities(target, amount, requestedLong, new StockCache(stock), graph);
        } catch (CraftGraph.TooComplexException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage());
            return CraftPlan.failure(target, requestedLong, List.of(), List.of(err));
        } catch (ArithmeticException e) {
            var err = new CraftPlan.PlanError(target.what(), "quantity overflow");
            return CraftPlan.failure(target, requestedLong, List.of(), List.of(err));
        }
    }

    /**
     * 真正无上限的符号精确规划：全程采用 {@link HugeCount}，无视 {@code long}、{@code 1e10000}、
     * {@code 20,000} 位或 {@link BigInteger} 展开上限。
     */
    public static HugeCraftPlan planHuge(
            GenericStack target,
            HugeCount amount,
            StockView stock,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        if (target == null || amount == null || amount.signum() <= 0) {
            return HugeCraftPlan.failure(target, amount, List.of(), List.of(), false);
        }
        try {
            CraftGraph.BuildResult graph = CraftGraph.build(
                    target.what(), index, RecipeValidator.Check.OK, level, nodeLimit);
            return calculateHugeQuantities(target, amount, new HugeStockCache(stock), graph);
        } catch (CraftGraph.TooComplexException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage());
            return HugeCraftPlan.failure(target, amount, List.of(), List.of(err), false);
        } catch (ArithmeticException | IllegalArgumentException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage() == null ? "quantity overflow" : e.getMessage());
            return HugeCraftPlan.failure(target, amount, List.of(), List.of(err), false);
        }
    }

    // -----------------------------------------------------------------------

    private static final class StockCache {
        private final StockView delegate;
        private final @Nullable BigStockView bigDelegate;
        private final Map<AEKey, BigInteger> finiteCache = new HashMap<>();
        private final Set<AEKey> infiniteCache = new HashSet<>();

        StockCache(StockView delegate) {
            this.delegate = delegate;
            this.bigDelegate = delegate instanceof BigStockView b ? b : null;
        }

        private void resolve(AEKey key) {
            if (infiniteCache.contains(key) || finiteCache.containsKey(key)) return;
            if (bigDelegate != null) {
                BigInteger val = bigDelegate.countBig(key);
                if (val == null) {
                    infiniteCache.add(key);
                } else {
                    finiteCache.put(key, val.signum() > 0 ? val : BigInteger.ZERO);
                }
            } else {
                long val = delegate.count(key);
                finiteCache.put(key, val > 0L ? BigInteger.valueOf(val) : BigInteger.ZERO);
            }
        }

        boolean isInfinite(AEKey key) {
            resolve(key);
            return infiniteCache.contains(key);
        }

        BigInteger finite(AEKey key) {
            resolve(key);
            return finiteCache.getOrDefault(key, BigInteger.ZERO);
        }
    }

    // -----------------------------------------------------------------------

    private static CraftPlan calculateQuantities(
            GenericStack target,
            BigInteger amount,
            long requestedLong,
            StockCache stock,
            CraftGraph.BuildResult graph
    ) {
        List<CraftGraph.Node> nodes = graph.nodes();
        Map<AEKey, CraftGraph.CycleGroup> cycleByMember = graph.cycleByMember();
        int nodeCount = nodes.size();

        // Precompute index lookup and transitive input dependencies per node.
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
            if (n.seedRecipe() != null) {
                for (CraftGraph.InputEdge edge : n.seedRecipe().inputs()) {
                    d.add(edge.item());
                    Integer depIdx = indexByItem.get(edge.item());
                    if (depIdx != null) {
                        d.addAll(deps.get(depIdx));
                    }
                }
            }
            deps.add(d);
        }
        // Share transitive external dependencies across members of the same cycle group
        for (CraftGraph.CycleGroup cg : graph.cycles()) {
            Set<AEKey> union = new HashSet<>();
            for (AEKey m : cg.members()) {
                Integer idx = indexByItem.get(m);
                if (idx != null) union.addAll(deps.get(idx));
            }
            for (AEKey m : cg.members()) {
                Integer idx = indexByItem.get(m);
                if (idx != null) deps.get(idx).addAll(union);
            }
        }

        Map<AEKey, BigInteger> required = new LinkedHashMap<>();
        Map<AEKey, BigInteger> surplusPool = new LinkedHashMap<>();
        Map<AEKey, BigInteger> cyclicReturns = new LinkedHashMap<>();
        Map<AEKey, BigInteger> initialSupplied = new LinkedHashMap<>();

        Map<AEKey, BigInteger> craftCounts = new LinkedHashMap<>();
        Map<IPatternDetails, BigInteger> patternCrafts = new LinkedHashMap<>();
        Map<AEKey, BigInteger> baseNeeds = new LinkedHashMap<>();
        Map<AEKey, BigInteger> catalysts = new LinkedHashMap<>();
        Set<AEKey> infiniteNeeds = new LinkedHashSet<>();
        List<CraftPlan.Missing> missing = new ArrayList<>();
        List<CraftPlan.PlanError> errors = new ArrayList<>();
        List<CraftPlan.Step> steps = new ArrayList<>();
        Set<AEKey> handledCycleMembers = new HashSet<>();

        required.put(target.what(), amount);

        // Walk in REVERSE topological order: target first, deepest deps last
        for (int i = nodeCount - 1; i >= 0; i--) {
            CraftGraph.Node node = nodes.get(i);
            AEKey item = node.item();

            if (handledCycleMembers.contains(item)) {
                continue;
            }

            // Multi-step amplifying cycle: solve the whole cycle group when we reach its head (members[0]).
            CraftGraph.CycleGroup cg = cycleByMember.get(item);
            if (cg != null && item.equals(cg.members().get(0))) {
                solveAmplifyingCycle(
                        cg, target.what(), nodes, indexByItem, deps, stock,
                        required, surplusPool, cyclicReturns, initialSupplied,
                        craftCounts, patternCrafts, baseNeeds, catalysts,
                        infiniteNeeds, missing, steps
                );
                handledCycleMembers.addAll(cg.members());
                continue;
            }

            BigInteger grossDemand = required.getOrDefault(item, BigInteger.ZERO);
            BigInteger totalCyclicReturn = cyclicReturns.getOrDefault(item, BigInteger.ZERO);
            if (grossDemand.signum() <= 0) {
                if (totalCyclicReturn.signum() > 0) {
                    addTo(surplusPool, item, totalCyclicReturn);
                }
                continue;
            }

            BigInteger demand = grossDemand;
            BigInteger leftoverReturned = BigInteger.ZERO;
            if (totalCyclicReturn.signum() > 0) {
                demand = computeCyclicWorkingCapital(item, i, nodes, deps, craftCounts, initialSupplied);
                // Conservation of mass: ending surplus = initial seed supplied + returned - gross consumed.
                leftoverReturned = demand.add(totalCyclicReturn).subtract(grossDemand);
            }

            if (demand.signum() > 0) {
                // --- Consume surplus pool first ---
                BigInteger availSurplus = surplusPool.getOrDefault(item, BigInteger.ZERO);
                BigInteger fromSurplus = demand.min(availSurplus);
                if (fromSurplus.signum() > 0) {
                    surplusPool.put(item, availSurplus.subtract(fromSurplus));
                    demand = demand.subtract(fromSurplus);
                }

                // --- Then consume stock ---
                // A crafting order requests new output. Only ingredients can come from storage.
                BigInteger fromStock = BigInteger.ZERO;
                if (demand.signum() > 0 && !item.equals(target.what())) {
                    if (stock.isInfinite(item)) {
                        fromStock = demand;
                        demand = BigInteger.ZERO;
                        infiniteNeeds.add(item);
                        addTo(baseNeeds, item, fromStock);
                    } else {
                        BigInteger stockAvail = stock.finite(item);
                        fromStock = demand.min(stockAvail);
                        if (fromStock.signum() > 0) {
                            demand = demand.subtract(fromStock);
                            addTo(baseNeeds, item, fromStock);
                        }
                    }
                }

                BigInteger suppliedBeforeCraft = fromSurplus.add(fromStock);
                if (suppliedBeforeCraft.signum() > 0) {
                    initialSupplied.put(item, suppliedBeforeCraft);
                }

                if (demand.signum() <= 0) {
                    if (fromStock.signum() > 0) {
                        steps.add(new CraftPlan.Step(item, 0L, CraftPlan.clampToLong(fromStock),
                                node.pattern() == null ? "stock" : node.pattern().getClass().getSimpleName()));
                    }
                } else if (node.pattern() == null) {
                    // Base material – record as missing if not enough in stock
                    addTo(baseNeeds, item, demand);
                    BigInteger totalNeeded = demand.add(fromStock);
                    missing.add(new CraftPlan.Missing(item,
                            CraftPlan.clampToLong(totalNeeded), CraftPlan.clampToLong(fromStock)));
                    if (node.rejectReason() != null) {
                        errors.add(new CraftPlan.PlanError(item, node.rejectReason()));
                    }
                } else if (node.isSelfRecursive()) {
                    solveSelfRecursiveNode(
                            node, i, demand, fromSurplus, fromStock, deps.get(i), stock,
                            required, surplusPool, cyclicReturns, craftCounts, patternCrafts,
                            baseNeeds, catalysts, infiniteNeeds, missing, steps
                    );
                } else {
                    BigInteger perYield = BigInteger.valueOf(node.perCraftYield());
                    BigInteger craftCount = ceilDiv(demand, perYield);

                    addTo(craftCounts, item, craftCount);
                    addTo(patternCrafts, node.pattern(), craftCount);
                    node.retained().forEach((key, qty) ->
                            catalysts.merge(key, BigInteger.valueOf(qty), BigInteger::max));

                    BigInteger produced = craftCount.multiply(perYield);
                    BigInteger leftover = produced.subtract(demand);
                    if (leftover.signum() > 0) {
                        addTo(surplusPool, item, leftover);
                    }

                    for (CraftGraph.InputEdge edge : node.inputs()) {
                        BigInteger need = craftCount.multiply(BigInteger.valueOf(edge.amountPerCraft()));
                        addTo(required, edge.item(), need);
                    }

                    Set<AEKey> nodeDeps = deps.get(i);
                    for (Map.Entry<AEKey, Long> out : node.sideOutputs().entrySet()) {
                        BigInteger outAmt = BigInteger.valueOf(out.getValue()).multiply(craftCount);
                        if (nodeDeps.contains(out.getKey())) {
                            addTo(cyclicReturns, out.getKey(), outAmt);
                        } else {
                            addTo(surplusPool, out.getKey(), outAmt);
                        }
                    }

                    steps.add(new CraftPlan.Step(item, CraftPlan.clampToLong(craftCount),
                            CraftPlan.clampToLong(fromStock), node.pattern().getClass().getSimpleName()));
                }
            }

            // Deliver net cyclic remainders AFTER satisfying `demand`, so this node never self-consumes them.
            if (leftoverReturned.signum() > 0) {
                addTo(surplusPool, item, leftoverReturned);
            }
        }

        // One set of catalysts can be used for every run of the same job.
        catalysts.forEach((key, quantity) -> {
            BigInteger needed = addTo(baseNeeds, key, quantity);
            if (stock.isInfinite(key)) {
                infiniteNeeds.add(key);
            } else {
                BigInteger have = stock.finite(key);
                if (needed.compareTo(have) > 0) {
                    missing.add(new CraftPlan.Missing(key,
                            CraftPlan.clampToLong(needed), CraftPlan.clampToLong(have)));
                }
            }
            addTo(surplusPool, key, quantity);
        });

        boolean success = missing.isEmpty() && errors.isEmpty();
        Map<AEKey, BigInteger> bigDeliveries = Map.of();
        if (success) {
            surplusPool.values().removeIf(quantity -> quantity == null || quantity.signum() <= 0);
            addTo(surplusPool, target.what(), amount);
            bigDeliveries = Collections.unmodifiableMap(surplusPool);
        }

        Map<AEKey, BigInteger> unmodCrafts = Collections.unmodifiableMap(craftCounts);
        Map<AEKey, BigInteger> unmodBaseNeeds = Collections.unmodifiableMap(baseNeeds);
        return new CraftPlan(
                success,
                target,
                requestedLong,
                CraftPlan.clampMapToLong(unmodCrafts),
                CraftPlan.clampMapToLong(unmodBaseNeeds),
                CraftPlan.clampMapToLong(bigDeliveries),
                Collections.unmodifiableList(missing),
                Collections.unmodifiableList(errors),
                Collections.unmodifiableList(steps),
                unmodCrafts,
                unmodBaseNeeds,
                bigDeliveries,
                Collections.unmodifiableMap(patternCrafts),
                Collections.unmodifiableSet(infiniteNeeds),
                graph.hasCycleOrRecursion()
        );
    }

    // -----------------------------------------------------------------------
    // Direct self-recursive amplifying pattern solver: n A + X -> m A (m > n)
    // -----------------------------------------------------------------------

    private static void solveSelfRecursiveNode(
            CraftGraph.Node node,
            int nodeIdx,
            BigInteger demand,
            BigInteger fromSurplus,
            BigInteger fromStock,
            Set<AEKey> nodeDeps,
            StockCache stock,
            Map<AEKey, BigInteger> required,
            Map<AEKey, BigInteger> surplusPool,
            Map<AEKey, BigInteger> cyclicReturns,
            Map<AEKey, BigInteger> craftCounts,
            Map<IPatternDetails, BigInteger> patternCrafts,
            Map<AEKey, BigInteger> baseNeeds,
            Map<AEKey, BigInteger> catalysts,
            Set<AEKey> infiniteNeeds,
            List<CraftPlan.Missing> missing,
            List<CraftPlan.Step> steps
    ) {
        AEKey item = node.item();
        BigInteger inSelf = BigInteger.valueOf(node.selfInputPerCraft());
        BigInteger outSelf = BigInteger.valueOf(node.perCraftYield());
        BigInteger netYield = outSelf.subtract(inSelf);

        BigInteger inHand = fromSurplus.add(fromStock);
        BigInteger extraSeedNeeded = inSelf.subtract(inHand).max(BigInteger.ZERO);

        BigInteger borrowedSeed = BigInteger.ZERO;
        if (extraSeedNeeded.signum() > 0) {
            if (stock.isInfinite(item)) {
                borrowedSeed = extraSeedNeeded;
                infiniteNeeds.add(item);
                addTo(baseNeeds, item, borrowedSeed);
                extraSeedNeeded = BigInteger.ZERO;
            } else {
                BigInteger remainingStock = stock.finite(item).subtract(fromStock).max(BigInteger.ZERO);
                borrowedSeed = extraSeedNeeded.min(remainingStock);
                if (borrowedSeed.signum() > 0) {
                    addTo(baseNeeds, item, borrowedSeed);
                    extraSeedNeeded = extraSeedNeeded.subtract(borrowedSeed);
                }
            }
        }

        BigInteger seedProduced = BigInteger.ZERO;
        BigInteger seedCrafts = BigInteger.ZERO;
        if (extraSeedNeeded.signum() > 0 && node.seedRecipe() != null) {
            CraftGraph.SeedRecipe seed = node.seedRecipe();
            BigInteger seedYield = BigInteger.valueOf(seed.perCraftYield());
            seedCrafts = ceilDiv(extraSeedNeeded, seedYield);
            seedProduced = seedCrafts.multiply(seedYield);
            addTo(craftCounts, item, seedCrafts);
            addTo(patternCrafts, seed.pattern(), seedCrafts);
            seed.retained().forEach((k, q) -> catalysts.merge(k, BigInteger.valueOf(q), BigInteger::max));
            for (CraftGraph.InputEdge edge : seed.inputs()) {
                addTo(required, edge.item(), seedCrafts.multiply(BigInteger.valueOf(edge.amountPerCraft())));
            }
            for (Map.Entry<AEKey, Long> out : seed.sideOutputs().entrySet()) {
                BigInteger outAmt = BigInteger.valueOf(out.getValue()).multiply(seedCrafts);
                if (nodeDeps.contains(out.getKey())) {
                    addTo(cyclicReturns, out.getKey(), outAmt);
                } else {
                    addTo(surplusPool, out.getKey(), outAmt);
                }
            }
            extraSeedNeeded = BigInteger.ZERO;
        }

        if (extraSeedNeeded.signum() > 0) {
            BigInteger haveTotal = fromStock.add(borrowedSeed);
            BigInteger needTotal = haveTotal.add(extraSeedNeeded);
            missing.add(new CraftPlan.Missing(item,
                    CraftPlan.clampToLong(needTotal), CraftPlan.clampToLong(haveTotal)));
            return;
        }

        BigInteger demandAfterSeed = demand.subtract(seedProduced).max(BigInteger.ZERO);
        BigInteger craftCount = demandAfterSeed.signum() > 0 ? ceilDiv(demandAfterSeed, netYield) : BigInteger.ZERO;

        if (craftCount.signum() > 0) {
            addTo(craftCounts, item, craftCount);
            addTo(patternCrafts, node.pattern(), craftCount);
            node.retained().forEach((k, q) -> catalysts.merge(k, BigInteger.valueOf(q), BigInteger::max));

            for (CraftGraph.InputEdge edge : node.inputs()) {
                addTo(required, edge.item(), craftCount.multiply(BigInteger.valueOf(edge.amountPerCraft())));
            }
            for (Map.Entry<AEKey, Long> out : node.sideOutputs().entrySet()) {
                BigInteger outAmt = BigInteger.valueOf(out.getValue()).multiply(craftCount);
                if (nodeDeps.contains(out.getKey())) {
                    addTo(cyclicReturns, out.getKey(), outAmt);
                } else {
                    addTo(surplusPool, out.getKey(), outAmt);
                }
            }
        }

        // Conservation of mass:
        // ending leftover = seedProduced + craftCount * netYield + borrowedSeed - demand.
        // (fromSurplus + fromStock already offset grossDemand into `demand`.)
        BigInteger leftover = seedProduced.add(craftCount.multiply(netYield)).add(borrowedSeed).subtract(demand);
        if (leftover.signum() > 0) {
            addTo(surplusPool, item, leftover);
        }

        steps.add(new CraftPlan.Step(item,
                CraftPlan.clampToLong(craftCount.add(seedCrafts)),
                CraftPlan.clampToLong(fromStock.add(borrowedSeed)),
                node.pattern().getClass().getSimpleName()));
    }

    // -----------------------------------------------------------------------
    // Multi-step amplifying cycle solver: v_0 <- v_1 <- ... <- v_{k-1} <- v_0
    // -----------------------------------------------------------------------

    private static void solveAmplifyingCycle(
            CraftGraph.CycleGroup cg,
            AEKey targetKey,
            List<CraftGraph.Node> allNodes,
            Map<AEKey, Integer> indexByItem,
            List<Set<AEKey>> deps,
            StockCache stock,
            Map<AEKey, BigInteger> required,
            Map<AEKey, BigInteger> surplusPool,
            Map<AEKey, BigInteger> cyclicReturns,
            Map<AEKey, BigInteger> initialSupplied,
            Map<AEKey, BigInteger> craftCounts,
            Map<IPatternDetails, BigInteger> patternCrafts,
            Map<AEKey, BigInteger> baseNeeds,
            Map<AEKey, BigInteger> catalysts,
            Set<AEKey> infiniteNeeds,
            List<CraftPlan.Missing> missing,
            List<CraftPlan.Step> steps
    ) {
        List<AEKey> members = cg.members();
        int k = members.size();
        CraftGraph.Node[] cNodes = new CraftGraph.Node[k];
        int[] cNodeIdx = new int[k];
        BigInteger[] in = new BigInteger[k];
        BigInteger[] out = new BigInteger[k];
        BigInteger[] grossD = new BigInteger[k];
        BigInteger[] fromSurplus = new BigInteger[k];
        BigInteger[] fromStock = new BigInteger[k];
        BigInteger[] remD = new BigInteger[k];
        boolean anyDemand = false;

        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            int idx = indexByItem.get(m);
            cNodeIdx[j] = idx;
            cNodes[j] = allNodes.get(idx);
            in[j] = BigInteger.valueOf(cg.cycleIn()[j]);
            out[j] = BigInteger.valueOf(cg.cycleOut()[j]);

            BigInteger d = required.getOrDefault(m, BigInteger.ZERO);
            BigInteger cycRet = cyclicReturns.getOrDefault(m, BigInteger.ZERO);
            if (cycRet.signum() > 0) {
                addTo(surplusPool, m, cycRet);
            }
            grossD[j] = d;
            fromSurplus[j] = BigInteger.ZERO;
            fromStock[j] = BigInteger.ZERO;

            if (d.signum() > 0) {
                BigInteger availSurplus = surplusPool.getOrDefault(m, BigInteger.ZERO);
                BigInteger fs = d.min(availSurplus);
                if (fs.signum() > 0) {
                    surplusPool.put(m, availSurplus.subtract(fs));
                    fromSurplus[j] = fs;
                    d = d.subtract(fs);
                }
                if (d.signum() > 0 && !m.equals(targetKey)) {
                    if (stock.isInfinite(m)) {
                        fromStock[j] = d;
                        d = BigInteger.ZERO;
                        infiniteNeeds.add(m);
                        addTo(baseNeeds, m, fromStock[j]);
                    } else {
                        BigInteger st = stock.finite(m);
                        BigInteger taken = d.min(st);
                        if (taken.signum() > 0) {
                            fromStock[j] = taken;
                            d = d.subtract(taken);
                            addTo(baseNeeds, m, taken);
                        }
                    }
                }
                BigInteger init = fromSurplus[j].add(fromStock[j]);
                if (init.signum() > 0) {
                    initialSupplied.put(m, init);
                }
            }
            remD[j] = d;
            if (d.signum() > 0) anyDemand = true;
        }

        if (!anyDemand) {
            for (int j = 0; j < k; j++) {
                if (fromStock[j].signum() > 0) {
                    steps.add(new CraftPlan.Step(members.get(j), 0L, CraftPlan.clampToLong(fromStock[j]),
                            cNodes[j].pattern().getClass().getSimpleName()));
                }
            }
            return;
        }

        // Compute minimal balanced macro-round u[0..k-1] with exact balance on v_1..v_{k-1}
        // and strictly positive net gain net0 = u[0]*out[0] - u[k-1]*in[k-1] > 0.
        BigInteger[] u = new BigInteger[k];
        u[0] = BigInteger.ONE;
        for (int j = 0; j < k - 1; j++) {
            BigInteger needNext = u[j].multiply(in[j]);
            BigInteger gcd = needNext.gcd(out[j + 1]);
            BigInteger scale = out[j + 1].divide(gcd);
            if (!scale.equals(BigInteger.ONE)) {
                for (int p = 0; p <= j; p++) {
                    u[p] = u[p].multiply(scale);
                }
                needNext = u[j].multiply(in[j]);
            }
            u[j + 1] = needNext.divide(out[j + 1]);
        }
        BigInteger net0 = u[0].multiply(out[0]).subtract(u[k - 1].multiply(in[k - 1]));

        // Compute exact minimum craft counts c[0..k-1] satisfying net[j] >= remD[j] for all j.
        BigInteger[] c = new BigInteger[k];
        c[0] = remD[0].signum() > 0 ? ceilDiv(remD[0], out[0]) : BigInteger.ZERO;
        for (int j = 1; j < k; j++) {
            BigInteger needJ = remD[j].add(c[j - 1].multiply(in[j - 1]));
            c[j] = needJ.signum() > 0 ? ceilDiv(needJ, out[j]) : BigInteger.ZERO;
        }
        BigInteger deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
        if (deficit.signum() > 0) {
            BigInteger twoNet0 = net0.shiftLeft(1);
            if (deficit.compareTo(twoNet0) > 0) {
                BigInteger fastRounds = deficit.divide(net0).subtract(BigInteger.ONE);
                for (int j = 0; j < k; j++) {
                    c[j] = c[j].add(fastRounds.multiply(u[j]));
                }
                deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
            }
            while (deficit.signum() > 0) {
                BigInteger add0 = ceilDiv(deficit, out[0]);
                c[0] = c[0].add(add0);
                for (int j = 1; j < k; j++) {
                    BigInteger needJ = remD[j].add(c[j - 1].multiply(in[j - 1]));
                    c[j] = needJ.signum() > 0 ? ceilDiv(needJ, out[j]) : BigInteger.ZERO;
                }
                deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
            }
        }

        // Simulate execution to compute minimal borrowed working-capital seed (and/or seed recipe crafts).
        BigInteger[] inv = new BigInteger[k];
        BigInteger[] remC = new BigInteger[k];
        BigInteger[] borrowed = new BigInteger[k];
        BigInteger[] seedCrafts = new BigInteger[k];
        BigInteger[] extraStock = new BigInteger[k];
        boolean[] infiniteMember = new boolean[k];
        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            inv[j] = fromSurplus[j].add(fromStock[j]);
            remC[j] = c[j];
            borrowed[j] = BigInteger.ZERO;
            seedCrafts[j] = BigInteger.ZERO;
            infiniteMember[j] = stock.isInfinite(m);
            extraStock[j] = infiniteMember[j]
                    ? null
                    : stock.finite(m).subtract(fromStock[j]).max(BigInteger.ZERO);
        }

        BigInteger macroSeed0 = u[k - 1].multiply(in[k - 1]);

        while (true) {
            // Drain all ready crafts in round-robin; O(log N) due to geometric growth + O(1) macro jump.
            boolean progressed = true;
            while (progressed) {
                progressed = false;
                // O(1) macro-round fast-forward once inv[0] can fire a full amplifying macro-round!
                if (inv[0].compareTo(macroSeed0) >= 0) {
                    BigInteger batch = null;
                    for (int j = 0; j < k; j++) {
                        BigInteger byJ = remC[j].divide(u[j]);
                        batch = batch == null ? byJ : batch.min(byJ);
                    }
                    if (batch != null && batch.signum() > 0) {
                        for (int j = 0; j < k; j++) {
                            remC[j] = remC[j].subtract(batch.multiply(u[j]));
                        }
                        inv[0] = inv[0].add(batch.multiply(net0));
                        progressed = true;
                    }
                }
                for (int j = k - 1; j >= 0; j--) {
                    if (remC[j].signum() <= 0) continue;
                    int nextIdx = (j + 1) % k;
                    BigInteger firable = remC[j].min(inv[nextIdx].divide(in[j]));
                    if (firable.signum() > 0) {
                        remC[j] = remC[j].subtract(firable);
                        inv[nextIdx] = inv[nextIdx].subtract(firable.multiply(in[j]));
                        inv[j] = inv[j].add(firable.multiply(out[j]));
                        progressed = true;
                    }
                }
            }

            boolean allDone = true;
            for (int j = 0; j < k; j++) {
                if (remC[j].signum() > 0) {
                    allDone = false;
                    break;
                }
            }
            if (allDone) break;

            // Stalled: choose best member s = (j+1)%k needed to unblock an active craft j.
            int fullStockChoice = -1;
            BigInteger fullStockNeed = null;
            int partialStockChoice = -1;
            BigInteger partialStockNeed = null;
            int seedRecipeChoice = -1;
            BigInteger seedRecipeNeed = null;
            int fallbackMissingChoice = -1;
            BigInteger fallbackMissingNeed = null;

            for (int j = 0; j < k; j++) {
                if (remC[j].signum() <= 0) continue;
                int s = (j + 1) % k;
                BigInteger need = in[j].subtract(inv[s]);
                if (need.signum() <= 0) continue;

                if (fallbackMissingChoice < 0 || s == 0) {
                    fallbackMissingChoice = s;
                    fallbackMissingNeed = need;
                }
                if (infiniteMember[s] || extraStock[s].compareTo(need) >= 0) {
                    if (fullStockChoice < 0 || s == 0 || need.compareTo(fullStockNeed) < 0) {
                        fullStockChoice = s;
                        fullStockNeed = need;
                    }
                } else if (extraStock[s].signum() > 0) {
                    if (partialStockChoice < 0 || s == 0) {
                        partialStockChoice = s;
                        partialStockNeed = need;
                    }
                }
                if (cNodes[s].seedRecipe() != null) {
                    if (seedRecipeChoice < 0 || s == 0 || need.compareTo(seedRecipeNeed) < 0) {
                        seedRecipeChoice = s;
                        seedRecipeNeed = need;
                    }
                }
            }

            if (fullStockChoice >= 0) {
                int s = fullStockChoice;
                borrowed[s] = borrowed[s].add(fullStockNeed);
                if (infiniteMember[s]) {
                    infiniteNeeds.add(members.get(s));
                } else {
                    extraStock[s] = extraStock[s].subtract(fullStockNeed);
                }
                inv[s] = inv[s].add(fullStockNeed);
            } else if (partialStockChoice >= 0) {
                int s = partialStockChoice;
                BigInteger take = extraStock[s].min(partialStockNeed);
                borrowed[s] = borrowed[s].add(take);
                extraStock[s] = extraStock[s].subtract(take);
                inv[s] = inv[s].add(take);
            } else if (seedRecipeChoice >= 0) {
                int s = seedRecipeChoice;
                CraftGraph.SeedRecipe seed = cNodes[s].seedRecipe();
                BigInteger seedYield = BigInteger.valueOf(seed.perCraftYield());
                BigInteger sc = ceilDiv(seedRecipeNeed, seedYield);
                seedCrafts[s] = seedCrafts[s].add(sc);
                inv[s] = inv[s].add(sc.multiply(seedYield));
            } else {
                int s = fallbackMissingChoice >= 0 ? fallbackMissingChoice : 0;
                BigInteger shortBy = fallbackMissingNeed != null ? fallbackMissingNeed : in[k - 1];
                BigInteger have = fromStock[s].add(borrowed[s]);
                BigInteger need = have.add(shortBy);
                missing.add(new CraftPlan.Missing(members.get(s),
                        CraftPlan.clampToLong(need), CraftPlan.clampToLong(have)));
                return;
            }
        }

        // Commit borrowed seeds, seed-recipe crafts, cycle crafts, external inputs, side outputs, and surplus.
        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            CraftGraph.Node n = cNodes[j];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[j]);

            if (borrowed[j].signum() > 0) {
                addTo(baseNeeds, m, borrowed[j]);
            }
            if (seedCrafts[j].signum() > 0 && n.seedRecipe() != null) {
                CraftGraph.SeedRecipe seed = n.seedRecipe();
                addTo(craftCounts, m, seedCrafts[j]);
                addTo(patternCrafts, seed.pattern(), seedCrafts[j]);
                seed.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));
                for (CraftGraph.InputEdge edge : seed.inputs()) {
                    addTo(required, edge.item(), seedCrafts[j].multiply(BigInteger.valueOf(edge.amountPerCraft())));
                }
                for (Map.Entry<AEKey, Long> outE : seed.sideOutputs().entrySet()) {
                    BigInteger outAmt = BigInteger.valueOf(outE.getValue()).multiply(seedCrafts[j]);
                    if (nodeDeps.contains(outE.getKey())) {
                        addTo(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addTo(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }
            if (c[j].signum() > 0) {
                addTo(craftCounts, m, c[j]);
                addTo(patternCrafts, n.pattern(), c[j]);
                n.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));

                AEKey nextCycleItem = members.get((j + 1) % k);
                for (CraftGraph.InputEdge edge : n.inputs()) {
                    if (edge.item().equals(nextCycleItem)) continue; // internal cycle edge already balanced
                    addTo(required, edge.item(), c[j].multiply(BigInteger.valueOf(edge.amountPerCraft())));
                }
                for (Map.Entry<AEKey, Long> outE : n.sideOutputs().entrySet()) {
                    BigInteger outAmt = BigInteger.valueOf(outE.getValue()).multiply(c[j]);
                    if (nodeDeps.contains(outE.getKey())) {
                        addTo(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addTo(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }

            BigInteger endingSurplus = inv[j].subtract(grossD[j]);
            if (endingSurplus.signum() > 0) {
                addTo(surplusPool, m, endingSurplus);
            }

            BigInteger totalCraftsJ = c[j].add(seedCrafts[j]);
            BigInteger totalStockJ = fromStock[j].add(borrowed[j]);
            if (totalCraftsJ.signum() > 0 || totalStockJ.signum() > 0) {
                steps.add(new CraftPlan.Step(m, CraftPlan.clampToLong(totalCraftsJ),
                        CraftPlan.clampToLong(totalStockJ), n.pattern().getClass().getSimpleName()));
            }
        }
    }

    // -----------------------------------------------------------------------
    // Catalyst / container-remainder / byproduct recycling working capital (BigInteger, unlimited steps)
    // -----------------------------------------------------------------------

    private static BigInteger computeCyclicWorkingCapital(
            AEKey targetW,
            int wIdx,
            List<CraftGraph.Node> nodes,
            List<Set<AEKey>> deps,
            Map<AEKey, BigInteger> craftCounts,
            Map<AEKey, BigInteger> initialSupplied
    ) {
        List<CraftGraph.Node> sub = new ArrayList<>();
        List<Set<AEKey>> subDeps = new ArrayList<>();
        for (int j = wIdx + 1; j < nodes.size(); j++) {
            CraftGraph.Node n = nodes.get(j);
            if (craftCounts.getOrDefault(n.item(), BigInteger.ZERO).signum() > 0
                    && deps.get(j).contains(targetW)) {
                sub.add(n);
                subDeps.add(deps.get(j));
            }
        }
        int m = sub.size();
        if (m == 0) return BigInteger.ZERO;

        Map<AEKey, Integer> subIdx = new HashMap<>(m * 2);
        for (int a = 0; a < m; a++) {
            subIdx.put(sub.get(a).item(), a);
        }

        BigInteger[] rem = new BigInteger[m];
        BigInteger[] inv = new BigInteger[m];
        BigInteger[] yield = new BigInteger[m];
        BigInteger[] needW = new BigInteger[m];
        BigInteger[] retW = new BigInteger[m];
        int[][] inIdx = new int[m][];
        BigInteger[][] inAmt = new BigInteger[m][];
        int[][] sideIdx = new int[m][];
        BigInteger[][] sideAmt = new BigInteger[m][];
        boolean[] isConsumedInSub = new boolean[m];

        for (int a = 0; a < m; a++) {
            CraftGraph.Node n = sub.get(a);
            rem[a] = craftCounts.get(n.item());
            inv[a] = initialSupplied.getOrDefault(n.item(), BigInteger.ZERO);
            yield[a] = BigInteger.valueOf(n.perCraftYield());
            needW[a] = BigInteger.ZERO;
            retW[a] = BigInteger.valueOf(n.sideOutputs().getOrDefault(targetW, 0L));

            List<Integer> depIndices = new ArrayList<>();
            List<BigInteger> depAmounts = new ArrayList<>();
            for (CraftGraph.InputEdge edge : n.inputs()) {
                if (edge.item().equals(targetW)) {
                    needW[a] = needW[a].add(BigInteger.valueOf(edge.amountPerCraft()));
                } else {
                    Integer idx = subIdx.get(edge.item());
                    if (idx != null) {
                        depIndices.add(idx);
                        depAmounts.add(BigInteger.valueOf(edge.amountPerCraft()));
                        isConsumedInSub[idx] = true;
                    }
                }
            }
            inIdx[a] = depIndices.stream().mapToInt(Integer::intValue).toArray();
            inAmt[a] = depAmounts.toArray(BigInteger[]::new);

            List<Integer> cycSideIndices = new ArrayList<>();
            List<BigInteger> cycSideAmounts = new ArrayList<>();
            Set<AEKey> nodeDeps = subDeps.get(a);
            for (Map.Entry<AEKey, Long> out : n.sideOutputs().entrySet()) {
                if (out.getKey().equals(targetW)) continue;
                Integer idx = subIdx.get(out.getKey());
                if (idx != null && nodeDeps.contains(out.getKey())) {
                    cycSideIndices.add(idx);
                    cycSideAmounts.add(BigInteger.valueOf(out.getValue()));
                }
            }
            sideIdx[a] = cycSideIndices.stream().mapToInt(Integer::intValue).toArray();
            sideAmt[a] = cycSideAmounts.toArray(BigInteger[]::new);
        }

        int[][] returnersAbove = new int[m][];
        for (int a = 0; a < m; a++) {
            AEKey itemA = sub.get(a).item();
            List<Integer> above = new ArrayList<>();
            for (int r = a + 1; r < m; r++) {
                if (retW[r].signum() > 0 && subDeps.get(r).contains(itemA)) {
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

        BigInteger balW = BigInteger.ZERO;
        BigInteger minBalW = BigInteger.ZERO;

        balW = drainNonConsuming(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

        Map<StateKey, Integer> seen = new HashMap<>();
        List<StepRecord> history = new ArrayList<>();

        while (true) {
            int chosen = -1;
            for (int a = m - 1; a >= 0; a--) {
                if (needW[a].signum() > 0 && retW[a].signum() > 0
                        && maxFirable(a, rem, inv, inIdx, inAmt).signum() > 0) {
                    chosen = a;
                    break;
                }
            }
            if (chosen < 0) {
                for (int a = m - 1; a >= 0; a--) {
                    if (needW[a].signum() > 0 && feedsRemainingReturner(a, returnersAbove, rem)
                            && maxFirable(a, rem, inv, inIdx, inAmt).signum() > 0) {
                        chosen = a;
                        break;
                    }
                }
            }
            if (chosen < 0) {
                for (int a = 0; a < m; a++) {
                    if (rem[a].signum() > 0 && needW[a].signum() > 0) {
                        balW = balW.subtract(rem[a].multiply(needW[a]));
                        minBalW = minBalW.min(balW);
                        rem[a] = BigInteger.ZERO;
                    }
                }
                break;
            }

            StateKey stateKey = snapshotState(tracked, inv, chosen);
            Integer prevIdx = seen.get(stateKey);
            if (prevIdx != null) {
                StepRecord prev = history.get(prevIdx);
                BigInteger jumpPeriods = null;
                BigInteger[] periodCrafts = new BigInteger[m];
                for (int a = 0; a < m; a++) {
                    BigInteger used = prev.remSnapshot[a].subtract(rem[a]);
                    periodCrafts[a] = used;
                    if (used.signum() > 0) {
                        BigInteger safePeriods = rem[a].signum() > 0
                                ? rem[a].subtract(BigInteger.ONE).divide(used)
                                : BigInteger.ZERO;
                        jumpPeriods = jumpPeriods == null ? safePeriods : jumpPeriods.min(safePeriods);
                    }
                }
                if (jumpPeriods != null && jumpPeriods.signum() > 0) {
                    BigInteger periodMinBal = prev.balBefore;
                    for (int h = prevIdx; h < history.size(); h++) {
                        periodMinBal = periodMinBal.min(history.get(h).minBalDuring);
                    }
                    BigInteger periodDip = periodMinBal.subtract(prev.balBefore);
                    BigInteger deltaW = balW.subtract(prev.balBefore);
                    BigInteger worst = deltaW.signum() >= 0
                            ? balW.add(periodDip)
                            : balW.add(jumpPeriods.subtract(BigInteger.ONE).multiply(deltaW)).add(periodDip);
                    minBalW = minBalW.min(worst);
                    balW = balW.add(jumpPeriods.multiply(deltaW));
                    for (int a = 0; a < m; a++) {
                        if (periodCrafts[a].signum() > 0) {
                            rem[a] = rem[a].subtract(jumpPeriods.multiply(periodCrafts[a]));
                        }
                    }
                    seen.clear();
                    history.clear();
                    continue;
                }
            }

            if (history.size() >= MAX_STATE_CACHE_GUARD) {
                seen.clear();
                history.clear();
            }

            BigInteger balBefore = balW;
            BigInteger[] remBefore = rem.clone();

            BigInteger fire = retW[chosen].compareTo(needW[chosen]) >= 0
                    ? maxFirable(chosen, rem, inv, inIdx, inAmt)
                    : BigInteger.ONE;
            rem[chosen] = rem[chosen].subtract(fire);
            for (int k = 0; k < inIdx[chosen].length; k++) {
                inv[inIdx[chosen][k]] = inv[inIdx[chosen][k]].subtract(fire.multiply(inAmt[chosen][k]));
            }
            BigInteger stepDip = balW.subtract(needW[chosen]);
            minBalW = minBalW.min(stepDip);
            BigInteger netPerCraft = retW[chosen].subtract(needW[chosen]);
            balW = balW.add(fire.multiply(netPerCraft));
            inv[chosen] = inv[chosen].add(fire.multiply(yield[chosen]));
            for (int k = 0; k < sideIdx[chosen].length; k++) {
                inv[sideIdx[chosen][k]] = inv[sideIdx[chosen][k]].add(fire.multiply(sideAmt[chosen][k]));
            }

            balW = drainNonConsuming(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

            seen.put(stateKey, history.size());
            history.add(new StepRecord(balBefore, stepDip, remBefore));
        }

        return minBalW.negate();
    }

    private static BigInteger drainNonConsuming(
            BigInteger balW,
            int m,
            BigInteger[] rem,
            BigInteger[] inv,
            BigInteger[] yield,
            BigInteger[] needW,
            BigInteger[] retW,
            int[][] inIdx,
            BigInteger[][] inAmt,
            int[][] sideIdx,
            BigInteger[][] sideAmt
    ) {
        boolean progressed = true;
        while (progressed) {
            progressed = false;
            for (int a = 0; a < m; a++) {
                if (needW[a].signum() != 0 || rem[a].signum() <= 0) continue;
                BigInteger fire = maxFirable(a, rem, inv, inIdx, inAmt);
                if (fire.signum() <= 0) continue;
                rem[a] = rem[a].subtract(fire);
                for (int k = 0; k < inIdx[a].length; k++) {
                    inv[inIdx[a][k]] = inv[inIdx[a][k]].subtract(fire.multiply(inAmt[a][k]));
                }
                inv[a] = inv[a].add(fire.multiply(yield[a]));
                for (int k = 0; k < sideIdx[a].length; k++) {
                    inv[sideIdx[a][k]] = inv[sideIdx[a][k]].add(fire.multiply(sideAmt[a][k]));
                }
                if (retW[a].signum() > 0) {
                    balW = balW.add(fire.multiply(retW[a]));
                }
                progressed = true;
            }
        }
        return balW;
    }

    private static BigInteger maxFirable(int a, BigInteger[] rem, BigInteger[] inv,
                                         int[][] inIdx, BigInteger[][] inAmt) {
        BigInteger max = rem[a];
        if (max.signum() <= 0) return BigInteger.ZERO;
        int[] depsA = inIdx[a];
        BigInteger[] amtsA = inAmt[a];
        for (int k = 0; k < depsA.length; k++) {
            BigInteger byInput = inv[depsA[k]].divide(amtsA[k]);
            if (byInput.compareTo(max) < 0) {
                max = byInput;
                if (max.signum() == 0) return BigInteger.ZERO;
            }
        }
        return max;
    }

    private static boolean feedsRemainingReturner(int a, int[][] returnersAbove, BigInteger[] rem) {
        for (int r : returnersAbove[a]) {
            if (rem[r].signum() > 0) return true;
        }
        return false;
    }

    private static StateKey snapshotState(int[] tracked, BigInteger[] inv, int chosen) {
        BigInteger[] snap = new BigInteger[tracked.length];
        for (int i = 0; i < tracked.length; i++) {
            snap[i] = inv[tracked[i]];
        }
        return new StateKey(chosen, snap);
    }

    private record StepRecord(BigInteger balBefore, BigInteger minBalDuring, BigInteger[] remSnapshot) {}

    private static final class StateKey {
        private final int chosen;
        private final BigInteger[] inv;
        private final int hash;

        private StateKey(int chosen, BigInteger[] inv) {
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

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static <K> BigInteger addTo(Map<K, BigInteger> map, K key, BigInteger delta) {
        return map.merge(key, delta, BigInteger::add);
    }

    private static <K> HugeCount addToHuge(Map<K, HugeCount> map, K key, HugeCount delta) {
        return map.merge(key, delta, HugeCount::add);
    }

    static BigInteger ceilDiv(BigInteger numerator, BigInteger denominator) {
        if (numerator.signum() <= 0) return BigInteger.ZERO;
        BigInteger[] qr = numerator.divideAndRemainder(denominator);
        return qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
    }

    // -----------------------------------------------------------------------
    // Unbounded symbolic HugeCount planner (shares CraftGraph with planBig)
    // -----------------------------------------------------------------------

    private static final class HugeStockCache {
        private final StockView delegate;
        private final @Nullable BigStockView bigDelegate;
        private final @Nullable HugeStockView hugeDelegate;
        private final Map<AEKey, HugeCount> finiteCache = new HashMap<>();
        private final Set<AEKey> infiniteCache = new HashSet<>();

        HugeStockCache(StockView delegate) {
            this.delegate = delegate;
            this.hugeDelegate = delegate instanceof HugeStockView h ? h : null;
            this.bigDelegate = delegate instanceof BigStockView b ? b : null;
        }

        private void resolve(AEKey key) {
            if (infiniteCache.contains(key) || finiteCache.containsKey(key)) return;
            if (hugeDelegate != null) {
                HugeCount val = hugeDelegate.countHuge(key);
                if (val == null) {
                    infiniteCache.add(key);
                } else {
                    finiteCache.put(key, val.signum() > 0 ? val : HugeCount.ZERO);
                }
            } else if (bigDelegate != null) {
                BigInteger val = bigDelegate.countBig(key);
                if (val == null) {
                    infiniteCache.add(key);
                } else {
                    finiteCache.put(key, val.signum() > 0 ? HugeCount.of(val) : HugeCount.ZERO);
                }
            } else {
                long val = delegate.count(key);
                finiteCache.put(key, val > 0L ? HugeCount.of(val) : HugeCount.ZERO);
            }
        }

        boolean isInfinite(AEKey key) {
            resolve(key);
            return infiniteCache.contains(key);
        }

        HugeCount finite(AEKey key) {
            resolve(key);
            return finiteCache.getOrDefault(key, HugeCount.ZERO);
        }
    }

    private static HugeCraftPlan calculateHugeQuantities(
            GenericStack target,
            HugeCount amount,
            HugeStockCache stock,
            CraftGraph.BuildResult graph
    ) {
        List<CraftGraph.Node> nodes = graph.nodes();
        Map<AEKey, CraftGraph.CycleGroup> cycleByMember = graph.cycleByMember();
        int nodeCount = nodes.size();

        Map<AEKey, Integer> indexByItem = new HashMap<>(nodeCount * 2);
        List<Set<AEKey>> deps = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) {
            CraftGraph.Node n = nodes.get(i);
            indexByItem.put(n.item(), i);
            Set<AEKey> d = new HashSet<>();
            for (CraftGraph.InputEdge edge : n.inputs()) {
                d.add(edge.item());
                Integer depIdx = indexByItem.get(edge.item());
                if (depIdx != null) d.addAll(deps.get(depIdx));
            }
            if (n.seedRecipe() != null) {
                for (CraftGraph.InputEdge edge : n.seedRecipe().inputs()) {
                    d.add(edge.item());
                    Integer depIdx = indexByItem.get(edge.item());
                    if (depIdx != null) d.addAll(deps.get(depIdx));
                }
            }
            deps.add(d);
        }
        for (CraftGraph.CycleGroup cg : graph.cycles()) {
            Set<AEKey> union = new HashSet<>();
            for (AEKey m : cg.members()) {
                Integer idx = indexByItem.get(m);
                if (idx != null) union.addAll(deps.get(idx));
            }
            for (AEKey m : cg.members()) {
                Integer idx = indexByItem.get(m);
                if (idx != null) deps.get(idx).addAll(union);
            }
        }

        Map<AEKey, HugeCount> required = new LinkedHashMap<>();
        Map<AEKey, HugeCount> surplusPool = new LinkedHashMap<>();
        Map<AEKey, HugeCount> cyclicReturns = new LinkedHashMap<>();
        Map<AEKey, HugeCount> initialSupplied = new LinkedHashMap<>();

        Map<AEKey, HugeCount> craftCounts = new LinkedHashMap<>();
        Map<IPatternDetails, HugeCount> patternCrafts = new LinkedHashMap<>();
        Map<AEKey, HugeCount> baseNeeds = new LinkedHashMap<>();
        Map<AEKey, BigInteger> catalysts = new LinkedHashMap<>();
        Set<AEKey> infiniteNeeds = new LinkedHashSet<>();
        List<HugeCraftPlan.Missing> missing = new ArrayList<>();
        List<CraftPlan.PlanError> errors = new ArrayList<>();
        Set<AEKey> handledCycleMembers = new HashSet<>();

        required.put(target.what(), amount);

        for (int i = nodeCount - 1; i >= 0; i--) {
            CraftGraph.Node node = nodes.get(i);
            AEKey item = node.item();

            if (handledCycleMembers.contains(item)) {
                continue;
            }

            CraftGraph.CycleGroup cg = cycleByMember.get(item);
            if (cg != null && item.equals(cg.members().get(0))) {
                solveAmplifyingCycleHuge(
                        cg, target.what(), nodes, indexByItem, deps, stock,
                        required, surplusPool, cyclicReturns, initialSupplied,
                        craftCounts, patternCrafts, baseNeeds, catalysts,
                        infiniteNeeds, missing
                );
                handledCycleMembers.addAll(cg.members());
                continue;
            }

            HugeCount grossDemand = required.getOrDefault(item, HugeCount.ZERO);
            HugeCount totalCyclicReturn = cyclicReturns.getOrDefault(item, HugeCount.ZERO);
            if (grossDemand.signum() <= 0) {
                if (totalCyclicReturn.signum() > 0) {
                    addToHuge(surplusPool, item, totalCyclicReturn);
                }
                continue;
            }

            HugeCount demand = grossDemand;
            HugeCount leftoverReturned = HugeCount.ZERO;
            if (totalCyclicReturn.signum() > 0) {
                demand = computeCyclicWorkingCapitalHuge(item, i, nodes, deps, craftCounts, initialSupplied);
                leftoverReturned = demand.add(totalCyclicReturn).subtract(grossDemand);
            }

            if (demand.signum() > 0) {
                HugeCount availSurplus = surplusPool.getOrDefault(item, HugeCount.ZERO);
                HugeCount fromSurplus = demand.min(availSurplus);
                if (fromSurplus.signum() > 0) {
                    surplusPool.put(item, availSurplus.subtract(fromSurplus));
                    demand = demand.subtract(fromSurplus);
                }

                HugeCount fromStock = HugeCount.ZERO;
                if (demand.signum() > 0 && !item.equals(target.what())) {
                    if (stock.isInfinite(item)) {
                        fromStock = demand;
                        demand = HugeCount.ZERO;
                        infiniteNeeds.add(item);
                        addToHuge(baseNeeds, item, fromStock);
                    } else {
                        HugeCount stockAvail = stock.finite(item);
                        fromStock = demand.min(stockAvail);
                        if (fromStock.signum() > 0) {
                            demand = demand.subtract(fromStock);
                            addToHuge(baseNeeds, item, fromStock);
                        }
                    }
                }

                HugeCount suppliedBeforeCraft = fromSurplus.add(fromStock);
                if (suppliedBeforeCraft.signum() > 0) {
                    initialSupplied.put(item, suppliedBeforeCraft);
                }

                if (demand.signum() <= 0) {
                    // fully covered by surplus / stock
                } else if (node.pattern() == null) {
                    addToHuge(baseNeeds, item, demand);
                    missing.add(new HugeCraftPlan.Missing(item, demand.add(fromStock), fromStock));
                    if (node.rejectReason() != null) {
                        errors.add(new CraftPlan.PlanError(item, node.rejectReason()));
                    }
                } else if (node.isSelfRecursive()) {
                    solveSelfRecursiveNodeHuge(
                            node, demand, fromSurplus, fromStock, deps.get(i), stock,
                            required, surplusPool, cyclicReturns, craftCounts, patternCrafts,
                            baseNeeds, catalysts, infiniteNeeds, missing
                    );
                } else {
                    long perYield = node.perCraftYield();
                    HugeCount craftCount = demand.divideCeiling(perYield);

                    addToHuge(craftCounts, item, craftCount);
                    addToHuge(patternCrafts, node.pattern(), craftCount);
                    node.retained().forEach((key, qty) ->
                            catalysts.merge(key, BigInteger.valueOf(qty), BigInteger::max));

                    HugeCount produced = craftCount.multiply(perYield);
                    HugeCount leftover = produced.subtract(demand);
                    if (leftover.signum() > 0) {
                        addToHuge(surplusPool, item, leftover);
                    }

                    for (CraftGraph.InputEdge edge : node.inputs()) {
                        addToHuge(required, edge.item(), craftCount.multiply(edge.amountPerCraft()));
                    }

                    Set<AEKey> nodeDeps = deps.get(i);
                    for (Map.Entry<AEKey, Long> out : node.sideOutputs().entrySet()) {
                        HugeCount outAmt = craftCount.multiply(out.getValue());
                        if (nodeDeps.contains(out.getKey())) {
                            addToHuge(cyclicReturns, out.getKey(), outAmt);
                        } else {
                            addToHuge(surplusPool, out.getKey(), outAmt);
                        }
                    }
                }
            }

            if (leftoverReturned.signum() > 0) {
                addToHuge(surplusPool, item, leftoverReturned);
            }
        }

        catalysts.forEach((key, quantity) -> {
            HugeCount qtyHuge = HugeCount.of(quantity);
            HugeCount needed = addToHuge(baseNeeds, key, qtyHuge);
            if (stock.isInfinite(key)) {
                infiniteNeeds.add(key);
            } else {
                HugeCount have = stock.finite(key);
                if (needed.compareTo(have) > 0) {
                    missing.add(new HugeCraftPlan.Missing(key, needed, have));
                }
            }
            addToHuge(surplusPool, key, qtyHuge);
        });

        boolean success = missing.isEmpty() && errors.isEmpty();
        Map<AEKey, HugeCount> deliveries = Map.of();
        if (success) {
            surplusPool.values().removeIf(quantity -> quantity == null || quantity.signum() <= 0);
            addToHuge(surplusPool, target.what(), amount);
            deliveries = Collections.unmodifiableMap(surplusPool);
        }

        return new HugeCraftPlan(
                success,
                target,
                amount,
                Collections.unmodifiableMap(craftCounts),
                Collections.unmodifiableMap(baseNeeds),
                deliveries,
                Collections.unmodifiableMap(patternCrafts),
                Collections.unmodifiableSet(infiniteNeeds),
                Collections.unmodifiableList(missing),
                Collections.unmodifiableList(errors),
                graph.hasCycleOrRecursion()
        );
    }

    private static void solveSelfRecursiveNodeHuge(
            CraftGraph.Node node,
            HugeCount demand,
            HugeCount fromSurplus,
            HugeCount fromStock,
            Set<AEKey> nodeDeps,
            HugeStockCache stock,
            Map<AEKey, HugeCount> required,
            Map<AEKey, HugeCount> surplusPool,
            Map<AEKey, HugeCount> cyclicReturns,
            Map<AEKey, HugeCount> craftCounts,
            Map<IPatternDetails, HugeCount> patternCrafts,
            Map<AEKey, HugeCount> baseNeeds,
            Map<AEKey, BigInteger> catalysts,
            Set<AEKey> infiniteNeeds,
            List<HugeCraftPlan.Missing> missing
    ) {
        AEKey item = node.item();
        long inSelf = node.selfInputPerCraft();
        long outSelf = node.perCraftYield();
        long netYield = outSelf - inSelf;

        HugeCount inHand = fromSurplus.add(fromStock);
        HugeCount extraSeedNeeded = HugeCount.of(inSelf).subtract(inHand).max(HugeCount.ZERO);

        HugeCount borrowedSeed = HugeCount.ZERO;
        if (extraSeedNeeded.signum() > 0) {
            if (stock.isInfinite(item)) {
                borrowedSeed = extraSeedNeeded;
                infiniteNeeds.add(item);
                addToHuge(baseNeeds, item, borrowedSeed);
                extraSeedNeeded = HugeCount.ZERO;
            } else {
                HugeCount remainingStock = stock.finite(item).subtract(fromStock).max(HugeCount.ZERO);
                borrowedSeed = extraSeedNeeded.min(remainingStock);
                if (borrowedSeed.signum() > 0) {
                    addToHuge(baseNeeds, item, borrowedSeed);
                    extraSeedNeeded = extraSeedNeeded.subtract(borrowedSeed);
                }
            }
        }

        HugeCount seedProduced = HugeCount.ZERO;
        if (extraSeedNeeded.signum() > 0 && node.seedRecipe() != null) {
            CraftGraph.SeedRecipe seed = node.seedRecipe();
            long seedYield = seed.perCraftYield();
            HugeCount seedCrafts = extraSeedNeeded.divideCeiling(seedYield);
            seedProduced = seedCrafts.multiply(seedYield);
            addToHuge(craftCounts, item, seedCrafts);
            addToHuge(patternCrafts, seed.pattern(), seedCrafts);
            seed.retained().forEach((k, q) -> catalysts.merge(k, BigInteger.valueOf(q), BigInteger::max));
            for (CraftGraph.InputEdge edge : seed.inputs()) {
                addToHuge(required, edge.item(), seedCrafts.multiply(edge.amountPerCraft()));
            }
            for (Map.Entry<AEKey, Long> out : seed.sideOutputs().entrySet()) {
                HugeCount outAmt = seedCrafts.multiply(out.getValue());
                if (nodeDeps.contains(out.getKey())) {
                    addToHuge(cyclicReturns, out.getKey(), outAmt);
                } else {
                    addToHuge(surplusPool, out.getKey(), outAmt);
                }
            }
            extraSeedNeeded = HugeCount.ZERO;
        }

        if (extraSeedNeeded.signum() > 0) {
            HugeCount haveTotal = fromStock.add(borrowedSeed);
            missing.add(new HugeCraftPlan.Missing(item, haveTotal.add(extraSeedNeeded), haveTotal));
            return;
        }

        HugeCount demandAfterSeed = demand.subtract(seedProduced).max(HugeCount.ZERO);
        HugeCount craftCount = demandAfterSeed.signum() > 0 ? demandAfterSeed.divideCeiling(netYield) : HugeCount.ZERO;

        if (craftCount.signum() > 0) {
            addToHuge(craftCounts, item, craftCount);
            addToHuge(patternCrafts, node.pattern(), craftCount);
            node.retained().forEach((k, q) -> catalysts.merge(k, BigInteger.valueOf(q), BigInteger::max));

            for (CraftGraph.InputEdge edge : node.inputs()) {
                addToHuge(required, edge.item(), craftCount.multiply(edge.amountPerCraft()));
            }
            for (Map.Entry<AEKey, Long> out : node.sideOutputs().entrySet()) {
                HugeCount outAmt = craftCount.multiply(out.getValue());
                if (nodeDeps.contains(out.getKey())) {
                    addToHuge(cyclicReturns, out.getKey(), outAmt);
                } else {
                    addToHuge(surplusPool, out.getKey(), outAmt);
                }
            }
        }

        HugeCount leftover = seedProduced.add(craftCount.multiply(netYield)).add(borrowedSeed).subtract(demand);
        if (leftover.signum() > 0) {
            addToHuge(surplusPool, item, leftover);
        }
    }

    private static void solveAmplifyingCycleHuge(
            CraftGraph.CycleGroup cg,
            AEKey targetKey,
            List<CraftGraph.Node> allNodes,
            Map<AEKey, Integer> indexByItem,
            List<Set<AEKey>> deps,
            HugeStockCache stock,
            Map<AEKey, HugeCount> required,
            Map<AEKey, HugeCount> surplusPool,
            Map<AEKey, HugeCount> cyclicReturns,
            Map<AEKey, HugeCount> initialSupplied,
            Map<AEKey, HugeCount> craftCounts,
            Map<IPatternDetails, HugeCount> patternCrafts,
            Map<AEKey, HugeCount> baseNeeds,
            Map<AEKey, BigInteger> catalysts,
            Set<AEKey> infiniteNeeds,
            List<HugeCraftPlan.Missing> missing
    ) {
        List<AEKey> members = cg.members();
        int k = members.size();
        CraftGraph.Node[] cNodes = new CraftGraph.Node[k];
        int[] cNodeIdx = new int[k];
        long[] in = new long[k];
        long[] out = new long[k];
        HugeCount[] grossD = new HugeCount[k];
        HugeCount[] fromSurplus = new HugeCount[k];
        HugeCount[] fromStock = new HugeCount[k];
        HugeCount[] remD = new HugeCount[k];
        boolean anyDemand = false;

        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            int idx = indexByItem.get(m);
            cNodeIdx[j] = idx;
            cNodes[j] = allNodes.get(idx);
            in[j] = cg.cycleIn()[j];
            out[j] = cg.cycleOut()[j];

            HugeCount d = required.getOrDefault(m, HugeCount.ZERO);
            HugeCount cycRet = cyclicReturns.getOrDefault(m, HugeCount.ZERO);
            if (cycRet.signum() > 0) {
                addToHuge(surplusPool, m, cycRet);
            }
            grossD[j] = d;
            fromSurplus[j] = HugeCount.ZERO;
            fromStock[j] = HugeCount.ZERO;

            if (d.signum() > 0) {
                HugeCount availSurplus = surplusPool.getOrDefault(m, HugeCount.ZERO);
                HugeCount fs = d.min(availSurplus);
                if (fs.signum() > 0) {
                    surplusPool.put(m, availSurplus.subtract(fs));
                    fromSurplus[j] = fs;
                    d = d.subtract(fs);
                }
                if (d.signum() > 0 && !m.equals(targetKey)) {
                    if (stock.isInfinite(m)) {
                        fromStock[j] = d;
                        d = HugeCount.ZERO;
                        infiniteNeeds.add(m);
                        addToHuge(baseNeeds, m, fromStock[j]);
                    } else {
                        HugeCount st = stock.finite(m);
                        HugeCount taken = d.min(st);
                        if (taken.signum() > 0) {
                            fromStock[j] = taken;
                            d = d.subtract(taken);
                            addToHuge(baseNeeds, m, taken);
                        }
                    }
                }
                HugeCount init = fromSurplus[j].add(fromStock[j]);
                if (init.signum() > 0) {
                    initialSupplied.put(m, init);
                }
            }
            remD[j] = d;
            if (d.signum() > 0) anyDemand = true;
        }

        if (!anyDemand) {
            return;
        }

        BigInteger[] u = new BigInteger[k];
        u[0] = BigInteger.ONE;
        for (int j = 0; j < k - 1; j++) {
            BigInteger inJ = BigInteger.valueOf(in[j]);
            BigInteger outNext = BigInteger.valueOf(out[j + 1]);
            BigInteger needNext = u[j].multiply(inJ);
            BigInteger gcd = needNext.gcd(outNext);
            BigInteger scale = outNext.divide(gcd);
            if (!scale.equals(BigInteger.ONE)) {
                for (int p = 0; p <= j; p++) {
                    u[p] = u[p].multiply(scale);
                }
                needNext = u[j].multiply(inJ);
            }
            u[j + 1] = needNext.divide(outNext);
        }
        BigInteger net0 = u[0].multiply(BigInteger.valueOf(out[0]))
                .subtract(u[k - 1].multiply(BigInteger.valueOf(in[k - 1])));

        HugeCount[] c = new HugeCount[k];
        c[0] = remD[0].signum() > 0 ? remD[0].divideCeiling(out[0]) : HugeCount.ZERO;
        for (int j = 1; j < k; j++) {
            HugeCount needJ = remD[j].add(c[j - 1].multiply(in[j - 1]));
            c[j] = needJ.signum() > 0 ? needJ.divideCeiling(out[j]) : HugeCount.ZERO;
        }
        HugeCount deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
        if (deficit.signum() > 0) {
            HugeCount twoNet0 = HugeCount.of(net0.shiftLeft(1));
            if (deficit.compareTo(twoNet0) > 0) {
                HugeCount fastRounds = deficit.divideFloor(net0).subtract(1L);
                for (int j = 0; j < k; j++) {
                    c[j] = c[j].add(fastRounds.multiply(u[j]));
                }
                deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
            }
            while (deficit.signum() > 0) {
                HugeCount add0 = deficit.divideCeiling(out[0]);
                c[0] = c[0].add(add0);
                for (int j = 1; j < k; j++) {
                    HugeCount needJ = remD[j].add(c[j - 1].multiply(in[j - 1]));
                    c[j] = needJ.signum() > 0 ? needJ.divideCeiling(out[j]) : HugeCount.ZERO;
                }
                deficit = remD[0].add(c[k - 1].multiply(in[k - 1])).subtract(c[0].multiply(out[0]));
            }
        }

        HugeCount[] inv = new HugeCount[k];
        HugeCount[] remC = new HugeCount[k];
        HugeCount[] borrowed = new HugeCount[k];
        HugeCount[] seedCrafts = new HugeCount[k];
        HugeCount[] extraStock = new HugeCount[k];
        boolean[] infiniteMember = new boolean[k];
        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            inv[j] = fromSurplus[j].add(fromStock[j]);
            remC[j] = c[j];
            borrowed[j] = HugeCount.ZERO;
            seedCrafts[j] = HugeCount.ZERO;
            infiniteMember[j] = stock.isInfinite(m);
            extraStock[j] = infiniteMember[j]
                    ? null
                    : stock.finite(m).subtract(fromStock[j]).max(HugeCount.ZERO);
        }

        HugeCount macroSeed0 = HugeCount.of(u[k - 1].multiply(BigInteger.valueOf(in[k - 1])));

        while (true) {
            boolean progressed = true;
            while (progressed) {
                progressed = false;
                if (inv[0].compareTo(macroSeed0) >= 0) {
                    HugeCount batch = null;
                    for (int j = 0; j < k; j++) {
                        HugeCount byJ = remC[j].divideFloor(u[j]);
                        batch = batch == null ? byJ : batch.min(byJ);
                    }
                    if (batch != null && batch.signum() > 0) {
                        for (int j = 0; j < k; j++) {
                            remC[j] = remC[j].subtract(batch.multiply(u[j]));
                        }
                        inv[0] = inv[0].add(batch.multiply(net0));
                        progressed = true;
                    }
                }
                for (int j = k - 1; j >= 0; j--) {
                    if (remC[j].signum() <= 0) continue;
                    int nextIdx = (j + 1) % k;
                    HugeCount firable = remC[j].min(inv[nextIdx].divideFloor(in[j]));
                    if (firable.signum() > 0) {
                        remC[j] = remC[j].subtract(firable);
                        inv[nextIdx] = inv[nextIdx].subtract(firable.multiply(in[j]));
                        inv[j] = inv[j].add(firable.multiply(out[j]));
                        progressed = true;
                    }
                }
            }

            boolean allDone = true;
            for (int j = 0; j < k; j++) {
                if (remC[j].signum() > 0) {
                    allDone = false;
                    break;
                }
            }
            if (allDone) break;

            int fullStockChoice = -1;
            HugeCount fullStockNeed = null;
            int partialStockChoice = -1;
            HugeCount partialStockNeed = null;
            int seedRecipeChoice = -1;
            HugeCount seedRecipeNeed = null;
            int fallbackMissingChoice = -1;
            HugeCount fallbackMissingNeed = null;

            for (int j = 0; j < k; j++) {
                if (remC[j].signum() <= 0) continue;
                int s = (j + 1) % k;
                HugeCount need = HugeCount.of(in[j]).subtract(inv[s]);
                if (need.signum() <= 0) continue;

                if (fallbackMissingChoice < 0 || s == 0) {
                    fallbackMissingChoice = s;
                    fallbackMissingNeed = need;
                }
                if (infiniteMember[s] || extraStock[s].compareTo(need) >= 0) {
                    if (fullStockChoice < 0 || s == 0 || need.compareTo(fullStockNeed) < 0) {
                        fullStockChoice = s;
                        fullStockNeed = need;
                    }
                } else if (extraStock[s].signum() > 0) {
                    if (partialStockChoice < 0 || s == 0) {
                        partialStockChoice = s;
                        partialStockNeed = need;
                    }
                }
                if (cNodes[s].seedRecipe() != null) {
                    if (seedRecipeChoice < 0 || s == 0 || need.compareTo(seedRecipeNeed) < 0) {
                        seedRecipeChoice = s;
                        seedRecipeNeed = need;
                    }
                }
            }

            if (fullStockChoice >= 0) {
                int s = fullStockChoice;
                borrowed[s] = borrowed[s].add(fullStockNeed);
                if (infiniteMember[s]) {
                    infiniteNeeds.add(members.get(s));
                } else {
                    extraStock[s] = extraStock[s].subtract(fullStockNeed);
                }
                inv[s] = inv[s].add(fullStockNeed);
            } else if (partialStockChoice >= 0) {
                int s = partialStockChoice;
                HugeCount take = extraStock[s].min(partialStockNeed);
                borrowed[s] = borrowed[s].add(take);
                extraStock[s] = extraStock[s].subtract(take);
                inv[s] = inv[s].add(take);
            } else if (seedRecipeChoice >= 0) {
                int s = seedRecipeChoice;
                CraftGraph.SeedRecipe seed = cNodes[s].seedRecipe();
                long seedYield = seed.perCraftYield();
                HugeCount sc = seedRecipeNeed.divideCeiling(seedYield);
                seedCrafts[s] = seedCrafts[s].add(sc);
                inv[s] = inv[s].add(sc.multiply(seedYield));
            } else {
                int s = fallbackMissingChoice >= 0 ? fallbackMissingChoice : 0;
                HugeCount shortBy = fallbackMissingNeed != null ? fallbackMissingNeed : HugeCount.of(in[k - 1]);
                HugeCount have = fromStock[s].add(borrowed[s]);
                missing.add(new HugeCraftPlan.Missing(members.get(s), have.add(shortBy), have));
                return;
            }
        }

        for (int j = 0; j < k; j++) {
            AEKey m = members.get(j);
            CraftGraph.Node n = cNodes[j];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[j]);

            if (borrowed[j].signum() > 0) {
                addToHuge(baseNeeds, m, borrowed[j]);
            }
            if (seedCrafts[j].signum() > 0 && n.seedRecipe() != null) {
                CraftGraph.SeedRecipe seed = n.seedRecipe();
                addToHuge(craftCounts, m, seedCrafts[j]);
                addToHuge(patternCrafts, seed.pattern(), seedCrafts[j]);
                seed.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));
                for (CraftGraph.InputEdge edge : seed.inputs()) {
                    addToHuge(required, edge.item(), seedCrafts[j].multiply(edge.amountPerCraft()));
                }
                for (Map.Entry<AEKey, Long> outE : seed.sideOutputs().entrySet()) {
                    HugeCount outAmt = seedCrafts[j].multiply(outE.getValue());
                    if (nodeDeps.contains(outE.getKey())) {
                        addToHuge(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addToHuge(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }
            if (c[j].signum() > 0) {
                addToHuge(craftCounts, m, c[j]);
                addToHuge(patternCrafts, n.pattern(), c[j]);
                n.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));

                AEKey nextCycleItem = members.get((j + 1) % k);
                for (CraftGraph.InputEdge edge : n.inputs()) {
                    if (edge.item().equals(nextCycleItem)) continue;
                    addToHuge(required, edge.item(), c[j].multiply(edge.amountPerCraft()));
                }
                for (Map.Entry<AEKey, Long> outE : n.sideOutputs().entrySet()) {
                    HugeCount outAmt = c[j].multiply(outE.getValue());
                    if (nodeDeps.contains(outE.getKey())) {
                        addToHuge(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addToHuge(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }

            HugeCount endingSurplus = inv[j].subtract(grossD[j]);
            if (endingSurplus.signum() > 0) {
                addToHuge(surplusPool, m, endingSurplus);
            }
        }
    }

    private static HugeCount computeCyclicWorkingCapitalHuge(
            AEKey targetW,
            int wIdx,
            List<CraftGraph.Node> nodes,
            List<Set<AEKey>> deps,
            Map<AEKey, HugeCount> craftCounts,
            Map<AEKey, HugeCount> initialSupplied
    ) {
        List<CraftGraph.Node> sub = new ArrayList<>();
        List<Set<AEKey>> subDeps = new ArrayList<>();
        for (int j = wIdx + 1; j < nodes.size(); j++) {
            CraftGraph.Node n = nodes.get(j);
            if (craftCounts.getOrDefault(n.item(), HugeCount.ZERO).signum() > 0
                    && deps.get(j).contains(targetW)) {
                sub.add(n);
                subDeps.add(deps.get(j));
            }
        }
        int m = sub.size();
        if (m == 0) return HugeCount.ZERO;

        Map<AEKey, Integer> subIdx = new HashMap<>(m * 2);
        for (int a = 0; a < m; a++) {
            subIdx.put(sub.get(a).item(), a);
        }

        HugeCount[] rem = new HugeCount[m];
        HugeCount[] inv = new HugeCount[m];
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
            inv[a] = initialSupplied.getOrDefault(n.item(), HugeCount.ZERO);
            yield[a] = n.perCraftYield();
            needW[a] = 0L;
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

        int[][] returnersAbove = new int[m][];
        for (int a = 0; a < m; a++) {
            AEKey itemA = sub.get(a).item();
            List<Integer> above = new ArrayList<>();
            for (int r = a + 1; r < m; r++) {
                if (retW[r] > 0L && subDeps.get(r).contains(itemA)) {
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

        HugeCount balW = HugeCount.ZERO;
        HugeCount minBalW = HugeCount.ZERO;

        balW = drainNonConsumingHuge(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

        Map<HugeStateKey, Integer> seen = new HashMap<>();
        List<HugeStepRecord> history = new ArrayList<>();

        while (true) {
            int chosen = -1;
            for (int a = m - 1; a >= 0; a--) {
                if (needW[a] > 0L && retW[a] > 0L
                        && maxFirableHuge(a, rem, inv, inIdx, inAmt).signum() > 0) {
                    chosen = a;
                    break;
                }
            }
            if (chosen < 0) {
                for (int a = m - 1; a >= 0; a--) {
                    if (needW[a] > 0L && feedsRemainingReturnerHuge(a, returnersAbove, rem)
                            && maxFirableHuge(a, rem, inv, inIdx, inAmt).signum() > 0) {
                        chosen = a;
                        break;
                    }
                }
            }
            if (chosen < 0) {
                for (int a = 0; a < m; a++) {
                    if (rem[a].signum() > 0 && needW[a] > 0L) {
                        balW = balW.subtract(rem[a].multiply(needW[a]));
                        minBalW = minBalW.min(balW);
                        rem[a] = HugeCount.ZERO;
                    }
                }
                break;
            }

            HugeStateKey stateKey = snapshotStateHuge(tracked, inv, chosen);
            Integer prevIdx = seen.get(stateKey);
            if (prevIdx != null) {
                HugeStepRecord prev = history.get(prevIdx);
                HugeCount jumpPeriods = null;
                BigInteger[] periodCrafts = new BigInteger[m];
                boolean canJump = true;
                for (int a = 0; a < m; a++) {
                    HugeCount used = prev.remSnapshot[a].subtract(rem[a]);
                    BigInteger usedBig = used.toBigIntegerOrNull(2000);
                    if (usedBig == null) {
                        canJump = false;
                        break;
                    }
                    periodCrafts[a] = usedBig;
                    if (usedBig.signum() > 0) {
                        HugeCount safePeriods = rem[a].signum() > 0
                                ? rem[a].subtract(1L).divideFloor(usedBig)
                                : HugeCount.ZERO;
                        jumpPeriods = jumpPeriods == null ? safePeriods : jumpPeriods.min(safePeriods);
                    }
                }
                if (canJump && jumpPeriods != null && jumpPeriods.signum() > 0) {
                    HugeCount periodMinBal = prev.balBefore;
                    for (int h = prevIdx; h < history.size(); h++) {
                        periodMinBal = periodMinBal.min(history.get(h).minBalDuring);
                    }
                    HugeCount periodDip = periodMinBal.subtract(prev.balBefore);
                    HugeCount deltaW = balW.subtract(prev.balBefore);
                    BigInteger deltaWBig = deltaW.toBigIntegerOrNull(2000);
                    if (deltaWBig != null) {
                        HugeCount worst = deltaWBig.signum() >= 0
                                ? balW.add(periodDip)
                                : balW.add(jumpPeriods.subtract(1L).multiply(deltaWBig)).add(periodDip);
                        minBalW = minBalW.min(worst);
                        balW = balW.add(jumpPeriods.multiply(deltaWBig));
                        for (int a = 0; a < m; a++) {
                            if (periodCrafts[a].signum() > 0) {
                                rem[a] = rem[a].subtract(jumpPeriods.multiply(periodCrafts[a]));
                            }
                        }
                        seen.clear();
                        history.clear();
                        continue;
                    }
                }
            }

            if (history.size() >= MAX_STATE_CACHE_GUARD) {
                seen.clear();
                history.clear();
            }

            HugeCount balBefore = balW;
            HugeCount[] remBefore = rem.clone();

            HugeCount fire = retW[chosen] >= needW[chosen]
                    ? maxFirableHuge(chosen, rem, inv, inIdx, inAmt)
                    : HugeCount.ONE;
            rem[chosen] = rem[chosen].subtract(fire);
            for (int k = 0; k < inIdx[chosen].length; k++) {
                inv[inIdx[chosen][k]] = inv[inIdx[chosen][k]].subtract(fire.multiply(inAmt[chosen][k]));
            }
            HugeCount stepDip = balW.subtract(needW[chosen]);
            minBalW = minBalW.min(stepDip);
            long netPerCraft = retW[chosen] - needW[chosen];
            balW = balW.add(fire.multiply(netPerCraft));
            inv[chosen] = inv[chosen].add(fire.multiply(yield[chosen]));
            for (int k = 0; k < sideIdx[chosen].length; k++) {
                inv[sideIdx[chosen][k]] = inv[sideIdx[chosen][k]].add(fire.multiply(sideAmt[chosen][k]));
            }

            balW = drainNonConsumingHuge(balW, m, rem, inv, yield, needW, retW, inIdx, inAmt, sideIdx, sideAmt);

            seen.put(stateKey, history.size());
            history.add(new HugeStepRecord(balBefore, stepDip, remBefore));
        }

        return minBalW.negate();
    }

    private static HugeCount drainNonConsumingHuge(
            HugeCount balW,
            int m,
            HugeCount[] rem,
            HugeCount[] inv,
            long[] yield,
            long[] needW,
            long[] retW,
            int[][] inIdx,
            long[][] inAmt,
            int[][] sideIdx,
            long[][] sideAmt
    ) {
        boolean progressed = true;
        while (progressed) {
            progressed = false;
            for (int a = 0; a < m; a++) {
                if (needW[a] != 0L || rem[a].signum() <= 0) continue;
                HugeCount fire = maxFirableHuge(a, rem, inv, inIdx, inAmt);
                if (fire.signum() <= 0) continue;
                rem[a] = rem[a].subtract(fire);
                for (int k = 0; k < inIdx[a].length; k++) {
                    inv[inIdx[a][k]] = inv[inIdx[a][k]].subtract(fire.multiply(inAmt[a][k]));
                }
                inv[a] = inv[a].add(fire.multiply(yield[a]));
                for (int k = 0; k < sideIdx[a].length; k++) {
                    inv[sideIdx[a][k]] = inv[sideIdx[a][k]].add(fire.multiply(sideAmt[a][k]));
                }
                if (retW[a] > 0L) {
                    balW = balW.add(fire.multiply(retW[a]));
                }
                progressed = true;
            }
        }
        return balW;
    }

    private static HugeCount maxFirableHuge(int a, HugeCount[] rem, HugeCount[] inv,
                                            int[][] inIdx, long[][] inAmt) {
        HugeCount max = rem[a];
        if (max.signum() <= 0) return HugeCount.ZERO;
        int[] depsA = inIdx[a];
        long[] amtsA = inAmt[a];
        for (int k = 0; k < depsA.length; k++) {
            HugeCount byInput = inv[depsA[k]].divideFloor(amtsA[k]);
            if (byInput.compareTo(max) < 0) {
                max = byInput;
                if (max.signum() == 0) return HugeCount.ZERO;
            }
        }
        return max;
    }

    private static boolean feedsRemainingReturnerHuge(int a, int[][] returnersAbove, HugeCount[] rem) {
        for (int r : returnersAbove[a]) {
            if (rem[r].signum() > 0) return true;
        }
        return false;
    }

    private static HugeStateKey snapshotStateHuge(int[] tracked, HugeCount[] inv, int chosen) {
        HugeCount[] snap = new HugeCount[tracked.length];
        for (int i = 0; i < tracked.length; i++) {
            snap[i] = inv[tracked[i]];
        }
        return new HugeStateKey(chosen, snap);
    }

    private record HugeStepRecord(HugeCount balBefore, HugeCount minBalDuring, HugeCount[] remSnapshot) {}

    private static final class HugeStateKey {
        private final int chosen;
        private final HugeCount[] inv;
        private final int hash;

        private HugeStateKey(int chosen, HugeCount[] inv) {
            this.chosen = chosen;
            this.inv = inv;
            this.hash = 31 * chosen + Arrays.hashCode(inv);
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof HugeStateKey other && chosen == other.chosen && Arrays.equals(inv, other.inv));
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
