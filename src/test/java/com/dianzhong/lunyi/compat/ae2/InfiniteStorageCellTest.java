package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InfiniteStorageCellTest {
    @Test
    void legacyItemCountsSurviveTheUpgradeToTypedKeys() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var key = AEItemKey.of(Items.DIAMOND);
        var amount = BigInteger.TEN.pow(30);
        var entry = new CompoundTag();
        entry.put("key", key.toTag(registries));
        entry.putByteArray("amount", amount.toByteArray());
        var entries = new ListTag();
        entries.add(entry);
        var legacy = new CompoundTag();
        legacy.put("items", entries);

        var upgraded = InfiniteCellData.load(legacy, registries);
        assertEquals(amount, upgraded.amount(key));
        var reloaded = InfiniteCellData.load(upgraded.save(new CompoundTag(), registries), registries);
        assertEquals(amount, reloaded.amount(key));
        assertEquals(amount, reloaded.total());
    }

    @Test
    void storesAndReloadsMoreThanLongMaxAndKeepsTheTerminalEntryVisible(@TempDir Path saves) {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var storage = new DimensionDataStorage(saves.toFile(), DataFixers.getDataFixer(), registries);
        var server = mock(MinecraftServer.class);
        var level = mock(ServerLevel.class);
        when(server.isSameThread()).thenReturn(true);
        when(server.overworld()).thenReturn(level);
        when(level.getDataStorage()).thenReturn(storage);

        try (var hooks = mockStatic(ServerLifecycleHooks.class)) {
            hooks.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            var disk = ModItems.INFINITE_STORAGE_CELL.toStack();
            var cell = StorageCells.getCellInventory(disk, null);
            assertNotNull(cell);
            assertEquals(CellState.EMPTY, cell.getStatus());
            var network = new NetworkStorage();
            network.mount(0, new DriveWatcher(cell, () -> {}));
            var source = IActionSource.empty();
            var stone = AEItemKey.of(Items.STONE);
            long batch = Long.MAX_VALUE;
            assertEquals(batch, cell.insert(stone, batch, Actionable.SIMULATE, source));
            assertNull(InfiniteStorageCellItem.id(disk));
            assertEquals(batch, cell.insert(stone, batch, Actionable.MODULATE, source));
            assertEquals(batch, cell.insert(stone, batch, Actionable.MODULATE, source));
            assertEquals(64, network.insert(stone, 64, Actionable.MODULATE, source));
            assertEquals(63, network.extract(stone, 63, Actionable.MODULATE, source));

            var otherVariants = 160;
            for (int i = 0; i < otherVariants; i++) {
                var paper = new ItemStack(Items.PAPER);
                paper.set(DataComponents.CUSTOM_NAME, Component.literal("Variant " + i));
                assertEquals(1, cell.insert(AEItemKey.of(paper), 1, Actionable.MODULATE, source));
            }
            var exact = BigInteger.valueOf(batch).shiftLeft(1).add(BigInteger.valueOf(otherVariants + 1));
            assertEquals(exact, InfiniteStorageCellItem.stored(disk));
            assertEquals(CellState.NOT_EMPTY, cell.getStatus());
            var tooltip = new ArrayList<Component>();
            disk.getItem().appendHoverText(disk, Item.TooltipContext.EMPTY, tooltip, TooltipFlag.NORMAL);
            assertEquals(1, tooltip.size());
            var storedLine = (TranslatableContents) tooltip.getFirst().getContents();
            assertEquals("item.ae2_lunyi.infinite_storage_cell.stored", storedLine.getKey());
            assertEquals("18.4E", storedLine.getArgs()[0]);

            var counter = new KeyCounter();
            counter.add(stone, 10);
            network.getAvailableStacks(counter);
            counter.add(stone, 20);
            assertEquals(batch, counter.get(stone));
            assertEquals(otherVariants + 1, counter.size());

            cell.persist();
            storage.save();
            IOUtilities.waitUntilIOWorkerComplete();
            var reopened = new DimensionDataStorage(saves.toFile(), DataFixers.getDataFixer(), registries);
            when(level.getDataStorage()).thenReturn(reopened);
            var copiedStack = ItemStack.parseOptional(registries, (CompoundTag) disk.save(registries));
            var reloaded = StorageCells.getCellInventory(copiedStack, null);
            assertNotNull(reloaded);
            assertEquals(exact, InfiniteStorageCellItem.stored(copiedStack));
            assertEquals(batch, reloaded.extract(stone, batch, Actionable.SIMULATE, source));
            assertEquals(batch, reloaded.extract(stone, batch, Actionable.MODULATE, source));
            assertEquals(1, reloaded.insert(stone, 1, Actionable.MODULATE, source));
            assertEquals(batch, reloaded.extract(stone, batch, Actionable.MODULATE, source));
            assertEquals(2, reloaded.extract(stone, 64, Actionable.MODULATE, source));
            assertEquals(0, reloaded.extract(stone, 1, Actionable.MODULATE, source));
            assertEquals(BigInteger.valueOf(otherVariants), InfiniteStorageCellItem.stored(copiedStack));
        }
    }
}
