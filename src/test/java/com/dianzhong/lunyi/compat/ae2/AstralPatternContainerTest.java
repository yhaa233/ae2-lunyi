package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternContainer;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralPatternContainerTest {
    @Test
    void terminalContainerShowsProjectorPatternsAndUploadsDirectlyIntoVault() {
        var projPos = new BlockPos(10, 70, -20);
        var activeState = ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState()
                .setValue(AstralProjectorBlock.ACTIVE, true);
        var inactiveState = ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState()
                .setValue(AstralProjectorBlock.ACTIVE, false);
        var projector = ModBlocks.ASTRAL_PROJECTOR.get().newBlockEntity(projPos, activeState);

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        projector.setLevel(level);

        var container = new AstralPatternContainer(projector);
        assertInstanceOf(PatternContainer.class, container);
        assertTrue(container.isVisibleInTerminal());

        PatternContainerGroup group = container.getTerminalGroup();
        assertEquals(AEItemKey.of(ModBlocks.ASTRAL_PROJECTOR_ITEM.get()), group.icon());
        assertEquals("gui.ae2_lunyi.astral.pattern_vault", group.name().getString());

        // 空样板仓也必须保留 1 个空槽位，否则样板管理终端无法放新样板
        PatternListInventory inv = container.getTerminalPatternInventory();
        assertEquals(1, inv.size());
        assertTrue(inv.getStackInSlot(0).isEmpty());

        // 模拟样板管理终端往空槽位上传样板（insertItem -> setItemDirect -> patternsChanged）
        int versionBefore = projector.getPatternVersion();
        ItemStack first = new ItemStack(Items.PAPER);
        assertTrue(inv.insertItem(0, first, false).isEmpty());
        assertEquals(1, projector.getPatterns().size());
        assertEquals(Items.PAPER, projector.getPatterns().getFirst().getItem());
        assertEquals(versionBefore + 1, projector.getPatternVersion());
        assertEquals(2, inv.size(), "Uploading a pattern must expose a fresh trailing empty slot");
        assertTrue(inv.getStackInSlot(1).isEmpty());

        // 模拟继续追加第二张样板（addItems）
        ItemStack second = new ItemStack(Items.BOOK);
        assertTrue(inv.addItems(second, false).isEmpty());
        assertEquals(2, projector.getPatterns().size());
        assertEquals(Items.BOOK, inv.getStackInSlot(1).getItem());
        assertEquals(versionBefore + 2, projector.getPatternVersion());
        assertEquals(3, inv.size());

        // 重复上传已存在的样板必须被拦截（insertItem 与 addItems 均拒绝且不改变仓内列表）
        assertFalse(inv.isItemValid(2, new ItemStack(Items.PAPER)));
        assertFalse(inv.insertItem(2, new ItemStack(Items.PAPER), false).isEmpty());
        assertFalse(inv.addItems(new ItemStack(Items.BOOK), false).isEmpty());
        assertEquals(2, projector.getPatterns().size());
        assertEquals(versionBefore + 2, projector.getPatternVersion());

        // 堆叠上传 3 张新样板时只收录 1 张，剩余 2 张作为重复拦截退回
        ItemStack stacked = new ItemStack(Items.EMERALD, 3);
        ItemStack remainder = inv.addItems(stacked, false);
        assertEquals(2, remainder.getCount());
        assertEquals(3, projector.getPatterns().size());
        assertEquals(1, projector.getPatterns().get(2).getCount());

        // 未成型或已移除时不再在终端显示
        projector.setBlockState(inactiveState);
        assertFalse(container.isVisibleInTerminal());
        projector.setBlockState(activeState);
        assertTrue(container.isVisibleInTerminal());
        projector.setRemoved();
        assertFalse(container.isVisibleInTerminal());
    }

    @Test
    void astralPatternContainerDoesNotCountAsExternalAeNetwork() {
        var projPos = new BlockPos(0, 64, 0);
        var corePos = new BlockPos(-7, 60, 0);
        var projector = ModBlocks.ASTRAL_PROJECTOR.get().newBlockEntity(
                projPos, ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var core = ModBlocks.HOLOGRAPHIC_CORE.get().newBlockEntity(
                corePos, ModBlocks.HOLOGRAPHIC_CORE.get().defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true));

        var coreNode = mock(IGridNode.class);
        when(coreNode.getOwner()).thenReturn(core.aeNodeBridge());
        var patternNode = mock(IGridNode.class);
        when(patternNode.getOwner()).thenReturn(new AstralPatternContainer(projector));

        var internalOnlyGrid = mock(IGrid.class);
        when(internalOnlyGrid.getNodes()).thenReturn(List.of(coreNode, patternNode));
        assertFalse(HolographicCoreAeNode.hasExternalNetwork(internalOnlyGrid),
                "Internal AstralPatternContainer node must not falsely mark the globe as externally networked");

        var externalCable = mock(IGridNode.class);
        when(externalCable.getOwner()).thenReturn(new Object());
        var connectedGrid = mock(IGrid.class);
        when(connectedGrid.getNodes()).thenReturn(List.of(coreNode, patternNode, externalCable));
        assertTrue(HolographicCoreAeNode.hasExternalNetwork(connectedGrid));
    }

    @Test
    void migratorSkipsProjectorsOwnAstralPatternContainer() throws Exception {
        var projPos = new BlockPos(10, 64, 10);
        var corePos = new BlockPos(3, 60, 10);
        var projector = ModBlocks.ASTRAL_PROJECTOR.get().newBlockEntity(
                projPos, ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var core = ModBlocks.HOLOGRAPHIC_CORE.get().newBlockEntity(
                corePos, ModBlocks.HOLOGRAPHIC_CORE.get().defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true));

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        projector.setLevel(level);
        core.setLevel(level);
        projector.getPatterns().add(new ItemStack(Items.PAPER));

        var selfContainer = new AstralPatternContainer(projector);
        var selfContainerNode = mock(IGridNode.class);
        when(selfContainerNode.getOwner()).thenReturn(selfContainer);

        var externalNode = mock(IGridNode.class);
        when(externalNode.getOwner()).thenReturn(new Object());

        var coreAeNode = (HolographicCoreAeNode) core.aeNodeBridge();
        assertNotNull(coreAeNode);
        var coreGridNode = mock(IGridNode.class);
        var grid = mock(IGrid.class);
        when(coreGridNode.getOwner()).thenReturn(coreAeNode);
        when(coreGridNode.getGrid()).thenReturn(grid);
        when(grid.getNodes()).thenReturn(List.of(coreGridNode, selfContainerNode, externalNode));

        var managed = mock(IManagedGridNode.class);
        when(managed.getNode()).thenReturn(coreGridNode);
        Field mainNodeField = HolographicCoreAeNode.class.getDeclaredField("mainNode");
        mainNodeField.setAccessible(true);
        mainNodeField.set(coreAeNode, managed);

        Ae2Compat.MigrationResult res = AstralPatternMigrator.migrate(level, core, projector);
        assertTrue(res.networkConnected());
        assertEquals(0, res.scannedContainers(), "AstralPatternMigrator must skip its own AstralPatternContainer");
        assertEquals(0, res.migrated());
        assertEquals(0, res.skippedDuplicate());
        assertEquals(0, res.skippedInvalid());
    }

    @Test
    void disconnectAllDestroysBridgePatternContainerNode() throws Exception {
        var projector = ModBlocks.ASTRAL_PROJECTOR.get().newBlockEntity(
                BlockPos.ZERO,
                ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var bridge = new AstralGlobeAeBridge(projector);

        var container = new AstralPatternContainer(projector);
        var managed = mock(IManagedGridNode.class);
        container.setNode(managed);

        Field containerField = AstralGlobeAeBridge.class.getDeclaredField("patternContainer");
        containerField.setAccessible(true);
        containerField.set(bridge, container);
        Field nodeField = AstralGlobeAeBridge.class.getDeclaredField("patternNode");
        nodeField.setAccessible(true);
        nodeField.set(bridge, managed);

        bridge.disconnectAll();

        verify(managed, times(1)).destroy();
        assertNull(bridge.patternContainer());
        assertNull(nodeField.get(bridge));
    }

    @Test
    void patternAccessTermMenuMixinsApplyCleanly() throws Exception {
        Class<?> menuClass = Class.forName("appeng.menu.implementations.PatternAccessTermMenu");
        boolean hasResize = java.util.Arrays.stream(menuClass.getDeclaredMethods())
                .anyMatch(m -> m.getName().contains("resizeTrackers"));
        boolean hasQuickMove = java.util.Arrays.stream(menuClass.getDeclaredMethods())
                .anyMatch(m -> m.getName().contains("quickMoveCraftingToPatternList"));
        assertTrue(hasResize, "PatternAccessMenuMixin must inject resizeTrackers");
        assertTrue(hasQuickMove, "PatternAccessMenuMixin must inject quickMoveCraftingToPatternList");

        Class<?> trackerClass = Class.forName("appeng.menu.implementations.PatternAccessTermMenu$ContainerTracker");
        assertTrue(com.dianzhong.lunyi.mixin.PatternAccessTrackerAccess.class.isAssignableFrom(trackerClass),
                "PatternAccessTrackerAccess must apply to PatternAccessTermMenu$ContainerTracker");
    }

    @Test
    void astralPatternVaultSupportsPinyinSearchAndDuplicateCheck() {
        var projPos = new BlockPos(10, 70, 10);
        var corePos = new BlockPos(3, 66, 10);
        var projector = ModBlocks.ASTRAL_PROJECTOR.get().newBlockEntity(
                projPos, ModBlocks.ASTRAL_PROJECTOR.get().defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var core = ModBlocks.HOLOGRAPHIC_CORE.get().newBlockEntity(
                corePos, ModBlocks.HOLOGRAPHIC_CORE.get().defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED, true));

        var level = mock(Level.class);
        when(level.isClientSide()).thenReturn(false);
        when(level.getBlockEntity(any())).thenReturn(projector);
        projector.setLevel(level);
        core.setLevel(level);
        var coreSpy = spy(core);
        doReturn(projector).when(coreSpy).findProjector();

        ItemStack diamond = new ItemStack(Items.DIAMOND_BLOCK);
        diamond.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("钻石块"));
        ItemStack redstone = new ItemStack(Items.REDSTONE_BLOCK);
        redstone.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("红石块"));
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        iron.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("铁锭"));

        projector.getPatterns().add(diamond);
        projector.getPatterns().add(redstone);
        projector.getPatterns().add(iron);
        projector.patternsChanged();

        var inv = new net.minecraft.world.entity.player.Inventory(mock(net.minecraft.world.entity.player.Player.class));
        var menu = new com.dianzhong.lunyi.block.HolographicCoreMenu(1, inv, coreSpy);

        menu.setSearchQuery("zsk");
        assertEquals(1, menu.filteredPatterns());
        menu.setSearchQuery("zuanshi");
        assertEquals(1, menu.filteredPatterns());
        menu.setSearchQuery("hsk");
        assertEquals(1, menu.filteredPatterns());
        menu.setSearchQuery("k");
        assertEquals(2, menu.filteredPatterns());
        menu.setSearchQuery("td");
        assertEquals(1, menu.filteredPatterns());
        menu.setSearchQuery("");
        assertEquals(3, menu.filteredPatterns());

        // 重复样板检测
        assertTrue(Ae2Compat.containsDuplicatePattern(level, projector.getPatterns(), diamond.copy(), -1));
        assertFalse(Ae2Compat.containsDuplicatePattern(level, projector.getPatterns(), diamond.copy(), 0));
        assertFalse(Ae2Compat.containsDuplicatePattern(level, projector.getPatterns(), new ItemStack(Items.GOLD_INGOT), -1));
    }
}
