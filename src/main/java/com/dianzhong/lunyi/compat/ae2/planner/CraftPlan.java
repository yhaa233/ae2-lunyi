package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Result of CraftPlanner2.plan().
 * baseNeeds: items to extract from storage (intermediates that come from stock + true base materials).
 * deliveries: requested output plus unused batch remainders and byproducts, grouped by key.
 * craftCounts: how many times each item's recipe fires.
 * steps: topological order for display (deepest dependency first).
 * <p>
 * BigInteger views ({@link #bigCraftCounts()}, {@link #bigBaseNeeds()}, {@link #bigDeliveries()},
 * {@link #patternCrafts()}, {@link #infiniteNeeds()}) preserve full precision when quantities exceed
 * {@code Long.MAX_VALUE} or draw from ME infinite cells.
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
        List<Step> steps,
        Map<AEKey, BigInteger> bigCraftCounts,
        Map<AEKey, BigInteger> bigBaseNeeds,
        Map<AEKey, BigInteger> bigDeliveries,
        Map<IPatternDetails, BigInteger> patternCrafts,
        Set<AEKey> infiniteNeeds,
        boolean hasCycleOrRecursion
) {
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    public record Missing(AEKey item, long need, long have) {}
    public record PlanError(AEKey item, String reason) {}
    public record Step(AEKey item, long craftCount, long fromStock, String patternClass) {}

    /** Backwards-compatible 9-argument constructor. */
    public CraftPlan(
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
        this(success, target, requestedAmount, craftCounts, baseNeeds, deliveries, missing, errors, steps,
                toBigMap(craftCounts), toBigMap(baseNeeds), toBigMap(deliveries),
                Map.of(), Set.of(), false);
    }

    public static CraftPlan failure(GenericStack target, long requested,
                                    List<Missing> missing, List<PlanError> errors) {
        return failure(target, requested, missing, errors, false);
    }

    public static CraftPlan failure(GenericStack target, long requested,
                                    List<Missing> missing, List<PlanError> errors,
                                    boolean hasCycleOrRecursion) {
        return new CraftPlan(false, target, requested,
                Map.of(), Map.of(), Map.of(), missing, errors, List.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), hasCycleOrRecursion);
    }

    public static long clampToLong(BigInteger value) {
        if (value == null || value.signum() <= 0) return 0L;
        return value.compareTo(MAX_LONG) >= 0 ? Long.MAX_VALUE : value.longValue();
    }

    public static Map<AEKey, Long> clampMapToLong(Map<AEKey, BigInteger> bigMap) {
        if (bigMap == null || bigMap.isEmpty()) return Map.of();
        Map<AEKey, Long> out = new LinkedHashMap<>(bigMap.size() * 2);
        bigMap.forEach((k, v) -> {
            if (v != null && v.signum() > 0) {
                out.put(k, clampToLong(v));
            }
        });
        return Collections.unmodifiableMap(out);
    }

    private static Map<AEKey, BigInteger> toBigMap(Map<AEKey, Long> longMap) {
        if (longMap == null || longMap.isEmpty()) return Map.of();
        Map<AEKey, BigInteger> out = new LinkedHashMap<>(longMap.size() * 2);
        longMap.forEach((k, v) -> {
            if (v != null && v > 0L) {
                out.put(k, BigInteger.valueOf(v));
            }
        });
        return Collections.unmodifiableMap(out);
    }
}
