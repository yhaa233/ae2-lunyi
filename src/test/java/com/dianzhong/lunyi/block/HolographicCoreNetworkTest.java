package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.AECapabilities;
import appeng.api.integrations.igtooltip.TooltipProvider;
import appeng.api.networking.IGrid;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.AECableType;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat.HolographicCoreNetworkSnapshot;
import com.dianzhong.lunyi.compat.ae2.AstralCpu;
import com.dianzhong.lunyi.compat.ae2.HolographicCoreTooltipProvider;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModMenus;
import java.math.BigInteger;
import java.util.OptionalInt;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

class HolographicCoreNetworkTest {
    @Test
    void unformedCoreRefusesAe2ConnectionUntilIntegrated() {
        var pos = new BlockPos(12, 64, -8);
        var unformedState = ModBlocks.HOLOGRAPHIC_CORE.get().defaultBlockState();
        var unformedCore = ModBlocks.HOLOGRAPHIC_CORE.get().newBlockEntity(pos, unformedState);

        assertFalse(unformedCore.isIntegrated());
        assertEquals(HolographicCoreNetworkSnapshot.STATUS_UNFORMED, unformedCore.networkSnapshot().status());
        assertInstanceOf(IInWorldGridNodeHost.class, unformedCore.aeNodeBridge());
        var unformedHost = (IInWorldGridNodeHost) unformedCore.aeNodeBridge();
        for (Direction side : Direction.values()) {
            assertEquals(AECableType.NONE, unformedHost.getCableConnectionType(side), "unformed side " + side);
            assertNull(unformedHost.getGridNode(side));
        }

        var formedState = unformedState.setValue(HolographicCoreBlock.INTEGRATED, true);
        var formedCore = ModBlocks.HOLOGRAPHIC_CORE.get().newBlockEntity(pos, formedState);
        assertTrue(formedCore.isIntegrated());
        var formedHost = (IInWorldGridNodeHost) formedCore.aeNodeBridge();
        for (Direction side : Direction.values()) {
            assertEquals(AECableType.SMART, formedHost.getCableConnectionType(side), "formed side " + side);
        }
        assertNotNull(AECapabilities.IN_WORLD_GRID_NODE_HOST);
        assertEquals(HolographicCoreNetworkSnapshot.STATUS_DISCONNECTED, formedCore.networkSnapshot().status());
    }

    @Test
    void rightClickOpensHolographicCoreMenuOnServer() {
        var block = ModBlocks.HOLOGRAPHIC_CORE.get();
        var pos = new BlockPos(4, 70, 9);
        var state = block.defaultBlockState();
        var core = block.newBlockEntity(pos, state);

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        when(level.getBlockEntity(pos)).thenReturn(core);

        var player = mock(Player.class);
        when(player.openMenu(any(MenuProvider.class), ArgumentMatchers.<Consumer<RegistryFriendlyByteBuf>>any()))
                .thenReturn(OptionalInt.of(1));

        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        InteractionResult result = block.useWithoutItem(state, level, pos, player, hit);

        assertEquals(InteractionResult.CONSUME, result);
        verify(player, times(1)).openMenu(any(MenuProvider.class),
                ArgumentMatchers.<Consumer<RegistryFriendlyByteBuf>>any());
    }

    @Test
    void menuExposesSyncedNetworkTelemetryTabsAndSlotActivation() {
        assertNotNull(ModMenus.HOLOGRAPHIC_CORE.get());
        var pos = new BlockPos(-3, 80, 15);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        int mask = (1 << Direction.NORTH.get3DDataValue()) | (1 << Direction.UP.get3DDataValue());
        data.set(HolographicCoreMenu.DATA_STATUS, HolographicCoreNetworkSnapshot.STATUS_ONLINE);
        data.set(HolographicCoreMenu.DATA_SIDE_MASK, mask);
        data.set(HolographicCoreMenu.DATA_CONNECTIONS, 2);
        data.set(HolographicCoreMenu.DATA_GRID_NODES, 42);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_ENERGY_PERCENT, 87);
        data.set(HolographicCoreMenu.DATA_CPU_COUNT, 3);

        var menu = new HolographicCoreMenu(7, inventory, pos, null, data);

        assertEquals(pos, menu.corePos());
        assertEquals(HolographicCoreNetworkSnapshot.STATUS_ONLINE, menu.aeStatus());
        assertEquals(2, menu.connectionCount());
        assertEquals(42, menu.gridNodeCount());
        assertTrue(menu.isIntegrated());
        assertEquals(87, menu.energyPercent());
        assertEquals(3, menu.cpuCount());
        assertTrue(menu.isSideConnected(Direction.NORTH));
        assertTrue(menu.isSideConnected(Direction.UP));
        assertFalse(menu.isSideConnected(Direction.SOUTH));

        // 总览页所有样板槽与背包槽隐藏
        assertEquals(HolographicCoreMenu.TAB_OVERVIEW, menu.activeTab());
        assertFalse(menu.isPatternVaultActive());
        assertFalse(menu.slots.getFirst().isActive());

        // 切换到样板页后槽位激活
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_PATTERNS));
        assertEquals(HolographicCoreMenu.TAB_PATTERNS, menu.activeTab());
        assertTrue(menu.isPatternVaultActive());
        assertTrue(menu.slots.getFirst().isActive());

        // 切换到研究页后槽位再次隐藏
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertEquals(HolographicCoreMenu.TAB_RESEARCH, menu.activeTab());
        assertFalse(menu.isPatternVaultActive());
        assertFalse(menu.slots.getFirst().isActive());
    }

    @Test
    void astralCpuPoolExceedsLongStorageLimitWithUnlimitedParallelism() {
        var grid = mock(IGrid.class);
        var pool = AstralCpu.pool(grid);
        var target = new GenericStack(AEItemKey.of(Items.DIAMOND), 1000L);

        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        assertEquals(Integer.MAX_VALUE, pool.available().getCoProcessors());

        // 连续预约 5 个 Long.MAX_VALUE 级别的任务，不受 long 总容量上限限制
        var jobs = new java.util.ArrayList<AstralCpu>();
        for (int i = 0; i < 5; i++) {
            AstralCpu job = pool.reserve(target, Long.MAX_VALUE);
            assertNotNull(job);
            assertTrue(job.isBusy());
            assertEquals(Integer.MAX_VALUE, job.getCoProcessors());
            jobs.add(job);
        }
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(5)), pool.activeBytes());
        assertEquals(Long.MAX_VALUE, pool.available().getAvailableStorage());
        for (AstralCpu job : jobs) {
            job.cancelJob();
        }
        assertEquals(BigInteger.ZERO, pool.activeBytes());
    }

    @Test
    void tooltipProviderServiceIsDiscoverableByAe2() {
        boolean found = ServiceLoader.load(TooltipProvider.class, TooltipProvider.class.getClassLoader()).stream()
                .anyMatch(p -> p.type() == HolographicCoreTooltipProvider.class);
        assertTrue(found, "HolographicCoreTooltipProvider must be registered in META-INF/services");
    }

    @Test
    void astralGlobeCorePositionsContainsAllEightWindowCores() {
        var anchor = new BlockPos(100, 70, -40);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var cores = AstralPartBlock.corePositions(anchor, facing);
            assertEquals(8, cores.size(), "facing " + facing);
            for (BlockPos pos : cores) {
                assertEquals(anchor.getY() - 4, pos.getY(), "cores sit at floor + 5");
            }
        }
    }

    @Test
    void clickingWindowAstralPartOpensNearestIntegratedCoreWhileRampPasses() {
        var partBlock = ModBlocks.ASTRAL_PART.get();
        var coreBlock = ModBlocks.HOLOGRAPHIC_CORE.get();
        var windowPos = new BlockPos(10, 65, 10);
        var corePos = new BlockPos(12, 65, 10);
        var integratedCoreState = coreBlock.defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true);
        var core = coreBlock.newBlockEntity(corePos, integratedCoreState);

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        when(level.getBlockState(any())).thenAnswer(call -> {
            BlockPos p = call.getArgument(0);
            return p.equals(corePos) ? integratedCoreState : Blocks.AIR.defaultBlockState();
        });
        when(level.getBlockEntity(corePos)).thenReturn(core);

        var player = mock(Player.class);
        when(player.openMenu(any(MenuProvider.class), ArgumentMatchers.<Consumer<RegistryFriendlyByteBuf>>any()))
                .thenReturn(OptionalInt.of(1));

        var hit = new BlockHitResult(Vec3.atCenterOf(windowPos), Direction.NORTH, windowPos, false);

        var windowState = partBlock.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP);
        assertEquals(InteractionResult.CONSUME, partBlock.useWithoutItem(windowState, level, windowPos, player, hit));
        verify(player, times(1)).openMenu(any(MenuProvider.class),
                ArgumentMatchers.<Consumer<RegistryFriendlyByteBuf>>any());

        var rampState = partBlock.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH);
        assertEquals(InteractionResult.PASS, partBlock.useWithoutItem(rampState, level, windowPos, player, hit));
        verify(player, times(1)).openMenu(any(MenuProvider.class),
                ArgumentMatchers.<Consumer<RegistryFriendlyByteBuf>>any());
    }

    @Test
    void reformingMultiblockRecreatesManagedGridNodeWithoutIllegalStateException() throws Exception {
        var block = ModBlocks.HOLOGRAPHIC_CORE.get();
        var pos = new BlockPos(20, 66, -12);
        var unformed = block.defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, false);
        var formed = block.defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true);
        var core = block.newBlockEntity(pos, unformed);

        var serverLevel = mock(net.minecraft.server.level.ServerLevel.class);
        when(serverLevel.isClientSide()).thenReturn(false);
        core.setLevel(serverLevel);

        Object bridge = core.aeNodeBridge();
        assertNotNull(bridge);
        var mainNodeField = bridge.getClass().getDeclaredField("mainNode");
        mainNodeField.setAccessible(true);
        var nodeInitField = bridge.getClass().getDeclaredField("nodeInitialized");
        nodeInitField.setAccessible(true);

        Object firstManagedNode = mainNodeField.get(bridge);
        assertNotNull(firstManagedNode);

        // 模拟第一次成型后已经初始化并随后解体销毁
        nodeInitField.setBoolean(bridge, true);
        core.setBlockState(formed);
        // 解体：INTEGRATED true -> false
        core.setBlockState(unformed);
        assertFalse(core.isIntegrated());

        // 重新成型：INTEGRATED false -> true；应自动替换旧 ManagedGridNode，不抛 IllegalStateException
        assertDoesNotThrow(() -> core.setBlockState(formed));
        Object recreatedManagedNode = mainNodeField.get(bridge);
        assertNotSame(firstManagedNode, recreatedManagedNode,
                "Re-forming must allocate a fresh IManagedGridNode instead of reusing a destroyed one");
    }

    @Test
    void shiftClickOutOfPatternVaultRemovesFromProjectorWithoutDuplicating() {
        var coreBlock = ModBlocks.HOLOGRAPHIC_CORE.get();
        var projBlock = ModBlocks.ASTRAL_PROJECTOR.get();
        var corePos = new BlockPos(0, 60, 0);
        var projPos = corePos.offset(7, 4, 0);

        var coreState = coreBlock.defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true);
        var projState = projBlock.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true);
        var core = coreBlock.newBlockEntity(corePos, coreState);
        var projector = projBlock.newBlockEntity(projPos, projState);

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockEntity(projPos)).thenReturn(projector);
        when(level.getBlockEntity(corePos)).thenReturn(core);
        core.setLevel(level);
        projector.setLevel(level);

        var pattern = new net.minecraft.world.item.ItemStack(Items.PAPER);
        projector.getPatterns().add(pattern.copy());

        var player = mock(Player.class);
        when(player.level()).thenReturn(level);
        var abilities = new net.minecraft.world.entity.player.Abilities();
        abilities.instabuild = true;
        when(player.getAbilities()).thenReturn(abilities);
        var playerInv = new Inventory(player);

        var menu = new HolographicCoreMenu(1, playerInv, core);
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_PATTERNS));
        assertTrue(menu.isPatternVaultActive());
        assertEquals(1, projector.getPatterns().size());
        assertFalse(menu.slots.getFirst().getItem().isEmpty());

        // 模拟创造模式 Shift+左键（ClickType.QUICK_MOVE）：应只拿出 1 张且从样板仓彻底移除，不能复制刷屏
        menu.clicked(0, 0, net.minecraft.world.inventory.ClickType.QUICK_MOVE, player);

        assertTrue(projector.getPatterns().isEmpty(), "Pattern must be removed from projector backing list");
        assertTrue(menu.slots.getFirst().getItem().isEmpty(), "Vault slot 0 must now be empty");
        int totalInPlayerInv = 0;
        for (int i = 0; i < playerInv.getContainerSize(); i++) {
            var st = playerInv.getItem(i);
            if (st.is(Items.PAPER)) {
                totalInPlayerInv += st.getCount();
            }
        }
        assertEquals(1, totalInPlayerInv, "Exactly 1 pattern should be moved to player inventory without duplication");
    }
}
