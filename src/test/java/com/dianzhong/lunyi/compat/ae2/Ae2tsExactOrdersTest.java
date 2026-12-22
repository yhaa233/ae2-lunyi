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
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.google.common.collect.ImmutableSet;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class Ae2tsExactOrdersTest {
    record Count(BigInteger value) {
        public BigInteger toBigInteger(int bound) { return value; }
    }

    record Plan(AEKey output, Count amount, Map<IPatternDetails, Count> tasks, Map<AEKey, Count> used,
                Set<AEKey> infiniteKeys, Map<AEKey, Count> emitted, boolean simulation) {}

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
        var plan = new Plan(output, count, Map.of(pattern, count), Map.of(raw, count), Set.of(), Map.of(), false);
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
