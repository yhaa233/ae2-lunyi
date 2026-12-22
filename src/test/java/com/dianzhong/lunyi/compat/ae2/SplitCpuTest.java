package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.mixin.SplitJobAccess;
import com.dianzhong.lunyi.mixin.SplitTaskAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class SplitCpuTest {
    @AfterEach
    void reset() {
        PendingDeliveries.clear();
        CraftExecutor.clearAll();
    }

    @Test
    void formedClusterSaturatesWithTwoCoresInEitherBlockOrder() throws Exception {
        var add = CraftingCPUCluster.class.getDeclaredMethod("addBlockEntity", CraftingBlockEntity.class);
        add.setAccessible(true);
        var first = mock(WheelchairCpuBlockEntity.class);
        var second = mock(WheelchairCpuBlockEntity.class);
        var storage = mock(CraftingBlockEntity.class);
        when(first.getStorageBytes()).thenReturn(Long.MAX_VALUE);
        when(second.getStorageBytes()).thenReturn(Long.MAX_VALUE);
        when(storage.getStorageBytes()).thenReturn(1024L);
        var cluster = new CraftingCPUCluster(BlockPos.ZERO, new BlockPos(2, 0, 0));
        add.invoke(cluster, storage);
        assertEquals(1024L, cluster.getAvailableStorage());
        add.invoke(cluster, first);
        add.invoke(cluster, second);
        assertEquals(Long.MAX_VALUE, cluster.getAvailableStorage());
        add.invoke(cluster, storage);
        assertEquals(Long.MAX_VALUE, cluster.getAvailableStorage());

        long previousThreads = com.dianzhong.lunyi.Config.WHEELCHAIR_CPU_THREADS.get();
        try {
            com.dianzhong.lunyi.Config.WHEELCHAIR_CPU_THREADS.set(Long.MAX_VALUE);
            assertEquals(Long.MAX_VALUE, com.dianzhong.lunyi.Config.getWheelchairCpuThreads());
            assertEquals(Integer.MAX_VALUE, cluster.getCoProcessors());

            var child = new CraftingCPUCluster(BlockPos.ZERO, BlockPos.ZERO);
            ((SplitCraftingJobs.Cluster) (Object) child).ae2lunyi$bind(
                    first, 1024L, net.minecraft.network.chat.Component.literal("split"));
            assertEquals(Integer.MAX_VALUE, child.getCoProcessors());

            com.dianzhong.lunyi.Config.WHEELCHAIR_CPU_THREADS.set(4096L);
            assertEquals(4096, cluster.getCoProcessors());
            assertEquals(4096, child.getCoProcessors());
        } finally {
            com.dianzhong.lunyi.Config.WHEELCHAIR_CPU_THREADS.set(previousThreads);
        }
    }

    @Test
    void concurrentJobsDoNotReduceUnlimitedCapacity() {
        IGrid grid = mock(IGrid.class);
        var pool = WheelchairCpu.pool(grid);
        AEKey key = mock(AEKey.class);
        var large = pool.reserve(new GenericStack(key, 3), Long.MAX_VALUE - 2);
        var small = pool.reserve(new GenericStack(key, 1), 2);
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        assertEquals(Integer.MAX_VALUE, pool.available().getCoProcessors());
        var extra = pool.reserve(new GenericStack(key, 1), Long.MAX_VALUE);
        assertTrue(extra.isBusy());
        extra.cancelJob();
        assertEquals(2, pool.jobs().size());
        assertEquals(Long.MAX_VALUE, WheelchairCpu.pool(mock(IGrid.class)).available().getAvailableStorage());

        IStorageService service = mock(IStorageService.class);
        MEStorage storage = mock(MEStorage.class);
        when(grid.getStorageService()).thenReturn(service);
        when(service.getInventory()).thenReturn(storage);
        when(storage.insert(eq(key), eq(3L), eq(Actionable.MODULATE), any())).thenReturn(1L);
        when(storage.insert(eq(key), eq(1L), eq(Actionable.MODULATE), any())).thenReturn(1L);
        when(storage.insert(eq(key), eq(2L), eq(Actionable.MODULATE), any())).thenReturn(2L);
        PendingDeliveries.addJob(grid, large, Map.of(key, 3L), 0);
        PendingDeliveries.addJob(grid, small, Map.of(key, 1L), 0);
        var warnings = new ArrayList<String>();
        PendingDeliveries.flush(5, warnings::add);
        assertFalse(small.isBusy());
        assertEquals(1, large.getJobStatus().progress());
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        var replacement = pool.reserve(new GenericStack(key, 1), 2);
        large.cancelJob();
        assertTrue(replacement.isBusy());
        assertFalse(large.isBusy());
        PendingDeliveries.flush(10, warnings::add);
        verify(storage).insert(eq(key), eq(2L), eq(Actionable.MODULATE), any());
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        replacement.cancelJob();
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void splitBatchHandlesMultiOutputAndDeliversSecondaryBeforeFinalOutput() {
        AEKey inputKey = AEItemKey.of(Items.COAL);
        AEKey primaryOut = AEItemKey.of(Items.DIAMOND);
        AEKey secondaryOut = AEItemKey.of(Items.COBBLESTONE);

        IPatternDetails pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput in = mock(IPatternDetails.IInput.class);
        when(in.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(inputKey, 1)});
        when(in.getMultiplier()).thenReturn(1L);
        when(in.isValid(eq(inputKey), any())).thenReturn(true);
        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{in});
        when(pattern.getOutputs()).thenReturn(List.of(
                new GenericStack(primaryOut, 1),
                new GenericStack(secondaryOut, 1000)));

        var inventory = new ListCraftingInventory(k -> {});
        inventory.insert(inputKey, 20_480L, Actionable.MODULATE);
        var waitingFor = new ListCraftingInventory(k -> {});

        long[] count = {20_480L};
        SplitTaskAccess progress = mock(SplitTaskAccess.class);
        when(progress.ae2lunyi$count()).thenAnswer(inv -> count[0]);
        doAnswer(inv -> { count[0] = inv.getArgument(0); return null; }).when(progress).ae2lunyi$count(anyLong());

        Map<IPatternDetails, SplitTaskAccess> tasks = new LinkedHashMap<>();
        tasks.put(pattern, progress);
        SplitJobAccess job = mock(SplitJobAccess.class);
        when(job.ae2lunyi$tasks()).thenReturn(tasks);
        when(job.ae2lunyi$waitingFor()).thenReturn(waitingFor);
        when(job.ae2lunyi$remainingAmount()).thenReturn(20_480L);

        CraftingCpuLogic cpu = mock(CraftingCpuLogic.class);
        boolean[] finished = {false};
        when(cpu.getInventory()).thenReturn(inventory);
        when(cpu.getFinalJobOutput()).thenAnswer(inv -> finished[0] ? null : new GenericStack(primaryOut, 20_480L));
        when(cpu.insert(eq(secondaryOut), eq(20_480_000L), eq(Actionable.MODULATE))).thenAnswer(inv -> {
            assertFalse(finished[0], "secondary output must be delivered before finalOutput finishes the job");
            waitingFor.extract(secondaryOut, 20_480_000L, Actionable.MODULATE);
            inventory.insert(secondaryOut, 20_480_000L, Actionable.MODULATE);
            return 20_480_000L;
        });
        when(cpu.insert(eq(primaryOut), eq(20_480L), eq(Actionable.MODULATE))).thenAnswer(inv -> {
            waitingFor.extract(primaryOut, 20_480L, Actionable.MODULATE);
            finished[0] = true;
            return 20_480L;
        });

        CoreCraftingProvider provider = mock(CoreCraftingProvider.class);
        IGridNode node = mock(IGridNode.class);
        when(node.isActive()).thenReturn(true);
        when(provider.getActionableNode()).thenReturn(node);
        when(provider.isBusy()).thenReturn(false);

        CraftingService service = mock(CraftingService.class);
        when(service.getProviders(pattern)).thenReturn(List.of(provider));

        IEnergyService energy = mock(IEnergyService.class);
        when(energy.extractAEPower(anyDouble(), any(), any())).thenAnswer(inv -> inv.getArgument(0));

        assertTrue(SplitBatchCrafting.run(cpu, job, service, energy, null));
        assertTrue(tasks.isEmpty());
        assertEquals(0L, inventory.list.get(inputKey));
        assertEquals(20_480_000L, inventory.list.get(secondaryOut));
        assertTrue(finished[0]);
        InOrder order = inOrder(cpu);
        order.verify(cpu).insert(secondaryOut, 20_480_000L, Actionable.MODULATE);
        order.verify(cpu).insert(primaryOut, 20_480L, Actionable.MODULATE);
    }

    @Test
    void splitBatchHandlesSelfReturningCatalystAndChainsStagesInOneTick() {
        AEKey raw = AEItemKey.of(Items.COAL);
        AEKey catalyst = AEItemKey.of(Items.NETHER_STAR);
        AEKey mid = AEItemKey.of(Items.IRON_INGOT);
        AEKey fin = AEItemKey.of(Items.GOLD_INGOT);

        // Stage 1: 4 raw + 1 catalyst (returned!) -> 1 mid
        IPatternDetails stage1 = mock(IPatternDetails.class);
        IPatternDetails.IInput inRaw = mock(IPatternDetails.IInput.class);
        when(inRaw.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(raw, 4)});
        when(inRaw.getMultiplier()).thenReturn(1L);
        when(inRaw.isValid(eq(raw), any())).thenReturn(true);
        IPatternDetails.IInput inCat = mock(IPatternDetails.IInput.class);
        when(inCat.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(catalyst, 1)});
        when(inCat.getMultiplier()).thenReturn(1L);
        when(inCat.isValid(eq(catalyst), any())).thenReturn(true);
        when(inCat.getRemainingKey(catalyst)).thenReturn(catalyst);
        when(stage1.getInputs()).thenReturn(new IPatternDetails.IInput[]{inRaw, inCat});
        when(stage1.getOutputs()).thenReturn(List.of(new GenericStack(mid, 1)));

        // Stage 2: 1 mid -> 1 fin
        IPatternDetails stage2 = mock(IPatternDetails.class);
        IPatternDetails.IInput inMid = mock(IPatternDetails.IInput.class);
        when(inMid.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(mid, 1)});
        when(inMid.getMultiplier()).thenReturn(1L);
        when(inMid.isValid(eq(mid), any())).thenReturn(true);
        when(stage2.getInputs()).thenReturn(new IPatternDetails.IInput[]{inMid});
        when(stage2.getOutputs()).thenReturn(List.of(new GenericStack(fin, 1)));

        var inventory = new ListCraftingInventory(k -> {});
        inventory.insert(raw, 4000L, Actionable.MODULATE);
        inventory.insert(catalyst, 1L, Actionable.MODULATE);
        var waitingFor = new ListCraftingInventory(k -> {});

        long[] c1 = {1000L}, c2 = {1000L};
        SplitTaskAccess p1 = mock(SplitTaskAccess.class);
        when(p1.ae2lunyi$count()).thenAnswer(inv -> c1[0]);
        doAnswer(inv -> { c1[0] = inv.getArgument(0); return null; }).when(p1).ae2lunyi$count(anyLong());
        SplitTaskAccess p2 = mock(SplitTaskAccess.class);
        when(p2.ae2lunyi$count()).thenAnswer(inv -> c2[0]);
        doAnswer(inv -> { c2[0] = inv.getArgument(0); return null; }).when(p2).ae2lunyi$count(anyLong());

        Map<IPatternDetails, SplitTaskAccess> tasks = new LinkedHashMap<>();
        tasks.put(stage1, p1);
        tasks.put(stage2, p2);
        SplitJobAccess job = mock(SplitJobAccess.class);
        when(job.ae2lunyi$tasks()).thenReturn(tasks);
        when(job.ae2lunyi$waitingFor()).thenReturn(waitingFor);
        when(job.ae2lunyi$remainingAmount()).thenReturn(1000L);

        CraftingCpuLogic cpu = mock(CraftingCpuLogic.class);
        boolean[] finished = {false};
        when(cpu.getInventory()).thenReturn(inventory);
        when(cpu.getFinalJobOutput()).thenAnswer(inv -> finished[0] ? null : new GenericStack(fin, 1000L));
        when(cpu.insert(eq(mid), eq(1000L), eq(Actionable.MODULATE))).thenAnswer(inv -> {
            waitingFor.extract(mid, 1000L, Actionable.MODULATE);
            inventory.insert(mid, 1000L, Actionable.MODULATE);
            return 1000L;
        });
        when(cpu.insert(eq(fin), eq(1000L), eq(Actionable.MODULATE))).thenAnswer(inv -> {
            waitingFor.extract(fin, 1000L, Actionable.MODULATE);
            finished[0] = true;
            return 1000L;
        });

        CoreCraftingProvider provider = mock(CoreCraftingProvider.class);
        IGridNode node = mock(IGridNode.class);
        when(node.isActive()).thenReturn(true);
        when(provider.getActionableNode()).thenReturn(node);
        when(provider.isBusy()).thenReturn(false);

        CraftingService service = mock(CraftingService.class);
        when(service.getProviders(stage1)).thenReturn(List.of(provider));
        when(service.getProviders(stage2)).thenReturn(List.of(provider));

        IEnergyService energy = mock(IEnergyService.class);
        when(energy.extractAEPower(anyDouble(), any(), any())).thenAnswer(inv -> inv.getArgument(0));

        assertTrue(SplitBatchCrafting.run(cpu, job, service, energy, null));
        assertTrue(tasks.isEmpty());
        assertEquals(0L, inventory.list.get(raw));
        assertEquals(1L, inventory.list.get(catalyst));
        assertEquals(0L, inventory.list.get(mid));
        assertTrue(finished[0]);
    }

    @Test
    void astralCoreRunsSubstitutionPlanWithoutWheelchairCpuAndBatchesAstralProvider() throws Exception {
        IGrid grid = mock(IGrid.class);
        IStorageService storage = mock(IStorageService.class);
        MEStorage inventory = mock(MEStorage.class);
        IEnergyService energy = mock(IEnergyService.class);
        when(grid.getStorageService()).thenReturn(storage);
        when(storage.getInventory()).thenReturn(inventory);
        when(energy.extractAEPower(anyDouble(), any(), any())).thenAnswer(inv -> inv.getArgument(0));

        var service = spy(new CraftingService(grid, storage, energy));
        when(grid.getCraftingService()).thenReturn(service);

        var level = mock(net.minecraft.world.level.Level.class);
        var registries = net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(
                net.minecraft.core.registries.BuiltInRegistries.REGISTRY);
        when(level.registryAccess()).thenReturn(registries);

        var astralNode = mock(IGridNode.class);
        when(astralNode.isActive()).thenReturn(true);
        when(astralNode.getGrid()).thenReturn(grid);

        var astralCore = mock(HolographicCoreAeNode.class);
        var astralJobs = new SplitCraftingJobs(astralCore);
        when(astralCore.isIntegrated()).thenReturn(true);
        when(astralCore.isPrimaryCore()).thenReturn(true);
        when(astralCore.pos()).thenReturn(BlockPos.ZERO);
        when(astralCore.level()).thenReturn(level);
        when(astralCore.coProcessors()).thenReturn(Integer.MAX_VALUE);
        when(astralCore.jobName(anyLong())).thenAnswer(inv ->
                net.minecraft.network.chat.Component.translatable("gui.ae2_lunyi.astral_job", (Long) inv.getArgument(0)));
        when(astralCore.getActionableNode()).thenReturn(astralNode);
        when(astralCore.splitJobs()).thenReturn(astralJobs);

        when(grid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(java.util.Set.of());
        when(grid.getActiveMachines(WheelchairCpuBlockEntity.class)).thenReturn(java.util.Set.of());
        when(grid.getMachines(WheelchairProvider.class)).thenReturn(java.util.Set.of());
        when(grid.getMachines(HolographicCoreAeNode.class)).thenReturn(java.util.Set.of(astralCore));
        when(grid.getActiveMachines(HolographicCoreAeNode.class)).thenReturn(java.util.Set.of(astralCore));

        // Simulate a farmland-style crafting pattern with substitution (possibleInputs.length > 1)
        // and a reusable tool remainder, provided by AstralCraftingProvider.
        AEKey ironHoe = AEItemKey.of(Items.IRON_HOE);
        AEKey diamondHoe = AEItemKey.of(Items.DIAMOND_HOE);
        AEKey dirt = AEItemKey.of(Items.DIRT);
        AEKey farmland = AEItemKey.of(Items.FARMLAND);

        IPatternDetails pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput hoeInput = mock(IPatternDetails.IInput.class);
        when(hoeInput.getPossibleInputs()).thenReturn(new GenericStack[]{
                new GenericStack(ironHoe, 1),
                new GenericStack(diamondHoe, 1)
        });
        when(hoeInput.getMultiplier()).thenReturn(1L);
        when(hoeInput.isValid(eq(ironHoe), any())).thenReturn(true);
        when(hoeInput.isValid(eq(diamondHoe), any())).thenReturn(true);
        when(hoeInput.getRemainingKey(diamondHoe)).thenReturn(diamondHoe);

        IPatternDetails.IInput dirtInput = mock(IPatternDetails.IInput.class);
        when(dirtInput.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(dirt, 1)});
        when(dirtInput.getMultiplier()).thenReturn(1L);
        when(dirtInput.isValid(eq(dirt), any())).thenReturn(true);

        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{hoeInput, dirtInput});
        when(pattern.getOutputs()).thenReturn(List.of(new GenericStack(farmland, 1)));

        var astralProvider = mock(AstralCraftingProvider.class);
        when(astralProvider.getActionableNode()).thenReturn(astralNode);
        when(astralProvider.isBusy()).thenReturn(false);
        doReturn(List.of(astralProvider)).when(service).getProviders(pattern);

        var usedItems = new KeyCounter();
        usedItems.add(diamondHoe, 1L);
        usedItems.add(dirt, 20L);
        when(inventory.extract(eq(diamondHoe), eq(1L), any(), any())).thenReturn(1L);
        when(inventory.extract(eq(dirt), eq(20L), any(), any())).thenReturn(20L);
        when(inventory.insert(any(), anyLong(), any(), any())).thenAnswer(inv -> inv.getArgument(1));

        var plan = new appeng.crafting.CraftingPlan(
                new GenericStack(farmland, 20L), 256L, false, false,
                usedItems, new KeyCounter(), new KeyCounter(), Map.of(pattern, 20L));

        var requester = mock(appeng.api.networking.crafting.ICraftingRequester.class);
        when(requester.insertCraftedItems(any(), eq(farmland), anyLong(), any()))
                .thenAnswer(inv -> inv.getArgument(2));

        // 1. Auto-selected CPU (target == null) must route to Astral split CPU instead of NO_CPU_FOUND
        var autoResult = service.submitJob(plan, requester, null, true, appeng.api.networking.security.IActionSource.empty());
        assertTrue(autoResult.successful(), "Expected Astral split CPU to accept substitution plan, got: " + autoResult.errorCode());

        // 2. Explicit AstralCpu selection must also succeed
        var astralAvailable = AstralCpu.pool(grid).available();
        var explicitResult = service.submitJob(plan, requester, astralAvailable, true, appeng.api.networking.security.IActionSource.empty());
        assertTrue(explicitResult.successful(), "Expected explicit AstralCpu to accept substitution plan, got: " + explicitResult.errorCode());

        var refresh = CraftingService.class.getDeclaredMethod("updateCPUClusters");
        refresh.setAccessible(true);
        refresh.invoke(service);

        List<CraftingCPUCluster> spawned = new ArrayList<>();
        astralJobs.forEach(spawned::add);
        assertEquals(2, spawned.size());
        for (var cluster : spawned) {
            assertTrue(cluster.isActive());
            assertEquals(Integer.MAX_VALUE, cluster.getCoProcessors());
            assertSame(level, cluster.getLevel());
            assertDoesNotThrow(cluster::markDirty);
            assertDoesNotThrow(cluster::breakCluster);
        }

        // 3. Tick the Astral split jobs: SplitBatchCrafting should recognize AstralCraftingProvider and complete in 1 tick
        try (var validation = mockStatic(com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.class)) {
            validation.when(() -> com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.check(level, pattern))
                    .thenReturn(com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.Check.OK);
            for (var cluster : spawned) {
                cluster.craftingLogic.tickCraftingLogic(energy, service);
                assertFalse(cluster.isBusy(), "Astral split job should batch-complete reusable-hoe farmland crafts");
            }
        }
        assertTrue(autoResult.link().isDone());
        assertTrue(explicitResult.link().isDone());

        // Idle split jobs must be hidden from getCpus() even before prune() when no WheelchairCpu exists
        assertEquals(java.util.Set.of(astralAvailable), service.getCpus());
        astralJobs.prune();
        var afterPrune = new ArrayList<CraftingCPUCluster>();
        astralJobs.forEach(afterPrune::add);
        assertTrue(afterPrune.isEmpty());
    }
}
