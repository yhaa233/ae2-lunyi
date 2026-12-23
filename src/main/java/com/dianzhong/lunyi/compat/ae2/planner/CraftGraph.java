package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Builds a dependency graph from target → patterns → inputs, then
 * returns a topological ordering (deepest dependency first, target last).
 * <p>
 * Supports:
 * <ul>
 *   <li>Unlimited graph size by default ({@link #DEFAULT_NODE_LIMIT} = {@link Integer#MAX_VALUE},
 *       or {@code <= 0} for unlimited).</li>
 *   <li>Direct self-recursive amplifying recipes (e.g. {@code 1 A + X -> 2 A}, {@code n A + X -> m A}
 *       with {@code m > n}), with optional fallback non-cyclic seed recipe.</li>
 *   <li>Arbitrary multi-step and multi-branch amplifying cycles (strongly connected components:
 *       simple cycles, diamond/overlapping cycles such as Certus Quartz
 *       {@code Charged <- Certus <- {Charged, Dust <- Charged}}, figure-8 cycles, combined
 *       self-loop + multi-step cycles, byproduct-assisted cycles, and shared multi-output
 *       cycles), validated via exact Hawkins-Simon / M-matrix analysis in {@link CycleMatrix}
 *       and condensed cleanly so all external demands are aggregated before solving each SCC.</li>
 *   <li>Non-amplifying cycles (e.g. {@code Block <-> 9 Ingot} or break-even/lossy loops)
 *       are skipped so they fall back to alternative recipes or base materials.</li>
 * </ul>
 */
final class CraftGraph {

    /** 默认无节点上限（传正整数且 < Integer.MAX_VALUE 时仍支持显式自定义上限）。 */
    static final int DEFAULT_NODE_LIMIT = Integer.MAX_VALUE;
    private static final int MAX_SEED_EXPANSION_ROUNDS = 8;

    static class TooComplexException extends RuntimeException {
        TooComplexException(String msg) { super(msg); }
    }

    record InputEdge(AEKey item, long amountPerCraft) {}

    record SeedRecipe(
            IPatternDetails pattern,
            long perCraftYield,
            Map<AEKey, Long> sideOutputs,
            List<InputEdge> inputs,
            Map<AEKey, Long> retained
    ) {}

    record Node(
            AEKey item,
            @Nullable IPatternDetails pattern,        // null = base material
            long perCraftYield,
            Map<AEKey, Long> sideOutputs,             // byproducts + container remainders per craft
            List<InputEdge> inputs,                   // forward/DAG input edges (excludes self-loop & cycleBackEdges)
            Map<AEKey, Long> retained,
            @Nullable String rejectReason,            // non-null when all candidates were rejected
            long selfInputPerCraft,                   // > 0 for direct self-recursive amplifying pattern
            List<InputEdge> cycleBackEdges,           // back-edges inside an amplifying SCC (for tree display)
            @Nullable SeedRecipe seedRecipe,          // optional non-cyclic seed recipe for self/cycle bootstrap
            boolean fromCore                          // true = Lunyi local instant core; false = external AE2 provider
    ) {
        boolean isSelfRecursive() {
            return pattern != null && selfInputPerCraft > 0L;
        }
    }

    /**
     * A strictly net-amplifying strongly connected component (SCC) of {@code k >= 2} items
     * produced by {@code m <= k} distinct patterns, with exact linear algebra data in {@link #matrix()}.
     * {@code members.get(0)} is the head node closest to the order target.
     */
    record CycleGroup(
            List<AEKey> members,
            List<IPatternDetails> patterns,
            CycleMatrix matrix,
            long minSeedEstimate
    ) {}

    record BuildResult(
            List<Node> nodes,                         // topological order (leaves first, target last)
            List<CycleGroup> cycles,                  // detected multi-step / multi-branch amplifying SCCs
            Map<AEKey, CycleGroup> cycleByMember,     // quick membership lookup
            boolean hasCycleOrRecursion
    ) {}

    // -----------------------------------------------------------------------

    static BuildResult build(
            AEKey target,
            PatternIndex index,
            RecipeValidator.Check minCheck,  // kept for API symmetry
            Level level,
            int nodeLimit
    ) {
        Map<AEKey, Node> resolved = new LinkedHashMap<>();
        Map<AEKey, Set<AEKey>> reverseEdges = new HashMap<>();
        Map<AEKey, Set<AEKey>> seedReverseEdges = new HashMap<>();
        Deque<AEKey> stack = new ArrayDeque<>();
        Set<AEKey> queued = new HashSet<>();

        stack.push(target);
        queued.add(target);

        boolean enforceLimit = nodeLimit > 0 && nodeLimit < Integer.MAX_VALUE;

        // Pass 1: Resolve all nodes reachable from target via pattern inputs.
        expandStack(stack, queued, resolved, reverseEdges, seedReverseEdges, index, level, nodeLimit, enforceLimit);

        // Pass 2: Extract maximal SCCs, attach optional non-cyclic seed recipes to cyclic /
        // self-recursive nodes, and expand any newly referenced seed inputs (bounded rounds
        // in case a seed subtree itself contains an independent amplifying SCC).
        List<CycleGroup> cycles = List.of();
        Map<AEKey, CycleGroup> cycleByMember = Map.of();
        boolean hasCycleOrRecursion = false;

        for (int round = 0; round < MAX_SEED_EXPANSION_ROUNDS; round++) {
            Map<AEKey, Integer> bfsDepth = computeBfsDepths(target, resolved);
            List<List<AEKey>> sccs = computeTarjanSccs(resolved);

            List<CycleGroup> nextCycles = new ArrayList<>();
            Map<AEKey, CycleGroup> nextByMember = new LinkedHashMap<>();
            boolean nextHasCycle = false;

            for (List<AEKey> scc : sccs) {
                if (scc.size() >= 2) {
                    scc.sort(Comparator.comparingInt(k -> bfsDepth.getOrDefault(k, Integer.MAX_VALUE)));
                    CycleGroup cg = buildCycleGroup(scc, resolved);
                    if (cg == null) {
                        throw new TooComplexException("cyclic dependency");
                    }
                    nextCycles.add(cg);
                    for (AEKey m : cg.members()) {
                        nextByMember.put(m, cg);
                    }
                    nextHasCycle = true;
                } else if (scc.size() == 1) {
                    Node n = resolved.get(scc.get(0));
                    if (n != null && n.isSelfRecursive()) {
                        nextHasCycle = true;
                    }
                }
            }

            cycles = nextCycles;
            cycleByMember = nextByMember;
            hasCycleOrRecursion = nextHasCycle;

            boolean addedSeedInput = false;
            if (hasCycleOrRecursion) {
                for (AEKey key : new ArrayList<>(resolved.keySet())) {
                    Node existing = resolved.get(key);
                    if (existing == null || existing.pattern() == null || existing.seedRecipe() != null) {
                        continue;
                    }
                    if (!existing.isSelfRecursive() && !cycleByMember.containsKey(key)) {
                        continue;
                    }
                    SeedRecipe seed = findNonCyclicSeed(
                            key, existing.pattern(), index, level, resolved, reverseEdges, seedReverseEdges);
                    if (seed != null) {
                        resolved.put(key, withSeed(existing, seed));
                        for (InputEdge e : seed.inputs()) {
                            seedReverseEdges.computeIfAbsent(e.item(), ignored -> new HashSet<>()).add(key);
                        }
                        if (pushEdges(seed.inputs(), resolved, queued, stack)) {
                            addedSeedInput = true;
                        }
                    }
                }
            }

            if (!addedSeedInput && stack.isEmpty()) {
                break;
            }
            expandStack(stack, queued, resolved, reverseEdges, seedReverseEdges, index, level, nodeLimit, enforceLimit);
        }

        // Split internal SCC back-edges from forward tree inputs for clean tree rendering
        // (CraftPlanner2 reads exact SCC coefficients from CycleGroup.matrix()).
        if (!cycles.isEmpty()) {
            Map<AEKey, Integer> finalDepth = computeBfsDepths(target, resolved);
            for (CycleGroup cg : cycles) {
                Set<AEKey> memberSet = new HashSet<>(cg.members());
                for (AEKey m : cg.members()) {
                    Node n = resolved.get(m);
                    if (n == null || n.pattern() == null) continue;
                    int myDepth = finalDepth.getOrDefault(m, Integer.MAX_VALUE);
                    List<InputEdge> forward = new ArrayList<>(n.inputs().size());
                    List<InputEdge> back = new ArrayList<>();
                    for (InputEdge e : n.inputs()) {
                        if (memberSet.contains(e.item())
                                && finalDepth.getOrDefault(e.item(), Integer.MAX_VALUE) <= myDepth) {
                            back.add(e);
                        } else {
                            forward.add(e);
                        }
                    }
                    if (!back.isEmpty()) {
                        resolved.put(m, new Node(
                                n.item(), n.pattern(), n.perCraftYield(), n.sideOutputs(),
                                Collections.unmodifiableList(forward), n.retained(), n.rejectReason(),
                                n.selfInputPerCraft(), Collections.unmodifiableList(back), n.seedRecipe(), n.fromCore()
                        ));
                    }
                }
            }
        }

        List<Node> sorted = topoSortCondensed(resolved, cycles, cycleByMember);
        return new BuildResult(sorted, Collections.unmodifiableList(cycles),
                Collections.unmodifiableMap(cycleByMember), hasCycleOrRecursion);
    }

    private static void expandStack(
            Deque<AEKey> stack,
            Set<AEKey> queued,
            Map<AEKey, Node> resolved,
            Map<AEKey, Set<AEKey>> reverseEdges,
            Map<AEKey, Set<AEKey>> seedReverseEdges,
            PatternIndex index,
            Level level,
            int nodeLimit,
            boolean enforceLimit
    ) {
        while (!stack.isEmpty()) {
            AEKey item = stack.pop();
            if (resolved.containsKey(item)) continue;

            Node tentative = resolve(item, index, level, resolved, reverseEdges, seedReverseEdges);
            resolved.put(item, tentative);
            for (InputEdge e : tentative.inputs()) {
                reverseEdges.computeIfAbsent(e.item(), ignored -> new HashSet<>()).add(item);
            }

            if (enforceLimit && resolved.size() > nodeLimit) {
                throw new TooComplexException(
                        "craft graph exceeded " + nodeLimit + " nodes at " + item);
            }

            if (tentative.pattern() != null) {
                pushEdges(tentative.inputs(), resolved, queued, stack);
                if (tentative.seedRecipe() != null) {
                    pushEdges(tentative.seedRecipe().inputs(), resolved, queued, stack);
                }
            }
        }
    }

    private static boolean pushEdges(List<InputEdge> inputs, Map<AEKey, Node> resolved,
                                     Set<AEKey> queued, Deque<AEKey> stack) {
        boolean pushed = false;
        for (int i = inputs.size() - 1; i >= 0; i--) {
            AEKey dep = inputs.get(i).item();
            if (!resolved.containsKey(dep) && !queued.contains(dep)) {
                queued.add(dep);
                stack.push(dep);
                pushed = true;
            }
        }
        return pushed;
    }

    private static Node withSeed(Node node, SeedRecipe seed) {
        return new Node(node.item(), node.pattern(), node.perCraftYield(),
                node.sideOutputs(), node.inputs(), node.retained(), node.rejectReason(),
                node.selfInputPerCraft(), node.cycleBackEdges(), seed, node.fromCore());
    }

    // -----------------------------------------------------------------------

    private static Node resolve(
            AEKey item,
            PatternIndex index,
            Level level,
            Map<AEKey, Node> resolved,
            Map<AEKey, Set<AEKey>> reverseEdges,
            Map<AEKey, Set<AEKey>> seedReverseEdges
    ) {
        List<PatternIndex.Candidate> candidates = index.forOutput(item);
        String lastReason = null;

        // Precompute ancestors of `item` lazily (only if a candidate has an already-resolved input).
        Set<AEKey> patternAncestors = null;
        Set<AEKey> allAncestors = null;

        for (int ci = 0; ci < candidates.size(); ci++) {
            PatternIndex.Candidate candidate = candidates.get(ci);
            IPatternDetails pattern = candidate.pattern();
            ParsedPattern parsed = parsePattern(item, candidate, index, level);
            if (parsed == null) {
                lastReason = "unresolved input or quantity overflow";
                continue;
            }

            long selfInput = parsed.selfInput();
            long perCraftYield = parsed.perCraftYield();
            if (selfInput > 0L && perCraftYield <= selfInput) {
                lastReason = "cyclic dependency";
                continue;
            }

            boolean hasResolvedInput = false;
            for (AEKey inputKey : parsed.edgeAmounts().keySet()) {
                if (resolved.containsKey(inputKey)) {
                    hasResolvedInput = true;
                    break;
                }
            }

            if (hasResolvedInput) {
                if (patternAncestors == null) {
                    patternAncestors = collectAncestors(item, reverseEdges, null);
                }
                if (allAncestors == null) {
                    allAncestors = seedReverseEdges.isEmpty()
                            ? patternAncestors
                            : collectAncestors(item, reverseEdges, seedReverseEdges);
                }

                // Forbid closing a cycle that relies on a seedRecipe edge (seed subtrees must stay acyclic
                // relative to the SCC they bootstrap).
                boolean hitsSeedOnlyAncestor = false;
                boolean closesPatternCycle = false;
                for (AEKey inputKey : parsed.edgeAmounts().keySet()) {
                    if (patternAncestors.contains(inputKey)) {
                        closesPatternCycle = true;
                    } else if (allAncestors.contains(inputKey)) {
                        hitsSeedOnlyAncestor = true;
                        break;
                    }
                }
                if (hitsSeedOnlyAncestor) {
                    lastReason = "cyclic dependency";
                    continue;
                }

                if (closesPatternCycle) {
                    // Find exact induced SCC containing `item`: {item} U (fwdReach(item) ∩ patternAncestors(item)).
                    Set<AEKey> fwd = collectForwardReach(parsed.edgeAmounts().keySet(), resolved);
                    List<AEKey> sccMembers = new ArrayList<>();
                    sccMembers.add(item);
                    for (AEKey k : fwd) {
                        if (!k.equals(item) && patternAncestors.contains(k)) {
                            sccMembers.add(k);
                        }
                    }
                    if (sccMembers.size() >= 2) {
                        CycleMatrix mat = analyzeTentativeScc(sccMembers, item, pattern, parsed, resolved);
                        if (mat == null) {
                            lastReason = "cyclic dependency";
                            continue;
                        }
                    }
                }
            }

            // Validate recipe authenticity: strict validation applies to local instant-craft cores;
            // external physical machine providers still enforce research-lock checks.
            if (candidate.fromCore()) {
                RecipeValidator.Check check = RecipeValidator.check(level, pattern);
                if (check != RecipeValidator.Check.OK) {
                    lastReason = switch (check) {
                        case STALE   -> "pattern is stale (re-encode it)";
                        case FORGED  -> "not a real recipe";
                        case UNKNOWN -> "recipe could not be verified";
                        default      -> check.name();
                    };
                    continue;
                }
            } else if (RecipeValidator.hasLockedResearchOutput(level, pattern)) {
                lastReason = "not a real recipe";
                continue;
            }

            List<InputEdge> edges = new ArrayList<>(parsed.edgeAmounts().size());
            for (Map.Entry<AEKey, Long> e : parsed.edgeAmounts().entrySet()) {
                edges.add(new InputEdge(e.getKey(), e.getValue()));
            }

            return new Node(item, pattern, perCraftYield,
                    Collections.unmodifiableMap(parsed.sideOutputs()),
                    Collections.unmodifiableList(edges),
                    Collections.unmodifiableMap(parsed.retained()),
                    null, selfInput, List.of(), null, candidate.fromCore());
        }

        // No usable candidate → base material
        return new Node(item, null, 1L, Map.of(), List.of(), Map.of(), lastReason, 0L, List.of(), null, false);
    }

    private record ParsedPattern(
            long perCraftYield,
            long selfInput,
            Map<AEKey, Long> edgeAmounts,
            Map<AEKey, Long> sideOutputs,
            Map<AEKey, Long> retained
    ) {}

    private static @Nullable ParsedPattern parsePattern(AEKey item, PatternIndex.Candidate candidate,
                                                        PatternIndex index, Level level) {
        IPatternDetails pattern = candidate.pattern();
        var mmcrRetained = MmcrPatterns.retained(pattern);
        Map<AEKey, Long> retained = mmcrRetained == null ? new LinkedHashMap<>() : new LinkedHashMap<>(mmcrRetained);
        Map<AEKey, Long> unassigned = mmcrRetained == null ? Map.of() : new HashMap<>(mmcrRetained);
        Map<AEKey, Long> sideOutputs = new LinkedHashMap<>();
        Map<AEKey, Long> edgeAmounts = new LinkedHashMap<>();

        long perCraftYield = 0L;
        boolean matchedOutput = false;
        for (GenericStack out : pattern.getOutputs()) {
            if (out.what().equals(item)) {
                try {
                    perCraftYield = Math.addExact(perCraftYield, out.amount());
                } catch (ArithmeticException e) {
                    return null;
                }
                matchedOutput = true;
            } else {
                try {
                    sideOutputs.merge(out.what(), out.amount(), Math::addExact);
                } catch (ArithmeticException e) {
                    return null;
                }
            }
        }
        if (!matchedOutput) {
            perCraftYield = candidate.perCraftYield();
        }

        long selfInput = 0L;
        try {
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length == 0) continue;
                GenericStack selected = index.selectInput(possible);
                if (selected == null || (possible.length > 1 && !input.isValid(selected.what(), level))) return null;
                AEKey inputKey = selected.what();
                long mult = Math.max(1L, input.getMultiplier());
                long amt = Math.multiplyExact(selected.amount(), mult);
                long borrowed = Math.min(amt, unassigned.getOrDefault(inputKey, 0L));
                if (borrowed > 0) {
                    unassigned.merge(inputKey, -borrowed, Long::sum);
                    amt -= borrowed;
                }
                AEKey remKey = input.getRemainingKey(inputKey);
                if (remKey != null) {
                    if (remKey.equals(inputKey) && inputKey.equals(item)) {
                        long selfRetained = Math.min(amt, mult);
                        if (selfRetained > 0) {
                            retained.merge(inputKey, selfRetained, Math::addExact);
                            amt -= selfRetained;
                        }
                        long extraRem = mult - selfRetained;
                        if (extraRem > 0) {
                            perCraftYield = Math.addExact(perCraftYield, extraRem);
                        }
                    } else if (remKey.equals(item)) {
                        perCraftYield = Math.addExact(perCraftYield, mult);
                    } else {
                        sideOutputs.merge(remKey, mult, Math::addExact);
                    }
                }
                if (amt == 0) continue;
                if (inputKey.equals(item)) {
                    selfInput = Math.addExact(selfInput, amt);
                } else {
                    edgeAmounts.merge(inputKey, amt, Math::addExact);
                }
            }
        } catch (ArithmeticException e) {
            return null;
        }
        return new ParsedPattern(perCraftYield, selfInput, edgeAmounts, sideOutputs, retained);
    }

    /**
     * Find a non-cyclic validated fallback seed recipe for {@code item} (e.g. {@code 10 Gold -> 1 A}
     * alongside {@code 1 A + 1 Iron -> 2 A}) so zero-stock orders can bootstrap automatically.
     */
    private static @Nullable SeedRecipe findNonCyclicSeed(
            AEKey item,
            IPatternDetails excludePattern,
            PatternIndex index,
            Level level,
            Map<AEKey, Node> resolved,
            Map<AEKey, Set<AEKey>> reverseEdges,
            Map<AEKey, Set<AEKey>> seedReverseEdges
    ) {
        Set<AEKey> forbidden = null;
        for (PatternIndex.Candidate candidate : index.forOutput(item)) {
            if (candidate.pattern() == excludePattern) continue;
            ParsedPattern parsed = parsePattern(item, candidate, index, level);
            if (parsed == null || parsed.selfInput() > 0L) continue;
            if (forbidden == null) {
                forbidden = collectAncestors(item, reverseEdges, seedReverseEdges);
            }
            boolean cyclic = false;
            for (AEKey inputKey : parsed.edgeAmounts().keySet()) {
                if (forbidden.contains(inputKey)) {
                    cyclic = true;
                    break;
                }
            }
            if (cyclic) continue;
            if (candidate.fromCore()) {
                if (RecipeValidator.check(level, candidate.pattern()) != RecipeValidator.Check.OK) continue;
            } else if (RecipeValidator.hasLockedResearchOutput(level, candidate.pattern())) {
                continue;
            }
            List<InputEdge> edges = new ArrayList<>(parsed.edgeAmounts().size());
            parsed.edgeAmounts().forEach((k, v) -> edges.add(new InputEdge(k, v)));
            return new SeedRecipe(
                    candidate.pattern(),
                    parsed.perCraftYield(),
                    Collections.unmodifiableMap(parsed.sideOutputs()),
                    Collections.unmodifiableList(edges),
                    Collections.unmodifiableMap(parsed.retained())
            );
        }
        return null;
    }

    // -----------------------------------------------------------------------
    // Reachability, SCC analysis, and CycleGroup construction
    // -----------------------------------------------------------------------

    private static Set<AEKey> collectAncestors(
            AEKey start,
            Map<AEKey, Set<AEKey>> reverseEdges,
            @Nullable Map<AEKey, Set<AEKey>> extraReverseEdges
    ) {
        Set<AEKey> visited = new HashSet<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        visited.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            Set<AEKey> parents = reverseEdges.get(cur);
            if (parents != null) {
                for (AEKey p : parents) {
                    if (visited.add(p)) queue.add(p);
                }
            }
            if (extraReverseEdges != null) {
                Set<AEKey> seedParents = extraReverseEdges.get(cur);
                if (seedParents != null) {
                    for (AEKey p : seedParents) {
                        if (visited.add(p)) queue.add(p);
                    }
                }
            }
        }
        return visited;
    }

    private static Set<AEKey> collectForwardReach(Collection<AEKey> starts, Map<AEKey, Node> resolved) {
        Set<AEKey> visited = new HashSet<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        for (AEKey s : starts) {
            if (resolved.containsKey(s) && visited.add(s)) {
                queue.add(s);
            }
        }
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            Node node = resolved.get(cur);
            if (node == null) continue;
            for (InputEdge e : node.inputs()) {
                if (resolved.containsKey(e.item()) && visited.add(e.item())) {
                    queue.add(e.item());
                }
            }
        }
        return visited;
    }

    private static @Nullable CycleMatrix analyzeTentativeScc(
            List<AEKey> sccMembers,
            AEKey newItem,
            IPatternDetails newPattern,
            ParsedPattern newParsed,
            Map<AEKey, Node> resolved
    ) {
        int k = sccMembers.size();
        Map<AEKey, Integer> idxOf = new HashMap<>(k * 2);
        for (int i = 0; i < k; i++) {
            idxOf.put(sccMembers.get(i), i);
        }

        List<IPatternDetails> distinctPatterns = new ArrayList<>(k);
        Map<IPatternDetails, Integer> patIdxMap = new LinkedHashMap<>();
        int[] patternOfItem = new int[k];

        for (int i = 0; i < k; i++) {
            AEKey key = sccMembers.get(i);
            IPatternDetails pat;
            if (key.equals(newItem)) {
                pat = newPattern;
            } else {
                Node n = resolved.get(key);
                if (n == null || n.pattern() == null) return null;
                pat = n.pattern();
            }
            Integer existingIdx = patIdxMap.get(pat);
            if (existingIdx == null) {
                existingIdx = distinctPatterns.size();
                patIdxMap.put(pat, existingIdx);
                distinctPatterns.add(pat);
            }
            patternOfItem[i] = existingIdx;
        }

        int m = distinctPatterns.size();
        long[][] produce = new long[k][m];
        long[][] consume = new long[k][m];
        boolean[] patFilled = new boolean[m];

        try {
            for (int i = 0; i < k; i++) {
                AEKey key = sccMembers.get(i);
                int p = patternOfItem[i];
                if (patFilled[p]) continue;
                patFilled[p] = true;

                if (key.equals(newItem)) {
                    produce[i][p] = Math.addExact(produce[i][p], newParsed.perCraftYield());
                    if (newParsed.selfInput() > 0L) {
                        consume[i][p] = Math.addExact(consume[i][p], newParsed.selfInput());
                    }
                    for (Map.Entry<AEKey, Long> e : newParsed.edgeAmounts().entrySet()) {
                        Integer targetIdx = idxOf.get(e.getKey());
                        if (targetIdx != null) {
                            consume[targetIdx][p] = Math.addExact(consume[targetIdx][p], e.getValue());
                        }
                    }
                    for (Map.Entry<AEKey, Long> out : newParsed.sideOutputs().entrySet()) {
                        Integer outIdx = idxOf.get(out.getKey());
                        if (outIdx != null) {
                            produce[outIdx][p] = Math.addExact(produce[outIdx][p], out.getValue());
                        }
                    }
                } else {
                    Node n = resolved.get(key);
                    produce[i][p] = Math.addExact(produce[i][p], n.perCraftYield());
                    if (n.selfInputPerCraft() > 0L) {
                        consume[i][p] = Math.addExact(consume[i][p], n.selfInputPerCraft());
                    }
                    for (InputEdge e : n.inputs()) {
                        Integer targetIdx = idxOf.get(e.item());
                        if (targetIdx != null) {
                            consume[targetIdx][p] = Math.addExact(consume[targetIdx][p], e.amountPerCraft());
                        }
                    }
                    for (Map.Entry<AEKey, Long> out : n.sideOutputs().entrySet()) {
                        Integer outIdx = idxOf.get(out.getKey());
                        if (outIdx != null) {
                            produce[outIdx][p] = Math.addExact(produce[outIdx][p], out.getValue());
                        }
                    }
                }
            }
        } catch (ArithmeticException e) {
            return null;
        }

        return CycleMatrix.analyze(k, m, patternOfItem, produce, consume);
    }

    private static @Nullable CycleGroup buildCycleGroup(List<AEKey> sccMembers, Map<AEKey, Node> resolved) {
        int k = sccMembers.size();
        Map<AEKey, Integer> idxOf = new HashMap<>(k * 2);
        for (int i = 0; i < k; i++) {
            idxOf.put(sccMembers.get(i), i);
        }

        List<IPatternDetails> distinctPatterns = new ArrayList<>(k);
        Map<IPatternDetails, Integer> patIdxMap = new LinkedHashMap<>();
        int[] patternOfItem = new int[k];

        for (int i = 0; i < k; i++) {
            Node n = resolved.get(sccMembers.get(i));
            if (n == null || n.pattern() == null) return null;
            IPatternDetails pat = n.pattern();
            Integer existingIdx = patIdxMap.get(pat);
            if (existingIdx == null) {
                existingIdx = distinctPatterns.size();
                patIdxMap.put(pat, existingIdx);
                distinctPatterns.add(pat);
            }
            patternOfItem[i] = existingIdx;
        }

        int m = distinctPatterns.size();
        long[][] produce = new long[k][m];
        long[][] consume = new long[k][m];
        boolean[] patFilled = new boolean[m];

        try {
            for (int i = 0; i < k; i++) {
                int p = patternOfItem[i];
                if (patFilled[p]) continue;
                patFilled[p] = true;

                Node n = resolved.get(sccMembers.get(i));
                produce[i][p] = Math.addExact(produce[i][p], n.perCraftYield());
                if (n.selfInputPerCraft() > 0L) {
                    consume[i][p] = Math.addExact(consume[i][p], n.selfInputPerCraft());
                }
                for (InputEdge e : n.inputs()) {
                    Integer targetIdx = idxOf.get(e.item());
                    if (targetIdx != null) {
                        consume[targetIdx][p] = Math.addExact(consume[targetIdx][p], e.amountPerCraft());
                    }
                }
                for (Map.Entry<AEKey, Long> out : n.sideOutputs().entrySet()) {
                    Integer outIdx = idxOf.get(out.getKey());
                    if (outIdx != null) {
                        produce[outIdx][p] = Math.addExact(produce[outIdx][p], out.getValue());
                    }
                }
            }
        } catch (ArithmeticException e) {
            return null;
        }

        CycleMatrix matrix = CycleMatrix.analyze(k, m, patternOfItem, produce, consume);
        if (matrix == null) return null;

        long minSeed = 1L;
        for (int i = 0; i < k; i++) {
            for (int p = 0; p < m; p++) {
                if (consume[i][p] > minSeed) {
                    minSeed = consume[i][p];
                }
            }
        }
        return new CycleGroup(List.copyOf(sccMembers), List.copyOf(distinctPatterns), matrix, minSeed);
    }

    /**
     * Iterative Tarjan's Strongly Connected Components algorithm over {@code Node.inputs()} edges.
     * Stack-safe for arbitrarily deep crafting chains.
     */
    private static List<List<AEKey>> computeTarjanSccs(Map<AEKey, Node> resolved) {
        int n = resolved.size();
        AEKey[] keys = resolved.keySet().toArray(AEKey[]::new);
        Map<AEKey, Integer> idOf = new HashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            idOf.put(keys[i], i);
        }

        int[][] adj = new int[n][];
        for (int i = 0; i < n; i++) {
            Node node = resolved.get(keys[i]);
            if (node == null || node.inputs().isEmpty()) {
                adj[i] = new int[0];
            } else {
                List<InputEdge> ins = node.inputs();
                int[] buf = new int[ins.size()];
                int cnt = 0;
                for (InputEdge e : ins) {
                    Integer dep = idOf.get(e.item());
                    if (dep != null) buf[cnt++] = dep;
                }
                adj[i] = cnt == buf.length ? buf : Arrays.copyOf(buf, cnt);
            }
        }

        int[] index = new int[n];
        Arrays.fill(index, -1);
        int[] lowlink = new int[n];
        boolean[] onStack = new boolean[n];
        int[] tarjanStack = new int[n];
        int tarjanTop = 0;

        int[] dfsNode = new int[n];
        int[] dfsEdge = new int[n];
        int dfsTop = 0;
        int nextIdx = 0;

        List<List<AEKey>> sccs = new ArrayList<>();

        for (int start = 0; start < n; start++) {
            if (index[start] != -1) continue;

            index[start] = lowlink[start] = nextIdx++;
            tarjanStack[tarjanTop++] = start;
            onStack[start] = true;
            dfsNode[dfsTop] = start;
            dfsEdge[dfsTop] = 0;
            dfsTop++;

            while (dfsTop > 0) {
                int v = dfsNode[dfsTop - 1];
                int ei = dfsEdge[dfsTop - 1];
                if (ei < adj[v].length) {
                    dfsEdge[dfsTop - 1] = ei + 1;
                    int w = adj[v][ei];
                    if (index[w] == -1) {
                        index[w] = lowlink[w] = nextIdx++;
                        tarjanStack[tarjanTop++] = w;
                        onStack[w] = true;
                        dfsNode[dfsTop] = w;
                        dfsEdge[dfsTop] = 0;
                        dfsTop++;
                    } else if (onStack[w]) {
                        if (index[w] < lowlink[v]) {
                            lowlink[v] = index[w];
                        }
                    }
                } else {
                    dfsTop--;
                    if (dfsTop > 0) {
                        int parent = dfsNode[dfsTop - 1];
                        if (lowlink[v] < lowlink[parent]) {
                            lowlink[parent] = lowlink[v];
                        }
                    }
                    if (lowlink[v] == index[v]) {
                        List<AEKey> comp = new ArrayList<>();
                        while (true) {
                            int w = tarjanStack[--tarjanTop];
                            onStack[w] = false;
                            comp.add(keys[w]);
                            if (w == v) break;
                        }
                        sccs.add(comp);
                    }
                }
            }
        }
        return sccs;
    }

    private static Map<AEKey, Integer> computeBfsDepths(AEKey root, Map<AEKey, Node> resolved) {
        Map<AEKey, Integer> depth = new HashMap<>(resolved.size() * 2);
        Deque<AEKey> queue = new ArrayDeque<>();
        depth.put(root, 0);
        queue.add(root);
        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            int d = depth.get(cur);
            Node node = resolved.get(cur);
            if (node == null) continue;
            for (InputEdge e : node.inputs()) {
                if (resolved.containsKey(e.item()) && !depth.containsKey(e.item())) {
                    depth.put(e.item(), d + 1);
                    queue.add(e.item());
                }
            }
            if (node.seedRecipe() != null) {
                for (InputEdge e : node.seedRecipe().inputs()) {
                    if (resolved.containsKey(e.item()) && !depth.containsKey(e.item())) {
                        depth.put(e.item(), d + 1);
                        queue.add(e.item());
                    }
                }
            }
        }
        return depth;
    }

    /**
     * Kahn topological sort over condensed cycle groups so that:
     * <ul>
     *   <li>Every node depending on ANY member of a cycle appears AFTER all members of the cycle
     *       (thus visited BEFORE the cycle during reverse-topological demand propagation).</li>
     *   <li>Every dependency of ANY member of a cycle appears BEFORE all members of the cycle
     *       (thus visited AFTER the cycle is solved).</li>
     *   <li>Members of a {@link CycleGroup} appear contiguously with {@code members[0]} (head) last
     *       so the reverse-topological walk hits {@code members[0]} first.</li>
     * </ul>
     */
    private static List<Node> topoSortCondensed(
            Map<AEKey, Node> nodes,
            List<CycleGroup> cycles,
            Map<AEKey, CycleGroup> cycleByMember
    ) {
        // Assign each item a group ID (canonical representative key: cycle head for cycle members, self otherwise).
        Map<AEKey, AEKey> repOf = new LinkedHashMap<>(nodes.size() * 2);
        Map<AEKey, List<AEKey>> groupMembers = new LinkedHashMap<>();
        for (AEKey k : nodes.keySet()) {
            CycleGroup cg = cycleByMember.get(k);
            AEKey rep = cg != null ? cg.members().get(0) : k;
            repOf.put(k, rep);
            if (!groupMembers.containsKey(rep)) {
                if (cg != null) {
                    // Store cycle members in forward order so that after reversing Kahn's output,
                    // members[k-1] ... members[1] come before members[0] (head last -> visited first in reverse!).
                    List<AEKey> rev = new ArrayList<>(cg.members());
                    groupMembers.put(rep, rev);
                } else {
                    groupMembers.put(rep, List.of(k));
                }
            }
        }

        // Build condensed DAG adjacency (dependent group -> set of dependency groups)
        Map<AEKey, Integer> inDegree = new LinkedHashMap<>(groupMembers.size() * 2);
        Map<AEKey, Set<AEKey>> groupDeps = new LinkedHashMap<>(groupMembers.size() * 2);
        for (AEKey rep : groupMembers.keySet()) {
            inDegree.put(rep, 0);
            groupDeps.put(rep, new LinkedHashSet<>());
        }

        for (Node n : nodes.values()) {
            AEKey fromRep = repOf.get(n.item());
            Set<AEKey> deps = groupDeps.get(fromRep);
            for (InputEdge e : n.inputs()) {
                AEKey toRep = repOf.get(e.item());
                if (toRep != null && !toRep.equals(fromRep) && deps.add(toRep)) {
                    inDegree.merge(toRep, 1, Integer::sum);
                }
            }
            if (n.seedRecipe() != null) {
                for (InputEdge e : n.seedRecipe().inputs()) {
                    AEKey toRep = repOf.get(e.item());
                    if (toRep != null && !toRep.equals(fromRep) && deps.add(toRep)) {
                        inDegree.merge(toRep, 1, Integer::sum);
                    }
                }
            }
        }

        Deque<AEKey> queue = new ArrayDeque<>();
        for (Map.Entry<AEKey, Integer> e : inDegree.entrySet()) {
            if (e.getValue() == 0) queue.add(e.getKey());
        }

        List<Node> sorted = new ArrayList<>(nodes.size());
        int emittedGroups = 0;
        while (!queue.isEmpty()) {
            AEKey rep = queue.poll();
            emittedGroups++;
            for (AEKey member : groupMembers.get(rep)) {
                Node n = nodes.get(member);
                if (n != null) sorted.add(n);
            }
            for (AEKey depRep : groupDeps.get(rep)) {
                int deg = inDegree.merge(depRep, -1, Integer::sum);
                if (deg == 0) queue.add(depRep);
            }
        }

        Collections.reverse(sorted);
        if (emittedGroups != groupMembers.size() || sorted.size() != nodes.size()) {
            throw new TooComplexException("cyclic dependency");
        }
        return sorted;
    }
}
