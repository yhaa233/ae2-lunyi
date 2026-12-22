package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.api.storage.cells.StorageCell;
import appeng.me.storage.DelegatingMEInventory;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 适配 ME 网络中的各类无限元件与超大数存储元件，突破元件自身的 {@code Integer.MAX_VALUE} /
 * {@code Long.MAX_VALUE} 上报上限。
 * <p>
 * 支持两类元件（零编译依赖，安全兼容未安装对应附属模组的环境）：
 * <ul>
 *   <li><b>无限供应元件</b>（ExtendedAE {@code InfinityCellInventory}、AE2 {@code CreativeCellInventory}、
 *       AE2LT {@code FixedInfiniteCellInventory} 无限态、{@code InfiniteLavaCellStorage}、
 *       本模组 {@code VoidPhaseCell} 等）：提供真正无限供给，无视 {@code getAvailableStacks()} 的 21 亿或
 *       {@code long} 封顶。</li>
 *   <li><b>超大数有限存储元件</b>（本模组银河之心 {@code InfiniteStorageCell}、
 *       ExtendedAE Plus 吞噬万籁 {@code InfinityBigIntegerCellInventory}、MEGA Bulk Cell 等）：
 *       读取并提取精确的 {@link BigInteger} 存量，无视单次 {@code Long.MAX_VALUE} 上限。</li>
 * </ul>
 */
public final class MeInfiniteCellBridge {
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private static final String EXTENDEDAE_INFINITY_CELL =
            "com.glodblock.github.extendedae.common.inventory.InfinityCellInventory";
    private static final String AE2_CREATIVE_CELL =
            "appeng.me.cells.CreativeCellInventory";
    private static final String AE2LT_FIXED_INFINITE_CELL =
            "com.moakiee.ae2lt.me.cell.FixedInfiniteCellInventory";
    private static final String INFINITE_LAVA_CELL =
            "com.example.infinitelavacell.storage.InfiniteLavaCellStorage";
    private static final String EXTENDEDAE_PLUS_BIGINT_CELL =
            "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory";
    private static final String MEGACELLS_BULK_CELL =
            "gripe._90.megacells.item.cell.BulkCellInventory";

    private static final Set<String> KNOWN_INFINITE_SUPPLY_CLASSES = Set.of(
            EXTENDEDAE_INFINITY_CELL,
            AE2_CREATIVE_CELL,
            INFINITE_LAVA_CELL
    );

    private static volatile Method delegatingGetDelegate;
    private static volatile boolean delegatingLookupDone;

    private static volatile Method eaepGetExistingStorage;
    private static volatile Field eaepLongAmounts;
    private static volatile Field eaepBigAmounts;
    private static volatile boolean eaepLookupDone;

    private static volatile Field megaStoredItem;
    private static volatile Field megaUnitCount;
    private static volatile Field megaCompressionEnabled;
    private static volatile boolean megaLookupDone;

    private MeInfiniteCellBridge() {}

    /**
     * 针对单次规划或执行建立的快照会话，避免对每个 {@link AEKey} 重复扫描全网驱动器。
     */
    public static final class Session {
        private final MEStorage storage;
        private final IActionSource source;
        private final List<StorageCell> infiniteSupplyCells;
        private final List<StorageCell> genericProbeCells;
        private final List<InfiniteStorageCell> galaxyCells;
        private final List<StorageCell> otherBigCells;

        Session(MEStorage storage,
                IActionSource source,
                List<StorageCell> infiniteSupplyCells,
                List<StorageCell> genericProbeCells,
                List<InfiniteStorageCell> galaxyCells,
                List<StorageCell> otherBigCells) {
            this.storage = storage;
            this.source = source;
            this.infiniteSupplyCells = infiniteSupplyCells;
            this.genericProbeCells = genericProbeCells;
            this.galaxyCells = galaxyCells;
            this.otherBigCells = otherBigCells;
        }

        /** 该物品是否由 ME 网络中已供电的无限供应元件无限提供。 */
        public boolean isInfiniteSupply(AEKey key) {
            if (key == null) return false;
            for (StorageCell cell : infiniteSupplyCells) {
                if (providesInfinite(cell, key, source)) {
                    return true;
                }
            }
            for (StorageCell cell : genericProbeCells) {
                if (providesGenericInfinite(cell, key, source)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * 查询该物品在网络中的精确存量：
         * <ul>
         *   <li>返回 {@code null} 表示由无限供应元件提供<b>真正无限</b>供给；</li>
         *   <li>返回非负 {@link BigInteger} 表示精确有限存量（支持超过 {@code Long.MAX_VALUE}）。</li>
         * </ul>
         */
        public @Nullable BigInteger queryStock(AEKey key) {
            if (key == null) return BigInteger.ZERO;
            if (isInfiniteSupply(key)) {
                return null;
            }
            long sim = Math.max(0L, storage.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, source));
            if (sim < Long.MAX_VALUE || (galaxyCells.isEmpty() && otherBigCells.isEmpty())) {
                return BigInteger.valueOf(sim);
            }
            BigInteger exact = BigInteger.ZERO;
            for (InfiniteStorageCell cell : galaxyCells) {
                exact = exact.add(cell.getExactAmount(key));
            }
            for (StorageCell cell : otherBigCells) {
                BigInteger amt = readOtherBigAmount(cell, key);
                if (amt != null && amt.signum() > 0) {
                    exact = exact.add(amt);
                }
            }
            BigInteger base = BigInteger.valueOf(sim);
            return exact.compareTo(base) > 0 ? exact : base;
        }

        /**
         * 事务性提取任意 {@link BigInteger} 数量。
         * <p>
         * 对无限供应元件提供的物品无视其单次/总计提取上限；对超大数有限元件支持先走银河之心大数直提，
         * 再分块提取常规存储。
         */
        public BigInteger extractBig(AEKey key, BigInteger need) {
            if (key == null || need == null || need.signum() <= 0) {
                return BigInteger.ZERO;
            }
            if (isInfiniteSupply(key)) {
                // 对 <= Long.MAX_VALUE 的普通消耗仍走一次标准提取以保持常规存储语义；
                // 超过上限或元件自带单次上限时，由无限供应元件直接补足。
                if (need.compareTo(MAX_LONG) <= 0) {
                    storage.extract(key, need.longValueExact(), Actionable.MODULATE, source);
                }
                return need;
            }
            if (need.compareTo(MAX_LONG) <= 0) {
                long got = storage.extract(key, need.longValueExact(), Actionable.MODULATE, source);
                return BigInteger.valueOf(Math.max(0L, got));
            }

            BigInteger remaining = need;
            for (InfiniteStorageCell cell : galaxyCells) {
                if (remaining.signum() <= 0) break;
                BigInteger got = cell.extractBig(key, remaining, false);
                if (got.signum() > 0) {
                    remaining = remaining.subtract(got);
                }
            }
            while (remaining.signum() > 0) {
                long chunk = remaining.min(MAX_LONG).longValueExact();
                long got = storage.extract(key, chunk, Actionable.MODULATE, source);
                if (got <= 0L) break;
                remaining = remaining.subtract(BigInteger.valueOf(got));
            }
            return need.subtract(remaining);
        }

        /** 回滚之前通过 {@link #extractBig} 扣除的数量。 */
        public void rollbackBig(AEKey key, BigInteger amount) {
            if (key == null || amount == null || amount.signum() <= 0) {
                return;
            }
            if (isInfiniteSupply(key) && amount.compareTo(MAX_LONG) > 0) {
                return;
            }
            BigInteger remaining = amount;
            if (remaining.compareTo(MAX_LONG) > 0) {
                for (InfiniteStorageCell cell : galaxyCells) {
                    if (remaining.signum() <= 0) break;
                    BigInteger inserted = cell.insertBig(key, remaining, false);
                    if (inserted.signum() > 0) {
                        remaining = remaining.subtract(inserted);
                    }
                }
            }
            while (remaining.signum() > 0) {
                long chunk = remaining.min(MAX_LONG).longValueExact();
                long inserted = storage.insert(key, chunk, Actionable.MODULATE, source);
                if (inserted <= 0L) break;
                remaining = remaining.subtract(BigInteger.valueOf(inserted));
            }
        }
    }

    /** 扫描网络内所有驱动器/ME箱子中的元件，构造本次规划/执行会话。 */
    public static Session openSession(@Nullable IGrid grid, MEStorage storage, IActionSource source) {
        List<StorageCell> infiniteSupplyCells = new ArrayList<>();
        List<StorageCell> genericProbeCells = new ArrayList<>();
        List<InfiniteStorageCell> galaxyCells = new ArrayList<>();
        List<StorageCell> otherBigCells = new ArrayList<>();

        if (grid != null) {
            var drives = grid.getMachines(IChestOrDrive.class);
            if (drives != null) {
                for (IChestOrDrive drive : drives) {
                    if (drive == null || !drive.isPowered()) {
                        continue;
                    }
                    int slots = drive.getCellCount();
                    for (int i = 0; i < slots; i++) {
                        StorageCell cell = unwrapStorageCell(drive.getOriginalCellInventory(i));
                        if (cell == null) continue;
                        classifyCell(cell, infiniteSupplyCells, genericProbeCells, galaxyCells, otherBigCells);
                    }
                }
            }
        }

        return new Session(storage, source, infiniteSupplyCells, genericProbeCells, galaxyCells, otherBigCells);
    }

    static void classifyCell(StorageCell cell,
                             List<StorageCell> infiniteSupplyCells,
                             List<StorageCell> genericProbeCells,
                             List<InfiniteStorageCell> galaxyCells,
                             List<StorageCell> otherBigCells) {
        if (cell instanceof InfiniteStorageCell galaxy) {
            galaxyCells.add(galaxy);
            return;
        }
        if (cell instanceof VoidPhaseCell) {
            infiniteSupplyCells.add(cell);
            return;
        }
        String className = cell.getClass().getName();
        if (KNOWN_INFINITE_SUPPLY_CLASSES.contains(className) || AE2LT_FIXED_INFINITE_CELL.equals(className)) {
            infiniteSupplyCells.add(cell);
            return;
        }
        if (EXTENDEDAE_PLUS_BIGINT_CELL.equals(className) || MEGACELLS_BULK_CELL.equals(className)) {
            otherBigCells.add(cell);
            return;
        }
        if (isFiniteBigStorageClassName(className)) {
            otherBigCells.add(cell);
            return;
        }
        String lower = className.toLowerCase(Locale.ROOT);
        if (lower.contains("infinit") || lower.contains("creative")
                || lower.contains("endless") || lower.contains("unlimited")) {
            genericProbeCells.add(cell);
        }
    }

    private static boolean isFiniteBigStorageClassName(String className) {
        String lower = className.toLowerCase(Locale.ROOT);
        return lower.contains("biginteger")
                || lower.contains("indexedstorage")
                || lower.contains("bulkcell")
                || lower.contains("bulklightning")
                || className.startsWith("com.moakiee.thunderbolt.");
    }

    private static boolean providesInfinite(StorageCell cell, AEKey key, IActionSource source) {
        try {
            String className = cell.getClass().getName();
            if (AE2LT_FIXED_INFINITE_CELL.equals(className)) {
                // AE2LT FixedInfiniteCellInventory 在 finiteOuter 模式下只给 1 单位，
                // 无限模式下 extract(key, Long.MAX_VALUE, SIMULATE) 返回 Long.MAX_VALUE。
                return cell.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, source) == Long.MAX_VALUE;
            }
            return cell.extract(key, 1L, Actionable.SIMULATE, source) > 0L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean providesGenericInfinite(StorageCell cell, AEKey key, IActionSource source) {
        try {
            return cell.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, source) == Long.MAX_VALUE;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 供 AE2 {@code NetworkCraftingSimulationState} 在服务端主线程构造快照时调用：
     * 解除无限供应元件（如 ExtendedAE ME无限元件、AE2 创造元件、AE2LT 无限元件）在
     * {@code getAvailableStacks()} 中被截断为 {@code Integer.MAX_VALUE} 的上限。
     */
    public static void expandInfiniteEntries(MEStorage storage, IActionSource source, KeyCounter list) {
        if (storage == null || list == null || list.isEmpty()) {
            return;
        }
        IActionSource effectiveSource = source != null ? source : IActionSource.empty();
        List<AEKey> candidates = null;
        for (var entry : list) {
            long count = entry.getLongValue();
            if (count >= Integer.MAX_VALUE && count < Long.MAX_VALUE) {
                if (candidates == null) {
                    candidates = new ArrayList<>();
                }
                candidates.add(entry.getKey());
            }
        }
        if (candidates == null) {
            return;
        }
        for (AEKey key : candidates) {
            long current = list.get(key);
            if (current >= Long.MAX_VALUE) {
                continue;
            }
            long sim;
            try {
                sim = storage.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, effectiveSource);
            } catch (Throwable ignored) {
                continue;
            }
            if (sim > current) {
                list.add(key, sim - current);
            }
        }
    }

    @Nullable
    public static StorageCell unwrapStorageCell(@Nullable Object raw) {
        Object cur = raw;
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur instanceof StorageCell cell) {
                return cell;
            }
            if (cur instanceof DelegatingMEInventory delegating) {
                cur = invokeGetDelegate(delegating);
                continue;
            }
            break;
        }
        return null;
    }

    private static @Nullable Object invokeGetDelegate(DelegatingMEInventory delegating) {
        if (!delegatingLookupDone) {
            synchronized (MeInfiniteCellBridge.class) {
                if (!delegatingLookupDone) {
                    try {
                        Method m = DelegatingMEInventory.class.getDeclaredMethod("getDelegate");
                        m.setAccessible(true);
                        delegatingGetDelegate = m;
                    } catch (Throwable ignored) {
                        delegatingGetDelegate = null;
                    } finally {
                        delegatingLookupDone = true;
                    }
                }
            }
        }
        Method m = delegatingGetDelegate;
        if (m == null) {
            return null;
        }
        try {
            return m.invoke(delegating);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable BigInteger readOtherBigAmount(StorageCell cell, AEKey key) {
        String className = cell.getClass().getName();
        if (EXTENDEDAE_PLUS_BIGINT_CELL.equals(className)) {
            return readExtendedAePlusBigAmount(cell, key);
        }
        if (MEGACELLS_BULK_CELL.equals(className)) {
            return readMegaBulkAmount(cell, key);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static @Nullable BigInteger readExtendedAePlusBigAmount(StorageCell cell, AEKey key) {
        if (!eaepLookupDone) {
            synchronized (MeInfiniteCellBridge.class) {
                if (!eaepLookupDone) {
                    try {
                        Class<?> invCls = cell.getClass();
                        Method m = invCls.getDeclaredMethod("getExistingCellStorage");
                        m.setAccessible(true);
                        Class<?> dataCls = m.getReturnType();
                        Field longF = dataCls.getField("longAmounts");
                        Field bigF = dataCls.getField("bigAmounts");
                        eaepGetExistingStorage = m;
                        eaepLongAmounts = longF;
                        eaepBigAmounts = bigF;
                    } catch (Throwable ignored) {
                        eaepGetExistingStorage = null;
                        eaepLongAmounts = null;
                        eaepBigAmounts = null;
                    } finally {
                        eaepLookupDone = true;
                    }
                }
            }
        }
        Method getter = eaepGetExistingStorage;
        Field longF = eaepLongAmounts;
        Field bigF = eaepBigAmounts;
        if (getter == null || longF == null || bigF == null) {
            return null;
        }
        try {
            Object data = getter.invoke(cell);
            if (data == null) return BigInteger.ZERO;
            Map<AEKey, BigInteger> bigMap = (Map<AEKey, BigInteger>) bigF.get(data);
            if (bigMap != null) {
                BigInteger big = bigMap.get(key);
                if (big != null && big.signum() > 0) {
                    return big;
                }
            }
            Map<AEKey, Long> longMap = (Map<AEKey, Long>) longF.get(data);
            if (longMap != null) {
                Long val = longMap.get(key);
                if (val != null && val > 0L) {
                    return BigInteger.valueOf(val);
                }
            }
            return BigInteger.ZERO;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @Nullable BigInteger readMegaBulkAmount(StorageCell cell, AEKey key) {
        if (!megaLookupDone) {
            synchronized (MeInfiniteCellBridge.class) {
                if (!megaLookupDone) {
                    try {
                        Class<?> cls = cell.getClass();
                        Field itemF = cls.getDeclaredField("storedItem");
                        Field countF = cls.getDeclaredField("unitCount");
                        Field compF = cls.getDeclaredField("compressionEnabled");
                        itemF.setAccessible(true);
                        countF.setAccessible(true);
                        compF.setAccessible(true);
                        megaStoredItem = itemF;
                        megaUnitCount = countF;
                        megaCompressionEnabled = compF;
                    } catch (Throwable ignored) {
                        megaStoredItem = null;
                        megaUnitCount = null;
                        megaCompressionEnabled = null;
                    } finally {
                        megaLookupDone = true;
                    }
                }
            }
        }
        Field itemF = megaStoredItem;
        Field countF = megaUnitCount;
        Field compF = megaCompressionEnabled;
        if (itemF == null || countF == null || compF == null) {
            return null;
        }
        try {
            if (compF.getBoolean(cell)) {
                return null;
            }
            Object stored = itemF.get(cell);
            if (key.equals(stored)) {
                Object units = countF.get(cell);
                if (units instanceof BigInteger bi && bi.signum() > 0) {
                    return bi;
                }
            }
            return BigInteger.ZERO;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
