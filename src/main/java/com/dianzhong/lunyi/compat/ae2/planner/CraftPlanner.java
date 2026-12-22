package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 合成规划器（纯计算，不读写网络）。
 * <p>
 * 已取消深度上限限制，并支持自递归增殖配方与无溢出的大数计算。
 */
public final class CraftPlanner {
    /** 展开深度无限制（保留常量名兼容旧引用）。 */
    public static final int MAX_DEPTH = Integer.MAX_VALUE;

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
     */
    public static Plan plan(AEKey target, long amount, StockView stock,
                            Resolver resolver, PatternValidator validator) {
        State state = new State(stock, resolver, validator);
        boolean ok = state.expand(target, BigInteger.valueOf(amount), new HashSet<>(), 0);
        if (!ok) {
            return Plan.failure(state.toNeeds(), state.errors);
        }
        List<Need> missing = new ArrayList<>();
        for (Map.Entry<AEKey, BigInteger> entry : state.baseNeeds.entrySet()) {
            BigInteger have = state.stockBig(entry.getKey());
            if (have != null && have.compareTo(entry.getValue()) < 0) {
                missing.add(new Need(entry.getKey(),
                        CraftPlan.clampToLong(entry.getValue()),
                        CraftPlan.clampToLong(have),
                        "库存不足"));
            }
        }
        if (!missing.isEmpty() || !state.errors.isEmpty()) {
            return Plan.failure(missing, state.errors);
        }
        return new Plan(true,
                CraftPlan.clampMapToLong(state.baseNeeds),
                CraftPlan.clampMapToLong(state.surplus),
                CraftPlan.clampMapToLong(state.crafts),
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

        private final Map<AEKey, BigInteger> baseNeeds = new LinkedHashMap<>();
        private final Map<AEKey, BigInteger> surplus = new LinkedHashMap<>();
        private final Map<AEKey, BigInteger> crafts = new LinkedHashMap<>();
        private final List<PlanError> errors = new ArrayList<>();

        private State(StockView stock, Resolver resolver, PatternValidator validator) {
            this.stock = stock;
            this.resolver = resolver;
            this.validator = validator;
        }

        private BigInteger stockBig(AEKey key) {
            if (stock instanceof CraftPlanner2.BigStockView big) {
                return big.countBig(key);
            }
            return BigInteger.valueOf(Math.max(0L, stock.count(key)));
        }

        private List<Need> toNeeds() {
            List<Need> out = new ArrayList<>();
            for (Map.Entry<AEKey, BigInteger> entry : baseNeeds.entrySet()) {
                BigInteger have = stockBig(entry.getKey());
                if (have != null && have.compareTo(entry.getValue()) < 0) {
                    out.add(new Need(entry.getKey(),
                            CraftPlan.clampToLong(entry.getValue()),
                            CraftPlan.clampToLong(have),
                            "库存不足"));
                }
            }
            return out;
        }

        private boolean expand(AEKey what, BigInteger amount, Set<AEKey> path, int depth) {
            if (amount.signum() <= 0) {
                return true;
            }

            if (depth > 0) {
                BigInteger have = stockBig(what);
                if (have == null || have.compareTo(amount) >= 0) {
                    baseNeeds.merge(what, amount, BigInteger::add);
                    return true;
                }
            }
            BigInteger remaining = amount;

            IPatternDetails pattern = null;
            BigInteger selfInput = BigInteger.ZERO;
            for (IPatternDetails candidate : resolver.resolve(what)) {
                BigInteger candidateSelf = selfInputAmount(candidate, what);
                if (loopsOther(candidate, what, path)) {
                    continue;
                }
                BigInteger outPer = BigInteger.valueOf(primaryOutput(candidate));
                if (candidateSelf.signum() > 0 && outPer.compareTo(candidateSelf) <= 0) {
                    continue;
                }
                Validation validation = validator.validate(candidate, what);
                if (validation.verdict() != Verdict.OK) {
                    errors.add(new PlanError(what, validation.reason() == null
                            ? validation.verdict().name() : validation.reason()));
                    continue;
                }
                pattern = candidate;
                selfInput = candidateSelf;
                break;
            }
            if (pattern == null) {
                baseNeeds.merge(what, remaining, BigInteger::add);
                return true;
            }

            BigInteger outPerCraft = BigInteger.valueOf(Math.max(1L, primaryOutput(pattern)));
            BigInteger netPerCraft = outPerCraft.subtract(selfInput);
            BigInteger craftCount = CraftPlanner2.ceilDiv(remaining, netPerCraft);
            crafts.merge(what, craftCount, BigInteger::add);
            if (selfInput.signum() > 0) {
                baseNeeds.merge(what, selfInput, BigInteger::add);
                surplus.merge(what, selfInput, BigInteger::add);
            }
            BigInteger leftover = craftCount.multiply(netPerCraft).subtract(remaining);
            if (leftover.signum() > 0) {
                surplus.merge(what, leftover, BigInteger::add);
            }

            if (!path.add(what)) {
                baseNeeds.merge(what, remaining, BigInteger::add);
                return true;
            }
            try {
                for (IPatternDetails.IInput input : pattern.getInputs()) {
                    GenericStack[] possible = input.getPossibleInputs();
                    if (possible.length == 0) {
                        errors.add(new PlanError(what, "样板输入为空"));
                        return false;
                    }
                    if (possible[0].what().equals(what)) {
                        continue; // self-input accounted for via netPerCraft & seed
                    }
                    BigInteger need = BigInteger.valueOf(possible[0].amount())
                            .multiply(BigInteger.valueOf(Math.max(1L, input.getMultiplier())))
                            .multiply(craftCount);
                    if (!expand(possible[0].what(), need, path, depth + 1)) {
                        return false;
                    }
                }
            } finally {
                path.remove(what);
            }
            return true;
        }

        private static BigInteger selfInputAmount(IPatternDetails pattern, AEKey what) {
            BigInteger total = BigInteger.ZERO;
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length > 0 && what.equals(possible[0].what())) {
                    total = total.add(BigInteger.valueOf(possible[0].amount())
                            .multiply(BigInteger.valueOf(Math.max(1L, input.getMultiplier()))));
                }
            }
            return total;
        }

        private static boolean loopsOther(IPatternDetails pattern, AEKey what, Set<AEKey> path) {
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length > 0) {
                    AEKey k = possible[0].what();
                    if (!k.equals(what) && path.contains(k)) {
                        return true;
                    }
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
