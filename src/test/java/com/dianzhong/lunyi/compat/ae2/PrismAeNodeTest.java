package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.PowerUnit;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEItemKey;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrismAeNodeTest {
    @Test void bothBuildersBindAndUseThePlayersPoweredWirelessGrid() {
        var server=mock(MinecraftServer.class);
        var world=mock(ServerLevel.class);
        var player=mock(ServerPlayer.class);
        var pos=new BlockPos(23,71,-90);
        var host=mock(BlockEntity.class,withSettings().extraInterfaces(IWirelessAccessPoint.class));
        var point=(IWirelessAccessPoint)host;
        when(player.serverLevel()).thenReturn(world);
        when(world.getServer()).thenReturn(server);
        when(world.dimension()).thenReturn(Level.OVERWORLD);
        when(server.getLevel(Level.OVERWORLD)).thenReturn(world);
        when(world.isLoaded(pos)).thenReturn(true);
        when(world.getBlockEntity(pos)).thenReturn(host);
        var link=GlobalPos.of(Level.OVERWORLD,pos);
        for (var tool : java.util.List.of(ModItems.PRISM_BUILDER,ModItems.MULTIBLOCK_BUILDER)) {
            var stack=tool.get().getDefaultInstance();
            assertTrue(Ae2ScepterLink.tryBindBlock(world,pos,stack));
            assertEquals(link,GoldenScepterItem.getAeLinkPos(stack));
        }
        var grid=mock(IGrid.class,RETURNS_DEEP_STUBS);
        when(point.getGrid()).thenReturn(grid);
        when(point.isActive()).thenReturn(true);
        assertNull(Ae2ScepterLink.builderStock(player,link));
        when(grid.getEnergyService().isNetworkPowered()).thenReturn(true);
        var store=grid.getStorageService().getInventory();
        var key=AEItemKey.of(Items.GOLD_BLOCK);
        when(store.extract(eq(key),eq(5285L),eq(Actionable.SIMULATE),any())).thenReturn(5285L);
        when(store.extract(eq(key),eq(5285L),eq(Actionable.MODULATE),any())).thenReturn(42L);
        var stock=Ae2ScepterLink.builderStock(player,link);
        assertNotNull(stock);
        assertEquals(5285,stock.take(Items.GOLD_BLOCK,5285,true));
        assertEquals(42,stock.take(Items.GOLD_BLOCK,5285,false));
        when(point.isActive()).thenReturn(false);
        assertEquals(0,stock.take(Items.GOLD_BLOCK,5285,false));
    }

    @Test void wirelessOnlyReadsALoadedActiveAccessPoint() {
        var server = mock(MinecraftServer.class);
        var remote = mock(ServerLevel.class);
        var link = GlobalPos.of(Level.END,new BlockPos(10,32,44));
        var host = mock(BlockEntity.class,withSettings().extraInterfaces(IWirelessAccessPoint.class));
        var point = (IWirelessAccessPoint)host;
        when(server.getLevel(Level.END)).thenReturn(remote);
        assertNull(PrismAeNode.accessPoint(server,link));
        verify(remote,never()).getBlockEntity(any());
        when(remote.isLoaded(link.pos())).thenReturn(true);
        when(remote.getBlockEntity(link.pos())).thenReturn(host);
        assertNull(PrismAeNode.accessPoint(server,link));
        when(point.isActive()).thenReturn(true);
        assertSame(point,PrismAeNode.accessPoint(server,link));
    }

    @Test void aeGridCreditsOnlyActualExtractionAtConfiguredRatio() {
        var grid = mock(IGrid.class);
        var energy = mock(IEnergyService.class);
        when(grid.getEnergyService()).thenReturn(energy);
        double cost = PowerUnit.FE.convertTo(PowerUnit.AE,123456);
        when(energy.extractAEPower(cost,Actionable.MODULATE,PowerMultiplier.ONE)).thenReturn(cost/4,cost);
        assertEquals(30864,PrismAeNode.draw(grid,123456),1e-6);
        assertEquals(123456,PrismAeNode.draw(grid,123456),1e-6);
    }
}
