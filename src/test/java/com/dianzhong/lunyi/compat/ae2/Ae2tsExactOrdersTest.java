package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.google.common.collect.ImmutableSet;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class Ae2tsExactOrdersTest {
    record Count(BigInteger value) {
        public BigInteger toBigInteger(int bound) { return value; }
    }

    record Plan(AEKey output, Count amount, Map<IPatternDetails, Count> tasks, Map<AEKey, Count> used,
                Set<AEKey> infiniteKeys, Map<AEKey, Count> infiniteCompletion,
                Map<AEKey, Count> emitted, boolean simulation) {}

    @AfterEach
    void clear() {
        PendingDeliveries.clear();
        CraftExecutor.clearAll();
    }

    @Test
    void localOrdersKeepAllDigitsOnBothCpus() {
        var grid = mock(IGrid.class);
        var service = mock(CraftingService.class);
        var storage = mock(MEStorage.class);
        var network = mock(IStorageService.class);
        var level = mock(Level.class);
        var drive = mock(IChestOrDrive.class);
        var cell = mock(InfiniteStorageCell.class);
        var source = IActionSource.empty();
        when(grid.getCraftingService()).thenReturn(service);
        when(grid.getStorageService()).thenReturn(network);
        when(network.getInventory()).thenReturn(storage);
        when(grid.getMachines(IChestOrDrive.class)).thenReturn(Set.of(drive));
        when(drive.isPowered()).thenReturn(true);
        when(drive.getCellCount()).thenReturn(1);
        when(drive.getOriginalCellInventory(0)).thenReturn(cell);

        var raw = mock(AEKey.class);
        var output = mock(AEKey.class);
        var input = mock(IPatternDetails.IInput.class);
        var pattern = mock(IPatternDetails.class);
        when(input.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(raw, 1)});
        when(input.getMultiplier()).thenReturn(1L);
        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{input});
        when(pattern.getOutputs()).thenReturn(List.of(new GenericStack(output, 1)));
        when(pattern.getPrimaryOutput()).thenReturn(new GenericStack(output, 1));
        when(service.getProviders(pattern)).thenReturn(List.of(mock(CoreCraftingProvider.class)));
        var amount = BigInteger.TEN.pow(24).add(BigInteger.valueOf(37));
        var count = new Count(amount);
        var plan = new Plan(output, count, Map.of(pattern, count), Map.of(raw, count), Set.of(), Map.of(), Map.of(), false);
        when(storage.extract(raw, Long.MAX_VALUE, Actionable.SIMULATE, source)).thenReturn(Long.MAX_VALUE);
        when(cell.getExactAmount(raw)).thenReturn(amount);
        when(cell.extractBig(raw, amount, false)).thenReturn(amount);
        when(cell.insertBig(output, amount, false)).thenReturn(amount);

        var wheel = mock(WheelchairCpuBlockEntity.class);
        var astral = mock(HolographicCoreAeNode.class);
        var node = mock(IGridNode.class);
        when(node.isActive()).thenReturn(true);
        when(astral.getActionableNode()).thenReturn(node);
        when(astral.isIntegrated()).thenReturn(true);
        when(astral.level()).thenReturn(level);
        when(wheel.getCluster()).thenReturn(mock(CraftingCPUCluster.class));
        when(wheel.getLevel()).thenReturn(level);
        when(grid.getActiveMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(wheel));
        when(grid.getActiveMachines(HolographicCoreAeNode.class)).thenReturn(Set.of(astral));
        var cpus = ImmutableSet.<ICraftingCPU>of(WheelchairCpu.pool(grid).available(), AstralCpu.pool(grid).available());
        when(service.getCpus()).thenReturn(cpus);
        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(level, pattern)).thenReturn(RecipeValidator.Check.OK);
            for (var cpu : cpus) {
                assertTrue(Ae2tsExactOrders.submit(cpu, grid, plan, source, null,
                        child -> fail("Local plan should run as one exact batch")).successful());
                assertEquals(Long.MAX_VALUE, cpu.getAvailableStorage());
                assertEquals(Integer.MAX_VALUE, cpu.getCoProcessors());
            }
            PendingDeliveries.flush(100, message -> fail(message));
            verify(cell, times(2)).extractBig(raw, amount, false);
            verify(cell, times(2)).insertBig(output, amount, false);
            assertTrue(WheelchairCpu.pool(grid).jobs().isEmpty());
            assertTrue(AstralCpu.pool(grid).jobs().isEmpty());
        }
    }

    @Test
    void furnaceWithNetworkSupply() throws Exception {
        furnaceBatch(new BigInteger("9000000000000000000"), false, false);
    }

    @Test
    void furnaceWithSubstitutionAndBigOutput() throws Exception {
        furnaceBatch(new BigInteger("10000000000000000001"), true, false);
    }

    @Test
    void shortLastChunkRollsBackAndNeverDelivers() throws Exception {
        furnaceBatch(new BigInteger("9000000000000000000"), false, true);
    }

    private void furnaceBatch(BigInteger amount, boolean substitute, boolean shortStock) throws Exception {
        var raw = AEItemKey.of(Items.COBBLESTONE);
        var output = AEItemKey.of(Items.FURNACE);
        var grid = mock(IGrid.class);
        var service = mock(CraftingService.class);
        var level = mock(Level.class);
        var source = IActionSource.empty();
        var storage = mock(MEStorage.class);
        var network = mock(IStorageService.class);
        when(grid.getCraftingService()).thenReturn(service);
        when(grid.getStorageService()).thenReturn(network);
        when(network.getInventory()).thenReturn(storage);
        var drive = mock(IChestOrDrive.class);
        var cell = mock(InfiniteStorageCell.class);
        when(grid.getMachines(IChestOrDrive.class)).thenReturn(Set.of(drive));
        when(drive.isPowered()).thenReturn(true);
        when(drive.getCellCount()).thenReturn(1);
        when(drive.getOriginalCellInventory(0)).thenReturn(cell);
        when(cell.getExactAmount(raw)).thenReturn(BigInteger.ZERO);
        when(cell.insertBig(output, amount, false)).thenReturn(amount);
        var input = mock(IPatternDetails.IInput.class);
        var stone = new GenericStack(raw, 1);
        when(input.getPossibleInputs()).thenReturn(substitute
                ? new GenericStack[]{new GenericStack(AEItemKey.of(Items.BLACKSTONE), 1), stone}
                : new GenericStack[]{stone});
        when(input.isValid(any(), eq(level))).thenReturn(true);
        when(input.getMultiplier()).thenReturn(8L);
        var pattern = mock(IPatternDetails.class);
        var definition = AEItemKey.of(Items.PAPER);
        when(pattern.getDefinition()).thenReturn(definition);
        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{input});
        when(pattern.getOutputs()).thenReturn(List.of(new GenericStack(output, 1)));
        when(pattern.getPrimaryOutput()).thenReturn(new GenericStack(output, 1));
        when(service.getProviders(pattern)).thenReturn(List.of(mock(AstralCraftingProvider.class)));
        var need = amount.multiply(BigInteger.valueOf(8));
        var initial = shortStock ? need.subtract(BigInteger.ONE) : need;
        var balance = new java.util.concurrent.atomic.AtomicReference<>(initial);
        when(cell.extractBig(raw, need, false)).thenReturn(BigInteger.ZERO);
        when(cell.insertBig(raw, initial, false)).thenReturn(BigInteger.ZERO);
        when(storage.insert(eq(raw), anyLong(), eq(Actionable.MODULATE), eq(source))).thenAnswer(call -> {
            var refund = call.getArgument(1, Long.class);
            balance.updateAndGet(value -> value.add(BigInteger.valueOf(refund)));
            return refund;
        });
        when(storage.extract(raw, Long.MAX_VALUE, Actionable.SIMULATE, source)).thenReturn(Long.MAX_VALUE);
        when(storage.extract(eq(raw), anyLong(), eq(Actionable.MODULATE), eq(source))).thenAnswer(call -> {
            var take = balance.get().min(BigInteger.valueOf(call.getArgument(1, Long.class)));
            balance.set(balance.get().subtract(take));
            return take.longValueExact();
        });
        when(storage.insert(eq(output), anyLong(), eq(Actionable.MODULATE), any()))
                .thenAnswer(call -> call.getArgument(1));
        var order = furnaceOrder(level, raw, output, pattern, amount, need);
        try (var validation = mockStatic(RecipeValidator.class)) {
            validation.when(() -> RecipeValidator.check(level, pattern)).thenReturn(RecipeValidator.Check.OK);
            var result = order.tryLocal(grid, level, source, true);
            assertNotNull(result, "Furnace order fell through to single-craft dispatch");
            if (shortStock) {
                assertFalse(result.successful());
                assertEquals(initial, balance.get());
                assertTrue(AstralCpu.pool(grid).jobs().isEmpty());
                PendingDeliveries.flush(5, message -> fail(message));
                verify(storage, never()).insert(eq(output), anyLong(), any(), any());
                verify(cell, never()).insertBig(eq(output), any(), anyBoolean());
                return;
            }
            assertTrue(result.successful());
            assertEquals(BigInteger.ZERO, balance.get());
            int transfers = need.subtract(BigInteger.ONE).divide(BigInteger.valueOf(Long.MAX_VALUE)).intValueExact() + 1;
            verify(storage, times(transfers)).extract(eq(raw), anyLong(), eq(Actionable.MODULATE), eq(source));
            assertEquals(1, AstralCpu.pool(grid).jobs().size());
            PendingDeliveries.flush(5, message -> fail(message));
            assertTrue(AstralCpu.pool(grid).jobs().isEmpty());
            if (amount.bitLength() > 63) verify(cell).insertBig(output, amount, false);
            else verify(storage).insert(eq(output), eq(amount.longValueExact()), eq(Actionable.MODULATE), any());
        }
    }

    // Run with AE2TS_TEST_JAR to use the installed mod's planner without loading its client or mixins.
    private Ae2tsExactOrders.Order furnaceOrder(Level level, AEKey raw, AEKey output, IPatternDetails pattern,
                                                BigInteger amount, BigInteger need) throws Exception {
        var jar = System.getenv("AE2TS_TEST_JAR");
        if (jar == null) {
            var max = BigInteger.valueOf(Long.MAX_VALUE);
            var plan = new Plan(output, new Count(amount), Map.of(pattern, new Count(amount)),
                    Map.of(raw, new Count(max)), Set.of(raw), Map.of(raw, new Count(need.subtract(max))), Map.of(), false);
            return Ae2tsExactOrders.Order.read(plan, output, plan.tasks());
        }
        var base = "org.ae2ts.ae2ts.crafting.amount.";
        try (var loader = new URLClassLoader(new URL[]{Path.of(jar).toUri().toURL()}, getClass().getClassLoader())) {
            System.out.println("Using installed AE2TS planner from " + jar);
            var planner = loader.loadClass(base + "ExactCraftingPlanner");
            var source = loader.loadClass(base + "ExactCraftingPlanner$Source");
            var count = loader.loadClass(base + "ExactCount");
            var data = Proxy.newProxyInstance(loader, new Class<?>[]{source}, (proxy, method, args) ->
                    switch (method.getName()) {
                        case "patterns" -> output.equals(args[0]) ? List.of(pattern) : List.of();
                        case "available" -> raw.equals(args[0]) ? Long.MAX_VALUE : 0L;
                        case "canEmit" -> false;
                        case "level" -> level;
                        default -> InvocationHandler.invokeDefault(proxy, method, args);
                    });
            var engine = planner.getConstructor(source, boolean.class).newInstance(data, true);
            var exact = planner.getMethod("plan", AEKey.class, count).invoke(engine, output,
                    count.getMethod("of", BigInteger.class).invoke(null, amount));
            assertEquals(false, exact.getClass().getMethod("simulation").invoke(exact));
            var order = Ae2tsExactOrders.Order.read(exact, output,
                    (Map<?, ?>) exact.getClass().getMethod("tasks").invoke(exact));
            assertEquals(Map.of(pattern, amount), order.tasks());
            assertTrue(order.infinite().contains(raw));
            assertEquals(need, order.used().get(raw));
            return order;
        }
    }

    @Test
    void rejectedExactSubmissionLeavesNoChild() {
        var host = mock(SplitCraftingJobs.Host.class);
        when(host.pos()).thenReturn(BlockPos.ZERO);
        var jobs = new SplitCraftingJobs(host);
        var result = jobs.submitExact(child -> {
            assertInstanceOf(CraftingCPUCluster.class, child);
            assertEquals(Long.MAX_VALUE, child.getAvailableStorage());
            assertEquals(Integer.MAX_VALUE, child.getCoProcessors());
            return CraftingSubmitResult.INCOMPLETE_PLAN;
        });
        assertSame(CraftingSubmitResult.INCOMPLETE_PLAN, result);
        jobs.forEach(child -> fail("Rejected child retained"));
    }
}
