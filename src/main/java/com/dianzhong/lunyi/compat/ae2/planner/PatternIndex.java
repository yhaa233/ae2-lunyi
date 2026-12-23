package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.AstralCraftingProvider;
import com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider;
import com.dianzhong.lunyi.compat.ae2.WheelchairProvider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/** Pattern candidate index for the Lunyi fast planner. */
public final class PatternIndex {
    public record Candidate(IPatternDetails pattern, AEKey output, long perCraftYield, boolean fromCore) {}
    private final Map<AEKey, List<Candidate>> index;
    private final Set<AEKey> confirmed;
    private final boolean allowPrimarySubstitution;

    private PatternIndex(Map<AEKey, List<Candidate>> index, Set<AEKey> confirmed, boolean allowPrimarySubstitution) {
        this.index = Map.copyOf(index);
        this.confirmed = confirmed;
        this.allowPrimarySubstitution = allowPrimarySubstitution;
    }

    public static PatternIndex ofCandidates(Map<AEKey, List<Candidate>> candidates) {
        Map<AEKey, List<Candidate>> copy = new LinkedHashMap<>(candidates.size() * 2);
        candidates.forEach((k, v) -> copy.put(k, List.copyOf(v)));
        return new PatternIndex(copy, Set.of(), false);
    }

    /** Build a PatternIndex directly from a collection of decoded patterns (e.g. Wheelchair terminal). */
    public static PatternIndex ofPatterns(Iterable<IPatternDetails> patterns) {
        return ofPatterns(patterns, Set.of());
    }

    /** Only the confirmed materials and intermediates can resolve a substitution. */
    public static PatternIndex forConfirmedTasks(Set<IPatternDetails> tasks, Set<AEKey> materials) {
        Set<AEKey> confirmed = new LinkedHashSet<>(materials);
        for (var pattern : tasks) {
            for (var stack : pattern.getOutputs()) confirmed.add(stack.what());
        }
        return ofPatterns(tasks, Set.copyOf(confirmed));
    }

    @Nullable GenericStack selectInput(GenericStack[] options) {
        return selectInput(options, null, null);
    }

    @Nullable GenericStack selectInput(
            GenericStack[] options,
            @Nullable CraftGraph.StockProbe stock,
            @Nullable AEKey avoidKey
    ) {
        if (options.length == 0) return null;
        if (options.length == 1) return options[0];
        if (!confirmed.isEmpty()) {
            GenericStack selected = null;
            for (var option : options) {
                if (!confirmed.contains(option.what())) continue;
                if (selected != null && !selected.equals(option)) return null;
                selected = option;
            }
            return selected;
        }
        if (!allowPrimarySubstitution) {
            return null;
        }
        // 原版 AE2 替换输入取货优先级：无限供应 > 现有库存最高 > 可合成且不自环 > 编码主原料
        if (stock != null) {
            for (var option : options) {
                if (option != null && option.what() != null && stock.isInfinite(option.what())) {
                    return option;
                }
            }
            GenericStack bestStocked = null;
            long bestScore = 0L;
            for (var option : options) {
                if (option == null || option.what() == null) continue;
                long score = stock.stockScore(option.what());
                if (score > bestScore) {
                    bestScore = score;
                    bestStocked = option;
                }
            }
            if (bestStocked != null) {
                return bestStocked;
            }
        }
        for (var option : options) {
            if (option != null && option.what() != null
                    && !option.what().equals(avoidKey)
                    && containsOutput(option.what())) {
                return option;
            }
        }
        return options[0];
    }

    private static PatternIndex ofPatterns(Iterable<IPatternDetails> patterns, Set<AEKey> confirmed) {
        Map<AEKey, List<Candidate>> candidates = new LinkedHashMap<>();
        List<IPatternDetails> unique = new ArrayList<>();
        Set<IPatternDetails> seen = new LinkedHashSet<>();
        for (IPatternDetails pattern : patterns) {
            if (pattern == null || !seen.add(pattern)) continue;
            if (confirmed.isEmpty() && !hasConcreteSingleInputs(pattern)) continue;
            var outputs = pattern.getOutputs();
            if (outputs.isEmpty()) continue;
            unique.add(pattern);
            var primary = outputs.getFirst();
            candidates.computeIfAbsent(primary.what(), ignored -> new ArrayList<>())
                    .add(new Candidate(pattern, primary.what(), primary.amount(), true));
        }
        addSecondaryOutputs(unique, candidates, false, null);
        candidates.replaceAll((key, list) -> List.copyOf(list));
        return new PatternIndex(candidates, confirmed, false);
    }

    /**
     * 为交互式规划器构建覆盖全网可达样板的混合索引：
     * <ul>
     *   <li>同时收录轮椅/星渊仪本地样板（{@code fromCore = true}）与外部 AE2 样板供应器样板（{@code fromCore = false}），
     *       解决“主产物在星渊仪、子原料在扩展/过载样板供应器或双星调度中枢”时子样板不可见的问题；</li>
     *   <li>同一产物优先排序本地轮椅样板，再回退到外部样板；</li>
     *   <li>允许启用替换（Substitution）的工作台样板按主编码原料展开规划树。</li>
     * </ul>
     */
    public static @Nullable PatternIndex fromGridAllReachable(IGrid grid, CraftingService service, AEKey target) {
        if (grid == null || service == null || target == null) return null;
        List<IPatternDetails> localPatterns = new ArrayList<>();
        List<IPatternDetails> externalPatterns = new ArrayList<>();
        Set<IPatternDetails> seenPatterns = new LinkedHashSet<>();
        Map<IPatternDetails, Boolean> coreFlags = new LinkedHashMap<>();
        Set<AEKey> visitedKeys = new LinkedHashSet<>();
        java.util.Deque<AEKey> queue = new java.util.ArrayDeque<>();
        visitedKeys.add(target);
        queue.add(target);
        int maxKeys = 4096;

        while (!queue.isEmpty() && visitedKeys.size() <= maxKeys) {
            AEKey cur = queue.poll();
            var patterns = service.getCraftingFor(cur);
            if (patterns == null || patterns.isEmpty()) continue;
            for (IPatternDetails pattern : patterns) {
                if (pattern == null || !seenPatterns.add(pattern)) continue;
                var outputs = pattern.getOutputs();
                if (outputs.isEmpty()) continue;
                boolean local = false;
                var providers = service.getProviders(pattern);
                if (providers != null) {
                    for (ICraftingProvider provider : providers) {
                        if (isLocalProvider(provider)) {
                            local = true;
                            break;
                        }
                    }
                }
                coreFlags.put(pattern, local);
                if (local) {
                    localPatterns.add(pattern);
                } else {
                    externalPatterns.add(pattern);
                }
                for (var input : pattern.getInputs()) {
                    GenericStack[] possible = input.getPossibleInputs();
                    int limit = Math.min(possible.length, 16);
                    for (int pi = 0; pi < limit; pi++) {
                        GenericStack opt = possible[pi];
                        if (opt != null && opt.what() != null
                                && visitedKeys.size() < maxKeys && visitedKeys.add(opt.what())) {
                            queue.add(opt.what());
                        }
                    }
                }
            }
        }
        if (localPatterns.isEmpty() && externalPatterns.isEmpty()) return null;

        List<IPatternDetails> ordered = new ArrayList<>(localPatterns.size() + externalPatterns.size());
        ordered.addAll(localPatterns);
        ordered.addAll(externalPatterns);

        Map<AEKey, List<Candidate>> candidates = new LinkedHashMap<>();
        for (IPatternDetails pattern : ordered) {
            var outputs = pattern.getOutputs();
            if (outputs.isEmpty()) continue;
            var primary = outputs.getFirst();
            boolean fromCore = Boolean.TRUE.equals(coreFlags.get(pattern));
            candidates.computeIfAbsent(primary.what(), ignored -> new ArrayList<>())
                    .add(new Candidate(pattern, primary.what(), primary.amount(), fromCore));
        }
        addSecondaryOutputs(ordered, candidates, false, coreFlags);
        candidates.replaceAll((key, list) -> List.copyOf(list));
        return new PatternIndex(candidates, Set.of(), true);
    }

    /**
     * Build a PatternIndex from all local-executable patterns reachable from {@code target}
     * (patterns on {@link CoreCraftingProvider}/{@link AstralCraftingProvider}/{@link WheelchairProvider}
     * or standard workbench {@link AECraftingPattern}s).
     * <p>
     * Uses a bounded BFS from {@code target} over {@link CraftingService#getCraftingFor(AEKey)} so even a
     * 50,000-pattern late-game network resolves in sub-millisecond time while faithfully discovering every
     * registered {@link ICraftingProvider} service (including node-attached providers like PatternProviderLogic
     * and HolographicCoreAeNode).
     */
    public static @Nullable PatternIndex fromGridLocalReachable(IGrid grid, CraftingService service, AEKey target) {
        if (grid == null || service == null || target == null) return null;
        List<IPatternDetails> collected = new ArrayList<>();
        Set<IPatternDetails> seenPatterns = new LinkedHashSet<>();
        Set<AEKey> visitedKeys = new LinkedHashSet<>();
        java.util.Deque<AEKey> queue = new java.util.ArrayDeque<>();
        visitedKeys.add(target);
        queue.add(target);
        int maxKeys = 4096;

        while (!queue.isEmpty() && visitedKeys.size() <= maxKeys) {
            AEKey cur = queue.poll();
            var patterns = service.getCraftingFor(cur);
            if (patterns == null || patterns.isEmpty()) continue;
            for (IPatternDetails pattern : patterns) {
                if (pattern == null || seenPatterns.contains(pattern)) continue;
                boolean local = pattern instanceof AECraftingPattern;
                if (!local) {
                    var providers = service.getProviders(pattern);
                    if (providers != null) {
                        for (ICraftingProvider provider : providers) {
                            if (isLocalProvider(provider)) {
                                local = true;
                                break;
                            }
                        }
                    }
                }
                if (!local) continue;
                seenPatterns.add(pattern);
                if (!hasConcreteSingleInputs(pattern)) continue;
                collected.add(pattern);
                for (var input : pattern.getInputs()) {
                    GenericStack[] possible = input.getPossibleInputs();
                    if (possible.length == 1 && visitedKeys.size() < maxKeys && visitedKeys.add(possible[0].what())) {
                        queue.add(possible[0].what());
                    }
                }
            }
        }
        if (collected.isEmpty()) return null;
        return ofPatterns(collected);
    }

    /**
     * Build a PatternIndex from all local Lunyi crafting providers currently registered on the grid
     * ({@link CoreCraftingProvider}, {@link AstralCraftingProvider}, {@link WheelchairProvider}).
     */
    public static @Nullable PatternIndex fromGridCoreProviders(IGrid grid, CraftingService service) {
        if (grid == null || service == null) return null;
        List<IPatternDetails> collected = new ArrayList<>();
        Set<IPatternDetails> seen = new LinkedHashSet<>();
        for (ICraftingProvider provider : com.dianzhong.lunyi.compat.ae2.MeInfiniteCellBridge.collectMachinesOfType(
                grid, ICraftingProvider.class, false)) {
            if (!isLocalProvider(provider)) continue;
            collectProviderPatterns(provider, seen, collected);
        }
        // Also scan patterns directly referenced by CraftingService in case providers are global (e.g. unit tests)
        if (collected.isEmpty()) {
            for (AEKey craftable : service.getCraftables(k -> true)) {
                for (IPatternDetails pattern : service.getCraftingFor(craftable)) {
                    if (seen.contains(pattern)) continue;
                    for (ICraftingProvider provider : service.getProviders(pattern)) {
                        if (isLocalProvider(provider)) {
                            if (seen.add(pattern)) collected.add(pattern);
                            break;
                        }
                    }
                }
            }
        }
        if (collected.isEmpty()) return null;
        return ofPatterns(collected);
    }

    /** A mixed or emitted job needs a real AE2 CPU to wait for its physical providers. */
    public static @Nullable PatternIndex forCorePlan(ICraftingPlan plan, CraftingService service) {
        if (plan.simulation() || !plan.emittedItems().isEmpty() || plan.patternTimes().isEmpty()) return null;
        Map<AEKey, List<Candidate>> candidates = new LinkedHashMap<>();
        List<IPatternDetails> patterns = new ArrayList<>();
        for (var pattern : plan.patternTimes().keySet()) {
            boolean local = false;
            for (var provider : service.getProviders(pattern)) {
                if (isLocalProvider(provider)) {
                    local = true;
                    break;
                }
            }
            if (!local) return null;
            if (!hasConcreteSingleInputs(pattern)) return null;
            var outputs = pattern.getOutputs();
            if (outputs.isEmpty()) continue;
            patterns.add(pattern);
            var primary = outputs.getFirst();
            var list = candidates.computeIfAbsent(primary.what(), ignored -> new ArrayList<>());
            if (!list.isEmpty()) {
                // Allow multiple patterns for the same output when at least one is recursive/cyclic
                // (e.g. seed pattern + duplication/cycle pattern); otherwise defer multi-path splits to AE2.
                boolean allowsMulti = isSelfRecursive(pattern, primary.what())
                        || list.stream().anyMatch(c -> isSelfRecursive(c.pattern(), primary.what()))
                        || participatesInCycle(primary.what(), plan.patternTimes().keySet());
                if (!allowsMulti) {
                    return null;
                }
            }
            list.add(new Candidate(pattern, primary.what(), primary.amount(), true));
        }
        // Index secondary outputs only when no primary pattern already produces that item,
        // so byproduct-returning patterns do not conflict with dedicated seed recipes.
        if (!addSecondaryOutputs(patterns, candidates, true, null)) {
            return null;
        }
        return candidates.containsKey(plan.finalOutput().what()) ? ofCandidates(candidates) : null;
    }

    public static boolean isLocalProvider(@Nullable ICraftingProvider provider) {
        return provider instanceof CoreCraftingProvider
                || provider instanceof WheelchairProvider
                || provider instanceof AstralCraftingProvider;
    }

    private static void collectProviderPatterns(ICraftingProvider provider,
                                                Set<IPatternDetails> seen,
                                                List<IPatternDetails> out) {
        List<IPatternDetails> available = provider.getAvailablePatterns();
        if (available == null) return;
        for (IPatternDetails pattern : available) {
            if (pattern != null && seen.add(pattern)) {
                out.add(pattern);
            }
        }
    }

    private static boolean hasConcreteSingleInputs(IPatternDetails pattern) {
        for (var input : pattern.getInputs()) {
            if (input.getPossibleInputs().length != 1) return false;
        }
        return true;
    }

    private static boolean isSelfRecursive(IPatternDetails pattern, AEKey primaryKey) {
        for (var input : pattern.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length > 0 && primaryKey.equals(possible[0].what())) {
                return true;
            }
        }
        return false;
    }

    private static boolean participatesInCycle(AEKey target, Set<IPatternDetails> patterns) {
        Map<AEKey, List<AEKey>> adj = new LinkedHashMap<>();
        for (IPatternDetails p : patterns) {
            var outs = p.getOutputs();
            if (outs.isEmpty()) continue;
            AEKey outKey = outs.getFirst().what();
            List<AEKey> edges = adj.computeIfAbsent(outKey, ignored -> new ArrayList<>());
            for (var input : p.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length > 0) {
                    edges.add(possible[0].what());
                }
            }
        }
        Set<AEKey> visited = new LinkedHashSet<>();
        java.util.Deque<AEKey> queue = new java.util.ArrayDeque<>();
        for (AEKey next : adj.getOrDefault(target, List.of())) {
            if (next.equals(target)) return true;
            if (visited.add(next)) queue.add(next);
        }
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            for (AEKey next : adj.getOrDefault(cur, List.of())) {
                if (next.equals(target)) return true;
                if (visited.add(next)) queue.add(next);
            }
        }
        return false;
    }

    private static boolean addSecondaryOutputs(List<IPatternDetails> patterns,
                                               Map<AEKey, List<Candidate>> candidates,
                                               boolean rejectDuplicateSecondary,
                                               @Nullable Map<IPatternDetails, Boolean> coreFlags) {
        Map<AEKey, List<Candidate>> secondary = new LinkedHashMap<>();
        for (var pattern : patterns) {
            var outputs = pattern.getOutputs();
            var primaryKey = outputs.getFirst().what();
            boolean fromCore = coreFlags == null || Boolean.TRUE.equals(coreFlags.get(pattern));
            for (int i = 1; i < outputs.size(); i++) {
                var output = outputs.get(i);
                if (output.what().equals(primaryKey) || candidates.containsKey(output.what())) continue;
                var list = secondary.computeIfAbsent(output.what(), ignored -> new ArrayList<>());
                if (rejectDuplicateSecondary && !list.isEmpty()) return false;
                list.add(new Candidate(pattern, output.what(), output.amount(), fromCore));
            }
        }
        candidates.putAll(secondary);
        return true;
    }

    public List<Candidate> forOutput(AEKey key) {
        return index.getOrDefault(key, List.of());
    }

    public boolean containsOutput(AEKey key) {
        return !forOutput(key).isEmpty();
    }

    public boolean hasCoreOutput(AEKey key) {
        for (Candidate c : forOutput(key)) {
            if (c.fromCore()) return true;
        }
        return false;
    }

    public boolean isFromCorePattern(@Nullable IPatternDetails pattern) {
        if (pattern == null) return false;
        for (List<Candidate> list : index.values()) {
            for (Candidate c : list) {
                if (c.pattern().equals(pattern)) {
                    return c.fromCore();
                }
            }
        }
        return false;
    }

    public boolean allFromCore(Iterable<IPatternDetails> patterns) {
        for (IPatternDetails p : patterns) {
            if (!isFromCorePattern(p)) return false;
        }
        return true;
    }

    /**
     * Collect all {@link AEKey}s reachable from {@code target} through indexed patterns
     * (outputs, inputs, container remainders, and retained catalysts), bounded by {@code maxKeys}.
     * Used on the server main thread to pre-snapshot stock before dispatching async planning.
     */
    public Set<AEKey> collectReachableKeys(@Nullable AEKey target, int maxKeys) {
        if (target == null || maxKeys <= 0) {
            return Set.of();
        }
        Set<AEKey> visited = new LinkedHashSet<>();
        java.util.Deque<AEKey> queue = new java.util.ArrayDeque<>();
        visited.add(target);
        queue.add(target);

        while (!queue.isEmpty() && visited.size() < maxKeys) {
            AEKey cur = queue.poll();
            for (Candidate cand : forOutput(cur)) {
                IPatternDetails pat = cand.pattern();
                if (pat == null) continue;
                for (GenericStack out : pat.getOutputs()) {
                    if (out != null && out.what() != null && visited.size() < maxKeys && visited.add(out.what())) {
                        queue.add(out.what());
                    }
                }
                for (var input : pat.getInputs()) {
                    for (GenericStack opt : input.getPossibleInputs()) {
                        if (opt == null || opt.what() == null) continue;
                        if (visited.size() < maxKeys && visited.add(opt.what())) {
                            queue.add(opt.what());
                        }
                        AEKey rem = input.getRemainingKey(opt.what());
                        if (rem != null && visited.size() < maxKeys && visited.add(rem)) {
                            queue.add(rem);
                        }
                    }
                }
                var retained = MmcrPatterns.retained(pat);
                if (retained != null) {
                    for (AEKey rk : retained.keySet()) {
                        if (rk != null && visited.size() < maxKeys && visited.add(rk)) {
                            queue.add(rk);
                        }
                    }
                }
            }
        }
        return visited;
    }
}
