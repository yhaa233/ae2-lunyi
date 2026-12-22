package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ISaveProvider;
import appeng.core.definitions.AEItems;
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

    interface FakeBigStorage {
        BigInteger getAmount(AEKey key);
        BigInteger insertBig(AEKey key, BigInteger amount, boolean simulate);
        BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate);
        void forEachStored(BiConsumer<AEKey, BigInteger> consumer);
    }

    static final class StubHostSaveProvider implements ISaveProvider, IActionHost {
        final IGridNode node;
        int saveCalls;

        StubHostSaveProvider(IGridNode node) {
            this.node = node;
        }

        @Override
        public void saveChanges() {
            this.saveCalls++;
        }

        @Override
        public IGridNode getActionableNode() {
            return this.node;
        }
    }

    @Test
    void simulateZeroSideEffectsAntiNestingDeferredPersistAndTickThrottledInvalidate(@TempDir Path saves) {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var storage = new DimensionDataStorage(saves.toFile(), DataFixers.getDataFixer(), registries);
        var server = mock(MinecraftServer.class);
        var level = mock(ServerLevel.class);
        when(server.isSameThread()).thenReturn(true);
        when(server.overworld()).thenReturn(level);
        when(level.getDataStorage()).thenReturn(storage);
        when(server.getTickCount()).thenReturn(100);

        var gridNode = mock(IGridNode.class);
        var grid = mock(IGrid.class);
        var storageService = mock(IStorageService.class);
        when(gridNode.getGrid()).thenReturn(grid);
        when(grid.getStorageService()).thenReturn(storageService);
        var host = new StubHostSaveProvider(gridNode);

        try (var hooks = mockStatic(ServerLifecycleHooks.class)) {
            hooks.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);

            var disk = ModItems.INFINITE_STORAGE_CELL.toStack();
            var cell = (InfiniteStorageCell) StorageCells.getCellInventory(disk, host);
            assertNotNull(cell);

            var diamond = AEItemKey.of(Items.DIAMOND);
            var huge = BigInteger.TEN.pow(30);

            // SIMULATE on both paths must not allocate UUID or touch stack
            assertEquals(64L, cell.insert(diamond, 64L, Actionable.SIMULATE, IActionSource.empty()));
            assertEquals(huge, cell.insertBig(diamond, huge, true));
            assertNull(InfiniteStorageCellItem.id(disk));
            assertEquals(CellState.EMPTY, cell.getStatus());

            // Deferred persist: saveChanges called, stack summary NOT yet rewritten until persist()
            assertEquals(64L, cell.insert(diamond, 64L, Actionable.MODULATE, IActionSource.empty()));
            assertNotNull(InfiniteStorageCellItem.id(disk));
            assertEquals(BigInteger.ZERO, InfiniteStorageCellItem.stored(disk));
            assertEquals(1, host.saveCalls);
            cell.persist();
            assertEquals(BigInteger.valueOf(64L), InfiniteStorageCellItem.stored(disk));

            // Anti-nesting blocks bound cell on both insert() and insertBig()
            var boundInner = ModItems.INFINITE_STORAGE_CELL.toStack();
            var innerCell = StorageCells.getCellInventory(boundInner, null);
            assertNotNull(innerCell);
            innerCell.insert(diamond, 1L, Actionable.MODULATE, IActionSource.empty());
            var boundKey = AEItemKey.of(boundInner);
            assertEquals(0L, cell.insert(boundKey, 1L, Actionable.MODULATE, IActionSource.empty()));
            assertEquals(BigInteger.ZERO, cell.insertBig(boundKey, BigInteger.ONE, false));

            // Tick-throttled invalidateCache: multiple insertBig in tick 100 -> 1 invalidateCache
            assertEquals(huge, cell.insertBig(diamond, huge, false));
            assertEquals(huge, cell.insertBig(diamond, huge, false));
            verify(storageService, times(1)).invalidateCache();

            // Next tick 101 -> triggers once more
            when(server.getTickCount()).thenReturn(101);
            assertEquals(huge, cell.extractBig(diamond, huge, false));
            verify(storageService, times(2)).invalidateCache();

            // TwinStar proxy routing & DriveWatcher unwrapping
            var watcher = new DriveWatcher(cell, () -> {});
            assertEquals(cell, TwinStarStorageCompat.unwrapCell(watcher));
            var proxy = (FakeBigStorage) TwinStarStorageCompat.createBigStorageProxy(
                    getClass().getClassLoader(), FakeBigStorage.class, cell);
            assertEquals(huge.add(BigInteger.valueOf(64L)), proxy.getAmount(diamond));
            Map<AEKey, BigInteger> collected = new HashMap<>();
            proxy.forEachStored(collected::put);
            assertEquals(huge.add(BigInteger.valueOf(64L)), collected.get(diamond));
        }
    }

    @Test
    void partitionFilterEnforcesWhitelistAndBlacklist(@TempDir Path saves) {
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
            assertTrue(disk.getItem() instanceof Ae2InfiniteStorageCellItem);
            var wb = (Ae2InfiniteStorageCellItem) disk.getItem();
            var diamond = AEItemKey.of(Items.DIAMOND);
            var coal = AEItemKey.of(Items.COAL);
            wb.getConfigInventory(disk).addFilter(diamond);

            // Whitelist mode: accepts diamond, rejects coal on both insert() and insertBig()
            var whiteCell = (InfiniteStorageCell) StorageCells.getCellInventory(disk, null);
            assertNotNull(whiteCell);
            assertTrue(whiteCell.isPreferredStorageFor(diamond, IActionSource.empty()));
            assertEquals(10L, whiteCell.insert(diamond, 10L, Actionable.MODULATE, IActionSource.empty()));
            assertEquals(0L, whiteCell.insert(coal, 10L, Actionable.MODULATE, IActionSource.empty()));
            assertEquals(BigInteger.ZERO, whiteCell.insertBig(coal, BigInteger.TEN, false));
            assertEquals(BigInteger.TEN, whiteCell.insertBig(diamond, BigInteger.TEN, false));

            // Blacklist mode (Inverter Card): rejects diamond, accepts coal
            wb.getUpgrades(disk).addItems(AEItems.INVERTER_CARD.stack());
            var blackCell = (InfiniteStorageCell) StorageCells.getCellInventory(disk, null);
            assertNotNull(blackCell);
            assertEquals(0L, blackCell.insert(diamond, 5L, Actionable.MODULATE, IActionSource.empty()));
            assertEquals(5L, blackCell.insert(coal, 5L, Actionable.MODULATE, IActionSource.empty()));
            assertEquals(BigInteger.TEN, blackCell.insertBig(coal, BigInteger.TEN, false));
        }
    }

    @Test
    void galaxyHeartCraftingRecipeConvertsExtendedAePlusBigIntCell() throws Exception {
        try (var stream = getClass().getResourceAsStream("/data/ae2_lunyi/recipe/infinite_storage_cell.json")) {
            assertNotNull(stream, "infinite_storage_cell.json recipe should exist");
            JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            assertEquals("minecraft:crafting_shapeless", root.get("type").getAsString());
            var conditions = root.getAsJsonArray("neoforge:conditions");
            assertNotNull(conditions);
            assertEquals(1, conditions.size());
            assertEquals("neoforge:mod_loaded", conditions.get(0).getAsJsonObject().get("type").getAsString());
            assertEquals("extendedae_plus", conditions.get(0).getAsJsonObject().get("modid").getAsString());

            var ingredients = root.getAsJsonArray("ingredients");
            assertEquals(1, ingredients.size());
            assertEquals("extendedae_plus:infinity_biginteger_cell",
                    ingredients.get(0).getAsJsonObject().get("item").getAsString());

            var result = root.getAsJsonObject("result");
            assertEquals("ae2_lunyi:infinite_storage_cell", result.get("id").getAsString());
            assertEquals(1, result.get("count").getAsInt());
        }
    }
}
