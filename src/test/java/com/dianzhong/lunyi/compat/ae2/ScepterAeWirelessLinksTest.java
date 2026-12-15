package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.blockentity.networking.ControllerBlockEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ScepterAeWirelessLinksTest {

    @AfterEach
    void cleanup() {
        ScepterAeWirelessLinks.clearAll();
    }

    @Test
    void wirelessDataRoundTripsAndRejectsSelfLinks() {
        ScepterAeWirelessData data = new ScepterAeWirelessData();
        GlobalPos ap = GlobalPos.of(Level.OVERWORLD, new BlockPos(10, 64, 20));
        GlobalPos t1 = GlobalPos.of(Level.NETHER, new BlockPos(-50, 80, 120));
        GlobalPos t2 = GlobalPos.of(Level.END, new BlockPos(0, 70, 0));

        assertFalse(data.putLink(ap, ap));
        assertTrue(data.putLink(t1, ap));
        assertTrue(data.putLink(t2, ap));
        assertEquals(2, data.size());

        HolderLookup.Provider registries = mock(HolderLookup.Provider.class);
        CompoundTag saved = data.save(new CompoundTag(), registries);
        ScepterAeWirelessData loaded = ScepterAeWirelessData.load(saved, registries);

        assertEquals(2, loaded.size());
        assertEquals(ap, loaded.getAccessPoint(t1));
        assertEquals(ap, loaded.getAccessPoint(t2));

        assertEquals(ap, loaded.removeLink(t1));
        assertNull(loaded.getAccessPoint(t1));
        assertEquals(1, loaded.size());
    }

    @Test
    void channelFreeNodeTrackingAddsAndCleansUpOnDestroy() {
        IGridNode node = mock(IGridNode.class);
        assertFalse(ScepterAeWirelessLinks.isChannelFree(node));

        ScepterAeWirelessLinks.markChannelFree(node);
        assertTrue(ScepterAeWirelessLinks.isChannelFree(node));

        ScepterAeWirelessLinks.onNodeDestroyed(node);
        assertFalse(ScepterAeWirelessLinks.isChannelFree(node));
    }

    @Test
    void controllerConflictDetectionProtectsSeparateControllers() {
        IGrid apGrid = mock(IGrid.class);
        IGrid otherGrid = mock(IGrid.class);
        IGridNode apNode = mock(IGridNode.class);
        IGridNode normalTarget = mock(IGridNode.class);
        IGridNode controllerTarget = mock(IGridNode.class);
        ControllerBlockEntity controllerBe = mock(ControllerBlockEntity.class);

        when(apNode.getGrid()).thenReturn(apGrid);
        when(normalTarget.getGrid()).thenReturn(otherGrid);
        when(normalTarget.getOwner()).thenReturn(new Object());
        when(controllerTarget.getOwner()).thenReturn(controllerBe);

        when(apGrid.getMachineNodes(ControllerBlockEntity.class)).thenReturn(List.of(controllerTarget));
        when(otherGrid.getMachineNodes(ControllerBlockEntity.class)).thenReturn(List.of());

        assertFalse(ScepterAeWirelessLinks.hasControllerConflict(apNode, normalTarget));
        assertTrue(ScepterAeWirelessLinks.hasControllerConflict(apNode, controllerTarget));

        when(otherGrid.getMachineNodes(ControllerBlockEntity.class)).thenReturn(List.of(controllerTarget));
        assertTrue(ScepterAeWirelessLinks.hasControllerConflict(apNode, normalTarget));
    }

    @Test
    void manualConnectRejectsNonAeBlocksAndSelfLinksAndOfflineAccessPoints() {
        MinecraftServer server = mock(MinecraftServer.class);
        ServerLevel level = mock(ServerLevel.class);
        ServerPlayer player = mock(ServerPlayer.class);
        when(level.dimension()).thenReturn(Level.OVERWORLD);
        when(level.getServer()).thenReturn(server);

        BlockPos apPos = new BlockPos(0, 64, 0);
        BlockPos dirtPos = new BlockPos(5, 64, 5);
        BlockPos aeMachinePos = new BlockPos(8, 64, 8);
        GlobalPos apGlobal = GlobalPos.of(Level.OVERWORLD, apPos);

        // 指向无线访问点自身
        assertEquals(Ae2Compat.ManualConnectResult.SELF_LINK,
                ScepterAeWirelessLinks.manualConnect(player, level, apPos, null, apGlobal));

        // 指向普通非 AE 方块（例如泥土）-> 明确返回 NOT_AE_BLOCK
        when(level.isLoaded(dirtPos)).thenReturn(true);
        when(level.getBlockEntity(dirtPos)).thenReturn(null);
        assertEquals(Ae2Compat.ManualConnectResult.NOT_AE_BLOCK,
                ScepterAeWirelessLinks.manualConnect(player, level, dirtPos, null, apGlobal));

        // 指向支持 AE 的方块但无线访问点所在区块未加载 -> LINK_OFFLINE
        BlockEntity aeBe = mock(BlockEntity.class, withSettings().extraInterfaces(IInWorldGridNodeHost.class));
        IGridNode targetNode = mock(IGridNode.class);
        when(((IInWorldGridNodeHost) aeBe).getGridNode(null)).thenReturn(targetNode);
        when(level.isLoaded(aeMachinePos)).thenReturn(true);
        when(level.getBlockEntity(aeMachinePos)).thenReturn(aeBe);
        when(server.getLevel(Level.OVERWORLD)).thenReturn(level);
        when(level.isLoaded(apPos)).thenReturn(false);

        assertEquals(Ae2Compat.ManualConnectResult.LINK_OFFLINE,
                ScepterAeWirelessLinks.manualConnect(player, level, aeMachinePos, null, apGlobal));
    }

    @Test
    void jadeScepterLinkedDetectionTracksManagedBlocksAndParts() {
        IGridNode blockNode = mock(IGridNode.class);
        BlockEntity be = mock(BlockEntity.class, withSettings().extraInterfaces(IInWorldGridNodeHost.class));
        when(((IInWorldGridNodeHost) be).getGridNode(null)).thenReturn(blockNode);

        appeng.api.parts.IPart part = mock(appeng.api.parts.IPart.class);
        IGridNode partNode = mock(IGridNode.class);
        when(part.getGridNode()).thenReturn(partNode);

        assertFalse(ScepterAeWirelessLinks.isBlockEntityScepterLinked(be));
        assertFalse(ScepterAeWirelessLinks.isPartScepterLinked(part));

        ScepterAeWirelessLinks.markChannelFree(blockNode);
        ScepterAeWirelessLinks.markChannelFree(partNode);
        assertTrue(ScepterAeWirelessLinks.isBlockEntityScepterLinked(be));
        assertTrue(ScepterAeWirelessLinks.isPartScepterLinked(part));

        var badgeLine = ScepterAeWirelessLinks.appendScepterLinkedBadge(
                net.minecraft.network.chat.Component.literal("设备在线"));
        assertTrue(badgeLine.getString().contains("设备在线"));
        assertEquals(2, badgeLine.getSiblings().size());

        ScepterAeWirelessLinks.onNodeDestroyed(blockNode);
        ScepterAeWirelessLinks.onNodeDestroyed(partNode);
        assertFalse(ScepterAeWirelessLinks.isBlockEntityScepterLinked(be));
        assertFalse(ScepterAeWirelessLinks.isPartScepterLinked(part));
    }
}
