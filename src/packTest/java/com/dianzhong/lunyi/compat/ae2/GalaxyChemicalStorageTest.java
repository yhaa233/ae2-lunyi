package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

import java.math.BigInteger;
import java.nio.file.Path;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageCells;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import com.dianzhong.lunyi.registry.ModItems;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import mekanism.common.registries.MekanismChemicals;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GalaxyChemicalStorageTest {
    @Test
    void bothWasteChemicalsSurviveReloadAlongsideItems(@TempDir Path saves) {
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
            var network = new NetworkStorage();
            network.mount(0, new DriveWatcher(cell, () -> {}));
            var waste = MekanismKey.of(MekanismChemicals.NUCLEAR_WASTE.asStack(1));
            var spent = MekanismKey.of(MekanismChemicals.SPENT_NUCLEAR_WASTE.asStack(1));
            var iron = AEItemKey.of(Items.IRON_INGOT);
            var source = IActionSource.empty();
            assertEquals(Long.MAX_VALUE, network.insert(waste, Long.MAX_VALUE, Actionable.MODULATE, source));
            assertEquals(4, network.insert(waste, 4, Actionable.MODULATE, source));
            assertEquals(17, network.insert(spent, 17, Actionable.MODULATE, source));
            assertEquals(3, network.insert(iron, 3, Actionable.MODULATE, source));
            storage.save();
            IOUtilities.waitUntilIOWorkerComplete();
            when(level.getDataStorage()).thenReturn(new DimensionDataStorage(saves.toFile(), DataFixers.getDataFixer(), registries));
            assertEquals(17, network.getAvailableStacks().get(spent));
            assertEquals(Long.MAX_VALUE, network.extract(waste, Long.MAX_VALUE, Actionable.MODULATE, source));
            assertEquals(4, network.extract(waste, 5, Actionable.MODULATE, source));
            assertEquals(17, network.extract(spent, 18, Actionable.MODULATE, source));
            assertEquals(BigInteger.valueOf(3), InfiniteStorageCellItem.stored(disk));
        }
    }
}
