package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 合成规划器（纯计算，不读写网络）。
 * <p>
 * 与旧 {@code expand} 的区别：
 * <ul>
 *   <li>数量按 {@code ceil(需求 / 单次产出)} 计算合成次数，余量记入 {@link Plan#surplus()}；</li>
 *   <li>库存够的部分直接用库存，缺的部分再展开补做；</li>
 *   <li>每个候选样板先校验，失败原因挂在对应材料上；</li>
 *   <li>失败不产生副作用，一次性返回完整明细。</li>
 * </ul>
 */
public final class CraftPlanner {
    /** 展开深度上限，防止配方互相引用导致栈溢出。 */
    public static final int MAX_DEPTH = 16;

    private CraftPlanner() {
    }

    /** 校验结果：由调用方（现有 isRealRecipe 等）提供。 */
    public enum Verdict {
        OK,
        STALE,
        FORGED,
        UNKNOWN
    }

    /** 校验回调：返回 verdict + 原因文本。 */
    @FunctionalInterface
    public interface PatternValidator {
        Validation validate(IPatternDetails pattern, AEKey item);
    }

    public record Validation(Verdict verdict, String reason) {
        public static Validation ok() {
            return new Validation(Verdict.OK, null);
        }
    }

    /** 一条材料需求（基础材料或缺口）。 */
    public record Need(AEKey what, long amount, long have, String reason) {
        public long shortage() {
            return Math.max(0L, amount - have);
        }
    }

    /** 规划失败原因，绑定到具体材料。 */
    public record PlanError(AEKey what, String reason) {
    }

    /** 规划结果。 */
    public record Plan(boolean success,
                       Map<AEKey, Long> baseNeeds,
                       Map<AEKey, Long> surplus,
                       Map<AEKey, Long> crafts,
                       List<Need> missing,
                       List<PlanError> errors) {
        public static Plan failure(List<Need> missing, List<PlanError> errors) {
            return new Plan(false, Map.of(), Map.of(), Map.of(), missing, errors);
        }
    }

    /** 解析器：给定物品返回候选样板（按优先级排序）。 */
    @FunctionalInterface
    public interface Resolver {
        List<IPatternDetails> resolve(AEKey what);
    }

    /**
     * 生成规划。
     *
     * @param target    目标物品
     * @param amount    目标数量
     * @param stock     库存查询（返回现有数量）
     * @param resolver  候选样板解析器
     * @param validator 样板校验器
     */
    public static Plan plan(AEKey target, long amount, StockView stock,
                            Resolver resolver, PatternValidator validator) {
        State state = new State(stock, resolver, validator);
        boolean ok = state.expand(target, amount, new HashSet<>(), 0);
        if (!ok) {
            return Plan.failure(state.toNeeds(), state.errors);
        }
        // 汇总缺口
        List<Need> missing = new ArrayList<>();
        for (Map.Entry<AEKey, Long> entry : state.baseNeeds.entrySet()) {
            long have = stock.count(entry.getKey());
            if (have < entry.getValue()) {
                missing.add(new Need(entry.getKey(), entry.getValue(), have,
                        "库存不足"));
            }
        }
        if (!missing.isEmpty() || !state.errors.isEmpty()) {
            return Plan.failure(missing, state.errors);
        }
        return new Plan(true, state.baseNeeds, state.surplus, state.crafts,
                List.of(), List.of());
    }

    /** 库存视图。 */
    @FunctionalInterface
    public interface StockView {
        long count(AEKey what);
    }

    /** 规划过程中的可变状态。 */
    private static final class State {
        private final StockView stock;
        private final Resolver resolver;
        private final PatternValidator validator;

        private final Map<AEKey, Long> baseNeeds = new LinkedHashMap<>();
        private final Map<AEKey, Long> surplus = new LinkedHashMap<>();
        private final Map<AEKey, Long> crafts = new LinkedHashMap<>();
        private final List<PlanError> errors = new ArrayList<>();

        private State(StockView stock, Resolver resolver, PatternValidator validator) {
            this.stock = stock;
            this.resolver = resolver;
            this.validator = validator;
        }

        private List<Need> toNeeds() {
            List<Need> out = new ArrayList<>();
            for (Map.Entry<AEKey, Long> entry : baseNeeds.entrySet()) {
                long have = stock.count(entry.getKey());
                if (have < entry.getValue()) {
                    out.add(new Need(entry.getKey(), entry.getValue(), have, "库存不足"));
                }
            }
            return out;
        }

        /**
         * 展开一个物品。
         *
         * @param what   物品
         * @param amount 需要多少个（成品数量，不是合成次数）
         * @param path   当前链路（防环）
         * @param depth  深度
         */
        private boolean expand(AEKey what, long amount, Set<AEKey> path, int depth) {
            if (depth > MAX_DEPTH) {
                errors.add(new PlanError(what, "配方嵌套过深"));
                return false;
            }
            if (amount <= 0) {
                return true;
            }

            // 1. 库存要么足够、整份直接用；不够就完全自己重做，不用零散库存
            // 顶层目标永远重新制作（下单 N 个就做 N 个）；中间材料库存够则整份使用
            if (depth > 0) {
                long have = stock.count(what);
                if (have >= amount) {
                    baseNeeds.merge(what, amount, Long::sum);
                    return true;
                }
            }
            long remaining = amount;

            // 2. 选一条可用样板（跳过成环的）
            IPatternDetails pattern = null;
            for (IPatternDetails candidate : resolver.resolve(what)) {
                if (loops(candidate, path)) {
                    continue;
                }
                Validation validation = validator.validate(candidate, what);
                if (validation.verdict() != Verdict.OK) {
                    errors.add(new PlanError(what, validation.reason() == null
                            ? validation.verdict().name() : validation.reason()));
                    continue;
                }
                pattern = candidate;
                break;
            }
            if (pattern == null) {
                // 没有可用样板：剩下的部分记为缺口
                baseNeeds.merge(what, remaining, Long::sum);
                return true;
            }

            // 3. 数量：合成次数按单次产出取整，余量记入 surplus
            long outPerCraft = Math.max(1L, primaryOutput(pattern));
            long craftCount = ceilDiv(remaining, outPerCraft);
            crafts.merge(what, craftCount, Long::sum);
            long leftover = craftCount * outPerCraft - remaining;
            if (leftover > 0) {
                surplus.merge(what, leftover, Long::sum);
            }

            // 4. 递归输入
            if (!path.add(what)) {
                baseNeeds.merge(what, remaining, Long::sum);
                return true;
            }
            try {
                for (IPatternDetails.IInput input : pattern.getInputs()) {
                    GenericStack[] possible = input.getPossibleInputs();
                    if (possible.length == 0) {
                        errors.add(new PlanError(what, "样板输入为空"));
                        return false;
                    }
                    long need = possible[0].amount() * Math.max(1L, input.getMultiplier()) * craftCount;
                    if (!expand(possible[0].what(), need, path, depth + 1)) {
                        return false;
                    }
                }
            } finally {
                path.remove(what);
            }
            return true;
        }

        private boolean loops(IPatternDetails pattern, Set<AEKey> path) {
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length > 0 && path.contains(possible[0].what())) {
                    return true;
                }
            }
            return false;
        }
    }

    private static long primaryOutput(IPatternDetails pattern) {
        var outputs = pattern.getOutputs();
        return outputs.isEmpty() ? 1L : Math.max(1L, outputs.get(0).amount());
    }

    public static long ceilDiv(long value, long divisor) {
        return (value + divisor - 1) / divisor;
    }
}
