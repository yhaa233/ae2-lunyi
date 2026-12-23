package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.AeKeyComponentIdentity;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 基底原料安全保留线策略：
 * 在 {@link CraftPlanner2.BigStockView} 或 {@link CraftPlanner2.HugeStockView} 外包装一层只读过滤，
 * 确保规划器不会耗尽低于保留线的基础原料。
 */
public record StockReservePolicy(Mode mode, long fixedAmount, int percent, Map<String, Long> globalReserves) {

    public enum Mode {
        NONE("none", "不保留"),
        FIXED("fixed", "每项保留 1 组"),
        PERCENT("percent", "保留 10% 库存"),
        GLOBAL("global", "按全局保护表");

        private final String id;
        private final String displayName;

        Mode(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public static Mode fromId(@Nullable String id) {
            if (id == null) return NONE;
            for (Mode m : values()) {
                if (m.id.equalsIgnoreCase(id)) return m;
            }
            if ("64".equals(id)) return FIXED;
            if ("10%".equals(id)) return PERCENT;
            return NONE;
        }
    }

    public static final StockReservePolicy NONE = new StockReservePolicy(Mode.NONE, 0L, 0, Map.of());

    public StockReservePolicy {
        mode = mode == null ? Mode.NONE : mode;
        fixedAmount = Math.max(0L, fixedAmount);
        percent = Math.max(0, Math.min(99, percent));
        globalReserves = globalReserves == null || globalReserves.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(globalReserves));
    }

    public static StockReservePolicy of(Mode mode, long fixedAmount, int percent, @Nullable Map<String, Long> globalReserves) {
        return new StockReservePolicy(mode, fixedAmount, percent, globalReserves == null ? Map.of() : globalReserves);
    }

    public static StockReservePolicy fixed(long amount) {
        return new StockReservePolicy(Mode.FIXED, amount, 0, Map.of());
    }

    public static StockReservePolicy percent(int pct) {
        return new StockReservePolicy(Mode.PERCENT, 0L, pct, Map.of());
    }

    public static StockReservePolicy global(Map<String, Long> reserves) {
        return new StockReservePolicy(Mode.GLOBAL, 0L, 0, reserves);
    }

    public BigInteger applyReserve(@Nullable AEKey key, @Nullable BigInteger rawStock, @Nullable AEKey targetKey) {
        if (rawStock == null) {
            return null;
        }
        if (rawStock.signum() <= 0 || mode == Mode.NONE) {
            return rawStock.max(BigInteger.ZERO);
        }
        if (key != null && key.equals(targetKey)) {
            return rawStock;
        }
        BigInteger protectedAmount = switch (mode) {
            case NONE -> BigInteger.ZERO;
            case FIXED -> BigInteger.valueOf(fixedAmount);
            case PERCENT -> rawStock.multiply(BigInteger.valueOf(percent)).divide(BigInteger.valueOf(100L));
            case GLOBAL -> {
                if (key == null || globalReserves.isEmpty()) yield BigInteger.ZERO;
                Long exact = lookupGlobalReserve(key);
                yield exact != null && exact > 0L ? BigInteger.valueOf(exact) : BigInteger.ZERO;
            }
        };
        if (protectedAmount.signum() <= 0) {
            return rawStock;
        }
        return rawStock.compareTo(protectedAmount) > 0
                ? rawStock.subtract(protectedAmount)
                : BigInteger.ZERO;
    }

    public @Nullable HugeCount applyReserveHuge(@Nullable AEKey key, @Nullable HugeCount rawStock, @Nullable AEKey targetKey) {
        if (rawStock == null) {
            return null; // 无限供应不受保留线影响
        }
        if (rawStock.signum() <= 0 || mode == Mode.NONE) {
            return rawStock.signum() > 0 ? rawStock : HugeCount.ZERO;
        }
        if (key != null && key.equals(targetKey)) {
            return rawStock;
        }
        HugeCount protectedAmount = switch (mode) {
            case NONE -> HugeCount.ZERO;
            case FIXED -> HugeCount.of(fixedAmount);
            case PERCENT -> rawStock.multiply(percent).divideFloor(100L);
            case GLOBAL -> {
                if (key == null || globalReserves.isEmpty()) yield HugeCount.ZERO;
                Long exact = lookupGlobalReserve(key);
                yield exact != null && exact > 0L ? HugeCount.of(exact) : HugeCount.ZERO;
            }
        };
        if (protectedAmount.signum() <= 0) {
            return rawStock;
        }
        return rawStock.compareTo(protectedAmount) > 0
                ? rawStock.subtract(protectedAmount)
                : HugeCount.ZERO;
    }

    public CraftPlanner2.BigStockView wrap(CraftPlanner2.BigStockView delegate, @Nullable AEKey targetKey) {
        if (mode == Mode.NONE) {
            return delegate;
        }
        return key -> applyReserve(key, delegate.countBig(key), targetKey);
    }

    public CraftPlanner2.HugeStockView wrapHuge(CraftPlanner2.HugeStockView delegate, @Nullable AEKey targetKey) {
        if (mode == Mode.NONE) {
            return delegate;
        }
        return key -> applyReserveHuge(key, delegate.countHuge(key), targetKey);
    }

    public static String keyFor(@Nullable AEKey key) {
        return AeKeyComponentIdentity.reserveKey(key);
    }

    private @Nullable Long lookupGlobalReserve(AEKey key) {
        String specific = AeKeyComponentIdentity.reserveKey(key);
        Long exact = globalReserves.get(specific);
        if (exact != null) {
            return exact;
        }
        String baseId = String.valueOf(key.getId());
        if (!specific.equals(baseId)) {
            return globalReserves.get(baseId);
        }
        return null;
    }

    public String describe() {
        return switch (mode) {
            case NONE -> "不保留";
            case FIXED -> "每项留 " + fixedAmount;
            case PERCENT -> "保留 " + percent + "%";
            case GLOBAL -> "全局表 (" + globalReserves.size() + ")";
        };
    }
}
