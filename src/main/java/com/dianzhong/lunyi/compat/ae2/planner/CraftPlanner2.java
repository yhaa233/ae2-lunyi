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

    public record PlanHugeWithTreeResult(HugeCraftPlan plan, CraftTreeSnapshot snapshot) {}

    public record MaxCraftableEstimate(HugeCount amount, boolean unlimited) {}

    /**
     * 使用无上限 {@link HugeCount} 符号引擎执行完整规划并构建客户端合成树快照（{@link CraftTreeSnapshot}）。
     * 彻底无视 {@code long} 与 {@code BigInteger} 上限，原生支持 {@code 1e10000}、{@code 1e100000000} 等任意超大订单。
     */
    public static PlanHugeWithTreeResult planHugeWithTree(
            long planId,
            GenericStack target,
            HugeCount requestedAmount,
            HugeCount netCraftAmount,
            StockView stock,
            PatternIndex index,
            Level level,
            int nodeLimit,
            boolean externalFallbackSuggested,
            String hostLabel,
            List<CraftTreeSnapshot.CpuOption> cpuOptions
    ) {
        long t0 = System.nanoTime();
        HugeCount effectiveNet = netCraftAmount == null || netCraftAmount.signum() <= 0
                ? HugeCount.ONE : netCraftAmount;
        try {
            HugeStockCache cache = new HugeStockCache(stock);
            HugeResolved resolved = planHugeWithBacktracking(target, effectiveNet, cache, index, level, nodeLimit);
            CraftGraph.BuildResult graph = resolved.graph();
            HugeCraftPlan plan = resolved.plan();
            HugeCount maxCraftable = HugeCount.ZERO;
            if (!plan.success() && plan.errors().isEmpty() && !plan.missing().isEmpty()
                    && effectiveNet.compareTo(HugeCount.ONE) > 0) {
                maxCraftable = estimateMaxCraftableHugeUpTo(target, effectiveNet, cache, index, level, nodeLimit);
            }
            long micros = Math.max(1L, (System.nanoTime() - t0) / 1000L);
            CraftTreeSnapshot snapshot = CraftTreeBuilder.buildHuge(
                    planId, target, requestedAmount, effectiveNet, maxCraftable, micros,
                    externalFallbackSuggested, hostLabel, graph, plan, stock, cpuOptions);
            return new PlanHugeWithTreeResult(plan, snapshot);
        } catch (CraftGraph.TooComplexException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage());
            HugeCraftPlan fail = HugeCraftPlan.failure(target, effectiveNet, List.of(), List.of(err), false);
            long micros = Math.max(1L, (System.nanoTime() - t0) / 1000L);
            CraftTreeSnapshot snap = new CraftTreeSnapshot(
                    planId, target.what(), requestedAmount, effectiveNet, HugeCount.ZERO, HugeCount.ONE,
                    micros, false, false, externalFallbackSuggested, 0, hostLabel,
                    List.of(new CraftTreeSnapshot.TreeNode(0, target.what(), CraftTreeSnapshot.NodeStatus.ERROR,
                            effectiveNet, HugeCount.ZERO, HugeCount.ZERO, HugeCount.ZERO, HugeCount.ZERO,
                            HugeCount.ZERO, 1L, hostLabel, "规划异常", "ERROR",
                            PlannerDiagnostics.humanizeReason(e.getMessage()))),
                    List.of(), List.of(), List.of(), List.copyOf(cpuOptions));
            return new PlanHugeWithTreeResult(fail, snap);
        } catch (ArithmeticException | IllegalArgumentException e) {
            var err = new CraftPlan.PlanError(target.what(), "quantity overflow");
            HugeCraftPlan fail = HugeCraftPlan.failure(target, effectiveNet, List.of(), List.of(err), false);
            long micros = Math.max(1L, (System.nanoTime() - t0) / 1000L);
            CraftTreeSnapshot snap = new CraftTreeSnapshot(
                    planId, target.what(), requestedAmount, effectiveNet, HugeCount.ZERO, HugeCount.ONE,
                    micros, false, false, externalFallbackSuggested, 0, hostLabel,
                    List.of(new CraftTreeSnapshot.TreeNode(0, target.what(), CraftTreeSnapshot.NodeStatus.ERROR,
                            effectiveNet, HugeCount.ZERO, HugeCount.ZERO, HugeCount.ZERO, HugeCount.ZERO,
                            HugeCount.ZERO, 1L, hostLabel, "数量异常", "OVERFLOW",
                            PlannerDiagnostics.humanizeReason("quantity overflow"))),
                    List.of(), List.of(), List.of(), List.copyOf(cpuOptions));
            return new PlanHugeWithTreeResult(fail, snap);
        }
    }

    /**
     * 使用无上限符号引擎快速估算当前库存下的最大可造数量；
     * 若所有基础原料均由无限元件供应（{@code 1e1000} 亦可成功），自动标记为 {@code unlimited = true}。
     */
    public static MaxCraftableEstimate estimateMaxCraftableHuge(
            GenericStack target,
            StockView stock,
            PatternIndex index,
            Level level
    ) {
        if (target == null || target.what() == null || index == null || !index.containsOutput(target.what())) {
            return new MaxCraftableEstimate(HugeCount.ZERO, false);
        }
        try {
            HugeStockCache cache = new HugeStockCache(stock);
            HugeResolved oneRes = planHugeWithBacktracking(
                    target, HugeCount.ONE, cache, index, level, DEFAULT_NODE_LIMIT);
            if (!oneRes.plan().success()) {
                return new MaxCraftableEstimate(HugeCount.ZERO, false);
            }
            HugeCount probeInfinite = HugeCount.powerOfTen(1000L);
            HugeResolved infRes = planHugeWithBacktracking(
                    target, probeInfinite, cache, index, level, DEFAULT_NODE_LIMIT);
            if (infRes.plan().success() && hasOnlyInfiniteBaseNeeds(infRes.plan())) {
                return new MaxCraftableEstimate(HugeCount.ZERO, true);
            }
            HugeCount lo = HugeCount.ONE;
            HugeCount hi = HugeCount.ONE;
            for (int p = 1; p <= 1024; p *= 2) {
                HugeCount cand = HugeCount.powerOfTen(p);
                HugeResolved res = planHugeWithBacktracking(
                        target, cand, cache, index, level, DEFAULT_NODE_LIMIT);
                if (res.plan().success()) {
                    lo = cand;
                    hi = cand;
                } else {
                    hi = cand;
                    break;
                }
            }
            if (lo.equals(hi)) {
                return new MaxCraftableEstimate(lo, true);
            }
            return new MaxCraftableEstimate(
                    binarySearchHugeBetween(target, lo, hi, cache, index, level, DEFAULT_NODE_LIMIT), false);
        } catch (RuntimeException e) {
            return new MaxCraftableEstimate(HugeCount.ZERO, false);
        }
    }

    private static HugeCount estimateMaxCraftableHugeUpTo(
            GenericStack target,
            HugeCount upperExclusive,
            HugeStockCache cache,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        HugeResolved one = planHugeWithBacktracking(target, HugeCount.ONE, cache, index, level, nodeLimit);
        if (!one.plan().success()) {
            return HugeCount.ZERO;
        }
        return binarySearchHugeBetween(target, HugeCount.ONE, upperExclusive, cache, index, level, nodeLimit);
    }

    private static HugeCount binarySearchHugeBetween(
            GenericStack target,
            HugeCount loSuccess,
            HugeCount hiFail,
            HugeStockCache cache,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        HugeCount lo = loSuccess;
        HugeCount hi = hiFail.subtract(1L);
        int guard = 0;
        while (lo.compareTo(hi) < 0 && guard++ < 64) {
            HugeCount mid = lo.add(hi).add(1L).divideFloor(2L);
            if (mid.compareTo(lo) <= 0) break;
            HugeResolved p = planHugeWithBacktracking(target, mid, cache, index, level, nodeLimit);
            if (p.plan().success()) {
                lo = mid;
            } else {
                hi = mid.subtract(1L);
            }
        }
        return lo;
    }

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
            StockCache cache = new StockCache(stock);
            return planBigWithBacktracking(target, amount, requestedLong, cache, index, level, nodeLimit);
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
            HugeStockCache cache = new HugeStockCache(stock);
            return planHugeWithBacktracking(target, amount, cache, index, level, nodeLimit).plan();
        } catch (CraftGraph.TooComplexException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage());
            return HugeCraftPlan.failure(target, amount, List.of(), List.of(err), false);
        } catch (ArithmeticException | IllegalArgumentException e) {
            var err = new CraftPlan.PlanError(target.what(), e.getMessage() == null ? "quantity overflow" : e.getMessage());
            return HugeCraftPlan.failure(target, amount, List.of(), List.of(err), false);
        }
    }

    // -----------------------------------------------------------------------
    // 冲突驱动多候选样板回溯引擎（模拟原版 AE2 多路径切换 + 死循环逃逸 + 现货/无限优先）
    // -----------------------------------------------------------------------

    private static final int MAX_BACKTRACK_ATTEMPTS = 32;

    private record HugeResolved(CraftGraph.BuildResult graph, HugeCraftPlan plan) {}
    private record BacktrackChoice(AEKey owner, IPatternDetails patternToBan) {}

    private static CraftPlan planBigWithBacktracking(
            GenericStack target,
            BigInteger amount,
            long requestedLong,
            StockCache cache,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        Map<AEKey, Set<IPatternDetails>> banned = new LinkedHashMap<>();
        CraftPlan bestPlan = null;

        for (int attempt = 0; attempt <= MAX_BACKTRACK_ATTEMPTS; attempt++) {
            CraftGraph.BuildResult graph;
            try {
                graph = CraftGraph.build(target.what(), index, RecipeValidator.Check.OK,
                        level, nodeLimit, cache, banned);
            } catch (CraftGraph.CyclicBranchException cbe) {
                BacktrackChoice choice = findChoiceFromCycleMembers(
                        cbe.members, cbe.chosenPatterns, cbe.parentsOf, index, banned);
                if (choice == null) {
                    if (bestPlan != null) return bestPlan;
                    throw cbe;
                }
                banned.computeIfAbsent(choice.owner(), ignored -> new LinkedHashSet<>()).add(choice.patternToBan());
                continue;
            }

            CraftPlan plan = calculateQuantities(target, amount, requestedLong, cache, graph);
            if (plan.success()) {
                return plan;
            }
            if (bestPlan == null || isBetterBigFailure(plan, bestPlan)) {
                bestPlan = plan;
            }

            List<AEKey> failingKeys = collectBigFailingKeys(plan);
            BacktrackChoice choice = findBacktrackChoice(graph, index, banned, failingKeys);
            if (choice == null) {
                return bestPlan;
            }
            banned.computeIfAbsent(choice.owner(), ignored -> new LinkedHashSet<>()).add(choice.patternToBan());
        }
        return bestPlan;
    }

    private static HugeResolved planHugeWithBacktracking(
            GenericStack target,
            HugeCount amount,
            HugeStockCache cache,
            PatternIndex index,
            Level level,
            int nodeLimit
    ) {
        Map<AEKey, Set<IPatternDetails>> banned = new LinkedHashMap<>();
        HugeResolved best = null;

        for (int attempt = 0; attempt <= MAX_BACKTRACK_ATTEMPTS; attempt++) {
            CraftGraph.BuildResult graph;
            try {
                graph = CraftGraph.build(target.what(), index, RecipeValidator.Check.OK,
                        level, nodeLimit, cache, banned);
            } catch (CraftGraph.CyclicBranchException cbe) {
                BacktrackChoice choice = findChoiceFromCycleMembers(
                        cbe.members, cbe.chosenPatterns, cbe.parentsOf, index, banned);
                if (choice == null) {
                    if (best != null) return best;
                    throw cbe;
                }
                banned.computeIfAbsent(choice.owner(), ignored -> new LinkedHashSet<>()).add(choice.patternToBan());
                continue;
            }

            HugeCraftPlan plan = calculateHugeQuantities(target, amount, cache, graph);
            HugeResolved cur = new HugeResolved(graph, plan);
            if (plan.success()) {
                return cur;
            }
            if (best == null || isBetterHugeFailure(plan, best.plan())) {
                best = cur;
            }

            List<AEKey> failingKeys = collectHugeFailingKeys(plan);
            BacktrackChoice choice = findBacktrackChoice(graph, index, banned, failingKeys);
            if (choice == null) {
                return best;
            }
            banned.computeIfAbsent(choice.owner(), ignored -> new LinkedHashSet<>()).add(choice.patternToBan());
        }
        return best;
    }

    private static List<AEKey> collectBigFailingKeys(CraftPlan plan) {
        Set<AEKey> keys = new LinkedHashSet<>();
        for (CraftPlan.PlanError err : plan.errors()) {
            if (err.item() != null) keys.add(err.item());
        }
        for (CraftPlan.Missing m : plan.missing()) {
            if (m.item() != null) keys.add(m.item());
        }
        return List.copyOf(keys);
    }

    private static List<AEKey> collectHugeFailingKeys(HugeCraftPlan plan) {
        Set<AEKey> keys = new LinkedHashSet<>();
        for (CraftPlan.PlanError err : plan.errors()) {
            if (err.item() != null) keys.add(err.item());
        }
        for (HugeCraftPlan.Missing m : plan.missing()) {
            if (m.item() != null) keys.add(m.item());
        }
        return List.copyOf(keys);
    }

    private static boolean isBetterBigFailure(CraftPlan cand, CraftPlan best) {
        int errCmp = Integer.compare(cand.errors().size(), best.errors().size());
        if (errCmp != 0) return errCmp < 0;
        int missCmp = Integer.compare(cand.missing().size(), best.missing().size());
        if (missCmp != 0) return missCmp < 0;
        BigInteger candShort = BigInteger.ZERO;
        for (CraftPlan.Missing m : cand.missing()) {
            candShort = candShort.add(BigInteger.valueOf(Math.max(0L, m.need() - m.have())));
        }
        BigInteger bestShort = BigInteger.ZERO;
        for (CraftPlan.Missing m : best.missing()) {
            bestShort = bestShort.add(BigInteger.valueOf(Math.max(0L, m.need() - m.have())));
        }
        return candShort.compareTo(bestShort) < 0;
    }

    private static boolean isBetterHugeFailure(HugeCraftPlan cand, HugeCraftPlan best) {
        int errCmp = Integer.compare(cand.errors().size(), best.errors().size());
        if (errCmp != 0) return errCmp < 0;
        int missCmp = Integer.compare(cand.missing().size(), best.missing().size());
        if (missCmp != 0) return missCmp < 0;
        HugeCount candShort = HugeCount.ZERO;
        for (HugeCraftPlan.Missing m : cand.missing()) {
            HugeCount need = m.need() == null ? HugeCount.ZERO : m.need();
            HugeCount have = m.have() == null ? HugeCount.ZERO : m.have();
            if (need.compareTo(have) > 0) candShort = candShort.add(need.subtract(have));
        }
        HugeCount bestShort = HugeCount.ZERO;
        for (HugeCraftPlan.Missing m : best.missing()) {
            HugeCount need = m.need() == null ? HugeCount.ZERO : m.need();
            HugeCount have = m.have() == null ? HugeCount.ZERO : m.have();
            if (need.compareTo(have) > 0) bestShort = bestShort.add(need.subtract(have));
        }
        return candShort.compareTo(bestShort) < 0;
    }

    private static boolean hasOnlyInfiniteBaseNeeds(HugeCraftPlan plan) {
        for (AEKey key : plan.baseNeeds().keySet()) {
            if (!plan.infiniteNeeds().contains(key)) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable BacktrackChoice findChoiceFromCycleMembers(
            List<AEKey> members,
            Map<AEKey, IPatternDetails> chosenPatterns,
            Map<AEKey, List<AEKey>> parentsOf,
            PatternIndex index,
            Map<AEKey, Set<IPatternDetails>> banned
    ) {
        Set<AEKey> visited = new HashSet<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        for (AEKey m : members) {
            if (m != null && visited.add(m)) {
                queue.add(m);
            }
        }
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            IPatternDetails chosen = chosenPatterns.get(cur);
            if (chosen != null && hasAnotherUnbannedCandidate(cur, chosen, index, banned)) {
                return new BacktrackChoice(cur, chosen);
            }
            for (AEKey parent : parentsOf.getOrDefault(cur, List.of())) {
                if (visited.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        return null;
    }

    /**
     * 从缺料/异常/死循环叶子节点沿依赖图向上 BFS，寻找距离冲突最近的、且拥有未尝试替代样板的祖先节点进行回溯切换。
     */
    private static @Nullable BacktrackChoice findBacktrackChoice(
            CraftGraph.BuildResult graph,
            PatternIndex index,
            Map<AEKey, Set<IPatternDetails>> banned,
            List<AEKey> failingKeys
    ) {
        if (failingKeys.isEmpty()) return null;
        Map<AEKey, CraftGraph.Node> nodeByKey = new HashMap<>(graph.nodes().size() * 2);
        Map<AEKey, List<AEKey>> parentsOf = new HashMap<>(graph.nodes().size() * 2);
        for (CraftGraph.Node n : graph.nodes()) {
            nodeByKey.put(n.item(), n);
            for (CraftGraph.InputEdge e : n.inputs()) {
                parentsOf.computeIfAbsent(e.item(), ignored -> new ArrayList<>()).add(n.item());
            }
            for (CraftGraph.InputEdge back : n.cycleBackEdges()) {
                parentsOf.computeIfAbsent(back.item(), ignored -> new ArrayList<>()).add(n.item());
            }
            if (n.seedRecipe() != null) {
                for (CraftGraph.InputEdge e : n.seedRecipe().inputs()) {
                    parentsOf.computeIfAbsent(e.item(), ignored -> new ArrayList<>()).add(n.item());
                }
            }
            for (AEKey cat : n.retained().keySet()) {
                parentsOf.computeIfAbsent(cat, ignored -> new ArrayList<>()).add(n.item());
            }
        }

        Set<AEKey> visited = new HashSet<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        for (AEKey fk : failingKeys) {
            if (visited.add(fk)) queue.add(fk);
        }
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            CraftGraph.Node gn = nodeByKey.get(cur);
            if (gn != null && gn.pattern() != null
                    && hasAnotherUnbannedCandidate(cur, gn.pattern(), index, banned)) {
                return new BacktrackChoice(cur, gn.pattern());
            }
            for (AEKey parent : parentsOf.getOrDefault(cur, List.of())) {
                if (visited.add(parent)) {
                    queue.add(parent);
                }
            }
        }
        return null;
    }

    private static boolean hasAnotherUnbannedCandidate(
            AEKey item,
            IPatternDetails currentPattern,
            PatternIndex index,
            Map<AEKey, Set<IPatternDetails>> banned
    ) {
        Set<IPatternDetails> bannedForItem = banned.getOrDefault(item, Set.of());
        for (PatternIndex.Candidate c : index.forOutput(item)) {
            IPatternDetails pat = c.pattern();
            if (pat != currentPattern && !pat.equals(currentPattern) && !bannedForItem.contains(pat)) {
                return true;
            }
        }
        return false;
    }

    // -----------------------------------------------------------------------

    private static final class StockCache implements CraftGraph.StockProbe {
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

        @Override
        public boolean isInfinite(AEKey key) {
            resolve(key);
            return infiniteCache.contains(key);
        }

        @Override
        public boolean hasPositiveStock(AEKey key) {
            return isInfinite(key) || finite(key).signum() > 0;
        }

        @Override
        public long stockScore(AEKey key) {
            if (isInfinite(key)) return Long.MAX_VALUE;
            return CraftPlan.clampToLong(finite(key));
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
    // General multi-step / multi-branch amplifying SCC solver (BigInteger)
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
        CycleMatrix mat = cg.matrix();
        int k = mat.itemCount;
        int m = mat.patternCount;
        Set<AEKey> memberSet = new HashSet<>(members);

        CraftGraph.Node[] cNodes = new CraftGraph.Node[k];
        int[] cNodeIdx = new int[k];
        BigInteger[] grossD = new BigInteger[k];
        BigInteger[] fromSurplus = new BigInteger[k];
        BigInteger[] fromStock = new BigInteger[k];
        BigInteger[] remD = new BigInteger[k];
        boolean anyDemand = false;

        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            int idx = indexByItem.get(item);
            cNodeIdx[i] = idx;
            cNodes[i] = allNodes.get(idx);

            BigInteger d = required.getOrDefault(item, BigInteger.ZERO);
            BigInteger cycRet = cyclicReturns.getOrDefault(item, BigInteger.ZERO);
            if (cycRet.signum() > 0) {
                addTo(surplusPool, item, cycRet);
            }
            grossD[i] = d;
            fromSurplus[i] = BigInteger.ZERO;
            fromStock[i] = BigInteger.ZERO;

            if (d.signum() > 0) {
                BigInteger availSurplus = surplusPool.getOrDefault(item, BigInteger.ZERO);
                BigInteger fs = d.min(availSurplus);
                if (fs.signum() > 0) {
                    surplusPool.put(item, availSurplus.subtract(fs));
                    fromSurplus[i] = fs;
                    d = d.subtract(fs);
                }
                if (d.signum() > 0 && !item.equals(targetKey)) {
                    if (stock.isInfinite(item)) {
                        fromStock[i] = d;
                        d = BigInteger.ZERO;
                        infiniteNeeds.add(item);
                        addTo(baseNeeds, item, fromStock[i]);
                    } else {
                        BigInteger st = stock.finite(item);
                        BigInteger taken = d.min(st);
                        if (taken.signum() > 0) {
                            fromStock[i] = taken;
                            d = d.subtract(taken);
                            addTo(baseNeeds, item, taken);
                        }
                    }
                }
                BigInteger init = fromSurplus[i].add(fromStock[i]);
                if (init.signum() > 0) {
                    initialSupplied.put(item, init);
                }
            }
            remD[i] = d;
            if (d.signum() > 0) anyDemand = true;
        }

        if (!anyDemand) {
            for (int i = 0; i < k; i++) {
                if (fromStock[i].signum() > 0) {
                    steps.add(new CraftPlan.Step(members.get(i), 0L, CraftPlan.clampToLong(fromStock[i]),
                            cNodes[i].pattern().getClass().getSimpleName()));
                }
            }
            return;
        }

        // Compute exact minimum pattern craft counts c[0..m-1] satisfying M * c >= remD.
        BigInteger[] c = solveCycleCraftCountsBig(mat, remD);

        // Simulate execution to compute minimal borrowed working capital / seed recipe crafts.
        BigInteger[] inv = new BigInteger[k];
        BigInteger[] remC = new BigInteger[m];
        BigInteger[] borrowed = new BigInteger[k];
        BigInteger[] seedCrafts = new BigInteger[k];
        BigInteger[] extraStock = new BigInteger[k];
        boolean[] infiniteMember = new boolean[k];
        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            inv[i] = fromSurplus[i].add(fromStock[i]);
            borrowed[i] = BigInteger.ZERO;
            seedCrafts[i] = BigInteger.ZERO;
            infiniteMember[i] = stock.isInfinite(item);
            extraStock[i] = infiniteMember[i]
                    ? null
                    : stock.finite(item).subtract(fromStock[i]).max(BigInteger.ZERO);
        }
        System.arraycopy(c, 0, remC, 0, m);

        BigInteger[] activeRound = null;
        int safetyGuard = 0;
        while (true) {
            if (activeRound == null || allZeroBig(activeRound)) {
                // 1. O(1) macro-round fast-forward whenever inv can execute a balanced amplifying macro-round.
                boolean ff;
                do {
                    ff = false;
                    for (int r : mat.macroOrder) {
                        BigInteger[] u = mat.macroU[r];
                        BigInteger batch = null;
                        for (int p = 0; p < m; p++) {
                            if (u[p].signum() <= 0) continue;
                            BigInteger byP = remC[p].divide(u[p]);
                            batch = batch == null ? byP : batch.min(byP);
                        }
                        if (batch != null && batch.signum() > 0 && canExecuteRoundBig(inv, u, mat)) {
                            for (int p = 0; p < m; p++) {
                                if (u[p].signum() > 0) {
                                    remC[p] = remC[p].subtract(batch.multiply(u[p]));
                                }
                            }
                            for (int i = 0; i < k; i++) {
                                if (mat.macroNet[r][i].signum() > 0) {
                                    inv[i] = inv[i].add(batch.multiply(mat.macroNet[r][i]));
                                }
                            }
                            ff = true;
                        }
                    }
                } while (ff);

                if (allZeroBig(remC)) break;

                // 2. Focus on 1 bounded macro-round (or tail remC) and persist it until completed.
                activeRound = pickActiveRoundBig(remC, mat);
            }

            BigInteger[] roundRem = activeRound;

            // 3. Safe reservation drain (never steals an input needed by another deficit pattern in roundRem).
            if (drainSafeBig(inv, roundRem, remC, mat, false)) {
                continue;
            }

            if (allZeroBig(roundRem)) continue;
            if (allZeroBig(remC)) break;

            // 4. Stalled: select best stock borrow or seed recipe craft to unblock a pattern in roundRem.
            int fullStockChoice = -1;
            BigInteger fullStockNeed = null;
            BigInteger fullStockOneNeed = null;
            boolean fullStockDirect = false;
            int partialStockChoice = -1;
            BigInteger partialStockNeed = null;
            int seedRecipeChoice = -1;
            BigInteger seedRecipeNeed = null;

            long[] deficitReserve = computeDeficitOneCraftReserveBig(inv, roundRem, mat);

            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                int missingInputsForP = 0;
                int singleMissingItem = -1;
                for (int s = 0; s < k; s++) {
                    long cons = mat.consume[s][p];
                    if (cons <= 0L) continue;
                    long otherRes = deficitReserve[s] - (hasDeficitBig(p, inv, roundRem, mat) ? cons : 0L);
                    BigInteger reqS = BigInteger.valueOf(Math.max(cons, otherRes + cons));
                    if (inv[s].compareTo(reqS) < 0) {
                        missingInputsForP++;
                        singleMissingItem = s;
                    }
                }
                BigInteger batchCraftsP = computeUnblockCraftsBig(p, inv, roundRem, mat);
                for (int s = 0; s < k; s++) {
                    long cons = mat.consume[s][p];
                    if (cons <= 0L) continue;
                    long otherRes = deficitReserve[s] - (hasDeficitBig(p, inv, roundRem, mat) ? cons : 0L);
                    BigInteger oneCraftReq = BigInteger.valueOf(Math.max(cons, otherRes + cons));
                    if (inv[s].compareTo(oneCraftReq) >= 0) continue;
                    BigInteger oneNeed = oneCraftReq.subtract(inv[s]);
                    BigInteger multiReq = BigInteger.valueOf(otherRes).add(batchCraftsP.multiply(BigInteger.valueOf(cons)));
                    BigInteger batchNeed = multiReq.subtract(inv[s]).max(oneNeed);
                    boolean direct = (missingInputsForP == 1 && singleMissingItem == s);

                    if (infiniteMember[s] || extraStock[s].compareTo(oneNeed) >= 0) {
                        BigInteger take = infiniteMember[s] ? batchNeed : batchNeed.min(extraStock[s]);
                        if (fullStockChoice < 0
                                || (direct && !fullStockDirect)
                                || (direct == fullStockDirect && oneNeed.compareTo(fullStockOneNeed) < 0)) {
                            fullStockChoice = s;
                            fullStockNeed = take;
                            fullStockOneNeed = oneNeed;
                            fullStockDirect = direct;
                        }
                    } else if (extraStock[s].signum() > 0) {
                        if (partialStockChoice < 0 || s == 0) {
                            partialStockChoice = s;
                            partialStockNeed = oneNeed;
                        }
                    }
                    if (cNodes[s].seedRecipe() != null) {
                        if (seedRecipeChoice < 0 || s == 0 || oneNeed.compareTo(seedRecipeNeed) < 0) {
                            seedRecipeChoice = s;
                            seedRecipeNeed = oneNeed;
                        }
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
            } else if (drainSafeBig(inv, roundRem, remC, mat, true)) {
                // Non-safe 1-craft fallback when no stock/seed exists (resolves mutual reservation).
                continue;
            } else {
                // Truly unbootstrappable: compute accurate missing seed member & shortfall.
                MissingSeedBig ms = computeMissingSeedBig(inv, roundRem, mat, members, targetKey);
                int s = ms.memberIndex;
                BigInteger have = fromStock[s].add(borrowed[s]);
                BigInteger need = have.add(ms.shortfall);
                missing.add(new CraftPlan.Missing(members.get(s),
                        CraftPlan.clampToLong(need), CraftPlan.clampToLong(have)));
                return;
            }

            if (++safetyGuard > 250_000) {
                MissingSeedBig ms = computeMissingSeedBig(inv, roundRem, mat, members, targetKey);
                int s = ms.memberIndex;
                BigInteger have = fromStock[s].add(borrowed[s]);
                missing.add(new CraftPlan.Missing(members.get(s),
                        CraftPlan.clampToLong(have.add(ms.shortfall)), CraftPlan.clampToLong(have)));
                return;
            }
        }

        // Commit borrowed seeds, seed-recipe crafts, cycle pattern crafts, external inputs/outputs, and surplus.
        for (int p = 0; p < m; p++) {
            if (c[p].signum() <= 0) continue;
            IPatternDetails pat = cg.patterns().get(p);
            int repIdx = mat.bindingRow[p];
            CraftGraph.Node repNode = cNodes[repIdx];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[repIdx]);

            addTo(patternCrafts, pat, c[p]);
            for (int itemIdx : mat.itemsOfPattern[p]) {
                addTo(craftCounts, members.get(itemIdx), c[p]);
            }
            repNode.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));

            for (CraftGraph.InputEdge edge : repNode.inputs()) {
                if (memberSet.contains(edge.item())) continue;
                addTo(required, edge.item(), c[p].multiply(BigInteger.valueOf(edge.amountPerCraft())));
            }
            for (CraftGraph.InputEdge edge : repNode.cycleBackEdges()) {
                if (memberSet.contains(edge.item())) continue;
                addTo(required, edge.item(), c[p].multiply(BigInteger.valueOf(edge.amountPerCraft())));
            }
            for (Map.Entry<AEKey, Long> outE : repNode.sideOutputs().entrySet()) {
                if (memberSet.contains(outE.getKey())) continue; // internal SCC byproduct already credited in inv
                BigInteger outAmt = BigInteger.valueOf(outE.getValue()).multiply(c[p]);
                if (nodeDeps.contains(outE.getKey())) {
                    addTo(cyclicReturns, outE.getKey(), outAmt);
                } else {
                    addTo(surplusPool, outE.getKey(), outAmt);
                }
            }
        }

        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            CraftGraph.Node n = cNodes[i];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[i]);

            if (borrowed[i].signum() > 0) {
                addTo(baseNeeds, item, borrowed[i]);
            }
            if (seedCrafts[i].signum() > 0 && n.seedRecipe() != null) {
                CraftGraph.SeedRecipe seed = n.seedRecipe();
                addTo(craftCounts, item, seedCrafts[i]);
                addTo(patternCrafts, seed.pattern(), seedCrafts[i]);
                seed.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));
                for (CraftGraph.InputEdge edge : seed.inputs()) {
                    addTo(required, edge.item(), seedCrafts[i].multiply(BigInteger.valueOf(edge.amountPerCraft())));
                }
                for (Map.Entry<AEKey, Long> outE : seed.sideOutputs().entrySet()) {
                    BigInteger outAmt = BigInteger.valueOf(outE.getValue()).multiply(seedCrafts[i]);
                    if (nodeDeps.contains(outE.getKey())) {
                        addTo(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addTo(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }

            BigInteger endingSurplus = inv[i].subtract(grossD[i]);
            if (endingSurplus.signum() > 0) {
                addTo(surplusPool, item, endingSurplus);
            }

            BigInteger totalCraftsI = c[mat.patternOfItem[i]].add(seedCrafts[i]);
            BigInteger totalStockI = fromStock[i].add(borrowed[i]);
            if (totalCraftsI.signum() > 0 || totalStockI.signum() > 0) {
                steps.add(new CraftPlan.Step(item, CraftPlan.clampToLong(totalCraftsI),
                        CraftPlan.clampToLong(totalStockI), n.pattern().getClass().getSimpleName()));
            }
        }
    }

    private static BigInteger[] solveCycleCraftCountsBig(CycleMatrix mat, BigInteger[] remD) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        BigInteger[] c = new BigInteger[m];

        // Exact lower bound: c >= ceil(M_sq^{-1} * remD_binding)
        for (int p = 0; p < m; p++) {
            BigInteger sum = BigInteger.ZERO;
            for (int q = 0; q < m; q++) {
                BigInteger dQ = remD[mat.bindingRow[q]];
                if (dQ.signum() > 0 && mat.adj[p][q].signum() > 0) {
                    sum = sum.add(mat.adj[p][q].multiply(dQ));
                }
            }
            c[p] = ceilDiv(sum, mat.det);
            for (int itemIdx : mat.itemsOfPattern[p]) {
                if (remD[itemIdx].signum() > 0) {
                    long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                    c[p] = c[p].max(ceilDiv(remD[itemIdx], BigInteger.valueOf(diag)));
                }
            }
        }

        if (mat.isZMatrix) {
            for (int iter = 0; iter < 10_000; iter++) {
                BigInteger[] cOld = c.clone();
                BigInteger[] baseMargin = new BigInteger[m];
                boolean changed = false;

                for (int p = 0; p < m; p++) {
                    BigInteger bestReq = c[p];
                    BigInteger bestBase = null;
                    for (int itemIdx : mat.itemsOfPattern[p]) {
                        long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                        BigInteger needI = remD[itemIdx];
                        for (int q = 0; q < m; q++) {
                            if (q == p) continue;
                            long netIn = mat.consume[itemIdx][q] - mat.produce[itemIdx][q];
                            if (netIn > 0L && c[q].signum() > 0) {
                                needI = needI.add(c[q].multiply(BigInteger.valueOf(netIn)));
                            }
                        }
                        BigInteger diagBig = BigInteger.valueOf(diag);
                        BigInteger req = ceilDiv(needI, diagBig);
                        if (req.compareTo(bestReq) > 0) {
                            bestReq = req;
                            bestBase = needI.subtract(diagBig.multiply(req.subtract(BigInteger.ONE)));
                        }
                    }
                    if (bestReq.compareTo(c[p]) > 0) {
                        c[p] = bestReq;
                        baseMargin[p] = bestBase;
                        changed = true;
                    }
                }
                if (!changed) break;

                // Exact O(1) affine Gauss-Seidel jump (proven <= c*).
                if (m == k) {
                    BigInteger[] delta = new BigInteger[m];
                    for (int p = 0; p < m; p++) {
                        delta[p] = c[p].subtract(cOld[p]);
                    }
                    BigInteger jump = null;
                    for (int p = 0; p < m; p++) {
                        if (delta[p].signum() <= 0 || baseMargin[p] == null) continue;
                        int itemIdx = mat.bindingRow[p];
                        BigInteger mDeltaP = BigInteger.ZERO;
                        for (int q = 0; q < m; q++) {
                            long coeff = mat.produce[itemIdx][q] - mat.consume[itemIdx][q];
                            if (coeff != 0L && delta[q].signum() > 0) {
                                mDeltaP = mDeltaP.add(delta[q].multiply(BigInteger.valueOf(coeff)));
                            }
                        }
                        if (mDeltaP.signum() > 0) {
                            BigInteger maxT = baseMargin[p].subtract(BigInteger.ONE).divide(mDeltaP);
                            jump = jump == null ? maxT : jump.min(maxT);
                        }
                    }
                    if (jump != null && jump.signum() > 0) {
                        for (int p = 0; p < m; p++) {
                            if (delta[p].signum() > 0) {
                                c[p] = c[p].add(jump.multiply(delta[p]));
                            }
                        }
                    }
                }
            }
        } else {
            // General non-Z-matrix (with internal side-outputs): add ceil(M^{-1} * deficit).
            for (int iter = 0; iter < 256; iter++) {
                BigInteger[] def = new BigInteger[k];
                boolean anyDef = false;
                for (int i = 0; i < k; i++) {
                    BigInteger net = BigInteger.ZERO;
                    for (int p = 0; p < m; p++) {
                        long coeff = mat.produce[i][p] - mat.consume[i][p];
                        if (coeff != 0L && c[p].signum() > 0) {
                            net = net.add(c[p].multiply(BigInteger.valueOf(coeff)));
                        }
                    }
                    BigInteger d = remD[i].subtract(net);
                    if (d.signum() > 0) {
                        def[i] = d;
                        anyDef = true;
                    } else {
                        def[i] = BigInteger.ZERO;
                    }
                }
                if (!anyDef) break;

                boolean bumped = false;
                for (int p = 0; p < m; p++) {
                    BigInteger sum = BigInteger.ZERO;
                    for (int q = 0; q < m; q++) {
                        BigInteger dQ = def[mat.bindingRow[q]];
                        if (dQ.signum() > 0 && mat.adj[p][q].signum() > 0) {
                            sum = sum.add(mat.adj[p][q].multiply(dQ));
                        }
                    }
                    BigInteger addP = ceilDiv(sum, mat.det);
                    for (int itemIdx : mat.itemsOfPattern[p]) {
                        if (def[itemIdx].signum() > 0) {
                            long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                            addP = addP.max(ceilDiv(def[itemIdx], BigInteger.valueOf(diag)));
                        }
                    }
                    if (addP.signum() > 0) {
                        c[p] = c[p].add(addP);
                        bumped = true;
                    }
                }
                if (!bumped) {
                    for (int i = 0; i < k; i++) {
                        if (def[i].signum() > 0) {
                            int p = mat.patternOfItem[i];
                            c[p] = c[p].add(BigInteger.ONE);
                            break;
                        }
                    }
                }
            }
        }
        return c;
    }

    private static boolean allZeroBig(BigInteger[] arr) {
        for (BigInteger v : arr) {
            if (v.signum() > 0) return false;
        }
        return true;
    }

    private static BigInteger[] pickActiveRoundBig(BigInteger[] remC, CycleMatrix mat) {
        int m = mat.patternCount;
        for (int r : mat.macroOrder) {
            BigInteger[] u = mat.macroU[r];
            boolean fits = true;
            for (int p = 0; p < m; p++) {
                if (remC[p].compareTo(u[p]) < 0) {
                    fits = false;
                    break;
                }
            }
            if (fits) {
                return u.clone();
            }
        }
        return remC.clone();
    }

    private static boolean canExecuteRoundBig(BigInteger[] inv, BigInteger[] u, CycleMatrix mat) {
        BigInteger[] simInv = inv.clone();
        BigInteger[] simRem = u.clone();
        drainSafeBig(simInv, simRem, null, mat, false);
        if (!allZeroBig(simRem)) {
            while (drainSafeBig(simInv, simRem, null, mat, true)) {
                drainSafeBig(simInv, simRem, null, mat, false);
                if (allZeroBig(simRem)) break;
            }
        }
        return allZeroBig(simRem);
    }

    private static boolean hasDeficitBig(int p, BigInteger[] inv, BigInteger[] roundRem, CycleMatrix mat) {
        int m = mat.patternCount;
        for (int i = 0; i < mat.itemCount; i++) {
            if (mat.produce[i][p] <= 0L) continue;
            BigInteger needI = BigInteger.ZERO;
            for (int q = 0; q < m; q++) {
                if (mat.consume[i][q] > 0L && roundRem[q].signum() > 0) {
                    needI = needI.add(roundRem[q].multiply(BigInteger.valueOf(mat.consume[i][q])));
                }
            }
            if (inv[i].compareTo(needI) < 0) {
                return true;
            }
        }
        return false;
    }

    private static long[] computeDeficitOneCraftReserveBig(BigInteger[] inv, BigInteger[] roundRem, CycleMatrix mat) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        long[] res = new long[k];
        for (int q = 0; q < m; q++) {
            if (roundRem[q].signum() <= 0 || !hasDeficitBig(q, inv, roundRem, mat)) continue;
            for (int i = 0; i < k; i++) {
                if (mat.consume[i][q] > 0L) {
                    res[i] = Math.addExact(res[i], mat.consume[i][q]);
                }
            }
        }
        return res;
    }

    private static boolean drainSafeBig(
            BigInteger[] inv,
            BigInteger[] roundRem,
            @Nullable BigInteger[] realRem,
            CycleMatrix mat,
            boolean singleStepFallback
    ) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        boolean anyProgressed = false;

        if (singleStepFallback) {
            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                boolean canOne = true;
                for (int i = 0; i < k; i++) {
                    if (mat.consume[i][p] > 0L && inv[i].compareTo(BigInteger.valueOf(mat.consume[i][p])) < 0) {
                        canOne = false;
                        break;
                    }
                }
                if (canOne) {
                    applyCraftsBig(p, BigInteger.ONE, inv, roundRem, realRem, mat);
                    return true;
                }
            }
            return false;
        }

        boolean progressed = true;
        while (progressed) {
            progressed = false;
            long[] deficitReserve = computeDeficitOneCraftReserveBig(inv, roundRem, mat);
            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                boolean pDeficit = hasDeficitBig(p, inv, roundRem, mat);
                BigInteger firable = roundRem[p];
                for (int i = 0; i < k; i++) {
                    long cons = mat.consume[i][p];
                    if (cons <= 0L) continue;
                    long otherRes = mat.produce[i][p] >= cons
                            ? 0L
                            : (deficitReserve[i] - (pDeficit ? cons : 0L));
                    BigInteger avail = otherRes > 0L ? inv[i].subtract(BigInteger.valueOf(otherRes)) : inv[i];
                    if (avail.signum() <= 0) {
                        firable = BigInteger.ZERO;
                        break;
                    }
                    BigInteger byI = avail.divide(BigInteger.valueOf(cons));
                    if (byI.compareTo(firable) < 0) {
                        firable = byI;
                        if (firable.signum() == 0) break;
                    }
                }
                if (firable.signum() > 0) {
                    applyCraftsBig(p, firable, inv, roundRem, realRem, mat);
                    progressed = true;
                    anyProgressed = true;
                }
            }
        }
        return anyProgressed;
    }

    private static void applyCraftsBig(
            int p,
            BigInteger count,
            BigInteger[] inv,
            BigInteger[] roundRem,
            @Nullable BigInteger[] realRem,
            CycleMatrix mat
    ) {
        roundRem[p] = roundRem[p].subtract(count);
        if (realRem != null) {
            realRem[p] = realRem[p].subtract(count);
        }
        for (int i = 0; i < mat.itemCount; i++) {
            long net = mat.produce[i][p] - mat.consume[i][p];
            if (net != 0L) {
                inv[i] = inv[i].add(count.multiply(BigInteger.valueOf(net)));
            }
        }
    }

    private static BigInteger computeUnblockCraftsBig(int p, BigInteger[] inv, BigInteger[] roundRem, CycleMatrix mat) {
        BigInteger best = null;
        for (int i = 0; i < mat.itemCount; i++) {
            long prod = mat.produce[i][p];
            if (prod <= 0L) continue;
            for (int q = 0; q < mat.patternCount; q++) {
                if (q == p || roundRem[q].signum() <= 0) continue;
                long cons = mat.consume[i][q];
                if (cons > 0L && inv[i].compareTo(BigInteger.valueOf(cons)) < 0) {
                    BigInteger crafts = ceilDiv(BigInteger.valueOf(cons).subtract(inv[i]), BigInteger.valueOf(prod));
                    best = best == null ? crafts : best.min(crafts);
                }
            }
        }
        if (best == null || best.signum() <= 0) return BigInteger.ONE;
        return best.min(roundRem[p]);
    }

    private record MissingSeedBig(int memberIndex, BigInteger shortfall) {}

    private static MissingSeedBig computeMissingSeedBig(
            BigInteger[] inv,
            BigInteger[] roundRem,
            CycleMatrix mat,
            List<AEKey> members,
            AEKey targetKey
    ) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        List<Integer> candidates = new ArrayList<>(k);
        int targetIdx = members.indexOf(targetKey);
        if (targetIdx >= 0) candidates.add(targetIdx);
        for (int i = 0; i < k; i++) {
            if (i != targetIdx) candidates.add(i);
        }

        for (int cand : candidates) {
            BigInteger[] simInv = inv.clone();
            BigInteger[] simRem = roundRem.clone();
            BigInteger added = BigInteger.ZERO;
            boolean ok = true;
            for (int step = 0; step < 50_000; step++) {
                drainSafeBig(simInv, simRem, null, mat, false);
                if (allZeroBig(simRem)) break;

                // Find a pattern p in simRem that consumes cand and is blocked on cand.
                BigInteger needCand = null;
                long[] defRes = computeDeficitOneCraftReserveBig(simInv, simRem, mat);
                for (int p = 0; p < m; p++) {
                    if (simRem[p].signum() <= 0 || mat.consume[cand][p] <= 0L) continue;
                    long cons = mat.consume[cand][p];
                    long otherRes = defRes[cand] - (hasDeficitBig(p, simInv, simRem, mat) ? cons : 0L);
                    BigInteger req = BigInteger.valueOf(Math.max(cons, otherRes + cons));
                    if (simInv[cand].compareTo(req) < 0) {
                        BigInteger n = req.subtract(simInv[cand]);
                        needCand = needCand == null ? n : needCand.min(n);
                    }
                }
                if (needCand == null) {
                    if (drainSafeBig(simInv, simRem, null, mat, true)) {
                        continue;
                    }
                    ok = false;
                    break;
                }
                simInv[cand] = simInv[cand].add(needCand);
                added = added.add(needCand);
            }
            if (ok && allZeroBig(simRem) && added.signum() > 0) {
                return new MissingSeedBig(cand, added);
            }
        }

        // Fallback if no single member suffices alone (e.g. disconnected seed requirements)
        for (int p = 0; p < m; p++) {
            if (roundRem[p].signum() <= 0) continue;
            for (int i = 0; i < k; i++) {
                if (mat.consume[i][p] > 0L) {
                    BigInteger need = BigInteger.valueOf(mat.consume[i][p]).subtract(inv[i]);
                    if (need.signum() > 0) {
                        return new MissingSeedBig(i, need);
                    }
                }
            }
        }
        return new MissingSeedBig(0, BigInteger.ONE);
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

    private static final class HugeStockCache implements CraftGraph.StockProbe {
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

        @Override
        public boolean isInfinite(AEKey key) {
            resolve(key);
            return infiniteCache.contains(key);
        }

        @Override
        public boolean hasPositiveStock(AEKey key) {
            return isInfinite(key) || finite(key).signum() > 0;
        }

        @Override
        public long stockScore(AEKey key) {
            if (isInfinite(key)) return Long.MAX_VALUE;
            return finite(key).clampToLong();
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
        CycleMatrix mat = cg.matrix();
        int k = mat.itemCount;
        int m = mat.patternCount;
        Set<AEKey> memberSet = new HashSet<>(members);

        CraftGraph.Node[] cNodes = new CraftGraph.Node[k];
        int[] cNodeIdx = new int[k];
        HugeCount[] grossD = new HugeCount[k];
        HugeCount[] fromSurplus = new HugeCount[k];
        HugeCount[] fromStock = new HugeCount[k];
        HugeCount[] remD = new HugeCount[k];
        boolean anyDemand = false;

        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            int idx = indexByItem.get(item);
            cNodeIdx[i] = idx;
            cNodes[i] = allNodes.get(idx);

            HugeCount d = required.getOrDefault(item, HugeCount.ZERO);
            HugeCount cycRet = cyclicReturns.getOrDefault(item, HugeCount.ZERO);
            if (cycRet.signum() > 0) {
                addToHuge(surplusPool, item, cycRet);
            }
            grossD[i] = d;
            fromSurplus[i] = HugeCount.ZERO;
            fromStock[i] = HugeCount.ZERO;

            if (d.signum() > 0) {
                HugeCount availSurplus = surplusPool.getOrDefault(item, HugeCount.ZERO);
                HugeCount fs = d.min(availSurplus);
                if (fs.signum() > 0) {
                    surplusPool.put(item, availSurplus.subtract(fs));
                    fromSurplus[i] = fs;
                    d = d.subtract(fs);
                }
                if (d.signum() > 0 && !item.equals(targetKey)) {
                    if (stock.isInfinite(item)) {
                        fromStock[i] = d;
                        d = HugeCount.ZERO;
                        infiniteNeeds.add(item);
                        addToHuge(baseNeeds, item, fromStock[i]);
                    } else {
                        HugeCount st = stock.finite(item);
                        HugeCount taken = d.min(st);
                        if (taken.signum() > 0) {
                            fromStock[i] = taken;
                            d = d.subtract(taken);
                            addToHuge(baseNeeds, item, taken);
                        }
                    }
                }
                HugeCount init = fromSurplus[i].add(fromStock[i]);
                if (init.signum() > 0) {
                    initialSupplied.put(item, init);
                }
            }
            remD[i] = d;
            if (d.signum() > 0) anyDemand = true;
        }

        if (!anyDemand) {
            return;
        }

        // Compute exact minimum pattern craft counts c[0..m-1] satisfying M * c >= remD.
        HugeCount[] c = solveCycleCraftCountsHuge(mat, remD);

        HugeCount[] inv = new HugeCount[k];
        HugeCount[] remC = new HugeCount[m];
        HugeCount[] borrowed = new HugeCount[k];
        HugeCount[] seedCrafts = new HugeCount[k];
        HugeCount[] extraStock = new HugeCount[k];
        boolean[] infiniteMember = new boolean[k];
        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            inv[i] = fromSurplus[i].add(fromStock[i]);
            borrowed[i] = HugeCount.ZERO;
            seedCrafts[i] = HugeCount.ZERO;
            infiniteMember[i] = stock.isInfinite(item);
            extraStock[i] = infiniteMember[i]
                    ? null
                    : stock.finite(item).subtract(fromStock[i]).max(HugeCount.ZERO);
        }
        System.arraycopy(c, 0, remC, 0, m);

        HugeCount[] activeRound = null;
        int safetyGuard = 0;
        while (true) {
            if (activeRound == null || allZeroHuge(activeRound)) {
                // 1. O(1) macro-round fast-forward for arbitrarily huge orders (1e100000, avogadroTower, etc.).
                boolean ff;
                do {
                    ff = false;
                    for (int r : mat.macroOrder) {
                        BigInteger[] u = mat.macroU[r];
                        HugeCount batch = null;
                        for (int p = 0; p < m; p++) {
                            if (u[p].signum() <= 0) continue;
                            HugeCount byP = divideFloorHugeSafe(remC[p], u[p]);
                            batch = batch == null ? byP : batch.min(byP);
                        }
                        if (batch != null && batch.signum() > 0 && canExecuteRoundHuge(inv, u, mat)) {
                            for (int p = 0; p < m; p++) {
                                if (u[p].signum() > 0) {
                                    remC[p] = remC[p].subtract(batch.multiply(u[p]));
                                }
                            }
                            for (int i = 0; i < k; i++) {
                                if (mat.macroNet[r][i].signum() > 0) {
                                    inv[i] = inv[i].add(batch.multiply(mat.macroNet[r][i]));
                                }
                            }
                            ff = true;
                        }
                    }
                } while (ff);

                if (allZeroHuge(remC)) break;

                // 2. Focus on 1 bounded macro-round (or tail remC) and persist it until completed.
                activeRound = pickActiveRoundHuge(remC, mat);
            }

            HugeCount[] roundRem = activeRound;

            // 3. Safe reservation drain.
            if (drainSafeHuge(inv, roundRem, remC, mat, false)) {
                continue;
            }

            if (allZeroHuge(roundRem)) continue;
            if (allZeroHuge(remC)) break;

            // 4. Stalled: select best stock borrow or seed recipe craft.
            int fullStockChoice = -1;
            HugeCount fullStockNeed = null;
            HugeCount fullStockOneNeed = null;
            boolean fullStockDirect = false;
            int partialStockChoice = -1;
            HugeCount partialStockNeed = null;
            int seedRecipeChoice = -1;
            HugeCount seedRecipeNeed = null;

            long[] deficitReserve = computeDeficitOneCraftReserveHuge(inv, roundRem, mat);

            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                int missingInputsForP = 0;
                int singleMissingItem = -1;
                for (int s = 0; s < k; s++) {
                    long cons = mat.consume[s][p];
                    if (cons <= 0L) continue;
                    long otherRes = deficitReserve[s] - (hasDeficitHuge(p, inv, roundRem, mat) ? cons : 0L);
                    HugeCount reqS = HugeCount.of(Math.max(cons, otherRes + cons));
                    if (inv[s].compareTo(reqS) < 0) {
                        missingInputsForP++;
                        singleMissingItem = s;
                    }
                }
                HugeCount batchCraftsP = computeUnblockCraftsHuge(p, inv, roundRem, mat);
                for (int s = 0; s < k; s++) {
                    long cons = mat.consume[s][p];
                    if (cons <= 0L) continue;
                    long otherRes = deficitReserve[s] - (hasDeficitHuge(p, inv, roundRem, mat) ? cons : 0L);
                    HugeCount oneCraftReq = HugeCount.of(Math.max(cons, otherRes + cons));
                    if (inv[s].compareTo(oneCraftReq) >= 0) continue;
                    HugeCount oneNeed = oneCraftReq.subtract(inv[s]);
                    HugeCount multiReq = HugeCount.of(otherRes).add(batchCraftsP.multiply(cons));
                    HugeCount batchNeed = multiReq.subtract(inv[s]).max(oneNeed);
                    boolean direct = (missingInputsForP == 1 && singleMissingItem == s);

                    if (infiniteMember[s] || extraStock[s].compareTo(oneNeed) >= 0) {
                        HugeCount take = infiniteMember[s] ? batchNeed : batchNeed.min(extraStock[s]);
                        if (fullStockChoice < 0
                                || (direct && !fullStockDirect)
                                || (direct == fullStockDirect && oneNeed.compareTo(fullStockOneNeed) < 0)) {
                            fullStockChoice = s;
                            fullStockNeed = take;
                            fullStockOneNeed = oneNeed;
                            fullStockDirect = direct;
                        }
                    } else if (extraStock[s].signum() > 0) {
                        if (partialStockChoice < 0 || s == 0) {
                            partialStockChoice = s;
                            partialStockNeed = oneNeed;
                        }
                    }
                    if (cNodes[s].seedRecipe() != null) {
                        if (seedRecipeChoice < 0 || s == 0 || oneNeed.compareTo(seedRecipeNeed) < 0) {
                            seedRecipeChoice = s;
                            seedRecipeNeed = oneNeed;
                        }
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
            } else if (drainSafeHuge(inv, roundRem, remC, mat, true)) {
                continue;
            } else {
                MissingSeedHuge ms = computeMissingSeedHuge(inv, roundRem, mat, members, targetKey);
                int s = ms.memberIndex;
                HugeCount have = fromStock[s].add(borrowed[s]);
                missing.add(new HugeCraftPlan.Missing(members.get(s), have.add(ms.shortfall), have));
                return;
            }

            if (++safetyGuard > 250_000) {
                MissingSeedHuge ms = computeMissingSeedHuge(inv, roundRem, mat, members, targetKey);
                int s = ms.memberIndex;
                HugeCount have = fromStock[s].add(borrowed[s]);
                missing.add(new HugeCraftPlan.Missing(members.get(s), have.add(ms.shortfall), have));
                return;
            }
        }

        // Commit pattern crafts, external inputs/outputs, borrowed seeds, seed crafts, and surplus.
        for (int p = 0; p < m; p++) {
            if (c[p].signum() <= 0) continue;
            IPatternDetails pat = cg.patterns().get(p);
            int repIdx = mat.bindingRow[p];
            CraftGraph.Node repNode = cNodes[repIdx];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[repIdx]);

            addToHuge(patternCrafts, pat, c[p]);
            for (int itemIdx : mat.itemsOfPattern[p]) {
                addToHuge(craftCounts, members.get(itemIdx), c[p]);
            }
            repNode.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));

            for (CraftGraph.InputEdge edge : repNode.inputs()) {
                if (memberSet.contains(edge.item())) continue;
                addToHuge(required, edge.item(), c[p].multiply(edge.amountPerCraft()));
            }
            for (CraftGraph.InputEdge edge : repNode.cycleBackEdges()) {
                if (memberSet.contains(edge.item())) continue;
                addToHuge(required, edge.item(), c[p].multiply(edge.amountPerCraft()));
            }
            for (Map.Entry<AEKey, Long> outE : repNode.sideOutputs().entrySet()) {
                if (memberSet.contains(outE.getKey())) continue;
                HugeCount outAmt = c[p].multiply(outE.getValue());
                if (nodeDeps.contains(outE.getKey())) {
                    addToHuge(cyclicReturns, outE.getKey(), outAmt);
                } else {
                    addToHuge(surplusPool, outE.getKey(), outAmt);
                }
            }
        }

        for (int i = 0; i < k; i++) {
            AEKey item = members.get(i);
            CraftGraph.Node n = cNodes[i];
            Set<AEKey> nodeDeps = deps.get(cNodeIdx[i]);

            if (borrowed[i].signum() > 0) {
                addToHuge(baseNeeds, item, borrowed[i]);
            }
            if (seedCrafts[i].signum() > 0 && n.seedRecipe() != null) {
                CraftGraph.SeedRecipe seed = n.seedRecipe();
                addToHuge(craftCounts, item, seedCrafts[i]);
                addToHuge(patternCrafts, seed.pattern(), seedCrafts[i]);
                seed.retained().forEach((rk, rq) -> catalysts.merge(rk, BigInteger.valueOf(rq), BigInteger::max));
                for (CraftGraph.InputEdge edge : seed.inputs()) {
                    addToHuge(required, edge.item(), seedCrafts[i].multiply(edge.amountPerCraft()));
                }
                for (Map.Entry<AEKey, Long> outE : seed.sideOutputs().entrySet()) {
                    HugeCount outAmt = seedCrafts[i].multiply(outE.getValue());
                    if (nodeDeps.contains(outE.getKey())) {
                        addToHuge(cyclicReturns, outE.getKey(), outAmt);
                    } else {
                        addToHuge(surplusPool, outE.getKey(), outAmt);
                    }
                }
            }

            HugeCount endingSurplus = inv[i].subtract(grossD[i]);
            if (endingSurplus.signum() > 0) {
                addToHuge(surplusPool, item, endingSurplus);
            }
        }
    }

    private static HugeCount divideCeilingHugeSafe(HugeCount numerator, BigInteger divisor) {
        if (numerator.signum() <= 0) return HugeCount.ZERO;
        if (divisor.equals(BigInteger.ONE)) return numerator;
        if (divisor.bitLength() > 60) {
            BigInteger small = numerator.toBigIntegerOrNull(50_000);
            if (small != null) {
                return HugeCount.of(ceilDiv(small, divisor));
            }
        }
        return numerator.divideCeiling(divisor);
    }

    private static HugeCount divideFloorHugeSafe(HugeCount numerator, BigInteger divisor) {
        if (numerator.signum() <= 0) return HugeCount.ZERO;
        if (divisor.equals(BigInteger.ONE)) return numerator;
        if (divisor.bitLength() > 60) {
            BigInteger small = numerator.toBigIntegerOrNull(50_000);
            if (small != null) {
                return HugeCount.of(small.divide(divisor));
            }
        }
        return numerator.divideFloor(divisor);
    }

    private static HugeCount[] solveCycleCraftCountsHuge(CycleMatrix mat, HugeCount[] remD) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        HugeCount[] c = new HugeCount[m];

        for (int p = 0; p < m; p++) {
            HugeCount sum = HugeCount.ZERO;
            for (int q = 0; q < m; q++) {
                HugeCount dQ = remD[mat.bindingRow[q]];
                if (dQ.signum() > 0 && mat.adj[p][q].signum() > 0) {
                    sum = sum.add(dQ.multiply(mat.adj[p][q]));
                }
            }
            c[p] = divideCeilingHugeSafe(sum, mat.det);
            for (int itemIdx : mat.itemsOfPattern[p]) {
                if (remD[itemIdx].signum() > 0) {
                    long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                    c[p] = c[p].max(remD[itemIdx].divideCeiling(diag));
                }
            }
        }

        if (mat.isZMatrix) {
            for (int iter = 0; iter < 10_000; iter++) {
                HugeCount[] cOld = c.clone();
                long[] baseMargin = new long[m];
                boolean changed = false;

                for (int p = 0; p < m; p++) {
                    HugeCount bestReq = c[p];
                    long bestBase = 0L;
                    for (int itemIdx : mat.itemsOfPattern[p]) {
                        long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                        HugeCount needI = remD[itemIdx];
                        for (int q = 0; q < m; q++) {
                            if (q == p) continue;
                            long netIn = mat.consume[itemIdx][q] - mat.produce[itemIdx][q];
                            if (netIn > 0L && c[q].signum() > 0) {
                                needI = needI.add(c[q].multiply(netIn));
                            }
                        }
                        HugeCount req = needI.divideCeiling(diag);
                        if (req.compareTo(bestReq) > 0) {
                            bestReq = req;
                            long rem = needI.remainder(diag);
                            bestBase = rem == 0L ? diag : rem;
                        }
                    }
                    if (bestReq.compareTo(c[p]) > 0) {
                        c[p] = bestReq;
                        baseMargin[p] = bestBase;
                        changed = true;
                    }
                }
                if (!changed) break;

                if (m == k) {
                    BigInteger[] delta = new BigInteger[m];
                    boolean allSmall = true;
                    for (int p = 0; p < m; p++) {
                        BigInteger dBig = c[p].subtract(cOld[p]).toBigIntegerOrNull(2000);
                        if (dBig == null) {
                            allSmall = false;
                            break;
                        }
                        delta[p] = dBig;
                    }
                    if (allSmall) {
                        BigInteger jump = null;
                        for (int p = 0; p < m; p++) {
                            if (delta[p].signum() <= 0 || baseMargin[p] <= 0L) continue;
                            int itemIdx = mat.bindingRow[p];
                            BigInteger mDeltaP = BigInteger.ZERO;
                            for (int q = 0; q < m; q++) {
                                long coeff = mat.produce[itemIdx][q] - mat.consume[itemIdx][q];
                                if (coeff != 0L && delta[q].signum() > 0) {
                                    mDeltaP = mDeltaP.add(delta[q].multiply(BigInteger.valueOf(coeff)));
                                }
                            }
                            if (mDeltaP.signum() > 0) {
                                BigInteger maxT = BigInteger.valueOf(baseMargin[p] - 1L).divide(mDeltaP);
                                jump = jump == null ? maxT : jump.min(maxT);
                            }
                        }
                        if (jump != null && jump.signum() > 0) {
                            for (int p = 0; p < m; p++) {
                                if (delta[p].signum() > 0) {
                                    c[p] = c[p].add(jump.multiply(delta[p]));
                                }
                            }
                        }
                    }
                }
            }
        } else {
            for (int iter = 0; iter < 256; iter++) {
                HugeCount[] def = new HugeCount[k];
                boolean anyDef = false;
                for (int i = 0; i < k; i++) {
                    HugeCount net = HugeCount.ZERO;
                    for (int p = 0; p < m; p++) {
                        long coeff = mat.produce[i][p] - mat.consume[i][p];
                        if (coeff != 0L && c[p].signum() > 0) {
                            net = net.add(c[p].multiply(coeff));
                        }
                    }
                    HugeCount d = remD[i].subtract(net);
                    if (d.signum() > 0) {
                        def[i] = d;
                        anyDef = true;
                    } else {
                        def[i] = HugeCount.ZERO;
                    }
                }
                if (!anyDef) break;

                boolean bumped = false;
                for (int p = 0; p < m; p++) {
                    HugeCount sum = HugeCount.ZERO;
                    for (int q = 0; q < m; q++) {
                        HugeCount dQ = def[mat.bindingRow[q]];
                        if (dQ.signum() > 0 && mat.adj[p][q].signum() > 0) {
                            sum = sum.add(dQ.multiply(mat.adj[p][q]));
                        }
                    }
                    HugeCount addP = divideCeilingHugeSafe(sum, mat.det);
                    for (int itemIdx : mat.itemsOfPattern[p]) {
                        if (def[itemIdx].signum() > 0) {
                            long diag = mat.produce[itemIdx][p] - mat.consume[itemIdx][p];
                            addP = addP.max(def[itemIdx].divideCeiling(diag));
                        }
                    }
                    if (addP.signum() > 0) {
                        c[p] = c[p].add(addP);
                        bumped = true;
                    }
                }
                if (!bumped) {
                    for (int i = 0; i < k; i++) {
                        if (def[i].signum() > 0) {
                            int p = mat.patternOfItem[i];
                            c[p] = c[p].add(1L);
                            break;
                        }
                    }
                }
            }
        }
        return c;
    }

    private static boolean allZeroHuge(HugeCount[] arr) {
        for (HugeCount v : arr) {
            if (v.signum() > 0) return false;
        }
        return true;
    }

    private static HugeCount[] pickActiveRoundHuge(HugeCount[] remC, CycleMatrix mat) {
        int m = mat.patternCount;
        for (int r : mat.macroOrder) {
            BigInteger[] u = mat.macroU[r];
            boolean fits = true;
            for (int p = 0; p < m; p++) {
                if (remC[p].compareTo(HugeCount.of(u[p])) < 0) {
                    fits = false;
                    break;
                }
            }
            if (fits) {
                HugeCount[] res = new HugeCount[m];
                for (int p = 0; p < m; p++) res[p] = HugeCount.of(u[p]);
                return res;
            }
        }
        return remC.clone();
    }

    private static boolean canExecuteRoundHuge(HugeCount[] inv, BigInteger[] u, CycleMatrix mat) {
        HugeCount[] simInv = inv.clone();
        HugeCount[] simRem = new HugeCount[mat.patternCount];
        for (int p = 0; p < mat.patternCount; p++) {
            simRem[p] = HugeCount.of(u[p]);
        }
        drainSafeHuge(simInv, simRem, null, mat, false);
        if (!allZeroHuge(simRem)) {
            while (drainSafeHuge(simInv, simRem, null, mat, true)) {
                drainSafeHuge(simInv, simRem, null, mat, false);
                if (allZeroHuge(simRem)) break;
            }
        }
        return allZeroHuge(simRem);
    }

    private static boolean hasDeficitHuge(int p, HugeCount[] inv, HugeCount[] roundRem, CycleMatrix mat) {
        int m = mat.patternCount;
        for (int i = 0; i < mat.itemCount; i++) {
            if (mat.produce[i][p] <= 0L) continue;
            HugeCount needI = HugeCount.ZERO;
            for (int q = 0; q < m; q++) {
                if (mat.consume[i][q] > 0L && roundRem[q].signum() > 0) {
                    needI = needI.add(roundRem[q].multiply(mat.consume[i][q]));
                }
            }
            if (inv[i].compareTo(needI) < 0) {
                return true;
            }
        }
        return false;
    }

    private static long[] computeDeficitOneCraftReserveHuge(HugeCount[] inv, HugeCount[] roundRem, CycleMatrix mat) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        long[] res = new long[k];
        for (int q = 0; q < m; q++) {
            if (roundRem[q].signum() <= 0 || !hasDeficitHuge(q, inv, roundRem, mat)) continue;
            for (int i = 0; i < k; i++) {
                if (mat.consume[i][q] > 0L) {
                    res[i] = Math.addExact(res[i], mat.consume[i][q]);
                }
            }
        }
        return res;
    }

    private static boolean drainSafeHuge(
            HugeCount[] inv,
            HugeCount[] roundRem,
            @Nullable HugeCount[] realRem,
            CycleMatrix mat,
            boolean singleStepFallback
    ) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        boolean anyProgressed = false;

        if (singleStepFallback) {
            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                boolean canOne = true;
                for (int i = 0; i < k; i++) {
                    if (mat.consume[i][p] > 0L && inv[i].compareTo(HugeCount.of(mat.consume[i][p])) < 0) {
                        canOne = false;
                        break;
                    }
                }
                if (canOne) {
                    applyCraftsHuge(p, HugeCount.ONE, inv, roundRem, realRem, mat);
                    return true;
                }
            }
            return false;
        }

        boolean progressed = true;
        while (progressed) {
            progressed = false;
            long[] deficitReserve = computeDeficitOneCraftReserveHuge(inv, roundRem, mat);
            for (int p = 0; p < m; p++) {
                if (roundRem[p].signum() <= 0) continue;
                boolean pDeficit = hasDeficitHuge(p, inv, roundRem, mat);
                HugeCount firable = roundRem[p];
                for (int i = 0; i < k; i++) {
                    long cons = mat.consume[i][p];
                    if (cons <= 0L) continue;
                    long otherRes = mat.produce[i][p] >= cons
                            ? 0L
                            : (deficitReserve[i] - (pDeficit ? cons : 0L));
                    HugeCount avail = otherRes > 0L ? inv[i].subtract(otherRes) : inv[i];
                    if (avail.signum() <= 0) {
                        firable = HugeCount.ZERO;
                        break;
                    }
                    HugeCount byI = avail.divideFloor(cons);
                    if (byI.compareTo(firable) < 0) {
                        firable = byI;
                        if (firable.signum() == 0) break;
                    }
                }
                if (firable.signum() > 0) {
                    applyCraftsHuge(p, firable, inv, roundRem, realRem, mat);
                    progressed = true;
                    anyProgressed = true;
                }
            }
        }
        return anyProgressed;
    }

    private static void applyCraftsHuge(
            int p,
            HugeCount count,
            HugeCount[] inv,
            HugeCount[] roundRem,
            @Nullable HugeCount[] realRem,
            CycleMatrix mat
    ) {
        roundRem[p] = roundRem[p].subtract(count);
        if (realRem != null) {
            realRem[p] = realRem[p].subtract(count);
        }
        for (int i = 0; i < mat.itemCount; i++) {
            long net = mat.produce[i][p] - mat.consume[i][p];
            if (net != 0L) {
                inv[i] = inv[i].add(count.multiply(net));
            }
        }
    }

    private static HugeCount computeUnblockCraftsHuge(int p, HugeCount[] inv, HugeCount[] roundRem, CycleMatrix mat) {
        HugeCount best = null;
        for (int i = 0; i < mat.itemCount; i++) {
            long prod = mat.produce[i][p];
            if (prod <= 0L) continue;
            for (int q = 0; q < mat.patternCount; q++) {
                if (q == p || roundRem[q].signum() <= 0) continue;
                long cons = mat.consume[i][q];
                if (cons > 0L && inv[i].compareTo(HugeCount.of(cons)) < 0) {
                    HugeCount crafts = HugeCount.of(cons).subtract(inv[i]).divideCeiling(prod);
                    best = best == null ? crafts : best.min(crafts);
                }
            }
        }
        if (best == null || best.signum() <= 0) return HugeCount.ONE;
        return best.min(roundRem[p]);
    }

    private record MissingSeedHuge(int memberIndex, HugeCount shortfall) {}

    private static MissingSeedHuge computeMissingSeedHuge(
            HugeCount[] inv,
            HugeCount[] roundRem,
            CycleMatrix mat,
            List<AEKey> members,
            AEKey targetKey
    ) {
        int k = mat.itemCount;
        int m = mat.patternCount;
        List<Integer> candidates = new ArrayList<>(k);
        int targetIdx = members.indexOf(targetKey);
        if (targetIdx >= 0) candidates.add(targetIdx);
        for (int i = 0; i < k; i++) {
            if (i != targetIdx) candidates.add(i);
        }

        for (int cand : candidates) {
            HugeCount[] simInv = inv.clone();
            HugeCount[] simRem = roundRem.clone();
            HugeCount added = HugeCount.ZERO;
            boolean ok = true;
            for (int step = 0; step < 50_000; step++) {
                drainSafeHuge(simInv, simRem, null, mat, false);
                if (allZeroHuge(simRem)) break;

                HugeCount needCand = null;
                long[] defRes = computeDeficitOneCraftReserveHuge(simInv, simRem, mat);
                for (int p = 0; p < m; p++) {
                    if (simRem[p].signum() <= 0 || mat.consume[cand][p] <= 0L) continue;
                    long cons = mat.consume[cand][p];
                    long otherRes = defRes[cand] - (hasDeficitHuge(p, simInv, simRem, mat) ? cons : 0L);
                    HugeCount req = HugeCount.of(Math.max(cons, otherRes + cons));
                    if (simInv[cand].compareTo(req) < 0) {
                        HugeCount n = req.subtract(simInv[cand]);
                        needCand = needCand == null ? n : needCand.min(n);
                    }
                }
                if (needCand == null) {
                    if (drainSafeHuge(simInv, simRem, null, mat, true)) {
                        continue;
                    }
                    ok = false;
                    break;
                }
                simInv[cand] = simInv[cand].add(needCand);
                added = added.add(needCand);
            }
            if (ok && allZeroHuge(simRem) && added.signum() > 0) {
                return new MissingSeedHuge(cand, added);
            }
        }

        for (int p = 0; p < m; p++) {
            if (roundRem[p].signum() <= 0) continue;
            for (int i = 0; i < k; i++) {
                if (mat.consume[i][p] > 0L) {
                    HugeCount need = HugeCount.of(mat.consume[i][p]).subtract(inv[i]);
                    if (need.signum() > 0) {
                        return new MissingSeedHuge(i, need);
                    }
                }
            }
        }
        return new MissingSeedHuge(0, HugeCount.ONE);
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
