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
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.compat.ae2.CraftExecutor;
import com.dianzhong.lunyi.compat.ae2.PendingDeliveries;
import com.dianzhong.lunyi.compat.ae2.SubmitOutcome;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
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
            assertEquals(Long.MAX_VALUE - 128, idle.getAvailableStorage());
            var first = WheelchairCpu.pool(grid).jobs().getFirst();
            assertTrue(service.hasCpu(first));
            assertEquals(CraftingSubmitResult.CPU_BUSY, service.submitJob(plan, null, first, false, source));
            when(plan.bytes()).thenReturn(Long.MAX_VALUE);
            assertEquals(CraftingSubmitResult.CPU_TOO_SMALL, service.submitJob(plan, null, idle, false, source));
            verify(storage, times(2)).extract(eq(raw), eq(1L), eq(Actionable.MODULATE), any());
            PendingDeliveries.flush(Long.MAX_VALUE, message -> { throw new AssertionError(message); });
            assertFalse(service.hasCpu(first));
            assertEquals(Set.of(idle), service.getCpus());
            assertEquals(Long.MAX_VALUE, idle.getAvailableStorage());
            verify(storage, times(2)).insert(eq(plate), eq(1L), eq(Actionable.MODULATE), any());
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
            assertEquals(Long.MAX_VALUE - 64, idle.getAvailableStorage());
            assertEquals(Set.of(component, chemical), cpus.stream().filter(cpu -> cpu.isBusy())
                    .map(cpu -> cpu.getJobStatus().crafting().what()).collect(java.util.stream.Collectors.toSet()));
            var job = cpus.stream().filter(cpu -> cpu.isBusy()).findFirst().orElseThrow();
            job.cancelJob();
            core.splitJobs().prune();
            refresh.invoke(service);
            assertEquals(2, service.getCpus().size());
            assertEquals(Long.MAX_VALUE - 32, idle.getAvailableStorage());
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

        CraftPlan plan = plan(t, 4);

        assertFalse(plan.success());
        assertFalse(plan.errors().isEmpty());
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
}
