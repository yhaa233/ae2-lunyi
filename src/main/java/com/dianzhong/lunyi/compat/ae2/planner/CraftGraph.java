package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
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
 *   <li>Multi-step amplifying cycles (e.g. {@code A + X -> B}, {@code B + Y -> 2 A}, or general
 *       {@code prod(outputs) > prod(inputs)} cycles), condensed cleanly so all external demands
 *       are aggregated before solving the cycle.</li>
 *   <li>Non-amplifying cycles ({@code prod(outputs) <= prod(inputs)}, e.g. {@code Block <-> 9 Ingot})
 *       are skipped so they fall back to alternative recipes or base materials.</li>
 * </ul>
 */
final class CraftGraph {

    /** 默认无节点上限（传正整数且 < Integer.MAX_VALUE 时仍支持显式自定义上限）。 */
    static final int DEFAULT_NODE_LIMIT = Integer.MAX_VALUE;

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
            List<InputEdge> inputs,                   // DAG input edges (excludes self-loop & cycle back-edge)
            Map<AEKey, Long> retained,
            @Nullable String rejectReason,            // non-null when all candidates were rejected
            long selfInputPerCraft,                   // > 0 for direct self-recursive amplifying pattern
            @Nullable InputEdge cycleBackEdge,        // non-null when this node closes an amplifying cycle
            @Nullable SeedRecipe seedRecipe           // optional non-cyclic seed recipe for self/cycle bootstrap
    ) {
        boolean isSelfRecursive() {
            return pattern != null && selfInputPerCraft > 0L;
        }
    }

    /**
     * A multi-step amplifying cycle {@code members = [v_0, v_1, ..., v_{k-1}]} where:
     * {@code v_0} consumes {@code cycleIn[0]} of {@code v_1} (yield {@code out[0]}),
     * ...,
     * {@code v_{k-1}} consumes {@code cycleIn[k-1]} of {@code v_0} via its back-edge (yield {@code out[k-1]}),
     * and {@code prod(out) > prod(cycleIn)}.
     */
    record CycleGroup(List<AEKey> members, long[] cycleIn, long[] cycleOut) {}

    record BuildResult(
            List<Node> nodes,                         // topological order (leaves first, target last)
            List<CycleGroup> cycles,                  // detected multi-step amplifying cycles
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
        List<CycleGroup> cycles = new ArrayList<>();
        Map<AEKey, CycleGroup> cycleByMember = new HashMap<>();
        Deque<AEKey> stack = new ArrayDeque<>();
        Set<AEKey> queued = new HashSet<>();
        boolean hasCycleOrRecursion = false;

        stack.push(target);
        queued.add(target);

        boolean enforceLimit = nodeLimit > 0 && nodeLimit < Integer.MAX_VALUE;

        while (!stack.isEmpty()) {
            AEKey item = stack.pop();
            if (resolved.containsKey(item)) continue;

            ResolveOutcome outcome = resolve(item, index, level, resolved, cycleByMember);
            Node tentative = outcome.node();
            resolved.put(item, tentative);

            if (tentative.isSelfRecursive()) {
                hasCycleOrRecursion = true;
            }
            if (outcome.newCycle() != null) {
                CycleGroup cg = outcome.newCycle();
                cycles.add(cg);
                for (AEKey member : cg.members()) {
                    cycleByMember.put(member, cg);
                }
                hasCycleOrRecursion = true;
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

        // Attach optional non-cyclic seed recipes to multi-step cycle members that didn't know
        // they were cyclic when first resolved, and expand any newly referenced seed inputs.
        if (!cycles.isEmpty()) {
            for (CycleGroup cg : cycles) {
                for (AEKey member : cg.members()) {
                    Node existing = resolved.get(member);
                    if (existing != null && existing.pattern() != null && existing.seedRecipe() == null) {
                        SeedRecipe seed = findNonCyclicSeed(member, existing.pattern(), index, level, resolved);
                        if (seed != null) {
                            resolved.put(member, withSeed(existing, seed));
                            pushEdges(seed.inputs(), resolved, queued, stack);
                        }
                    }
                }
            }
            while (!stack.isEmpty()) {
                AEKey item = stack.pop();
                if (resolved.containsKey(item)) continue;
                ResolveOutcome outcome = resolve(item, index, level, resolved, cycleByMember);
                Node tentative = outcome.node();
                resolved.put(item, tentative);
                if (tentative.isSelfRecursive() || outcome.newCycle() != null) {
                    hasCycleOrRecursion = true;
                }
                if (outcome.newCycle() != null) {
                    CycleGroup cg = outcome.newCycle();
                    cycles.add(cg);
                    for (AEKey member : cg.members()) {
                        cycleByMember.put(member, cg);
                    }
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

        List<Node> sorted = topoSortCondensed(resolved, cycles, cycleByMember);
        return new BuildResult(sorted, Collections.unmodifiableList(cycles),
                Collections.unmodifiableMap(cycleByMember), hasCycleOrRecursion);
    }

    private static void pushEdges(List<InputEdge> inputs, Map<AEKey, Node> resolved,
                                  Set<AEKey> queued, Deque<AEKey> stack) {
        for (int i = inputs.size() - 1; i >= 0; i--) {
            AEKey dep = inputs.get(i).item();
            if (!resolved.containsKey(dep) && !queued.contains(dep)) {
                queued.add(dep);
                stack.push(dep);
            }
        }
    }

    private static Node withSeed(Node node, SeedRecipe seed) {
        return new Node(node.item(), node.pattern(), node.perCraftYield(),
                node.sideOutputs(), node.inputs(), node.retained(), node.rejectReason(),
                node.selfInputPerCraft(), node.cycleBackEdge(), seed);
    }

    // -----------------------------------------------------------------------

    private record ResolveOutcome(Node node, @Nullable CycleGroup newCycle) {}

    private static ResolveOutcome resolve(
            AEKey item,
            PatternIndex index,
            Level level,
            Map<AEKey, Node> resolved,
            Map<AEKey, CycleGroup> cycleByMember
    ) {
        List<PatternIndex.Candidate> candidates = index.forOutput(item);
        String lastReason = null;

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

            // Detect multi-step cycles among non-self edges.
            InputEdge amplifyingBackEdge = null;
            CycleGroup detectedCycle = null;
            boolean badCycle = false;

            for (Map.Entry<AEKey, Long> entry : parsed.edgeAmounts().entrySet()) {
                AEKey inputKey = entry.getKey();
                long amt = entry.getValue();
                List<AEKey> path = findPath(inputKey, item, resolved);
                if (path == null) {
                    continue;
                }
                // This edge closes a multi-step cycle: path = [inputKey, ..., item].
                // Only allow clean simple amplifying cycles (not overlapping an existing cycle or self-loop).
                if (selfInput > 0L || amplifyingBackEdge != null) {
                    badCycle = true;
                    break;
                }
                CycleGroup candidateCycle = tryBuildAmplifyingCycle(path, item, perCraftYield, inputKey, amt,
                        resolved, cycleByMember);
                if (candidateCycle == null) {
                    badCycle = true;
                    break;
                }
                amplifyingBackEdge = new InputEdge(inputKey, amt);
                detectedCycle = candidateCycle;
            }

            if (badCycle) {
                lastReason = "cyclic dependency";
                continue;
            }

            // Validate recipe authenticity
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

            List<InputEdge> edges = new ArrayList<>(parsed.edgeAmounts().size());
            AEKey backTarget = amplifyingBackEdge == null ? null : amplifyingBackEdge.item();
            for (Map.Entry<AEKey, Long> e : parsed.edgeAmounts().entrySet()) {
                if (e.getKey().equals(backTarget)) continue;
                edges.add(new InputEdge(e.getKey(), e.getValue()));
            }

            SeedRecipe seedRecipe = null;
            if (selfInput > 0L || amplifyingBackEdge != null) {
                seedRecipe = findNonCyclicSeed(item, pattern, index, level, resolved);
            }

            Node node = new Node(item, pattern, perCraftYield,
                    Collections.unmodifiableMap(parsed.sideOutputs()),
                    Collections.unmodifiableList(edges),
                    Collections.unmodifiableMap(parsed.retained()),
                    null, selfInput, amplifyingBackEdge, seedRecipe);
            return new ResolveOutcome(node, detectedCycle);
        }

        // No usable candidate → base material
        return new ResolveOutcome(
                new Node(item, null, 1L, Map.of(), List.of(), Map.of(), lastReason, 0L, null, null),
                null);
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
            Map<AEKey, Node> resolved
    ) {
        for (PatternIndex.Candidate candidate : index.forOutput(item)) {
            if (candidate.pattern() == excludePattern) continue;
            ParsedPattern parsed = parsePattern(item, candidate, index, level);
            if (parsed == null || parsed.selfInput() > 0L) continue;
            boolean cyclic = false;
            for (AEKey inputKey : parsed.edgeAmounts().keySet()) {
                if (findPath(inputKey, item, resolved) != null) {
                    cyclic = true;
                    break;
                }
            }
            if (cyclic) continue;
            if (RecipeValidator.check(level, candidate.pattern()) != RecipeValidator.Check.OK) continue;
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

    /**
     * Try to validate {@code path = [v_0, v_1, ..., v_{k-1}]} closed by {@code v_{k-1} -> v_0}
     * as a net-amplifying simple cycle ({@code prod(out) > prod(in)}).
     */
    private static @Nullable CycleGroup tryBuildAmplifyingCycle(
            List<AEKey> path,
            AEKey closingItem,
            long closingYield,
            AEKey backTarget,
            long backAmount,
            Map<AEKey, Node> resolved,
            Map<AEKey, CycleGroup> cycleByMember
    ) {
        int k = path.size();
        if (k < 2) return null;
        if (!path.get(0).equals(backTarget) || !path.get(k - 1).equals(closingItem)) return null;

        // Disallow overlapping cycles or mixing self-recursive nodes into a multi-step cycle.
        for (int j = 0; j < k; j++) {
            AEKey member = path.get(j);
            if (cycleByMember.containsKey(member)) return null;
            if (j < k - 1) {
                Node node = resolved.get(member);
                if (node == null || node.pattern() == null || node.isSelfRecursive()) return null;
            }
        }

        long[] cycleIn = new long[k];
        long[] cycleOut = new long[k];
        BigInteger prodOut = BigInteger.ONE;
        BigInteger prodIn = BigInteger.ONE;

        for (int j = 0; j < k - 1; j++) {
            Node node = resolved.get(path.get(j));
            AEKey next = path.get(j + 1);
            long edgeAmt = 0L;
            for (InputEdge e : node.inputs()) {
                if (e.item().equals(next)) {
                    edgeAmt = e.amountPerCraft();
                    break;
                }
            }
            if (edgeAmt <= 0L || node.perCraftYield() <= 0L) return null;
            cycleIn[j] = edgeAmt;
            cycleOut[j] = node.perCraftYield();
            prodOut = prodOut.multiply(BigInteger.valueOf(cycleOut[j]));
            prodIn = prodIn.multiply(BigInteger.valueOf(cycleIn[j]));
        }

        if (backAmount <= 0L || closingYield <= 0L) return null;
        cycleIn[k - 1] = backAmount;
        cycleOut[k - 1] = closingYield;
        prodOut = prodOut.multiply(BigInteger.valueOf(closingYield));
        prodIn = prodIn.multiply(BigInteger.valueOf(backAmount));

        // Must be strictly net-amplifying: prod(outputs) > prod(inputs).
        if (prodOut.compareTo(prodIn) <= 0) {
            return null;
        }
        return new CycleGroup(List.copyOf(path), cycleIn, cycleOut);
    }

    /**
     * Iterative BFS from {@code start} to {@code target} over already-resolved DAG input edges.
     * Returns the shortest path {@code [start, ..., target]} if reachable, or {@code null} otherwise.
     */
    private static @Nullable List<AEKey> findPath(AEKey start, AEKey target, Map<AEKey, Node> resolved) {
        if (start.equals(target)) return List.of(start);
        if (!resolved.containsKey(start)) return null;

        Map<AEKey, AEKey> parent = new HashMap<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        parent.put(start, null);
        queue.add(start);

        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            Node node = resolved.get(cur);
            if (node == null) continue;
            for (InputEdge edge : node.inputs()) {
                AEKey next = edge.item();
                if (next.equals(target)) {
                    List<AEKey> path = new ArrayList<>();
                    path.add(target);
                    AEKey p = cur;
                    while (p != null) {
                        path.add(p);
                        p = parent.get(p);
                    }
                    Collections.reverse(path);
                    return path;
                }
                if (resolved.containsKey(next) && !parent.containsKey(next)) {
                    parent.put(next, cur);
                    queue.add(next);
                }
            }
            if (node.seedRecipe() != null) {
                for (InputEdge edge : node.seedRecipe().inputs()) {
                    AEKey next = edge.item();
                    if (next.equals(target)) {
                        List<AEKey> path = new ArrayList<>();
                        path.add(target);
                        AEKey p = cur;
                        while (p != null) {
                            path.add(p);
                            p = parent.get(p);
                        }
                        Collections.reverse(path);
                        return path;
                    }
                    if (resolved.containsKey(next) && !parent.containsKey(next)) {
                        parent.put(next, cur);
                        queue.add(next);
                    }
                }
            }
        }
        return null;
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
                    // Store cycle members in reverse so that after reversing Kahn's output,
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
