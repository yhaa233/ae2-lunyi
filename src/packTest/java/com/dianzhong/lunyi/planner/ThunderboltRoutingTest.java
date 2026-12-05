package com.dianzhong.lunyi.planner;

import appeng.api.config.Actionable;
import appeng.api.networking.*;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.*;
import appeng.api.storage.MEStorage;
import appeng.crafting.CraftingPlan;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;
import com.moakiee.thunderbolt.api.crafting.cpu.ExtendedCraftingCpuCluster;
import com.moakiee.thunderbolt.api.crafting.cpu.ExtendedCraftingCpuClusterProvider;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ThunderboltRoutingTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void splitCpuBatchesOneHundredMatrixCraftsAfterExternalInputArrives(boolean craftCores) {
        var core = mock(WheelchairCpuBlockEntity.class);
        var node = mock(IGridNode.class);
        var level = mock(Level.class);
        var grid = mock(IGrid.class);
        var storage = mock(IStorageService.class);
        var inventory = mock(MEStorage.class);
        var energy = mock(IEnergyService.class);
        var service = spy(new CraftingService(grid, storage, energy));
        var jobs = new SplitCraftingJobs(core);
        when(grid.getCraftingService()).thenReturn(service);
        when(grid.getStorageService()).thenReturn(storage);
        when(storage.getInventory()).thenReturn(inventory);
        when(core.getActionableNode()).thenReturn(node);
        when(node.isActive()).thenReturn(true);
        when(node.getGrid()).thenReturn(grid);
        when(core.getBlockPos()).thenReturn(BlockPos.ZERO);
        when(core.getLevel()).thenReturn(level);
        when(core.getAcceleratorThreads()).thenReturn(16);
        when(core.splitJobs()).thenReturn(jobs);
        when(grid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        var crystal = AEItemKey.of(Items.AMETHYST_SHARD);
        var overloadCore = AEItemKey.of(Items.NETHER_STAR);
        var rawMaterial = AEItemKey.of(Items.IRON_INGOT);
        var matrix = AEItemKey.of(Items.EMERALD);
        var pattern = appeng.api.crafting.PatternDetailsHelper.decodePattern(
                appeng.api.crafting.PatternDetailsHelper.encodeProcessingPattern(
                        List.of(new GenericStack(crystal, 1), new GenericStack(overloadCore, 16)),
                        List.of(new GenericStack(matrix, 1))), level);
        var local = mock(com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider.class);
        when(local.getActionableNode()).thenReturn(node);
        doReturn(List.of(local)).when(service).getProviders(pattern);
        var corePattern = appeng.api.crafting.PatternDetailsHelper.decodePattern(
                appeng.api.crafting.PatternDetailsHelper.encodeProcessingPattern(
                        List.of(new GenericStack(rawMaterial, 1)), List.of(new GenericStack(overloadCore, 1))), level);
        doReturn(List.of(local)).when(service).getProviders(corePattern);
        var initialKey = craftCores ? rawMaterial : overloadCore;
        var stock = new KeyCounter();
        stock.add(initialKey, 1600);
        var external = new KeyCounter();
        external.add(crystal, 100);
        var plan = new CraftingPlan(new GenericStack(matrix, 100), 64, false, false, stock, external,
                new KeyCounter(), craftCores ? Map.of(corePattern, 1600L, pattern, 100L) : Map.of(pattern, 100L));
        when(inventory.extract(eq(initialKey), eq(1600L), any(), any())).thenReturn(1600L);
        var requester = mock(ICraftingRequester.class);
        when(requester.insertCraftedItems(any(), eq(matrix), anyLong(), any())).thenAnswer(c -> c.getArgument(2));
        var result = jobs.submit(grid, plan, IActionSource.empty(), requester);
        assertTrue(result.successful());
        try (var validation = mockStatic(com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.class)) {
            validation.when(() -> com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.check(level, pattern))
                    .thenReturn(com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.Check.OK);
            validation.when(() -> com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.check(level, corePattern))
                    .thenReturn(com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.Check.OK);
            jobs.forEach(child -> {
                var logic = child.craftingLogic;
                logic.tickCraftingLogic(energy, service);
                assertEquals(100, logic.getWaitingFor(crystal));
                assertEquals(1600, logic.getStored(initialKey));
                assertEquals(100, logic.insert(crystal, 100, Actionable.MODULATE));
                logic.tickCraftingLogic(energy, service);
                assertTrue(child.isBusy());
                assertEquals(100, logic.getStored(crystal));
                when(energy.extractAEPower(anyDouble(), any(), any())).thenAnswer(c -> c.getArgument(0));
                logic.tickCraftingLogic(energy, service);
                assertFalse(child.isBusy());
                assertEquals(0, logic.getStored(overloadCore));
                assertEquals(0, logic.getStored(rawMaterial));
                assertEquals(0, logic.getStored(crystal));
            });
        }
        verify(requester).insertCraftedItems(any(), eq(matrix), eq(100L), eq(Actionable.MODULATE));
        verify(energy).extractAEPower(eq(1700.0), eq(Actionable.MODULATE), any());
        assertTrue(result.link().isDone());
    }

    @Test void mixedNetworkPreservesExplicitSelectionAndRestoresIndependentJobs() throws Exception {
        var grid = mock(IGrid.class);
        var storage = mock(IStorageService.class);
        var inventory = mock(MEStorage.class);
        when(grid.getStorageService()).thenReturn(storage);
        when(storage.getInventory()).thenReturn(inventory);
        var service = new CraftingService(grid, storage, mock(IEnergyService.class));
        when(grid.getCraftingService()).thenReturn(service);
        var core = mock(WheelchairCpuBlockEntity.class);
        var jobs = new SplitCraftingJobs(core);
        var node = mock(IGridNode.class);
        when(core.getBlockPos()).thenReturn(BlockPos.ZERO);
        when(core.getActionableNode()).thenReturn(node);
        when(node.isActive()).thenReturn(true);
        when(node.getGrid()).thenReturn(grid);
        when(core.splitJobs()).thenReturn(jobs);
        when(core.getCluster()).thenReturn(new CraftingCPUCluster(BlockPos.ZERO, BlockPos.ZERO));
        when(grid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        when(grid.getActiveMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        var level = mock(Level.class);
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        when(core.getLevel()).thenReturn(level);
        when(level.registryAccess()).thenReturn(registries);

        var extended = mock(ExtendedCraftingCpuCluster.class);
        var provider = mock(ExtendedCraftingCpuClusterProvider.class);
        when(node.getService(ExtendedCraftingCpuClusterProvider.class)).thenReturn(provider);
        when(provider.getExtendedCraftingCpuCluster()).thenReturn(extended);
        when(grid.getMachineClasses()).thenReturn(List.of(WheelchairCpuBlockEntity.class));
        when(grid.getMachineNodes(WheelchairCpuBlockEntity.class)).thenReturn(List.of(node));
        when(extended.isActive()).thenReturn(true);
        when(extended.getCpuPriority()).thenReturn(Integer.MAX_VALUE);
        when(extended.getAvailableStorage()).thenReturn(Long.MAX_VALUE);
        when(extended.canHandle(any())).thenReturn(true);
        when(extended.canBeAutoSelectedFor(any())).thenReturn(true);
        var refresh = CraftingService.class.getDeclaredMethod("updateCPUClusters");
        refresh.setAccessible(true);
        refresh.invoke(service);
        var idle = WheelchairCpu.pool(grid).available();
        assertEquals(Set.of(extended, idle), service.getCpus());
        var source = IActionSource.empty();
        var key = AEItemKey.of(Items.DIAMOND);
        var emitted = new KeyCounter();
        emitted.add(key, 1);
        var plan = new CraftingPlan(new GenericStack(key, 1), 64, false, false,
                new KeyCounter(), emitted, new KeyCounter(), Map.of());
        var requester = mock(ICraftingRequester.class);
        when(requester.insertCraftedItems(any(), eq(key), eq(1L), any())).thenReturn(1L);
        var first = service.submitJob(plan, requester, null, true, source);
        var second = service.submitJob(plan, requester, idle, true, source);
        assertTrue(first.successful());
        assertTrue(second.successful());
        verify(extended, never()).submitJob(any(), any(), any(), any());
        when(extended.submitJob(grid, plan, source, null)).thenReturn(CraftingSubmitResult.successful(null));
        assertTrue(service.submitJob(plan, null, extended, true, source).successful());
        verify(extended).submitJob(grid, plan, source, null);

        var saved = new CompoundTag();
        jobs.save(saved, registries);
        jobs.load(saved);
        jobs.restore();
        refresh.invoke(service);
        assertEquals(2, service.getCpus().stream().filter(ICraftingCPU::isBusy).count());
        assertEquals(Long.MAX_VALUE - 128, idle.getAvailableStorage());
        when(inventory.insert(eq(key), anyLong(), any(), any())).thenAnswer(call -> call.getArgument(1));
        for (int remaining = 1; remaining >= 0; remaining--) {
            assertEquals(1, service.insertIntoCpus(key, 1, Actionable.MODULATE));
            jobs.prune();
            refresh.invoke(service);
            assertEquals(remaining, service.getCpus().stream().filter(ICraftingCPU::isBusy).count());
            assertEquals(Long.MAX_VALUE - remaining * 64L, idle.getAvailableStorage());
        }
        assertTrue(first.link().isDone());
        assertTrue(second.link().isDone());
    }
}
