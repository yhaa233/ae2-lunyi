package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link CraftPlanner2#planHuge} 的无上限精确规划结果。
 * <p>
 * 全程使用 {@link HugeCount}（符号精确整数）表示请求量、配方执行次数、原料消耗、产物交付与缺料，
 * 彻底消除 {@code long} 与 {@code BigInteger} 的位数上限（支持 {@code 1e100000}、{@code 1e100000000}
 * 乃至 {@code 10^((6.02e23)^(6.02e23))}）。
 */
public record HugeCraftPlan(
        boolean success,
        GenericStack target,
        HugeCount requestedAmount,
        Map<AEKey, HugeCount> craftCounts,
        Map<AEKey, HugeCount> baseNeeds,
        Map<AEKey, HugeCount> deliveries,
        Map<IPatternDetails, HugeCount> patternCrafts,
        Set<AEKey> infiniteNeeds,
        List<Missing> missing,
        List<CraftPlan.PlanError> errors,
        boolean hasCycleOrRecursion
) {
    public record Missing(AEKey item, HugeCount need, HugeCount have) {}

    public static HugeCraftPlan failure(GenericStack target, HugeCount requested,
                                        List<Missing> missing, List<CraftPlan.PlanError> errors,
                                        boolean hasCycleOrRecursion) {
        return new HugeCraftPlan(false, target, requested == null ? HugeCount.ZERO : requested,
                Map.of(), Map.of(), Map.of(), Map.of(), Set.of(), missing, errors, hasCycleOrRecursion);
    }
}
