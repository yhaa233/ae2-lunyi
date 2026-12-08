package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;

import java.util.*;

/**
 * Builds a dependency graph from target → patterns → inputs, then
 * returns a topological ordering (deepest dependency first, target last).
 * <p>
 * Validation is performed here: for each item we walk the candidate list
 * from PatternIndex and pick the first one that passes RecipeValidator.check().
 * Items with no passing candidate are marked as base materials (no pattern).
 * Candidates that close a cycle in the selected dependency graph are skipped
 * and the next one is tried. If all candidates are cyclic the item becomes
 * a base material.
 */
final class CraftGraph {

    static final int DEFAULT_NODE_LIMIT = 512;

    static class TooComplexException extends RuntimeException {
        TooComplexException(String msg) { super(msg); }
    }

    record InputEdge(AEKey item, long amountPerCraft) {}

    record Node(
            AEKey item,
            IPatternDetails pattern,       // null = base material
            long perCraftYield,
            Map<AEKey, Long> sideOutputs,  // byproducts + container remainders per craft
            List<InputEdge> inputs,
            Map<AEKey, Long> retained,
            String rejectReason            // non-null when all candidates were rejected
    ) {}

    // -----------------------------------------------------------------------

    /**
     * @return nodes in topological order: dependencies before dependents,
     *         target node last. Each item appears exactly once.
     */
    static List<Node> build(
            AEKey target,
            PatternIndex index,
            RecipeValidator.Check minCheck,  // patterns below this are skipped (unused; kept for API symmetry)
            Level level,
            int nodeLimit
    ) {
        Map<AEKey, Node> resolved = new LinkedHashMap<>();
        Deque<AEKey> stack = new ArrayDeque<>();
        Set<AEKey> queued = new HashSet<>();

        stack.push(target);
        queued.add(target);

        while (!stack.isEmpty()) {
            AEKey item = stack.pop();
            Node tentative = resolve(item, index, level, resolved);
            resolved.put(item, tentative);

            if (resolved.size() > nodeLimit) {
                throw new TooComplexException(
                        "craft graph exceeded " + nodeLimit + " nodes at " + item);
            }

            if (tentative.pattern() != null) {
                // Push unresolved inputs onto the DFS stack (reverse order for consistent output)
                List<InputEdge> inputs = tentative.inputs();
                for (int i = inputs.size() - 1; i >= 0; i--) {
                    AEKey dep = inputs.get(i).item();
                    if (!resolved.containsKey(dep) && !queued.contains(dep)) {
                        queued.add(dep);
                        stack.push(dep);
                    }
                }
            }
        }

        return topoSort(resolved);
    }

    // -----------------------------------------------------------------------

    private static Node resolve(
            AEKey item,
            PatternIndex index,
            Level level,
            Map<AEKey, Node> resolved
    ) {
        List<PatternIndex.Candidate> candidates = index.forOutput(item);
        String lastReason = null;

        for (PatternIndex.Candidate candidate : candidates) {
            IPatternDetails pattern = candidate.pattern();
            var mmcrRetained = MmcrPatterns.retained(pattern);
            Map<AEKey, Long> retained = mmcrRetained == null ? new LinkedHashMap<>() : new LinkedHashMap<>(mmcrRetained);
            Map<AEKey, Long> unassigned = mmcrRetained == null ? Map.of() : new HashMap<>(mmcrRetained);
            Map<AEKey, Long> sideOutputs = new LinkedHashMap<>();
            Map<AEKey, Long> edgeAmounts = new LinkedHashMap<>();
            long perCraftYield = candidate.perCraftYield();

            boolean cycles = false;
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length == 0) continue;
                AEKey inputKey = possible[0].what();
                long mult = Math.max(1L, input.getMultiplier());
                long amt = Math.multiplyExact(possible[0].amount(), mult);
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
                if (reaches(inputKey, item, resolved)) {
                    cycles = true;
                    break;
                }
                edgeAmounts.merge(inputKey, amt, Math::addExact);
            }
            if (cycles) {
                lastReason = "cyclic dependency";
                continue;
            }

            // Validate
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

            // Collect byproducts alongside container remainders.
            for (GenericStack out : pattern.getOutputs()) {
                if (out.what().equals(item)) continue;
                sideOutputs.merge(out.what(), out.amount(), Math::addExact);
            }

            List<InputEdge> edges = new ArrayList<>(edgeAmounts.size());
            edgeAmounts.forEach((k, v) -> edges.add(new InputEdge(k, v)));

            return new Node(item, pattern, perCraftYield,
                    Collections.unmodifiableMap(sideOutputs),
                    Collections.unmodifiableList(edges),
                    Collections.unmodifiableMap(retained), null);
        }

        // No usable candidate → base material
        return new Node(item, null, 1L, Map.of(), List.of(), Map.of(), lastReason);
    }

    private static boolean reaches(AEKey input, AEKey item, Map<AEKey, Node> resolved) {
        if (input.equals(item)) return true;
        if (!resolved.containsKey(input)) return false;
        Set<AEKey> visited = new HashSet<>();
        Deque<AEKey> pending = new ArrayDeque<>();
        pending.push(input);
        while (!pending.isEmpty()) {
            AEKey key = pending.pop();
            Node node = resolved.get(key);
            if (node == null || !visited.add(key)) continue;
            for (InputEdge edge : node.inputs()) {
                if (edge.item().equals(item)) return true;
                pending.push(edge.item());
            }
        }
        return false;
    }

    // Simple Kahn topological sort on the resolved map
    private static List<Node> topoSort(Map<AEKey, Node> nodes) {
        // Build in-degree map (how many *resolved* nodes depend on each item)
        Map<AEKey, Integer> inDegree = new LinkedHashMap<>();
        for (AEKey k : nodes.keySet()) inDegree.put(k, 0);
        for (Node n : nodes.values()) {
            for (InputEdge e : n.inputs()) {
                if (nodes.containsKey(e.item())) {
                    inDegree.merge(e.item(), 1, Integer::sum);
                }
            }
        }

        Deque<AEKey> queue = new ArrayDeque<>();
        for (Map.Entry<AEKey, Integer> e : inDegree.entrySet()) {
            if (e.getValue() == 0) queue.add(e.getKey());
        }

        List<Node> sorted = new ArrayList<>(nodes.size());
        while (!queue.isEmpty()) {
            AEKey k = queue.poll();
            Node n = nodes.get(k);
            if (n != null) sorted.add(n);
            Node node = nodes.get(k);
            if (node != null) {
                for (InputEdge e : node.inputs()) {
                    if (!nodes.containsKey(e.item())) continue;
                    int deg = inDegree.merge(e.item(), -1, Integer::sum);
                    if (deg == 0) queue.add(e.item());
                }
            }
        }

        // Kahn emits dependents first; the planner needs leaves first and the target last.
        Collections.reverse(sorted);
        if (sorted.size() != nodes.size()) throw new TooComplexException("cyclic dependency");

        return sorted;
    }
}
