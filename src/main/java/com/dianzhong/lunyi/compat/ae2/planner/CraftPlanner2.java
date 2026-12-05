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
        // required[item] = total demand aggregated from all parents
        Map<AEKey, Long> required = new LinkedHashMap<>();
        // surplus pool: byproducts + leftover yield available to satisfy demands
        Map<AEKey, Long> surplusPool = new LinkedHashMap<>();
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
        for (int i = nodes.size() - 1; i >= 0; i--) {
            CraftGraph.Node node = nodes.get(i);
            AEKey item = node.item();

            long demand = required.getOrDefault(item, 0L);
            if (demand <= 0) continue;

            // --- Consume surplus pool first ---
            long fromSurplus = Math.min(demand, surplusPool.getOrDefault(item, 0L));
            if (fromSurplus > 0) {
                surplusPool.merge(item, -fromSurplus, Long::sum);
                demand -= fromSurplus;
            }
            if (demand <= 0) continue;

            // --- Then consume stock ---
            // A crafting order requests new output. Only ingredients can come from storage.
            long stockAvail = item.equals(target.what()) ? 0L : stock.count(item);
            long fromStock = Math.min(demand, stockAvail);
            if (fromStock > 0) {
                demand -= fromStock;
                // Record how much of this item we need from storage
                baseNeeds.merge(item, fromStock, Long::sum);
            }
            if (demand <= 0) {
                steps.add(new CraftPlan.Step(item, 0, fromStock,
                        node.pattern() == null ? "stock" : node.pattern().getClass().getSimpleName()));
                continue;
            }

            // --- Need to craft ---
            if (node.pattern() == null) {
                // Base material – record as missing if not enough in stock
                baseNeeds.merge(item, demand, Long::sum);
                long have = fromStock; // already the full available amount
                missing.add(new CraftPlan.Missing(item, demand + fromStock, have));
                // Collect reject reason as a plan error if set
                if (node.rejectReason() != null) {
                    errors.add(new CraftPlan.PlanError(item, node.rejectReason()));
                }
                continue;
            }

            long perYield = node.perCraftYield();
            long craftCount = Math.ceilDiv(demand, perYield);

            craftCounts.merge(item, craftCount, Long::sum);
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

            // Byproducts from this pattern go into the surplus pool
            for (GenericStack out : node.allOutputs()) {
                if (out.what().equals(item)) continue;
                long byproductAmt = Math.multiplyExact(out.amount(), craftCount);
                surplusPool.merge(out.what(), byproductAmt, Math::addExact);
            }

            steps.add(new CraftPlan.Step(item, craftCount, fromStock,
                    node.pattern().getClass().getSimpleName()));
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
}
