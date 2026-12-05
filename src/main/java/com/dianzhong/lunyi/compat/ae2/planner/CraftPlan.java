package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.util.List;
import java.util.Map;

/**
 * Result of CraftPlanner2.plan().
 * baseNeeds: items to extract from storage (intermediates that come from stock + true base materials).
 * deliveries: requested output plus unused batch remainders and byproducts, grouped by key.
 * craftCounts: how many times each pattern fires.
 * steps: topological order for display (deepest dependency first).
 */
public record CraftPlan(
        boolean success,
        GenericStack target,
        long requestedAmount,
        Map<AEKey, Long> craftCounts,
        Map<AEKey, Long> baseNeeds,
        Map<AEKey, Long> deliveries,
        List<Missing> missing,
        List<PlanError> errors,
        List<Step> steps
) {
    public record Missing(AEKey item, long need, long have) {}
    public record PlanError(AEKey item, String reason) {}
    public record Step(AEKey item, long craftCount, long fromStock, String patternClass) {}

    public static CraftPlan failure(GenericStack target, long requested,
                                    List<Missing> missing, List<PlanError> errors) {
        return new CraftPlan(false, target, requested,
                Map.of(), Map.of(), Map.of(), missing, errors, List.of());
    }
}
