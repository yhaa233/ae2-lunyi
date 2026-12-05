package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import java.util.ArrayList;
import java.util.Map;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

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
    }

    @Test
    void splitJobsHoldIndependentCapacityUntilTheirOwnDeliveryCompletes() {
        IGrid grid = mock(IGrid.class);
        var pool = WheelchairCpu.pool(grid);
        AEKey key = mock(AEKey.class);
        var large = pool.reserve(new GenericStack(key, 3), Long.MAX_VALUE - 2);
        var small = pool.reserve(new GenericStack(key, 1), 2);
        assertEquals(0, pool.available().getAvailableStorage());
        assertNull(pool.reserve(new GenericStack(key, 1), 1));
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
        assertEquals(2, pool.available().getAvailableStorage());
        var replacement = pool.reserve(new GenericStack(key, 1), 2);
        large.cancelJob();
        assertTrue(replacement.isBusy());
        assertFalse(large.isBusy());
        PendingDeliveries.flush(10, warnings::add);
        verify(storage).insert(eq(key), eq(2L), eq(Actionable.MODULATE), any());
        assertEquals(Long.MAX_VALUE - 2, pool.available().getAvailableStorage());
        replacement.cancelJob();
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        assertTrue(warnings.isEmpty());
    }
}
