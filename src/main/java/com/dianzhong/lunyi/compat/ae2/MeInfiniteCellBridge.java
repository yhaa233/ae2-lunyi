package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.api.storage.cells.StorageCell;
import appeng.me.storage.CompositeStorage;
import appeng.me.storage.DelegatingMEInventory;
import appeng.me.storage.NetworkStorage;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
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
 *       AE2LT {@code FixedInfiniteCellInventory} 无限态、AE2TS {@code SpacetimeCellInventory} /
 *       创造时间元件、{@code InfiniteLavaCellStorage}、引力科技 {@code twinstar:endless_cells}、
 *       本模组 {@code VoidPhaseCell} 等）：提供真正无限供给，无视 {@code getAvailableStacks()} 的 21 亿或
 *       {@code long} 封顶。</li>
 *   <li><b>超大数有限存储元件</b>（本模组银河之心 {@code InfiniteStorageCell}、
 *       引力科技黑洞存储元件 {@code BlackHoleCellInventory} / {@code BigStorageBlockEntity} 及所有
 *       TwinStar {@code IBigStorage} 适配器、AE2TS 宇宙盘 {@code CosmicCellInventory}、
 *       ExtendedAE Plus 吞噬万籁 {@code InfinityBigIntegerCellInventory}、MEGA Bulk Cell 等）：
 *       读取、提取与直投精确的 {@link BigInteger} 存量，无视单次 {@code Long.MAX_VALUE} 上限。</li>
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
    private static final String AE2TS_SPACETIME_CELL =
            "org.ae2ts.ae2ts.storage.SpacetimeCellInventory";
    private static final String AE2TS_TIME_STORAGE_CELL =
            "org.ae2ts.ae2ts.storage.TimeStorageCellInventory";
    private static final String AE2TS_COSMIC_CELL =
            "org.ae2ts.ae2ts.storage.cosmic.CosmicCellInventory";
    private static final String EXTENDEDAE_PLUS_BIGINT_CELL =
            "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory";
    private static final String MEGACELLS_BULK_CELL =
            "gripe._90.megacells.item.cell.BulkCellInventory";

    private static final TagKey<Item> TWINSTAR_ENDLESS_CELLS = TagKey.create(
            Registries.ITEM, ResourceLocation.fromNamespaceAndPath("twinstar", "endless_cells"));

    private static final Set<String> KNOWN_INFINITE_SUPPLY_CLASSES = Set.of(
            EXTENDEDAE_INFINITY_CELL,
            AE2_CREATIVE_CELL,
            INFINITE_LAVA_CELL,
            AE2TS_SPACETIME_CELL
    );

    private static volatile Method delegatingGetDelegate;
    private static volatile boolean delegatingLookupDone;

    private static volatile Field compositeStoragesField;
    private static volatile Field networkPriorityInventoryField;
    private static volatile boolean containerLookupDone;

    private static volatile Method eaepGetExistingStorage;
    private static volatile Field eaepLongAmounts;
    private static volatile Field eaepBigAmounts;
    private static volatile boolean eaepLookupDone;

    private static volatile Field megaStoredItem;
    private static volatile Field megaUnitCount;
    private static volatile Field megaCompressionEnabled;
    private static volatile boolean megaLookupDone;

    private static volatile Method cosmicExactAmount;
    private static volatile Method cosmicInsertExact;
    private static volatile Method cosmicExtractExact;
    private static volatile boolean cosmicLookupDone;

    private static volatile Method ae2tsTimeCreative;
    private static volatile boolean ae2tsTimeLookupDone;

    private MeInfiniteCellBridge() {}

    /** 统一的大数/无限存储句柄（适配引力科技 IBigStorage、AE2TS 宇宙盘等）。 */
    interface BigStorageHandle {
        boolean isEndless(AEKey key);

        BigInteger getAmount(AEKey key);

        BigInteger insertBig(AEKey key, BigInteger amount, boolean simulate);

        BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate);

        /** 外部存储能安全接收/同步的最大十进制位数（防止触发外部模组网络包字节数组上限）。 */
        default int maxBigDigits() {
            return InfiniteCellData.MAX_INLINE_BIGINT_DIGITS;
        }
    }

    /**
     * 按接口或父类安全枚举 AE2 网格上的全部机器。
     * <p>
     * AE2 的 {@link IGrid#getMachines(Class)} 仅按具体实现类做精确键查表，直接传
     * {@code IChestOrDrive.class} 或 {@code IStorageProvider.class} 在实战中永远返回空集。
     * 这里像引力科技 {@code TwinStarService} 一样遍历 {@link IGrid#getMachineClasses()} 并使用
     * {@link Class#isAssignableFrom(Class)} 匹配，同时保留对单元测试直接 mock 接口查询的回退。
     */
    public static <T> List<T> collectMachinesOfType(@Nullable IGrid grid, Class<T> type, boolean activeOnly) {
        if (grid == null || type == null) {
            return List.of();
        }
        List<T> result = new ArrayList<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Iterable<Class<?>> classes = grid.getMachineClasses();
        if (classes != null) {
            for (Class<?> machineClass : classes) {
                if (machineClass != null && type.isAssignableFrom(machineClass)) {
                    var machines = activeOnly
                            ? grid.getActiveMachines(machineClass)
                            : grid.getMachines(machineClass);
                    if (machines != null) {
                        for (Object m : machines) {
                            if (type.isInstance(m) && seen.add(m)) {
                                result.add(type.cast(m));
                            }
                        }
                    }
                }
            }
        }
        if (result.isEmpty()) {
            var direct = activeOnly ? grid.getActiveMachines(type) : grid.getMachines(type);
            if (direct != null) {
                for (T m : direct) {
                    if (m != null && seen.add(m)) {
                        result.add(m);
                    }
                }
            }
        }
        return result;
    }

    /**
     * 针对单次规划或执行建立的快照会话，避免对每个 {@link AEKey} 重复扫描全网驱动器。
     */
    public static final class Session {
        private final MEStorage storage;
        private final IActionSource source;
        private final List<MEStorage> infiniteSupplyCells;
        private final List<MEStorage> genericProbeCells;
        private final List<InfiniteStorageCell> galaxyCells;
        private final List<BigStorageHandle> bigStorages;
        private final List<StorageCell> otherBigCells;

        Session(MEStorage storage,
                IActionSource source,
                List<MEStorage> infiniteSupplyCells,
                List<MEStorage> genericProbeCells,
                List<InfiniteStorageCell> galaxyCells,
                List<BigStorageHandle> bigStorages,
                List<StorageCell> otherBigCells) {
            this.storage = storage;
            this.source = source;
            this.infiniteSupplyCells = infiniteSupplyCells;
            this.genericProbeCells = genericProbeCells;
            this.galaxyCells = galaxyCells;
            this.bigStorages = bigStorages;
            this.otherBigCells = otherBigCells;
        }

        /** 该物品是否由 ME 网络中已供电的无限供应元件无限提供。 */
        public boolean isInfiniteSupply(AEKey key) {
            if (key == null) return false;
            for (MEStorage cell : infiniteSupplyCells) {
                if (providesInfinite(cell, key, source)) {
                    return true;
                }
            }
            for (BigStorageHandle big : bigStorages) {
                if (big.isEndless(key)) {
                    return true;
                }
            }
            for (MEStorage cell : genericProbeCells) {
                if (providesGenericInfinite(cell, key, source)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * 查询该物品在网络中的无上限精确存量：
         * <ul>
         *   <li>返回 {@code null} 表示由无限供应元件（如虚质相O、创造元件、时空元件等）提供<b>真正无限</b>供给；</li>
         *   <li>返回非负 {@link HugeCount} 表示精确有限存量（支持银河之心无上限符号存量及黑洞盘/宇宙盘等）。</li>
         * </ul>
         */
        public @Nullable HugeCount queryHugeStock(AEKey key) {
            if (key == null) return HugeCount.ZERO;
            if (isInfiniteSupply(key)) {
                return null;
            }
            long sim = Math.max(0L, storage.extract(key, Long.MAX_VALUE, Actionable.SIMULATE, source));
            if (sim < Long.MAX_VALUE || (galaxyCells.isEmpty() && bigStorages.isEmpty() && otherBigCells.isEmpty())) {
                return HugeCount.of(sim);
            }
            HugeCount exact = HugeCount.ZERO;
            for (InfiniteStorageCell cell : galaxyCells) {
                HugeCount amt = readGalaxyHuge(cell, key);
                if (amt.signum() > 0) {
                    exact = exact.add(amt);
                }
            }
            for (BigStorageHandle big : bigStorages) {
                BigInteger amt = big.getAmount(key);
                if (amt != null && amt.signum() > 0) {
                    exact = exact.add(amt);
                }
            }
            for (StorageCell cell : otherBigCells) {
                BigInteger amt = readOtherBigAmount(cell, key);
                if (amt != null && amt.signum() > 0) {
                    exact = exact.add(amt);
                }
            }
            HugeCount base = HugeCount.of(sim);
            return exact.compareTo(base) > 0 ? exact : base;
        }

        /**
         * 在服务端主线程上对规划可能访问的物品键预拍摄不可变、线程安全的精确库存快照，
         * 供异步规划线程（如 {@code Lunyi-Planner-Worker}）只读查询，彻底避免本模组银河之心
         * （{@link InfiniteStorageCell}）及其他整合包中的主线程受限存储/外部总线在异步线程返回 0 或抛出并发异常。
         */
        public com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2.HugeStockView snapshotHugeStock(
                java.util.Collection<AEKey> probeKeys
        ) {
            Map<AEKey, HugeCount> finiteSnap = new java.util.HashMap<>(Math.max(16, probeKeys.size() * 2));
            Set<AEKey> infiniteSnap = new java.util.HashSet<>();
            for (AEKey key : probeKeys) {
                if (key == null || infiniteSnap.contains(key) || finiteSnap.containsKey(key)) {
                    continue;
                }
                HugeCount amt = queryHugeStock(key);
                if (amt == null) {
                    infiniteSnap.add(key);
                } else {
                    finiteSnap.put(key, amt.signum() > 0 ? amt : HugeCount.ZERO);
                }
            }
            // 对可能超出预枚举集合的键，额外在主线程保存一份 getAvailableStacks 只读兜底快照。
            KeyCounter fallbackAvailable = new KeyCounter();
            try {
                storage.getAvailableStacks(fallbackAvailable);
            } catch (Throwable ignored) {
            }
            return key -> {
                if (key == null) return HugeCount.ZERO;
                if (infiniteSnap.contains(key)) return null;
                HugeCount known = finiteSnap.get(key);
                if (known != null) return known;
                if (isInfiniteSupply(key)) return null;
                long avail = fallbackAvailable.get(key);
                return avail > 0L ? HugeCount.of(avail) : HugeCount.ZERO;
            };
        }

        /**
         * 事务性提取任意无上限 {@link HugeCount} 数量。
         */
        public HugeCount extractHuge(AEKey key, HugeCount need) {
            if (key == null || need == null || need.signum() <= 0) {
                return HugeCount.ZERO;
            }
            if (isInfiniteSupply(key)) {
                if (need.fitsUnsignedPositiveLong()) {
                    storage.extract(key, need.clampToLong(), Actionable.MODULATE, source);
                }
                return need;
            }
            if (need.fitsUnsignedPositiveLong()) {
                long got = storage.extract(key, need.clampToLong(), Actionable.MODULATE, source);
                return HugeCount.of(Math.max(0L, got));
            }

            HugeCount remaining = need;
            for (InfiniteStorageCell cell : galaxyCells) {
                if (remaining.signum() <= 0) break;
                HugeCount got = extractGalaxyHuge(cell, key, remaining, false);
                if (got.signum() > 0) {
                    remaining = remaining.subtract(got);
                }
            }
            for (BigStorageHandle big : bigStorages) {
                if (remaining.signum() <= 0) break;
                if (big.isEndless(key)) {
                    return need;
                }
                BigInteger expanded = remaining.toBigIntegerOrNull(big.maxBigDigits());
                if (expanded != null && expanded.signum() > 0) {
                    BigInteger got = big.extractBig(key, expanded, false);
                    if (got != null && got.signum() > 0) {
                        remaining = remaining.subtract(HugeCount.of(got));
                    }
                }
            }
            for (int c = 0; c < 64 && remaining.signum() > 0; c++) {
                long chunk = remaining.clampToLong();
                if (chunk <= 0L) break;
                long got = storage.extract(key, chunk, Actionable.MODULATE, source);
                if (got <= 0L) break;
                remaining = remaining.subtract(got);
            }
            return need.subtract(remaining);
        }

        /** 回滚之前通过 {@link #extractHuge} 扣除的数量。 */
        public void rollbackHuge(AEKey key, HugeCount amount) {
            if (key == null || amount == null || amount.signum() <= 0) {
                return;
            }
            if (isInfiniteSupply(key) && !amount.fitsUnsignedPositiveLong()) {
                return;
            }
            HugeCount remaining = amount;
            if (!remaining.fitsUnsignedPositiveLong()) {
                for (InfiniteStorageCell cell : galaxyCells) {
                    if (remaining.signum() <= 0) break;
                    HugeCount inserted = insertGalaxyHuge(cell, key, remaining, false);
                    if (inserted.signum() > 0) {
                        remaining = remaining.subtract(inserted);
                    }
                }
                for (BigStorageHandle big : bigStorages) {
                    if (remaining.signum() <= 0) break;
                    BigInteger expanded = remaining.toBigIntegerOrNull(big.maxBigDigits());
                    if (expanded != null && expanded.signum() > 0) {
                        BigInteger inserted = big.insertBig(key, expanded, false);
                        if (inserted != null && inserted.signum() > 0) {
                            remaining = remaining.subtract(HugeCount.of(inserted));
                        }
                    }
                }
            }
            for (int c = 0; c < 64 && remaining.signum() > 0; c++) {
                long chunk = remaining.clampToLong();
                if (chunk <= 0L) break;
                long inserted = storage.insert(key, chunk, Actionable.MODULATE, source);
                if (inserted <= 0L) break;
                remaining = remaining.subtract(inserted);
            }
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
            if (sim < Long.MAX_VALUE || (galaxyCells.isEmpty() && bigStorages.isEmpty() && otherBigCells.isEmpty())) {
                return BigInteger.valueOf(sim);
            }
            BigInteger exact = BigInteger.ZERO;
            for (InfiniteStorageCell cell : galaxyCells) {
                exact = exact.add(cell.getExactAmount(key));
            }
            for (BigStorageHandle big : bigStorages) {
                BigInteger amt = big.getAmount(key);
                if (amt != null && amt.signum() > 0) {
                    exact = exact.add(amt);
                }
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
         * 对无限供应元件提供的物品无视其单次/总计提取上限；对超大数有限元件支持先走银河之心与
         * 引力科技黑洞盘/宇宙盘等大数直提接口，再分块提取常规存储。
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
            for (BigStorageHandle big : bigStorages) {
                if (remaining.signum() <= 0) break;
                BigInteger got = big.extractBig(key, remaining, false);
                if (got != null && got.signum() > 0) {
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
                for (BigStorageHandle big : bigStorages) {
                    if (remaining.signum() <= 0) break;
                    BigInteger inserted = big.insertBig(key, remaining, false);
                    if (inserted != null && inserted.signum() > 0) {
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

    /** 扫描网络内所有驱动器、ME箱子与外部存储提供者，构造本次规划/执行会话。 */
    public static Session openSession(@Nullable IGrid grid, MEStorage storage, IActionSource source) {
        List<MEStorage> infiniteSupplyCells = new ArrayList<>();
        List<MEStorage> genericProbeCells = new ArrayList<>();
        List<InfiniteStorageCell> galaxyCells = new ArrayList<>();
        List<BigStorageHandle> bigStorages = new ArrayList<>();
        List<StorageCell> otherBigCells = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        if (grid != null) {
            for (IChestOrDrive drive : collectMachinesOfType(grid, IChestOrDrive.class, false)) {
                if (drive == null || !drive.isPowered()) {
                    continue;
                }
                int slots = drive.getCellCount();
                for (int i = 0; i < slots; i++) {
                    StorageCell raw = drive.getOriginalCellInventory(i);
                    if (raw == null) continue;
                    StorageCell cell = unwrapStorageCell(raw);
                    Object identity = cell != null ? cell : raw;
                    if (!visited.add(identity)) continue;
                    if (isTaggedEndlessCell(drive, i)) {
                        infiniteSupplyCells.add(cell != null ? cell : raw);
                        continue;
                    }
                    classifyInventory(grid, raw, cell, source, infiniteSupplyCells, genericProbeCells,
                            galaxyCells, bigStorages, otherBigCells);
                }
            }

            // 扫描直接实现 TwinStar IBigStorage 的方块实体（例如 BigStorageBlockEntity）以及外部 IStorageProvider
            Iterable<Class<?>> machineClasses = grid.getMachineClasses();
            if (machineClasses != null) {
                for (Class<?> machineClass : machineClasses) {
                    if (machineClass == null || IChestOrDrive.class.isAssignableFrom(machineClass)) {
                        continue;
                    }
                    boolean isProvider = IStorageProvider.class.isAssignableFrom(machineClass);
                    var machines = grid.getActiveMachines(machineClass);
                    if (machines == null) continue;
                    for (Object host : machines) {
                        if (host == null) continue;
                        if (visited.add(host)) {
                            BigStorageHandle directBig = TwinStarStorageCompat.adaptBigStorage(host);
                            if (directBig != null) {
                                bigStorages.add(directBig);
                                continue;
                            }
                        }
                        if (isProvider && host instanceof IStorageProvider provider) {
                            provider.mountInventories((mounted, priority) -> {
                                if (mounted == null) return;
                                visitMountedInventory(grid, mounted, source, visited, infiniteSupplyCells,
                                        genericProbeCells, galaxyCells, bigStorages, otherBigCells, 0);
                            });
                        }
                    }
                }
            }
        }

        return new Session(storage, source, infiniteSupplyCells, genericProbeCells,
                galaxyCells, bigStorages, otherBigCells);
    }

    /**
     * 将超大数产物一次性直投到网络中的大数存储（优先匹配分区/已有库存的银河之心，其次其他银河之心，
     * 最后引力科技黑洞盘/BigStorage 与 AE2TS 宇宙盘）。
     */
    static BigInteger insertBigDirectly(@Nullable IGrid grid, AEKey key, BigInteger amount) {
        if (grid == null || key == null || amount == null || amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        List<InfiniteStorageCell> preferredGalaxy = new ArrayList<>();
        List<InfiniteStorageCell> otherGalaxy = new ArrayList<>();
        List<BigStorageHandle> otherBig = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        IActionSource source = IActionSource.empty();

        for (IChestOrDrive drive : collectMachinesOfType(grid, IChestOrDrive.class, false)) {
            if (drive == null || !drive.isPowered()) {
                continue;
            }
            int slots = drive.getCellCount();
            for (int i = 0; i < slots; i++) {
                StorageCell raw = drive.getOriginalCellInventory(i);
                if (raw == null) continue;
                collectWritableTarget(grid, raw, key, source, visited, preferredGalaxy, otherGalaxy, otherBig);
            }
        }

        Iterable<Class<?>> machineClasses = grid.getMachineClasses();
        if (machineClasses != null) {
            for (Class<?> machineClass : machineClasses) {
                if (machineClass == null || IChestOrDrive.class.isAssignableFrom(machineClass)) {
                    continue;
                }
                boolean isProvider = IStorageProvider.class.isAssignableFrom(machineClass);
                var machines = grid.getActiveMachines(machineClass);
                if (machines == null) continue;
                for (Object host : machines) {
                    if (host == null) continue;
                    if (visited.add(host)) {
                        BigStorageHandle directBig = TwinStarStorageCompat.adaptBigStorage(host);
                        if (directBig != null) {
                            otherBig.add(directBig);
                            continue;
                        }
                    }
                    if (isProvider && host instanceof IStorageProvider provider) {
                        provider.mountInventories((mounted, priority) -> {
                            if (mounted != null) {
                                visitWritableMounted(grid, mounted, key, source, visited,
                                        preferredGalaxy, otherGalaxy, otherBig, 0);
                            }
                        });
                    }
                }
            }
        }

        BigInteger remaining = amount;
        for (InfiniteStorageCell cell : preferredGalaxy) {
            if (remaining.signum() <= 0) break;
            BigInteger accepted = cell.insertBig(key, remaining, false);
            if (accepted.signum() > 0) {
                remaining = remaining.subtract(accepted);
            }
        }
        for (InfiniteStorageCell cell : otherGalaxy) {
            if (remaining.signum() <= 0) break;
            BigInteger accepted = cell.insertBig(key, remaining, false);
            if (accepted.signum() > 0) {
                remaining = remaining.subtract(accepted);
            }
        }
        for (BigStorageHandle handle : otherBig) {
            if (remaining.signum() <= 0) break;
            BigInteger accepted = handle.insertBig(key, remaining, false);
            if (accepted != null && accepted.signum() > 0) {
                remaining = remaining.subtract(accepted);
            }
        }
        return amount.subtract(remaining);
    }

    /**
     * 将任意无上限 {@link HugeCount} 产物一次性直投到网络中的大数存储：
     * 优先银河之心（无上限精确符号直投），其次在安全位数范围内直投宇宙盘/黑洞盘。
     */
    static HugeCount insertHugeDirectly(@Nullable IGrid grid, AEKey key, HugeCount amount) {
        if (grid == null || key == null || amount == null || amount.signum() <= 0) {
            return HugeCount.ZERO;
        }
        List<InfiniteStorageCell> preferredGalaxy = new ArrayList<>();
        List<InfiniteStorageCell> otherGalaxy = new ArrayList<>();
        List<BigStorageHandle> otherBig = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        IActionSource source = IActionSource.empty();

        for (IChestOrDrive drive : collectMachinesOfType(grid, IChestOrDrive.class, false)) {
            if (drive == null || !drive.isPowered()) {
                continue;
            }
            int slots = drive.getCellCount();
            for (int i = 0; i < slots; i++) {
                StorageCell raw = drive.getOriginalCellInventory(i);
                if (raw == null) continue;
                collectWritableTarget(grid, raw, key, source, visited, preferredGalaxy, otherGalaxy, otherBig);
            }
        }

        Iterable<Class<?>> machineClasses = grid.getMachineClasses();
        if (machineClasses != null) {
            for (Class<?> machineClass : machineClasses) {
                if (machineClass == null || IChestOrDrive.class.isAssignableFrom(machineClass)) {
                    continue;
                }
                boolean isProvider = IStorageProvider.class.isAssignableFrom(machineClass);
                var machines = grid.getActiveMachines(machineClass);
                if (machines == null) continue;
                for (Object host : machines) {
                    if (host == null) continue;
                    if (visited.add(host)) {
                        BigStorageHandle directBig = TwinStarStorageCompat.adaptBigStorage(host);
                        if (directBig != null) {
                            otherBig.add(directBig);
                            continue;
                        }
                    }
                    if (isProvider && host instanceof IStorageProvider provider) {
                        provider.mountInventories((mounted, priority) -> {
                            if (mounted != null) {
                                visitWritableMounted(grid, mounted, key, source, visited,
                                        preferredGalaxy, otherGalaxy, otherBig, 0);
                            }
                        });
                    }
                }
            }
        }

        HugeCount remaining = amount;
        for (InfiniteStorageCell cell : preferredGalaxy) {
            if (remaining.signum() <= 0) break;
            HugeCount accepted = insertGalaxyHuge(cell, key, remaining, false);
            if (accepted.signum() > 0) {
                remaining = remaining.subtract(accepted);
            }
        }
        for (InfiniteStorageCell cell : otherGalaxy) {
            if (remaining.signum() <= 0) break;
            HugeCount accepted = insertGalaxyHuge(cell, key, remaining, false);
            if (accepted.signum() > 0) {
                remaining = remaining.subtract(accepted);
            }
        }
        for (BigStorageHandle handle : otherBig) {
            if (remaining.signum() <= 0) break;
            BigInteger expanded = remaining.toBigIntegerOrNull(handle.maxBigDigits());
            if (expanded != null && expanded.signum() > 0) {
                BigInteger accepted = handle.insertBig(key, expanded, false);
                if (accepted != null && accepted.signum() > 0) {
                    remaining = remaining.subtract(HugeCount.of(accepted));
                }
            }
        }
        return amount.subtract(remaining);
    }

    private static void visitMountedInventory(IGrid grid,
                                              MEStorage mounted,
                                              IActionSource source,
                                              Set<Object> visited,
                                              List<MEStorage> infiniteSupplyCells,
                                              List<MEStorage> genericProbeCells,
                                              List<InfiniteStorageCell> galaxyCells,
                                              List<BigStorageHandle> bigStorages,
                                              List<StorageCell> otherBigCells,
                                              int depth) {
        if (mounted == null || depth > 6) return;
        List<MEStorage> children = expandContainerInventory(mounted);
        if (children != null) {
            if (!visited.add(mounted)) return;
            for (MEStorage child : children) {
                visitMountedInventory(grid, child, source, visited, infiniteSupplyCells,
                        genericProbeCells, galaxyCells, bigStorages, otherBigCells, depth + 1);
            }
            return;
        }
        StorageCell unwrapped = unwrapStorageCell(mounted);
        Object id = unwrapped != null ? unwrapped : mounted;
        if (!visited.add(id)) return;
        classifyInventory(grid, mounted, unwrapped, source, infiniteSupplyCells,
                genericProbeCells, galaxyCells, bigStorages, otherBigCells);
    }

    private static void visitWritableMounted(IGrid grid,
                                             MEStorage mounted,
                                             AEKey key,
                                             IActionSource source,
                                             Set<Object> visited,
                                             List<InfiniteStorageCell> preferredGalaxy,
                                             List<InfiniteStorageCell> otherGalaxy,
                                             List<BigStorageHandle> otherBig,
                                             int depth) {
        if (mounted == null || depth > 6) return;
        List<MEStorage> children = expandContainerInventory(mounted);
        if (children != null) {
            if (!visited.add(mounted)) return;
            for (MEStorage child : children) {
                visitWritableMounted(grid, child, key, source, visited,
                        preferredGalaxy, otherGalaxy, otherBig, depth + 1);
            }
            return;
        }
        collectWritableTarget(grid, mounted, key, source, visited, preferredGalaxy, otherGalaxy, otherBig);
    }

    @SuppressWarnings("unchecked")
    private static @Nullable List<MEStorage> expandContainerInventory(MEStorage inv) {
        Object cur = inv;
        for (int i = 0; i < 6 && cur instanceof DelegatingMEInventory d; i++) {
            cur = invokeGetDelegate(d);
        }
        if (!(cur instanceof CompositeStorage) && !(cur instanceof NetworkStorage)) {
            return null;
        }
        ensureContainerFields();
        List<MEStorage> result = new ArrayList<>();
        try {
            if (cur instanceof CompositeStorage && compositeStoragesField != null) {
                Map<?, MEStorage> map = (Map<?, MEStorage>) compositeStoragesField.get(cur);
                if (map != null) {
                    for (MEStorage child : map.values()) {
                        if (child != null) result.add(child);
                    }
                }
                return result;
            }
            if (cur instanceof NetworkStorage && networkPriorityInventoryField != null) {
                Map<?, List<MEStorage>> map = (Map<?, List<MEStorage>>) networkPriorityInventoryField.get(cur);
                if (map != null) {
                    for (List<MEStorage> group : map.values()) {
                        if (group != null) {
                            for (MEStorage child : group) {
                                if (child != null) result.add(child);
                            }
                        }
                    }
                }
                return result;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private static void ensureContainerFields() {
        if (containerLookupDone) return;
        synchronized (MeInfiniteCellBridge.class) {
            if (containerLookupDone) return;
            try {
                Field f = CompositeStorage.class.getDeclaredField("storages");
                f.setAccessible(true);
                compositeStoragesField = f;
            } catch (Throwable ignored) {
                compositeStoragesField = null;
            }
            try {
                Field f = NetworkStorage.class.getDeclaredField("priorityInventory");
                f.setAccessible(true);
                networkPriorityInventoryField = f;
            } catch (Throwable ignored) {
                networkPriorityInventoryField = null;
            }
            containerLookupDone = true;
        }
    }

    private static void collectWritableTarget(IGrid grid,
                                              Object raw,
                                              AEKey key,
                                              IActionSource source,
                                              Set<Object> visited,
                                              List<InfiniteStorageCell> preferredGalaxy,
                                              List<InfiniteStorageCell> otherGalaxy,
                                              List<BigStorageHandle> otherBig) {
        InfiniteStorageCell galaxy = TwinStarStorageCompat.unwrapCell(raw);
        if (galaxy != null) {
            if (!visited.add(galaxy)) return;
            if (galaxy.isPreferredStorageFor(key, source)) {
                preferredGalaxy.add(galaxy);
            } else {
                otherGalaxy.add(galaxy);
            }
            return;
        }
        StorageCell unwrapped = unwrapStorageCell(raw);
        Object target = unwrapped != null ? unwrapped : raw;
        if (!visited.add(target)) return;

        BigStorageHandle cosmic = adaptCosmicCell(grid, target, source);
        if (cosmic != null) {
            otherBig.add(cosmic);
            return;
        }
        BigStorageHandle twinStar = TwinStarStorageCompat.adaptBigStorage(target);
        if (twinStar == null && target != raw) {
            twinStar = TwinStarStorageCompat.adaptBigStorage(raw);
        }
        if (twinStar != null) {
            otherBig.add(twinStar);
        }
    }

    private static boolean isTaggedEndlessCell(IChestOrDrive drive, int slot) {
        try {
            Item item = drive.getCellItem(slot);
            return item != null && new ItemStack(item).is(TWINSTAR_ENDLESS_CELLS);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void classifyInventory(IGrid grid,
                                          MEStorage raw,
                                          @Nullable StorageCell unwrappedCell,
                                          IActionSource source,
                                          List<MEStorage> infiniteSupplyCells,
                                          List<MEStorage> genericProbeCells,
                                          List<InfiniteStorageCell> galaxyCells,
                                          List<BigStorageHandle> bigStorages,
                                          List<StorageCell> otherBigCells) {
        InfiniteStorageCell galaxy = TwinStarStorageCompat.unwrapCell(raw);
        if (galaxy != null) {
            galaxyCells.add(galaxy);
            return;
        }
        VoidPhaseCell voidCell = TwinStarStorageCompat.unwrapVoidCell(raw);
        if (voidCell != null) {
            infiniteSupplyCells.add(voidCell);
            return;
        }

        MEStorage target = unwrappedCell != null ? unwrappedCell : raw;
        String className = target.getClass().getName();

        if (KNOWN_INFINITE_SUPPLY_CLASSES.contains(className) || AE2LT_FIXED_INFINITE_CELL.equals(className)) {
            infiniteSupplyCells.add(target);
            return;
        }
        if (AE2TS_TIME_STORAGE_CELL.equals(className) && isAe2tsCreativeTimeCell(target)) {
            infiniteSupplyCells.add(target);
            return;
        }

        BigStorageHandle cosmic = adaptCosmicCell(grid, target, source);
        if (cosmic != null) {
            bigStorages.add(cosmic);
            return;
        }

        BigStorageHandle twinStar = TwinStarStorageCompat.adaptBigStorage(target);
        if (twinStar == null && target != raw) {
            twinStar = TwinStarStorageCompat.adaptBigStorage(raw);
        }
        if (twinStar != null) {
            bigStorages.add(twinStar);
            return;
        }

        if (unwrappedCell != null) {
            if (EXTENDEDAE_PLUS_BIGINT_CELL.equals(className) || MEGACELLS_BULK_CELL.equals(className)
                    || isFiniteBigStorageClassName(className)) {
                otherBigCells.add(unwrappedCell);
                return;
            }
        }
        String lower = className.toLowerCase(Locale.ROOT);
        if (lower.contains("infinit") || lower.contains("creative")
                || lower.contains("endless") || lower.contains("unlimited")) {
            genericProbeCells.add(target);
        }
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
        if (AE2TS_TIME_STORAGE_CELL.equals(className) && isAe2tsCreativeTimeCell(cell)) {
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
                || lower.contains("blackholecell")
                || lower.contains("cosmiccell")
                || className.startsWith("com.moakiee.thunderbolt.");
    }

    private static boolean isAe2tsCreativeTimeCell(Object cell) {
        if (!ae2tsTimeLookupDone) {
            synchronized (MeInfiniteCellBridge.class) {
                if (!ae2tsTimeLookupDone) {
                    try {
                        Method m = cell.getClass().getMethod("creative");
                        m.setAccessible(true);
                        ae2tsTimeCreative = m;
                    } catch (Throwable ignored) {
                        ae2tsTimeCreative = null;
                    } finally {
                        ae2tsTimeLookupDone = true;
                    }
                }
            }
        }
        Method m = ae2tsTimeCreative;
        if (m == null) return false;
        try {
            return Boolean.TRUE.equals(m.invoke(cell));
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    private static BigStorageHandle adaptCosmicCell(@Nullable IGrid grid, Object target, IActionSource source) {
        if (!AE2TS_COSMIC_CELL.equals(target.getClass().getName())) {
            return null;
        }
        if (!cosmicLookupDone) {
            synchronized (MeInfiniteCellBridge.class) {
                if (!cosmicLookupDone) {
                    try {
                        Class<?> cls = target.getClass();
                        Method exactAmt = cls.getMethod("exactAmount", AEKey.class);
                        Method insertEx = cls.getMethod("insertExact", AEKey.class, BigInteger.class, Actionable.class, IActionSource.class);
                        Method extractEx = cls.getMethod("extractExact", AEKey.class, BigInteger.class, Actionable.class, IActionSource.class);
                        cosmicExactAmount = exactAmt;
                        cosmicInsertExact = insertEx;
                        cosmicExtractExact = extractEx;
                    } catch (Throwable ignored) {
                        cosmicExactAmount = null;
                        cosmicInsertExact = null;
                        cosmicExtractExact = null;
                    } finally {
                        cosmicLookupDone = true;
                    }
                }
            }
        }
        Method exactAmt = cosmicExactAmount;
        Method insertEx = cosmicInsertExact;
        Method extractEx = cosmicExtractExact;
        if (exactAmt == null || insertEx == null || extractEx == null) {
            return null;
        }
        IActionSource effectiveSource = source != null ? source : IActionSource.empty();
        return new BigStorageHandle() {
            @Override
            public boolean isEndless(AEKey key) {
                return false;
            }

            @Override
            public int maxBigDigits() {
                return 200_000;
            }

            @Override
            public BigInteger getAmount(AEKey key) {
                try {
                    Object res = exactAmt.invoke(target, key);
                    return res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }

            @Override
            public BigInteger insertBig(AEKey key, BigInteger amount, boolean simulate) {
                if (amount == null || amount.signum() <= 0) return BigInteger.ZERO;
                try {
                    Object res = insertEx.invoke(target, key, amount,
                            simulate ? Actionable.SIMULATE : Actionable.MODULATE, effectiveSource);
                    BigInteger accepted = res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                    if (!simulate && accepted.signum() > 0 && grid != null && grid.getStorageService() != null) {
                        grid.getStorageService().invalidateCache();
                    }
                    return accepted;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }

            @Override
            public BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate) {
                if (amount == null || amount.signum() <= 0) return BigInteger.ZERO;
                try {
                    Object res = extractEx.invoke(target, key, amount,
                            simulate ? Actionable.SIMULATE : Actionable.MODULATE, effectiveSource);
                    BigInteger extracted = res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                    if (!simulate && extracted.signum() > 0 && grid != null && grid.getStorageService() != null) {
                        grid.getStorageService().invalidateCache();
                    }
                    return extracted;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }
        };
    }

    private static boolean providesInfinite(MEStorage cell, AEKey key, IActionSource source) {
        try {
            if (cell instanceof VoidPhaseCell voidCell) {
                return voidCell.supplies(key) || voidCell.extract(key, 1L, Actionable.SIMULATE, source) > 0L;
            }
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

    private static HugeCount readGalaxyHuge(InfiniteStorageCell cell, AEKey key) {
        HugeCount h = cell.getHugeAmount(key);
        if (h != null) return h;
        BigInteger bi = cell.getExactAmount(key);
        return bi != null && bi.signum() > 0 ? HugeCount.of(bi) : HugeCount.ZERO;
    }

    private static HugeCount extractGalaxyHuge(InfiniteStorageCell cell, AEKey key, HugeCount amount, boolean simulate) {
        HugeCount h = cell.extractHuge(key, amount, simulate);
        if (h != null) return h;
        BigInteger bi = amount.toBigIntegerOrNull(InfiniteCellData.MAX_INLINE_BIGINT_DIGITS);
        if (bi == null) return HugeCount.ZERO;
        BigInteger got = cell.extractBig(key, bi, simulate);
        return got != null && got.signum() > 0 ? HugeCount.of(got) : HugeCount.ZERO;
    }

    private static HugeCount insertGalaxyHuge(InfiniteStorageCell cell, AEKey key, HugeCount amount, boolean simulate) {
        HugeCount h = cell.insertHuge(key, amount, simulate);
        if (h != null) return h;
        BigInteger bi = amount.toBigIntegerOrNull(InfiniteCellData.MAX_INLINE_BIGINT_DIGITS);
        if (bi == null) return HugeCount.ZERO;
        BigInteger accepted = cell.insertBig(key, bi, simulate);
        return accepted != null && accepted.signum() > 0 ? HugeCount.of(accepted) : HugeCount.ZERO;
    }

    private static boolean providesGenericInfinite(MEStorage cell, AEKey key, IActionSource source) {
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
