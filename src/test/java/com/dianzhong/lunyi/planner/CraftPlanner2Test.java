package com.dianzhong.lunyi.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import appeng.api.crafting.IPatternDetails;
import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.me.service.CraftingService;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.api.networking.storage.IStorageService;
import appeng.api.storage.MEStorage;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.compat.ae2.CraftExecutor;
import com.dianzhong.lunyi.compat.ae2.MeInfiniteCellBridge;
import com.dianzhong.lunyi.compat.ae2.PendingDeliveries;
import com.dianzhong.lunyi.compat.ae2.SubmitOutcome;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.Test;

/** Pure-algorithm tests: Level is null, so RecipeValidator accepts every pattern. */
class CraftPlanner2Test {
    private record In(AEKey key, long amount, AEKey remainder, long multiplier) {
        In(AEKey key, long amount) {
            this(key, amount, null, 1L);
        }
    }

    private final Map<AEKey, List<PatternIndex.Candidate>> table = new LinkedHashMap<>();
    private final Map<AEKey, Long> stock = new HashMap<>();

    private static AEKey key(String name) {
        return mock(AEKey.class, name);
    }

    private static In in(AEKey k, long n) {
        return new In(k, n);
    }

    private static In inWithRemainder(AEKey k, long multiplier, AEKey remainder) {
        return new In(k, 1L, remainder, multiplier);
    }

    private void recipe(AEKey out, long outAmount, In... ins) {
        recipeWithByproducts(out, outAmount, List.of(), ins);
    }

    private void recipeWithByproducts(AEKey out, long outAmount, List<GenericStack> byproducts, In... ins) {
        IPatternDetails pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput[] inputs = new IPatternDetails.IInput[ins.length];
        for (int i = 0; i < ins.length; i++) {
            IPatternDetails.IInput input = mock(IPatternDetails.IInput.class);
            when(input.getPossibleInputs()).thenReturn(new GenericStack[] {new GenericStack(ins[i].key(), ins[i].amount())});
            when(input.getMultiplier()).thenReturn(ins[i].multiplier());
            if (ins[i].remainder() != null) {
                when(input.getRemainingKey(ins[i].key())).thenReturn(ins[i].remainder());
            }
            inputs[i] = input;
        }
        List<GenericStack> outs = new ArrayList<>();
        outs.add(new GenericStack(out, outAmount));
        outs.addAll(byproducts);
        when(pattern.getInputs()).thenReturn(inputs);
        when(pattern.getOutputs()).thenReturn(outs);
        when(pattern.getPrimaryOutput()).thenReturn(outs.getFirst());
        table.computeIfAbsent(out, k -> new ArrayList<>())
                .add(new PatternIndex.Candidate(pattern, out, outAmount, true));
    }

    private CraftPlan plan(AEKey target, long amount) {
        return plan(target, amount, CraftPlanner2.DEFAULT_NODE_LIMIT);
    }

    private CraftPlan plan(AEKey target, long amount, int nodeLimit) {
        return CraftPlanner2.plan(new GenericStack(target, amount), amount,
                k -> stock.getOrDefault(k, 0L), PatternIndex.ofCandidates(table), null, nodeLimit);
    }

    private static long n(Map<AEKey, Long> map, AEKey k) {
        return map.getOrDefault(k, 0L);
    }

    @Test
    void stockIsUsedFirstAndOnlyTheDifferenceIsCrafted() {
        AEKey gear = key("gear");
        AEKey plate = key("plate");
        AEKey ingot = key("ingot");
        recipe(gear, 1, in(plate, 2));
        recipe(plate, 1, in(ingot, 1));
        stock.put(plate, 3L);
        stock.put(ingot, 100L);

        CraftPlan plan = plan(gear, 4);

        assertTrue(plan.success());
        assertEquals(4L, n(plan.craftCounts(), gear));
        assertEquals(5L, n(plan.craftCounts(), plate));
        assertEquals(3L, n(plan.baseNeeds(), plate));
        assertEquals(5L, n(plan.baseNeeds(), ingot));
    }

    @Test
    void sharedIntermediateIsAggregatedAcrossParents() {
        AEKey top = key("top");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey shared = key("shared");
        AEKey raw = key("raw");
        recipe(top, 1, in(a, 1), in(b, 1));
        recipe(a, 1, in(shared, 2));
        recipe(b, 1, in(shared, 3));
        recipe(shared, 1, in(raw, 1));
        stock.put(raw, 100L);

        CraftPlan plan = plan(top, 1);

        assertTrue(plan.success());
        assertEquals(5L, n(plan.craftCounts(), shared));
        assertEquals(5L, n(plan.baseNeeds(), raw));
    }

    @Test
    void leftoverYieldIsReportedAsSurplus() {
        AEKey top = key("top");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey x = key("x");
        AEKey raw = key("raw");
        recipe(top, 1, in(a, 1), in(b, 1));
        recipe(a, 1, in(x, 1));
        recipe(b, 1, in(x, 1));
        recipe(x, 4, in(raw, 1));
        stock.put(raw, 10L);

        CraftPlan plan = plan(top, 1);

        assertTrue(plan.success());
        assertEquals(1L, n(plan.craftCounts(), x));
        assertEquals(Map.of(top, 1L, x, 2L), plan.deliveries());
    }

    @Test
    void byproductSatisfiesALaterDemand() {
        AEKey top = key("top");
        AEKey p = key("p");
        AEKey q = key("q");
        AEKey slag = key("slag");
        AEKey raw = key("raw");
        recipe(top, 1, in(p, 1), in(q, 1));
        recipeWithByproducts(p, 1, List.of(new GenericStack(slag, 2)), in(raw, 1));
        recipe(q, 1, in(slag, 2));
        stock.put(raw, 10L);

        CraftPlan plan = plan(top, 1);

        assertTrue(plan.success());
        assertTrue(plan.missing().isEmpty());
        assertEquals(0L, n(plan.baseNeeds(), slag));
        assertEquals(Map.of(top, 1L), plan.deliveries());
    }

    @Test
    void fullBatchIsDeliveredAndExistingTargetStockIsPreserved() {
        AEKey gear = key("gear");
        AEKey ingot = key("ingot");
        recipe(gear, 4, in(ingot, 1));
        stock.put(gear, 10L);
        stock.put(ingot, 1L);

        CraftPlan plan = plan(gear, 3);

        assertTrue(plan.success());
        assertEquals(Map.of(ingot, 1L), plan.baseNeeds());
        assertEquals(Map.of(gear, 4L), plan.deliveries());
    }

    @Test
    void onlyUnusedByproductsAreDelivered() {
        AEKey top = key("top");
        AEKey part = key("part");
        AEKey slag = key("slag");
        AEKey raw = key("raw");
        recipe(top, 1, in(part, 1), in(slag, 2));
        recipeWithByproducts(part, 1, List.of(new GenericStack(slag, 3)), in(raw, 1));
        stock.put(raw, 1L);

        CraftPlan plan = plan(top, 1);

        assertTrue(plan.success());
        assertEquals(Map.of(raw, 1L), plan.baseNeeds());
        assertEquals(Map.of(top, 1L, slag, 1L), plan.deliveries());
    }

    @Test
    void executorFlushesOneFullBatchAndNoConsumedSlagToStorage() {
        AEKey gear = key("gear");
        AEKey part = key("part");
        AEKey slag = key("slag");
        AEKey raw = key("raw");
        recipe(gear, 4, in(part, 1), in(slag, 2));
        recipeWithByproducts(part, 1, List.of(new GenericStack(slag, 2)), in(raw, 1));

        Level level = mock(Level.class);
        MEStorage storage = mock(MEStorage.class);
        IGrid grid = gridWithRecipes(level, storage);
        when(storage.extract(eq(raw), anyLong(), any(), any())).thenReturn(1L);
        when(storage.insert(eq(gear), eq(4L), eq(Actionable.MODULATE), any())).thenReturn(4L);

        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(grid, new GenericStack(gear, 3), null, 1, PatternIndex.ofCandidates(table)));
            PendingDeliveries.flush(Long.MAX_VALUE, message -> { throw new AssertionError(message); });

            verify(storage).extract(eq(part), anyLong(), eq(Actionable.SIMULATE), any());
            verify(storage).extract(eq(raw), anyLong(), eq(Actionable.SIMULATE), any());
            verify(storage).extract(eq(raw), eq(1L), eq(Actionable.MODULATE), any());
            verify(storage).insert(eq(gear), eq(4L), eq(Actionable.MODULATE), any());
            verifyNoMoreInteractions(storage);
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    private IGrid gridWithRecipes(Level level, MEStorage storage) {
        IGrid grid = mock(IGrid.class);
        WheelchairCpuBlockEntity core = mock(WheelchairCpuBlockEntity.class);
        when(grid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        when(grid.getActiveMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        when(core.splitJobs()).thenReturn(new com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs(core));
        when(core.getLevel()).thenReturn(level);
        ICraftingProvider provider = mock(ICraftingProvider.class);
        when(grid.getMachines(ICraftingProvider.class)).thenReturn(Set.of(provider));
        when(provider.getAvailablePatterns()).thenReturn(table.values().stream()
                .flatMap(List::stream).map(PatternIndex.Candidate::pattern).toList());
        IStorageService service = mock(IStorageService.class);
        when(grid.getStorageService()).thenReturn(service);
        when(service.getInventory()).thenReturn(storage);
        return grid;
    }

    @Test
    void ae2SubmitsTwoOrdersToOneCoreAndReclaimsEachReservation() {
        AEKey plate = key("plate");
        AEKey raw = key("raw");
        recipe(plate, 1, in(raw, 1));
        var output = new GenericStack(plate, 1);
        Level level = mock(Level.class);
        MEStorage storage = mock(MEStorage.class);
        IGrid grid = gridWithRecipes(level, storage);
        var service = new CraftingService(grid, grid.getStorageService(), mock(IEnergyService.class));
        when(grid.getCraftingService()).thenReturn(service);
        when(storage.extract(eq(raw), anyLong(), any(), any())).thenReturn(1L);
        when(storage.insert(eq(plate), eq(1L), any(), any())).thenReturn(1L);
        var plan = mock(ICraftingPlan.class);
        when(plan.finalOutput()).thenReturn(output);
        var coreProvider = mock(com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider.class);
        var selected = table.get(plate).getFirst().pattern();
        when(coreProvider.getAvailablePatterns()).thenReturn(List.of(selected));
        service.addGlobalCraftingProvider(coreProvider);
        when(plan.emittedItems()).thenReturn(new appeng.api.stacks.KeyCounter());
        when(plan.patternTimes()).thenReturn(Map.of(selected, 1L));
        when(plan.bytes()).thenReturn(64L);
        var source = IActionSource.empty();
        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            var idle = WheelchairCpu.pool(grid).available();
            assertEquals(Set.of(idle), service.getCpus());
            assertTrue(service.submitJob(plan, null, idle, false, source).successful());
            assertTrue(service.submitJob(plan, null, null, false, source).successful());
            assertEquals(3, service.getCpus().size());
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            var first = WheelchairCpu.pool(grid).jobs().getFirst();
            assertTrue(service.hasCpu(first));
            assertEquals(CraftingSubmitResult.CPU_BUSY, service.submitJob(plan, null, first, false, source));
            when(plan.bytes()).thenReturn(Long.MAX_VALUE);
            assertTrue(service.submitJob(plan, null, idle, false, source).successful());
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            verify(storage, times(3)).extract(eq(raw), eq(1L), eq(Actionable.MODULATE), any());
            PendingDeliveries.flush(Long.MAX_VALUE, message -> { throw new AssertionError(message); });
            assertFalse(service.hasCpu(first));
            assertEquals(Set.of(idle), service.getCpus());
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            verify(storage, times(3)).insert(eq(plate), eq(1L), eq(Actionable.MODULATE), any());
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    @Test
    void requesterFastJobReturnsRealLinkAndOnlyTheRequestedShareOfTheBatch() {
        AEKey part = key("part");
        AEKey raw = key("raw");
        recipe(part, 4, in(raw, 1));
        var level = mock(Level.class);
        var storage = mock(MEStorage.class);
        var grid = gridWithRecipes(level, storage);
        var service = new CraftingService(grid, grid.getStorageService(), mock(IEnergyService.class));
        when(grid.getCraftingService()).thenReturn(service);
        var selected = table.get(part).getFirst().pattern();
        var provider = mock(com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider.class);
        when(provider.getAvailablePatterns()).thenReturn(List.of(selected));
        service.addGlobalCraftingProvider(provider);
        var plan = mock(ICraftingPlan.class);
        when(plan.patternTimes()).thenReturn(Map.of(selected, 1L));
        when(plan.emittedItems()).thenReturn(new appeng.api.stacks.KeyCounter());
        when(plan.finalOutput()).thenReturn(new GenericStack(part, 3));
        when(storage.extract(eq(raw), anyLong(), any(), any())).thenReturn(1L);
        when(storage.insert(eq(part), anyLong(), any(), any())).thenAnswer(call -> call.getArgument(1));
        var requester = mock(appeng.api.networking.crafting.ICraftingRequester.class);
        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            var result = service.submitJob(plan, requester, null, false, IActionSource.empty());
            assertTrue(result.successful());
            var link = result.link();
            assertFalse(link.isDone());
            when(requester.insertCraftedItems(link, part, 3, Actionable.MODULATE)).thenReturn(1L);
            when(requester.insertCraftedItems(link, part, 2, Actionable.MODULATE)).thenReturn(2L);
            PendingDeliveries.flush(10, msg -> { throw new AssertionError(msg); });
            assertFalse(link.isDone());
            PendingDeliveries.flush(20, msg -> { throw new AssertionError(msg); });
            assertTrue(link.isDone());
            verify(requester).jobStateChange(link);
            verify(storage).insert(eq(part), eq(1L), eq(Actionable.MODULATE), any());
            var canceled = service.submitJob(plan, requester, null, false, IActionSource.empty()).link();
            canceled.cancel();
            PendingDeliveries.flush(30, msg -> { throw new AssertionError(msg); });
            assertTrue(canceled.isCanceled());
            verify(storage).insert(eq(part), eq(4L), eq(Actionable.MODULATE), any());
            verify(storage, times(2)).extract(eq(raw), eq(1L), eq(Actionable.MODULATE), any());
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    @Test
    void wheelchairStartsIndependentNativeJobsInsteadOfReturningMixedOrdersToAutomaticSelection() throws Exception {
        AEKey component = key("quantum_omni_cell_component_256m");
        AEKey chemical = key("antimatter");
        AEKey pellet = key("pellet_antimatter");
        recipe(component, 1, in(chemical, 1000));
        recipe(chemical, 1000, in(pellet, 1));
        var assembly = table.get(component).getFirst().pattern();
        var oxidizer = table.get(chemical).getFirst().pattern();
        var storage = mock(MEStorage.class);
        var grid = gridWithRecipes(mock(Level.class), storage);
        var service = new CraftingService(grid, grid.getStorageService(), mock(IEnergyService.class));
        when(grid.getCraftingService()).thenReturn(service);
        var local = mock(com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider.class);
        var machine = mock(ICraftingProvider.class);
        when(local.getAvailablePatterns()).thenReturn(List.of(assembly));
        when(machine.getAvailablePatterns()).thenReturn(List.of(oxidizer));
        service.addGlobalCraftingProvider(local);
        service.addGlobalCraftingProvider(machine);
        var cluster = mock(appeng.me.cluster.implementations.CraftingCPUCluster.class);
        var core = grid.getMachines(WheelchairCpuBlockEntity.class).iterator().next();
        when(core.getCluster()).thenReturn(cluster);
        when(core.getBlockPos()).thenReturn(net.minecraft.core.BlockPos.ZERO);
        var node = mock(appeng.api.networking.IGridNode.class);
        when(core.getActionableNode()).thenReturn(node);
        when(node.getGrid()).thenReturn(grid);
        when(node.isActive()).thenReturn(true);
        var refresh = CraftingService.class.getDeclaredMethod("updateCPUClusters");
        refresh.setAccessible(true);
        refresh.invoke(service);
        var source = IActionSource.empty();
        var idle = WheelchairCpu.pool(grid).available();
        try {
            for (var steps : List.of(Map.of(oxidizer, 1L), Map.of(assembly, 1L, oxidizer, 1L))) {
                var target = steps.containsKey(assembly) ? assembly.getPrimaryOutput() : oxidizer.getPrimaryOutput();
                var order = new appeng.crafting.CraftingPlan(target, 32, false, false, new appeng.api.stacks.KeyCounter(),
                        new appeng.api.stacks.KeyCounter(), new appeng.api.stacks.KeyCounter(), steps);
                assertTrue(service.submitJob(order, null, steps.containsKey(assembly) ? idle : null, false, source).successful());
            }
            refresh.invoke(service);
            var cpus = service.getCpus();
            assertEquals(3, cpus.size());
            assertTrue(cpus.contains(idle));
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            assertEquals(Set.of(component, chemical), cpus.stream().filter(cpu -> cpu.isBusy())
                    .map(cpu -> cpu.getJobStatus().crafting().what()).collect(java.util.stream.Collectors.toSet()));
            var job = cpus.stream().filter(cpu -> cpu.isBusy()).findFirst().orElseThrow();
            job.cancelJob();
            core.splitJobs().prune();
            refresh.invoke(service);
            assertEquals(2, service.getCpus().size());
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            verify(cluster, never()).submitJob(any(), any(), any(), any());
        } finally {
            CraftExecutor.clearAll();
        }
    }

    @Test
    void netheriteBurstExpiresOnTickResetAndDoesNotThrottleOtherGrids() {
        AEKey ingot = key("netherite_ingot");
        AEKey scrap = key("netherite_scrap");
        AEKey debris = key("ancient_debris");
        AEKey gold = key("gold_ingot");
        recipe(ingot, 1, in(scrap, 4), in(gold, 4));
        recipe(scrap, 1, in(debris, 1));
        GenericStack order = new GenericStack(ingot, 10_000);

        MinecraftServer server = mock(MinecraftServer.class);
        Level level = mock(Level.class);
        MEStorage storage = mock(MEStorage.class);
        IGrid grid = gridWithRecipes(level, storage);
        IGrid otherGrid = gridWithRecipes(level, storage);
        when(storage.extract(eq(debris), anyLong(), any(), any())).thenReturn(40_000L);
        when(storage.extract(eq(gold), anyLong(), any(), any())).thenReturn(40_000L);
        when(storage.insert(eq(ingot), anyLong(), eq(Actionable.MODULATE), any()))
                .thenAnswer(call -> call.getArgument(1));

        try (var lifecycle = mockStatic(ServerLifecycleHooks.class);
             var validation = mockStatic(RecipeValidator.class)) {
            lifecycle.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            when(server.getTickCount()).thenReturn(7000);
            for (int i = 0; i < 4; i++) {
                assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
            }
            assertInstanceOf(SubmitOutcome.Busy.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
            assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(otherGrid, order, null, 1, PatternIndex.ofCandidates(table)));
            PendingDeliveries.flush(7010, message -> { throw new AssertionError(message); });
            verify(storage, times(5)).extract(eq(debris), eq(40_000L), eq(Actionable.MODULATE), any());
            verify(storage, times(5)).extract(eq(gold), eq(40_000L), eq(Actionable.MODULATE), any());
            verify(storage, times(5)).insert(eq(ingot), eq(10_000L), eq(Actionable.MODULATE), any());

            when(server.getTickCount()).thenReturn(7100);
            assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
            when(server.getTickCount()).thenReturn(10);
            for (int i = 0; i < 4; i++) {
                assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
            }
            assertInstanceOf(SubmitOutcome.Busy.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
            CraftExecutor.clearAll();
            assertInstanceOf(SubmitOutcome.Success.class, CraftExecutor.execute(grid, order, null, 1, PatternIndex.ofCandidates(table)));
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    @Test
    void missingBaseMaterialFailsThePlan() {
        AEKey plate = key("plate");
        AEKey ingot = key("ingot");
        recipe(plate, 1, in(ingot, 1));

        CraftPlan plan = plan(plate, 1);

        assertFalse(plan.success());
        assertFalse(plan.missing().isEmpty());
        assertTrue(plan.deliveries().isEmpty());
    }

    @Test
    void partialStorageInsertRetriesOnlyTheRemainder() {
        AEKey gear = key("gear");
        IGrid grid = mock(IGrid.class);
        IStorageService service = mock(IStorageService.class);
        MEStorage storage = mock(MEStorage.class);
        when(grid.getStorageService()).thenReturn(service);
        when(service.getInventory()).thenReturn(storage);
        when(storage.insert(eq(gear), eq(4L), eq(Actionable.MODULATE), any())).thenReturn(1L);
        when(storage.insert(eq(gear), eq(3L), eq(Actionable.MODULATE), any())).thenReturn(3L);
        List<String> warnings = new ArrayList<>();

        try {
            PendingDeliveries.add(grid, gear, 4, 0);
            PendingDeliveries.flush(10, warnings::add);
            PendingDeliveries.flush(20, warnings::add);
            PendingDeliveries.flush(30, warnings::add);
            verify(storage).insert(eq(gear), eq(4L), eq(Actionable.MODULATE), any());
            verify(storage).insert(eq(gear), eq(3L), eq(Actionable.MODULATE), any());
            verifyNoMoreInteractions(storage);
            assertTrue(warnings.isEmpty());
        } finally {
            PendingDeliveries.clear();
        }
    }

    @Test
    void firstCandidatePatternWins() {
        AEKey t = key("t");
        AEKey a = key("a");
        AEKey b = key("b");
        recipe(t, 1, in(a, 1));
        recipe(t, 1, in(b, 1));
        stock.put(a, 10L);
        stock.put(b, 10L);

        CraftPlan plan = plan(t, 1);

        assertTrue(plan.success());
        assertEquals(1L, n(plan.baseNeeds(), a));
        assertFalse(plan.baseNeeds().containsKey(b));
    }

    @Test
    void circularRecipesWithoutStockCannotDeliverAnything() {
        AEKey block = key("block");
        AEKey ingot = key("ingot");
        recipe(block, 1, in(ingot, 9));
        recipe(ingot, 9, in(block, 1));

        CraftPlan plan = plan(block, 1);

        assertFalse(plan.success());
        assertTrue(plan.deliveries().isEmpty());
        assertEquals(List.of(new CraftPlan.Missing(ingot, 9, 0)), plan.missing());
    }

    @Test
    void circularCandidateFallsBackToTheNextPattern() {
        AEKey block = key("block");
        AEKey ingot = key("ingot");
        AEKey ore = key("ore");
        recipe(block, 1, in(ingot, 9));
        recipe(ingot, 9, in(block, 1));
        recipe(ingot, 1, in(ore, 1));
        stock.put(ore, 9L);

        CraftPlan plan = plan(block, 1);

        assertTrue(plan.success());
        assertEquals(Map.of(ore, 9L), plan.baseNeeds());
        assertEquals(Map.of(block, 1L), plan.deliveries());
    }

    @Test
    void quantityOverflowIsReportedNotWrapped() {
        AEKey t = key("t");
        AEKey raw = key("raw");
        recipe(t, 1, in(raw, Long.MAX_VALUE));
        stock.put(raw, Long.MAX_VALUE);

        // BigInteger arithmetic never wraps 4 * Long.MAX_VALUE: shortage is detected accurately.
        CraftPlan plan = plan(t, 4);
        assertFalse(plan.success());
        assertFalse(plan.missing().isEmpty());

        // With BigStockView providing exact BigInteger stock (> Long.MAX_VALUE), planning succeeds!
        BigInteger hugeNeed = BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(4));
        CraftPlanner2.BigStockView bigStock = k -> k.equals(raw) ? hugeNeed : BigInteger.ZERO;
        CraftPlan bigPlan = CraftPlanner2.plan(new GenericStack(t, 4), 4, bigStock,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(bigPlan.success());
        assertEquals(hugeNeed, bigPlan.bigBaseNeeds().get(raw));

        // With BigStockView infinite supply (null), planning succeeds with zero overflow!
        CraftPlanner2.BigStockView infStock = k -> k.equals(raw) ? null : BigInteger.ZERO;
        CraftPlan infPlan = CraftPlanner2.plan(new GenericStack(t, 4), 4, infStock,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(infPlan.success());
        assertTrue(infPlan.infiniteNeeds().contains(raw));
        assertEquals(hugeNeed, infPlan.bigBaseNeeds().get(raw));
    }

    @Test
    void nodeLimitAbortsTheGraph() {
        AEKey[] chain = new AEKey[10];
        for (int i = 0; i < chain.length; i++) {
            chain[i] = key("c" + i);
        }
        for (int i = 0; i < chain.length - 1; i++) {
            recipe(chain[i], 1, in(chain[i + 1], 1));
        }

        CraftPlan plan = plan(chain[0], 1, 5);

        assertFalse(plan.success());
        assertFalse(plan.errors().isEmpty());
    }

    @Test
    void honeyTreatRecyclesGlassBottlesWithMinimalSeed() {
        AEKey honeyTreat = key("honey_treat");
        AEKey honeyBottle = key("honey_bottle");
        AEKey glassBottle = key("glass_bottle");
        AEKey honeyBlock = key("honey_block");
        AEKey honeycomb = key("honeycomb");
        recipe(honeyTreat, 1, in(honeycomb, 4), inWithRemainder(honeyBottle, 1, glassBottle));
        recipe(honeyBottle, 4, in(honeyBlock, 1), in(glassBottle, 4));
        stock.put(honeycomb, 10_000_000L);
        stock.put(honeyBlock, 10_000_000L);
        stock.put(glassBottle, 79L);

        // Exact scenario from latest(5).log: 100 honey treats with 79 glass bottles in stock
        CraftPlan plan100 = plan(honeyTreat, 100);
        assertTrue(plan100.success());
        assertEquals(Map.of(honeycomb, 400L, honeyBlock, 25L, glassBottle, 4L), plan100.baseNeeds());
        assertEquals(Map.of(honeyTreat, 100L, glassBottle, 4L), plan100.deliveries());

        // Single craft must return the 1 glass bottle remainder alongside the 3 leftover honey bottles
        CraftPlan plan1 = plan(honeyTreat, 1);
        assertTrue(plan1.success());
        assertEquals(Map.of(honeycomb, 4L, honeyBlock, 1L, glassBottle, 4L), plan1.baseNeeds());
        assertEquals(Map.of(honeyTreat, 1L, honeyBottle, 3L, glassBottle, 1L), plan1.deliveries());

        // Partial tail batch (5 treats = 2 batches of 4 honey bottles) still needs only 4 glass bottles
        CraftPlan plan5 = plan(honeyTreat, 5);
        assertTrue(plan5.success());
        assertEquals(Map.of(honeycomb, 20L, honeyBlock, 2L, glassBottle, 4L), plan5.baseNeeds());
        assertEquals(Map.of(honeyTreat, 5L, honeyBottle, 3L, glassBottle, 1L), plan5.deliveries());

        // Very large order with exact minimum seed (4 bottles) fast-forwards in O(1)
        stock.put(glassBottle, 4L);
        CraftPlan planMillion = plan(honeyTreat, 1_000_000L);
        assertTrue(planMillion.success());
        assertEquals(Map.of(honeycomb, 4_000_000L, honeyBlock, 250_000L, glassBottle, 4L), planMillion.baseNeeds());
        assertEquals(Map.of(honeyTreat, 1_000_000L, glassBottle, 4L), planMillion.deliveries());

        // Fewer than 4 glass bottles cannot start the first honey_bottle craft
        stock.put(glassBottle, 3L);
        CraftPlan planShort = plan(honeyTreat, 100);
        assertFalse(planShort.success());
        assertEquals(List.of(new CraftPlan.Missing(glassBottle, 4L, 3L)), planShort.missing());
    }

    @Test
    void honeyTreatUsesInitialHoneyBottleStockToReduceBottleSeed() {
        AEKey honeyTreat = key("honey_treat");
        AEKey honeyBottle = key("honey_bottle");
        AEKey glassBottle = key("glass_bottle");
        AEKey honeyBlock = key("honey_block");
        AEKey honeycomb = key("honeycomb");
        recipe(honeyTreat, 1, in(honeycomb, 4), inWithRemainder(honeyBottle, 1, glassBottle));
        recipe(honeyBottle, 4, in(honeyBlock, 1), in(glassBottle, 4));
        stock.put(honeycomb, 1000L);
        stock.put(honeyBlock, 1000L);

        // 1 honey bottle in stock + 3 glass bottles -> first treat yields 1 glass bottle -> 4 bottles to run cycle
        stock.put(honeyBottle, 1L);
        stock.put(glassBottle, 3L);
        CraftPlan plan = plan(honeyTreat, 100);
        assertTrue(plan.success());
        assertEquals(Map.of(honeycomb, 400L, honeyBlock, 25L, honeyBottle, 1L, glassBottle, 3L), plan.baseNeeds());
        assertEquals(Map.of(honeyTreat, 100L, honeyBottle, 1L, glassBottle, 3L), plan.deliveries());

        // 4 honey bottles in stock + 0 glass bottles -> 0 glass bottles needed from storage
        stock.put(honeyBottle, 4L);
        stock.put(glassBottle, 0L);
        CraftPlan zeroBottlePlan = plan(honeyTreat, 100);
        assertTrue(zeroBottlePlan.success());
        assertEquals(Map.of(honeycomb, 400L, honeyBlock, 24L, honeyBottle, 4L), zeroBottlePlan.baseNeeds());
        assertEquals(Map.of(honeyTreat, 100L, glassBottle, 4L), zeroBottlePlan.deliveries());

        // Enough honey bottles in stock for the whole order -> glass bottle remainders are still returned
        stock.put(honeyBottle, 10L);
        stock.put(glassBottle, 0L);
        CraftPlan stockOnly = plan(honeyTreat, 10);
        assertTrue(stockOnly.success());
        assertEquals(Map.of(honeycomb, 40L, honeyBottle, 10L), stockOnly.baseNeeds());
        assertEquals(Map.of(honeyTreat, 10L, glassBottle, 10L), stockOnly.deliveries());
    }

    @Test
    void honeyTreatCraftsMissingBottleSeedWhenBottleRecipeExists() {
        AEKey honeyTreat = key("honey_treat");
        AEKey honeyBottle = key("honey_bottle");
        AEKey glassBottle = key("glass_bottle");
        AEKey glass = key("glass");
        AEKey honeyBlock = key("honey_block");
        AEKey honeycomb = key("honeycomb");
        recipe(honeyTreat, 1, in(honeycomb, 4), inWithRemainder(honeyBottle, 1, glassBottle));
        recipe(honeyBottle, 4, in(honeyBlock, 1), in(glassBottle, 4));
        recipe(glassBottle, 3, in(glass, 3));
        stock.put(honeycomb, 1000L);
        stock.put(honeyBlock, 1000L);
        stock.put(glassBottle, 2L);
        stock.put(glass, 100L);

        CraftPlan plan = plan(honeyTreat, 100);

        assertTrue(plan.success());
        assertEquals(1L, n(plan.craftCounts(), glassBottle));
        assertEquals(Map.of(honeycomb, 400L, honeyBlock, 25L, glassBottle, 2L, glass, 3L), plan.baseNeeds());
        assertEquals(Map.of(honeyTreat, 100L, glassBottle, 5L), plan.deliveries());
    }

    @Test
    void partialRecyclingAndNonDivisibleRatioComputeExactPeakDemand() {
        // Partial recycling: 1 treat consumes 2 honey_bottles but only returns 1 glass_bottle
        AEKey treat = key("treat");
        AEKey hb = key("hb");
        AEKey gb = key("gb");
        recipe(treat, 1, in(hb, 1), inWithRemainder(hb, 1, gb));
        recipe(hb, 4, in(gb, 4));

        stock.put(gb, 101L);
        CraftPlan shortPartial = plan(treat, 100);
        assertFalse(shortPartial.success());
        assertEquals(List.of(new CraftPlan.Missing(gb, 102L, 101L)), shortPartial.missing());

        stock.put(gb, 102L);
        CraftPlan okPartial = plan(treat, 100);
        assertTrue(okPartial.success());
        assertEquals(Map.of(gb, 102L), okPartial.baseNeeds());
        assertEquals(Map.of(treat, 100L, gb, 2L), okPartial.deliveries());

        // Non-divisible ratio: hb takes 3 gb -> 3 hb; treat takes 2 hb -> returns 2 gb
        table.clear();
        stock.clear();
        recipe(treat, 1, inWithRemainder(hb, 2, gb));
        recipe(hb, 3, in(gb, 3));

        stock.put(gb, 3L);
        CraftPlan shortRatio = plan(treat, 100);
        assertFalse(shortRatio.success());
        assertEquals(List.of(new CraftPlan.Missing(gb, 4L, 3L)), shortRatio.missing());

        stock.put(gb, 4L);
        CraftPlan okRatio = plan(treat, 100);
        assertTrue(okRatio.success());
        assertEquals(Map.of(gb, 4L), okRatio.baseNeeds());
        assertEquals(Map.of(treat, 100L, hb, 1L, gb, 3L), okRatio.deliveries());
    }

    @Test
    void cyclicProcessingByproductCannotBootstrapFromZeroAndReusesSeed() {
        AEKey honeyTreat = key("honey_treat");
        AEKey honeyBottle = key("honey_bottle");
        AEKey glassBottle = key("glass_bottle");
        AEKey honeyBlock = key("honey_block");
        AEKey honeycomb = key("honeycomb");
        recipeWithByproducts(honeyTreat, 1, List.of(new GenericStack(glassBottle, 1)),
                in(honeycomb, 4), in(honeyBottle, 1));
        recipe(honeyBottle, 4, in(honeyBlock, 1), in(glassBottle, 4));
        stock.put(honeycomb, 1000L);
        stock.put(honeyBlock, 1000L);

        // Cannot bootstrap from 0 glass bottles even though honey_treat outputs glass_bottle as a byproduct
        CraftPlan zeroPlan = plan(honeyTreat, 100);
        assertFalse(zeroPlan.success());
        assertEquals(List.of(new CraftPlan.Missing(glassBottle, 4L, 0L)), zeroPlan.missing());

        stock.put(glassBottle, 4L);
        CraftPlan seedPlan = plan(honeyTreat, 100);
        assertTrue(seedPlan.success());
        assertEquals(Map.of(honeycomb, 400L, honeyBlock, 25L, glassBottle, 4L), seedPlan.baseNeeds());
        assertEquals(Map.of(honeyTreat, 100L, glassBottle, 4L), seedPlan.deliveries());
    }

    @Test
    void selfReturningContainerCatalystIsReusedAcrossMultiTierChain() {
        AEKey inferium = key("inferium");
        AEKey prudentium = key("prudentium");
        AEKey tertium = key("tertium");
        AEKey imperium = key("imperium");
        AEKey crystal = key("master_infusion_crystal");
        recipe(prudentium, 1, in(inferium, 4), inWithRemainder(crystal, 1, crystal));
        recipe(tertium, 1, in(prudentium, 4), inWithRemainder(crystal, 1, crystal));
        recipe(imperium, 1, in(tertium, 4), inWithRemainder(crystal, 1, crystal));
        stock.put(inferium, 100_000L);

        CraftPlan missingCrystal = plan(imperium, 100);
        assertFalse(missingCrystal.success());
        assertEquals(List.of(new CraftPlan.Missing(crystal, 1L, 0L)), missingCrystal.missing());

        stock.put(crystal, 1L);
        CraftPlan ok = plan(imperium, 100);
        assertTrue(ok.success());
        assertEquals(Map.of(inferium, 6400L, crystal, 1L), ok.baseNeeds());
        assertEquals(Map.of(imperium, 100L, crystal, 1L), ok.deliveries());
    }

    @Test
    void coreProviderPushDeliversContainerRemainders() {
        AEKey honeyTreat = key("honey_treat");
        AEKey honeyBottle = key("honey_bottle");
        AEKey glassBottle = key("glass_bottle");
        AEKey honeycomb = key("honeycomb");
        recipe(honeyTreat, 1, in(honeycomb, 4), inWithRemainder(honeyBottle, 1, glassBottle));
        var pattern = table.get(honeyTreat).getFirst().pattern();

        Level level = mock(Level.class);
        MEStorage storage = mock(MEStorage.class);
        IGrid grid = mock(IGrid.class);
        IStorageService storageService = mock(IStorageService.class);
        WheelchairCpuBlockEntity core = mock(WheelchairCpuBlockEntity.class);
        appeng.api.networking.IGridNode node = mock(appeng.api.networking.IGridNode.class);
        appeng.api.networking.IManagedGridNode mainNode = mock(appeng.api.networking.IManagedGridNode.class);
        when(core.getLevel()).thenReturn(level);
        when(core.getMainNode()).thenReturn(mainNode);
        when(mainNode.getNode()).thenReturn(node);
        when(node.getGrid()).thenReturn(grid);
        when(grid.getStorageService()).thenReturn(storageService);
        when(storageService.getInventory()).thenReturn(storage);
        when(storage.insert(any(), anyLong(), any(), any())).thenAnswer(c -> c.getArgument(1));

        var supplied0 = new appeng.api.stacks.KeyCounter();
        supplied0.add(honeycomb, 4);
        var supplied1 = new appeng.api.stacks.KeyCounter();
        supplied1.add(honeyBottle, 1);

        var provider = new com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider(core);
        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), eq(pattern))).thenReturn(RecipeValidator.Check.OK);
            assertTrue(provider.pushPattern(pattern, new appeng.api.stacks.KeyCounter[] {supplied0, supplied1}));
            PendingDeliveries.flush(Long.MAX_VALUE, msg -> { throw new AssertionError(msg); });
            verify(storage).insert(eq(honeyTreat), eq(1L), eq(Actionable.MODULATE), any());
            verify(storage).insert(eq(glassBottle), eq(1L), eq(Actionable.MODULATE), any());
            verifyNoMoreInteractions(storage);
        } finally {
            PendingDeliveries.clear();
        }
    }

    @Test
    void selfRecursiveDuplicationRecipeUsesSeedAndConservesMass() {
        AEKey template = key("netherite_template");
        AEKey diamond = key("diamond");
        AEKey netherrack = key("netherrack");
        recipe(template, 2, in(template, 1), in(diamond, 7), in(netherrack, 1));
        stock.put(diamond, 10_000L);
        stock.put(netherrack, 10_000L);

        // Cannot bootstrap from 0 templates
        CraftPlan zeroSeed = plan(template, 100);
        assertFalse(zeroSeed.success());
        assertEquals(List.of(new CraftPlan.Missing(template, 1L, 0L)), zeroSeed.missing());

        // 1 seed template -> 100 crafts -> delivers 101 templates (100 net new + 1 returned seed)
        stock.put(template, 1L);
        CraftPlan ok = plan(template, 100);
        assertTrue(ok.success());
        assertTrue(ok.hasCycleOrRecursion());
        assertEquals(100L, n(ok.craftCounts(), template));
        assertEquals(Map.of(template, 1L, diamond, 700L, netherrack, 100L), ok.baseNeeds());
        assertEquals(Map.of(template, 101L), ok.deliveries());

        // Non-1:1 self-recursion: 2 seed + 1 quartz -> 5 seed (net +3)
        table.clear();
        stock.clear();
        AEKey seed = key("crystal_seed");
        AEKey quartz = key("quartz");
        recipe(seed, 5, in(seed, 2), in(quartz, 1));
        stock.put(quartz, 100L);
        stock.put(seed, 1L);
        CraftPlan shortSeed = plan(seed, 10);
        assertFalse(shortSeed.success());
        assertEquals(List.of(new CraftPlan.Missing(seed, 2L, 1L)), shortSeed.missing());

        stock.put(seed, 2L);
        CraftPlan okBatch = plan(seed, 10);
        assertTrue(okBatch.success());
        assertEquals(4L, n(okBatch.craftCounts(), seed));
        assertEquals(Map.of(seed, 2L, quartz, 4L), okBatch.baseNeeds());
        assertEquals(Map.of(seed, 14L), okBatch.deliveries());
    }

    @Test
    void selfRecursiveIntermediateAndSeedFallbackWorkCorrectly() {
        // Intermediate self-recursion: target needs 100 template, stock already has 5 template
        AEKey target = key("netherite_gear");
        AEKey template = key("template");
        AEKey diamond = key("diamond");
        recipe(target, 1, in(template, 100));
        recipe(template, 2, in(template, 1), in(diamond, 7));
        stock.put(template, 5L);
        stock.put(diamond, 10_000L);

        CraftPlan midPlan = plan(target, 1);
        assertTrue(midPlan.success());
        assertEquals(95L, n(midPlan.craftCounts(), template));
        assertEquals(Map.of(template, 5L, diamond, 665L), midPlan.baseNeeds());
        assertEquals(Map.of(target, 1L), midPlan.deliveries());

        // Zero stock with fallback non-cyclic seed recipe: 10 gold -> 1 template, then duplicate 99 times
        table.clear();
        stock.clear();
        AEKey gold = key("gold");
        recipe(template, 2, in(template, 1), in(diamond, 7));
        recipe(template, 1, in(gold, 10));
        stock.put(gold, 100L);
        stock.put(diamond, 10_000L);

        CraftPlan bootstrapped = plan(template, 100);
        assertTrue(bootstrapped.success());
        assertEquals(100L, n(bootstrapped.craftCounts(), template));
        assertEquals(Map.of(gold, 10L, diamond, 693L), bootstrapped.baseNeeds());
        assertEquals(Map.of(template, 100L), bootstrapped.deliveries());
    }

    @Test
    void multiStepAmplifyingCyclesSupportAnySeedAndFastForwardHugeOrders() {
        // 2-step cycle: 1 B + 1 Y -> 2 A, 1 A + 1 X -> 1 B
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey x = key("x");
        AEKey y = key("y");
        recipe(a, 2, in(b, 1), in(y, 1));
        recipe(b, 1, in(a, 1), in(x, 1));
        stock.put(x, 10_000_000_000L);
        stock.put(y, 10_000_000_000L);

        // No seed -> fails
        CraftPlan noSeed = plan(a, 100);
        assertFalse(noSeed.success());
        assertFalse(noSeed.missing().isEmpty());

        // Seed with 1 A
        stock.put(a, 1L);
        CraftPlan fromA = plan(a, 100);
        assertTrue(fromA.success());
        assertTrue(fromA.hasCycleOrRecursion());
        assertEquals(100L, n(fromA.craftCounts(), a));
        assertEquals(100L, n(fromA.craftCounts(), b));
        assertEquals(Map.of(a, 1L, x, 100L, y, 100L), fromA.baseNeeds());
        assertEquals(Map.of(a, 101L), fromA.deliveries());

        // Seed with 1 B instead of A
        stock.put(a, 0L);
        stock.put(b, 1L);
        CraftPlan fromB = plan(a, 100);
        assertTrue(fromB.success());
        assertEquals(100L, n(fromB.craftCounts(), a));
        assertEquals(100L, n(fromB.craftCounts(), b));
        assertEquals(Map.of(b, 1L, x, 100L, y, 100L), fromB.baseNeeds());
        assertEquals(Map.of(a, 100L, b, 1L), fromB.deliveries());

        // Huge order (1 billion) fast-forwards in O(1)
        stock.put(a, 1L);
        stock.put(b, 0L);
        CraftPlan billion = plan(a, 1_000_000_000L);
        assertTrue(billion.success());
        assertEquals(1_000_000_000L, n(billion.craftCounts(), a));
        assertEquals(1_000_000_000L, n(billion.craftCounts(), b));
        assertEquals(1_000_000_001L, n(billion.deliveries(), a));

        // Non-1:1 ratio amplifying cycle: 2 B + 1 Y -> 5 A, 3 A + 1 X -> 4 B (gain 20/6 > 1)
        table.clear();
        stock.clear();
        recipe(a, 5, in(b, 2), in(y, 1));
        recipe(b, 4, in(a, 3), in(x, 1));
        stock.put(a, 3L);
        stock.put(x, 100L);
        stock.put(y, 100L);
        CraftPlan ratioPlan = plan(a, 10);
        assertTrue(ratioPlan.success());
        assertEquals(4L, n(ratioPlan.craftCounts(), a));
        assertEquals(2L, n(ratioPlan.craftCounts(), b));
        assertEquals(Map.of(a, 3L, x, 2L, y, 4L), ratioPlan.baseNeeds());
        assertEquals(Map.of(a, 17L), ratioPlan.deliveries());

        // 3-step cycle: C + Z -> 2 A, B + Y -> C, A + X -> B
        table.clear();
        stock.clear();
        AEKey c = key("c");
        AEKey z = key("z");
        recipe(a, 2, in(c, 1), in(z, 1));
        recipe(c, 1, in(b, 1), in(y, 1));
        recipe(b, 1, in(a, 1), in(x, 1));
        stock.put(a, 1L);
        stock.put(x, 1000L);
        stock.put(y, 1000L);
        stock.put(z, 1000L);
        CraftPlan triPlan = plan(a, 50);
        assertTrue(triPlan.success());
        assertEquals(50L, n(triPlan.craftCounts(), a));
        assertEquals(50L, n(triPlan.craftCounts(), b));
        assertEquals(50L, n(triPlan.craftCounts(), c));
        assertEquals(Map.of(a, 51L), triPlan.deliveries());
    }

    @Test
    void certusQuartzDiamondCycleWorksFromAllEntryPointsAndSeedCombinations() {
        // User's exact scenario:
        // 1 Certus + 1000 Water -> 1 Charged
        // 1 Charged -> 1 Dust
        // 16 Dust + 16 Charged + 500 Water -> 64 Certus
        AEKey certus = key("certus_quartz");
        AEKey charged = key("charged_certus_quartz");
        AEKey dust = key("certus_quartz_dust");
        AEKey water = key("water");
        recipe(charged, 1, in(certus, 1), in(water, 1000));
        recipe(dust, 1, in(charged, 1));
        recipe(certus, 64, in(dust, 16), in(charged, 16), in(water, 500));

        // 0 seed: must NOT report cyclic dependency error; must report accurate 32-seed shortage.
        CraftPlanner2.BigStockView noSeedStock = k -> k.equals(water) ? null : BigInteger.ZERO;
        CraftPlan zeroSeed = CraftPlanner2.plan(new GenericStack(charged, 16), 16, noSeedStock,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertFalse(zeroSeed.success());
        assertTrue(zeroSeed.errors().isEmpty(), "Diamond amplifying cycle must not produce cyclic errors");
        assertTrue(zeroSeed.hasCycleOrRecursion());
        assertEquals(List.of(new CraftPlan.Missing(charged, 32L, 0L)), zeroSeed.missing());

        // 31 Certus is 1 short of bootstrapping 16 Dust + 16 Charged
        CraftPlanner2.BigStockView shortSeed = k -> {
            if (k.equals(water)) return null;
            if (k.equals(certus)) return BigInteger.valueOf(31L);
            return BigInteger.ZERO;
        };
        CraftPlan plan31 = CraftPlanner2.plan(new GenericStack(charged, 16), 16, shortSeed,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertFalse(plan31.success());
        assertTrue(plan31.errors().isEmpty());

        // 1000 Dust alone CANNOT bootstrap (Certus still needs 16 Charged!)
        CraftPlanner2.BigStockView dustOnly = k -> {
            if (k.equals(water)) return null;
            if (k.equals(dust)) return BigInteger.valueOf(1000L);
            return BigInteger.ZERO;
        };
        CraftPlan planDustOnly = CraftPlanner2.plan(new GenericStack(charged, 16), 16, dustOnly,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertFalse(planDustOnly.success());
        assertTrue(planDustOnly.errors().isEmpty());

        // Ordering Charged (16 and 1000) from EVERY valid seed combination:
        // (a) 32 Certus, (b) 32 Charged, (c) 16 Dust + 16 Charged, (d) 16 Dust + 16 Certus, (e) 10 Dust + 10 Charged + 12 Certus
        List<Map<AEKey, Long>> validSeeds = List.of(
                Map.of(certus, 32L),
                Map.of(charged, 32L),
                Map.of(dust, 16L, charged, 16L),
                Map.of(dust, 16L, certus, 16L),
                Map.of(dust, 10L, charged, 10L, certus, 12L),
                Map.of(certus, 1000L) // abundant stock must not over-borrow
        );
        for (Map<AEKey, Long> seedMap : validSeeds) {
            CraftPlanner2.BigStockView sv = k -> k.equals(water) ? null : BigInteger.valueOf(seedMap.getOrDefault(k, 0L));
            for (long orderAmt : new long[]{16L, 1000L}) {
                CraftPlan p = CraftPlanner2.plan(new GenericStack(charged, orderAmt), orderAmt, sv,
                        PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
                assertTrue(p.success(), "Order " + orderAmt + " Charged must succeed with seed " + seedMap);
                assertTrue(p.errors().isEmpty());
                assertTrue(p.hasCycleOrRecursion());
                long totalSeedBorrowed = n(p.baseNeeds(), certus) + n(p.baseNeeds(), charged) + n(p.baseNeeds(), dust);
                assertEquals(32L, totalSeedBorrowed, "Exactly 32 total seed should be borrowed for " + seedMap);
                // Conservation of mass: total crystals delivered - total borrowed == net crystals produced (32 * certusCrafts)
                long cCrafts = n(p.craftCounts(), certus);
                long totalOut = n(p.deliveries(), certus) + n(p.deliveries(), charged) + n(p.deliveries(), dust);
                assertEquals(totalSeedBorrowed + 32L * cCrafts, totalOut);
                assertTrue(n(p.deliveries(), charged) >= orderAmt);
            }
        }

        // Order Certus directly and order Dust directly (all 3 entry points!)
        CraftPlanner2.BigStockView certusSeed = k -> {
            if (k.equals(water)) return null;
            if (k.equals(certus)) return BigInteger.valueOf(32L);
            return BigInteger.ZERO;
        };
        CraftPlan orderCertus = CraftPlanner2.plan(new GenericStack(certus, 1000), 1000, certusSeed,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(orderCertus.success());
        assertEquals(32L, n(orderCertus.craftCounts(), certus)); // 32 * 32 = 1024 >= 1000
        assertEquals(32L, n(orderCertus.baseNeeds(), certus));
        assertEquals(1056L, n(orderCertus.deliveries(), certus)); // 1024 net + 32 returned seed

        CraftPlan orderDust = CraftPlanner2.plan(new GenericStack(dust, 100), 100, certusSeed,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(orderDust.success());
        assertTrue(n(orderDust.deliveries(), dust) >= 100L);
        assertEquals(32L, n(orderDust.baseNeeds(), certus));

        // Zero stock with fallback non-cyclic seed recipe: 1 certus_ore -> 4 certus (needs 8 ore = 32 certus)
        AEKey ore = key("certus_ore");
        recipe(certus, 4, in(ore, 1));
        CraftPlanner2.BigStockView oreOnly = k -> {
            if (k.equals(water)) return null;
            if (k.equals(ore)) return BigInteger.valueOf(100L);
            return BigInteger.ZERO;
        };
        CraftPlan seeded = CraftPlanner2.plan(new GenericStack(charged, 1000), 1000, oreOnly,
                PatternIndex.ofCandidates(table), null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(seeded.success());
        assertEquals(8L, n(seeded.baseNeeds(), ore));
    }

    @Test
    void similarComplexAmplifyingCyclesAreRecognizedAndNonAmplifyingAreRejected() {
        // 1. Figure-8 Certus variant (Dust crushed from Certus instead of Charged)
        AEKey certus = key("certus");
        AEKey charged = key("charged");
        AEKey dust = key("dust");
        AEKey water = key("water");
        recipe(charged, 1, in(certus, 1), in(water, 1000));
        recipe(dust, 1, in(certus, 1));
        recipe(certus, 64, in(dust, 16), in(charged, 16), in(water, 500));
        stock.put(certus, 32L);
        stock.put(water, 10_000_000L);

        CraftPlan fig8 = plan(charged, 200);
        assertTrue(fig8.success());
        assertTrue(fig8.hasCycleOrRecursion());
        assertEquals(32L, n(fig8.baseNeeds(), certus));

        // 2. Combined self-loop + multi-step cycle: 1 A + 1 B -> 4 A; 1 A -> 1 B
        table.clear();
        stock.clear();
        AEKey a = key("a");
        AEKey b = key("b");
        recipe(a, 4, in(a, 1), in(b, 1));
        recipe(b, 1, in(a, 1));
        stock.put(a, 2L);

        CraftPlan selfPlusMulti = plan(a, 100);
        assertTrue(selfPlusMulti.success());
        assertEquals(50L, n(selfPlusMulti.craftCounts(), a));
        assertEquals(50L, n(selfPlusMulti.craftCounts(), b));
        assertEquals(Map.of(a, 2L), selfPlusMulti.baseNeeds());
        assertEquals(Map.of(a, 102L), selfPlusMulti.deliveries());

        // 3. Chained dependent SCCs: Fluix cycle depends on Certus diamond cycle + multi-member consumer
        table.clear();
        stock.clear();
        AEKey fluix = key("fluix");
        AEKey fluixDust = key("fluix_dust");
        AEKey processor = key("processor");
        recipe(charged, 1, in(certus, 1), in(water, 1000));
        recipe(dust, 1, in(charged, 1));
        recipe(certus, 64, in(dust, 16), in(charged, 16), in(water, 500));
        recipe(fluix, 2, in(fluixDust, 1), in(charged, 1), in(water, 500));
        recipe(fluixDust, 1, in(fluix, 1));
        recipe(processor, 1, in(fluix, 10), in(charged, 5), in(certus, 5), in(dust, 5));
        stock.put(certus, 32L);
        stock.put(fluix, 1L);
        stock.put(water, 100_000_000L);

        CraftPlan chained = plan(processor, 10);
        assertTrue(chained.success());
        assertEquals(10L, n(chained.craftCounts(), processor));
        // 1 fluix in stock satisfies 1 of 100 needed AND bootstraps the remaining 99 fluix crafts!
        assertEquals(99L, n(chained.craftCounts(), fluix));
        assertEquals(99L, n(chained.craftCounts(), fluixDust));
        assertEquals(32L, n(chained.baseNeeds(), certus));
        assertEquals(1L, n(chained.baseNeeds(), fluix));

        // 4. Pathological barely-amplifying ratio (999 B -> 1000 A, 1000 A -> 1000 B): O(1) affine jump
        table.clear();
        stock.clear();
        recipe(a, 1000, in(b, 999));
        recipe(b, 1000, in(a, 1000));
        stock.put(a, 1000L);

        CraftPlan tight = plan(a, 1);
        assertTrue(tight.success());
        assertEquals(1000L, n(tight.craftCounts(), a));
        assertEquals(999L, n(tight.craftCounts(), b));
        assertEquals(Map.of(a, 1000L), tight.baseNeeds());
        assertEquals(Map.of(a, 2000L), tight.deliveries());

        // 5. Byproduct-assisted cycle: 1 B -> 2 A + 1 C, 1 A + 1 C -> 1 B, 1 A -> 1 C
        table.clear();
        stock.clear();
        AEKey c = key("c");
        recipeWithByproducts(a, 2, List.of(new GenericStack(c, 1)), in(b, 1));
        recipe(b, 1, in(a, 1), in(c, 1));
        recipe(c, 1, in(a, 1));
        stock.put(b, 1L);

        CraftPlan byp = plan(a, 10);
        assertTrue(byp.success());
        assertEquals(10L, n(byp.craftCounts(), a));
        assertEquals(10L, n(byp.craftCounts(), b));
        assertEquals(0L, n(byp.craftCounts(), c));
        assertEquals(Map.of(b, 1L), byp.baseNeeds());
        assertEquals(Map.of(a, 10L, b, 1L), byp.deliveries());

        // 6. Shared multi-output processing cycle: (1 A -> 1 B + 1 C) and (1 B + 1 C -> 2 A)
        table.clear();
        stock.clear();
        IPatternDetails splitPat = mock(IPatternDetails.class);
        IPatternDetails.IInput splitIn = mock(IPatternDetails.IInput.class);
        when(splitIn.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(a, 1)});
        when(splitIn.getMultiplier()).thenReturn(1L);
        when(splitPat.getInputs()).thenReturn(new IPatternDetails.IInput[]{splitIn});
        List<GenericStack> splitOuts = List.of(new GenericStack(b, 1), new GenericStack(c, 1));
        when(splitPat.getOutputs()).thenReturn(splitOuts);
        when(splitPat.getPrimaryOutput()).thenReturn(splitOuts.getFirst());

        IPatternDetails mergePat = mock(IPatternDetails.class);
        IPatternDetails.IInput mInB = mock(IPatternDetails.IInput.class);
        when(mInB.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(b, 1)});
        when(mInB.getMultiplier()).thenReturn(1L);
        IPatternDetails.IInput mInC = mock(IPatternDetails.IInput.class);
        when(mInC.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(c, 1)});
        when(mInC.getMultiplier()).thenReturn(1L);
        when(mergePat.getInputs()).thenReturn(new IPatternDetails.IInput[]{mInB, mInC});
        List<GenericStack> mergeOuts = List.of(new GenericStack(a, 2));
        when(mergePat.getOutputs()).thenReturn(mergeOuts);
        when(mergePat.getPrimaryOutput()).thenReturn(mergeOuts.getFirst());

        PatternIndex sharedIdx = PatternIndex.ofPatterns(List.of(splitPat, mergePat));
        CraftPlan shared = CraftPlanner2.plan(new GenericStack(a, 20), 20,
                k -> k.equals(a) ? 1L : 0L, sharedIdx, null, CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(shared.success());
        assertEquals(BigInteger.valueOf(20L), shared.patternCrafts().get(splitPat));
        assertEquals(BigInteger.valueOf(20L), shared.patternCrafts().get(mergePat));
        assertEquals(Map.of(a, 1L), shared.baseNeeds());
        assertEquals(Map.of(a, 21L), shared.deliveries());

        // 7. Non-amplifying break-even diamond cycle (16 Dust + 16 Charged -> 32 Certus) MUST be rejected!
        table.clear();
        stock.clear();
        recipe(charged, 1, in(certus, 1));
        recipe(dust, 1, in(charged, 1));
        recipe(certus, 32, in(dust, 16), in(charged, 16));
        stock.put(certus, 1000L);

        CraftPlan breakEven = plan(charged, 16);
        assertFalse(breakEven.success());
        assertFalse(breakEven.errors().isEmpty(), "Break-even diamond cycle must be rejected as cyclic dependency");
    }

    @Test
    void plannerHasNoDefaultNodeOrDepthCap() {
        // 1,000-node deep chain (far above previous 512 node limit and 16 depth limit)
        int length = 1000;
        AEKey[] chain = new AEKey[length];
        for (int i = 0; i < length; i++) {
            chain[i] = key("node_" + i);
        }
        for (int i = 0; i < length - 1; i++) {
            recipe(chain[i], 1, in(chain[i + 1], 1));
        }
        stock.put(chain[length - 1], 10L);

        CraftPlan deep = plan(chain[0], 5);
        assertTrue(deep.success());
        assertEquals(5L, n(deep.baseNeeds(), chain[length - 1]));
        assertEquals(Map.of(chain[0], 5L), deep.deliveries());

        // Legacy CraftPlanner also handles depth > 16 cleanly
        int legacyLen = 40;
        Map<AEKey, List<IPatternDetails>> byOut = new HashMap<>();
        for (int i = 0; i < legacyLen - 1; i++) {
            byOut.put(chain[i], List.of(table.get(chain[i]).getFirst().pattern()));
        }
        CraftPlanner.Plan legacyPlan = CraftPlanner.plan(
                chain[0], 2,
                k -> k.equals(chain[legacyLen - 1]) ? 10L : 0L,
                k -> byOut.getOrDefault(k, List.of()),
                (p, item) -> CraftPlanner.Validation.ok()
        );
        assertTrue(legacyPlan.success());
        assertEquals(2L, legacyPlan.baseNeeds().get(chain[legacyLen - 1]));
    }

    @Test
    void meInfiniteCellBridgeExpandsIntMaxCapAndSupportsBeyondLongMaxExtraction() {
        // 1. Expanding Integer.MAX_VALUE cap in AE2 KeyCounter (e.g. ExtendedAE Infinity Cell / AE2 Creative Cell)
        AEKey cobble = key("cobblestone");
        MEStorage storage = mock(MEStorage.class);
        when(storage.extract(eq(cobble), eq(Long.MAX_VALUE), eq(Actionable.SIMULATE), any()))
                .thenReturn(Long.MAX_VALUE);
        var counter = new appeng.api.stacks.KeyCounter();
        counter.add(cobble, Integer.MAX_VALUE);

        MeInfiniteCellBridge.expandInfiniteEntries(storage, IActionSource.empty(), counter);
        assertEquals(Long.MAX_VALUE, counter.get(cobble));

        // 2. End-to-end CraftExecutor with a mounted infinite-supply cell (class name containing Infinity)
        // requiring 4 * Long.MAX_VALUE (> Long.MAX_VALUE!) cobblestone!
        AEKey compressed = key("ultra_compressed_cobble");
        recipe(compressed, 1, in(cobble, Long.MAX_VALUE));

        Level level = mock(Level.class);
        IGrid grid = gridWithRecipes(level, storage);
        var drive = mock(appeng.api.implementations.blockentities.IChestOrDrive.class);
        var fakeInfCell = new FakeInfinitySupplyCell(cobble);
        when(drive.isPowered()).thenReturn(true);
        when(drive.getCellCount()).thenReturn(1);
        when(drive.getOriginalCellInventory(0)).thenReturn(fakeInfCell);
        when(grid.getMachines(appeng.api.implementations.blockentities.IChestOrDrive.class)).thenReturn(Set.of(drive));
        when(storage.insert(eq(compressed), eq(4L), eq(Actionable.MODULATE), any())).thenReturn(4L);

        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            var outcome = CraftExecutor.execute(grid, new GenericStack(compressed, 4), null, 64,
                    PatternIndex.ofCandidates(table));
            assertInstanceOf(SubmitOutcome.Success.class, outcome);
            PendingDeliveries.flush(Long.MAX_VALUE, msg -> { throw new AssertionError(msg); });
            verify(storage).insert(eq(compressed), eq(4L), eq(Actionable.MODULATE), any());
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    @Test
    void ae2BeginCraftingCalculationPlansAndSubmitsRecursiveRecipeViaLunyiBridge() throws Exception {
        AEKey template = key("smithing_template");
        AEKey diamond = key("diamond");
        recipe(template, 2, in(template, 1), in(diamond, 7));

        Level level = mock(Level.class);
        MEStorage storage = mock(MEStorage.class);
        IGrid grid = gridWithRecipes(level, storage);
        var service = new CraftingService(grid, grid.getStorageService(), mock(IEnergyService.class));
        when(grid.getCraftingService()).thenReturn(service);

        var selected = table.get(template).getFirst().pattern();
        var coreProvider = mock(com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider.class);
        when(coreProvider.getAvailablePatterns()).thenReturn(List.of(selected));
        when(grid.getMachines(ICraftingProvider.class)).thenReturn(Set.of(coreProvider));
        service.addGlobalCraftingProvider(coreProvider);

        when(storage.extract(eq(template), anyLong(), eq(Actionable.SIMULATE), any())).thenReturn(1L);
        when(storage.extract(eq(diamond), anyLong(), eq(Actionable.SIMULATE), any())).thenReturn(1000L);
        when(storage.extract(eq(template), eq(1L), eq(Actionable.MODULATE), any())).thenReturn(1L);
        when(storage.extract(eq(diamond), eq(700L), eq(Actionable.MODULATE), any())).thenReturn(700L);
        when(storage.insert(eq(template), eq(101L), eq(Actionable.MODULATE), any())).thenReturn(101L);

        var simRequester = mock(appeng.api.networking.crafting.ICraftingSimulationRequester.class);
        when(simRequester.getActionSource()).thenReturn(IActionSource.empty());

        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(eq(level), any())).thenReturn(RecipeValidator.Check.OK);
            var future = service.beginCraftingCalculation(
                    level, simRequester, template, 100L,
                    appeng.api.networking.crafting.CalculationStrategy.REPORT_MISSING_ITEMS);
            ICraftingPlan aePlan = future.get();
            assertFalse(aePlan.simulation());
            assertEquals(100L, aePlan.patternTimes().get(selected));
            assertEquals(1L, aePlan.usedItems().get(template));
            assertEquals(700L, aePlan.usedItems().get(diamond));

            var submit = service.submitJob(aePlan, null, null, false, IActionSource.empty());
            assertTrue(submit.successful());
            PendingDeliveries.flush(Long.MAX_VALUE, msg -> { throw new AssertionError(msg); });
            verify(storage).extract(eq(template), eq(1L), eq(Actionable.MODULATE), any());
            verify(storage).extract(eq(diamond), eq(700L), eq(Actionable.MODULATE), any());
            verify(storage).insert(eq(template), eq(101L), eq(Actionable.MODULATE), any());
        } finally {
            PendingDeliveries.clear();
            CraftExecutor.clearAll();
        }
    }

    /** Minimal stub mimicking ExtendedAE InfinityCellInventory (reports Integer.MAX_VALUE, extracts any long). */
    private static final class FakeInfinitySupplyCell implements appeng.api.storage.cells.StorageCell {
        private final AEKey key;

        FakeInfinitySupplyCell(AEKey key) {
            this.key = key;
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            return key.equals(what) ? amount : 0L;
        }

        @Override
        public void getAvailableStacks(appeng.api.stacks.KeyCounter out) {
            out.add(key, Integer.MAX_VALUE);
        }

        @Override
        public appeng.api.storage.cells.CellState getStatus() {
            return appeng.api.storage.cells.CellState.NOT_EMPTY;
        }

        @Override
        public double getIdleDrain() {
            return 0.0;
        }

        @Override
        public void persist() {}

        @Override
        public net.minecraft.network.chat.Component getDescription() {
            return net.minecraft.network.chat.Component.empty();
        }
    }
}
