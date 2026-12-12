package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.UUID;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

final class InfiniteStorageCell implements StorageCell {
    private final ItemStack stack;
    @Nullable
    private final ISaveProvider saveProvider;

    private InfiniteStorageCell(ItemStack stack, @Nullable ISaveProvider saveProvider) {
        this.stack = stack;
        this.saveProvider = saveProvider;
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
    }

    @Override
    public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        MEStorage.checkPreconditions(key, amount, mode, source);
        MinecraftServer server = server();
        if (amount == 0 || server == null) {
            return 0;
        }
        if (key instanceof AEItemKey item && item.getItem() instanceof InfiniteStorageCellItem
                && InfiniteStorageCellItem.id(item.getReadOnlyStack()) != null) {
            return 0;
        }
        if (mode == Actionable.MODULATE) {
            UUID id = InfiniteStorageCellItem.id(stack);
            if (id == null) {
                id = UUID.randomUUID();
            }
            InfiniteCellData data = InfiniteCellData.create(server, id);
            data.change(key, amount);
            updateSummary(id, data);
        }
        return amount;
    }

    @Override
    public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        MEStorage.checkPreconditions(key, amount, mode, source);
        MinecraftServer server = server();
        UUID id = InfiniteStorageCellItem.id(stack);
        if (amount == 0 || server == null || id == null) {
            return 0;
        }
        InfiniteCellData data = InfiniteCellData.get(server, id);
        if (data == null) {
            return 0;
        }
        long extracted = data.amount(key).min(BigInteger.valueOf(amount)).longValueExact();
        if (extracted > 0 && mode == Actionable.MODULATE) {
            data.change(key, -extracted);
            updateSummary(id, data);
        }
        return extracted;
    }

    @Override
    public boolean isPreferredStorageFor(AEKey key, IActionSource source) {
        InfiniteCellData data = data();
        return data != null && data.amount(key).signum() > 0;
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        InfiniteCellData data = data();
        if (data != null) {
            data.getAvailableStacks(out);
        }
    }

    @Override
    public CellState getStatus() {
        InfiniteCellData data = data();
        BigInteger total = data == null ? InfiniteStorageCellItem.stored(stack) : data.total();
        return total.signum() == 0 ? CellState.EMPTY : CellState.NOT_EMPTY;
    }

    @Override
    public boolean canFitInsideCell() {
        return InfiniteStorageCellItem.id(stack) == null;
    }

    @Override
    public double getIdleDrain() {
        return 2.0;
    }

    @Override
    public Component getDescription() {
        return stack.getHoverName();
    }

    @Override
    public void persist() {
        // SavedData is marked dirty when the contents change. Only the summary lives in the stack.
    }

    private void updateSummary(UUID id, InfiniteCellData data) {
        InfiniteStorageCellItem.setSummary(stack, id, data.total());
        if (saveProvider != null) {
            saveProvider.saveChanges();
        }
    }

    @Nullable
    private InfiniteCellData data() {
        MinecraftServer server = server();
        UUID id = InfiniteStorageCellItem.id(stack);
        return server != null && id != null ? InfiniteCellData.get(server, id) : null;
    }

    @Nullable
    private static MinecraftServer server() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() ? server : null;
    }
}
