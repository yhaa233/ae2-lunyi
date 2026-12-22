package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.UUID;
import java.util.function.BiConsumer;

import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

final class InfiniteStorageCell implements StorageCell {
    private final ItemStack stack;
    @Nullable
    private final ISaveProvider saveProvider;

    @Nullable
    private UUID cachedId;
    @Nullable
    private InfiniteCellData cachedData;
    @Nullable
    private MinecraftServer cachedServer;
    private boolean summaryDirty;
    private int lastCacheInvalidatedTick = Integer.MIN_VALUE;

    private final boolean hasPartitionFilter;
    @Nullable
    private final IPartitionList partitionList;
    private final IncludeExclude partitionMode;

    private InfiniteStorageCell(ItemStack stack, @Nullable ISaveProvider saveProvider) {
        this.stack = stack;
        this.saveProvider = saveProvider;
        this.cachedId = InfiniteStorageCellItem.id(stack);

        boolean partitioned = false;
        IPartitionList list = null;
        IncludeExclude mode = IncludeExclude.WHITELIST;
        if (stack.getItem() instanceof ICellWorkbenchItem workbenchItem) {
            ConfigInventory config = workbenchItem.getConfigInventory(stack);
            if (config != null && !config.isEmpty()) {
                IUpgradeInventory upgrades = workbenchItem.getUpgrades(stack);
                var builder = IPartitionList.builder();
                builder.addAll(config.keySet());
                if (upgrades.isInstalled(AEItems.FUZZY_CARD)) {
                    builder.fuzzyMode(workbenchItem.getFuzzyMode(stack));
                }
                list = builder.build();
                mode = upgrades.isInstalled(AEItems.INVERTER_CARD)
                        ? IncludeExclude.BLACKLIST
                        : IncludeExclude.WHITELIST;
                partitioned = true;
            }
        }
        this.hasPartitionFilter = partitioned;
        this.partitionList = list;
        this.partitionMode = mode;
    }

    static void register() {
        StorageCells.addCellHandler(new ICellHandler() {
            @Override
            public boolean isCell(ItemStack stack) {
                return stack.getItem() instanceof InfiniteStorageCellItem;
            }

            @Override
            public StorageCell getCellInventory(ItemStack stack, @Nullable ISaveProvider saveProvider) {
                return isCell(stack) ? new InfiniteStorageCell(stack, saveProvider) : null;
            }
        });
        Upgrades.add(AEItems.INVERTER_CARD, ModItems.INFINITE_STORAGE_CELL.get(), 1);
        Upgrades.add(AEItems.FUZZY_CARD, ModItems.INFINITE_STORAGE_CELL.get(), 1);
    }

    private boolean matchesPartition(AEKey key) {
        return !this.hasPartitionFilter || this.partitionList.matchesFilter(key, this.partitionMode);
    }

    private static boolean isNestedBoundCell(AEKey key) {
        return key instanceof AEItemKey item
                && item.getItem() instanceof InfiniteStorageCellItem
                && InfiniteStorageCellItem.id(item.getReadOnlyStack()) != null;
    }

    @Override
    public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        MEStorage.checkPreconditions(key, amount, mode, source);
        MinecraftServer server = server();
        if (amount == 0 || server == null) {
            return 0;
        }
        if (isNestedBoundCell(key) || !matchesPartition(key)) {
            return 0;
        }
        if (mode == Actionable.MODULATE) {
            InfiniteCellData data = resolveData(server, true);
            if (data == null) {
                return 0;
            }
            data.insertLong(key, amount);
            markSummaryChanged();
        }
        return amount;
    }

    @Override
    public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        MEStorage.checkPreconditions(key, amount, mode, source);
        MinecraftServer server = server();
        if (amount == 0 || server == null) {
            return 0;
        }
        InfiniteCellData data = resolveData(server, false);
        if (data == null) {
            return 0;
        }
        long extracted = data.extractLong(key, amount, mode == Actionable.SIMULATE);
        if (extracted > 0 && mode == Actionable.MODULATE) {
            markSummaryChanged();
        }
        return extracted;
    }

    BigInteger getExactAmount(AEKey key) {
        if (key == null) {
            return BigInteger.ZERO;
        }
        InfiniteCellData data = resolveData(server(), false);
        return data == null ? BigInteger.ZERO : data.amount(key);
    }

    HugeCount getHugeAmount(AEKey key) {
        if (key == null) {
            return HugeCount.ZERO;
        }
        InfiniteCellData data = resolveData(server(), false);
        return data == null ? HugeCount.ZERO : data.amountHuge(key);
    }

    HugeCount insertHuge(AEKey key, HugeCount amount, boolean simulate) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return HugeCount.ZERO;
        }
        MinecraftServer server = server();
        if (server == null) {
            return HugeCount.ZERO;
        }
        if (isNestedBoundCell(key) || !matchesPartition(key)) {
            return HugeCount.ZERO;
        }
        if (!simulate) {
            InfiniteCellData data = resolveData(server, true);
            if (data == null) {
                return HugeCount.ZERO;
            }
            data.insertHuge(key, amount);
            markSummaryChanged();
            notifyOutsideChange(server);
        }
        return amount;
    }

    HugeCount extractHuge(AEKey key, HugeCount amount, boolean simulate) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return HugeCount.ZERO;
        }
        MinecraftServer server = server();
        if (server == null) {
            return HugeCount.ZERO;
        }
        InfiniteCellData data = resolveData(server, false);
        if (data == null) {
            return HugeCount.ZERO;
        }
        HugeCount extracted = data.extractHuge(key, amount, simulate);
        if (!simulate && extracted.signum() > 0) {
            markSummaryChanged();
            notifyOutsideChange(server);
        }
        return extracted;
    }

    BigInteger insertBig(AEKey key, BigInteger amount, boolean simulate) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        MinecraftServer server = server();
        if (server == null) {
            return BigInteger.ZERO;
        }
        if (isNestedBoundCell(key) || !matchesPartition(key)) {
            return BigInteger.ZERO;
        }
        if (!simulate) {
            InfiniteCellData data = resolveData(server, true);
            if (data == null) {
                return BigInteger.ZERO;
            }
            data.insertBig(key, amount);
            markSummaryChanged();
            notifyOutsideChange(server);
        }
        return amount;
    }

    BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        MinecraftServer server = server();
        if (server == null) {
            return BigInteger.ZERO;
        }
        InfiniteCellData data = resolveData(server, false);
        if (data == null) {
            return BigInteger.ZERO;
        }
        BigInteger extracted = data.extractBig(key, amount, simulate);
        if (!simulate && extracted.signum() > 0) {
            markSummaryChanged();
            notifyOutsideChange(server);
        }
        return extracted;
    }

    void forEachStored(BiConsumer<AEKey, BigInteger> consumer) {
        InfiniteCellData data = resolveData(server(), false);
        if (data != null) {
            data.forEachStored(consumer);
        }
    }

    @Nullable
    InfiniteCellData peekData() {
        return resolveData(server(), false);
    }

    @Override
    public boolean isPreferredStorageFor(AEKey key, IActionSource source) {
        if (this.hasPartitionFilter && this.partitionMode == IncludeExclude.WHITELIST
                && this.partitionList.isListed(key)) {
            return true;
        }
        InfiniteCellData data = resolveData(server(), false);
        return data != null && data.hasKey(key);
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        InfiniteCellData data = resolveData(server(), false);
        if (data != null) {
            data.getAvailableStacks(out);
        }
    }

    @Override
    public CellState getStatus() {
        InfiniteCellData data = resolveData(server(), false);
        if (data != null) {
            return data.isEmpty() ? CellState.EMPTY : CellState.NOT_EMPTY;
        }
        return InfiniteStorageCellItem.stored(this.stack).signum() == 0
                ? CellState.EMPTY
                : CellState.NOT_EMPTY;
    }

    @Override
    public boolean canFitInsideCell() {
        return this.cachedId == null;
    }

    @Override
    public double getIdleDrain() {
        return 2.0;
    }

    @Override
    public Component getDescription() {
        return this.stack.getHoverName();
    }

    @Override
    public void persist() {
        if (!this.summaryDirty || this.cachedId == null) {
            return;
        }
        InfiniteCellData data = this.cachedData != null ? this.cachedData : resolveData(server(), false);
        if (data != null) {
            InfiniteStorageCellItem.setSummaryHuge(this.stack, this.cachedId, data.totalHuge());
            this.summaryDirty = false;
        }
    }

    private void markSummaryChanged() {
        this.summaryDirty = true;
        if (this.saveProvider != null) {
            this.saveProvider.saveChanges();
        } else {
            persist();
        }
    }

    private void notifyOutsideChange(MinecraftServer server) {
        int tick = server.getTickCount();
        if (this.lastCacheInvalidatedTick == tick) {
            return;
        }
        this.lastCacheInvalidatedTick = tick;
        if (this.saveProvider instanceof IActionHost host) {
            IGridNode node = host.getActionableNode();
            if (node != null && node.getGrid() != null) {
                node.getGrid().getStorageService().invalidateCache();
            }
        }
    }

    @Nullable
    private InfiniteCellData resolveData(@Nullable MinecraftServer server, boolean create) {
        if (server == null) {
            return null;
        }
        if (this.cachedServer == server && this.cachedData != null) {
            return this.cachedData;
        }
        if (this.cachedId == null) {
            if (!create) {
                return null;
            }
            this.cachedId = UUID.randomUUID();
            InfiniteStorageCellItem.setIdIfAbsent(this.stack, this.cachedId);
            this.summaryDirty = true;
        }
        InfiniteCellData data = create
                ? InfiniteCellData.create(server, this.cachedId)
                : InfiniteCellData.get(server, this.cachedId);
        if (data != null) {
            this.cachedServer = server;
            this.cachedData = data;
        }
        return data;
    }

    @Nullable
    private static MinecraftServer server() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() ? server : null;
    }
}
