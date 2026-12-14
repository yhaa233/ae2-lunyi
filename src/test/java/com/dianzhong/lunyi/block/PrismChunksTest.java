package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.world.PrismTravel;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.neoforged.neoforge.common.world.chunk.TicketHelper;
import net.neoforged.neoforge.common.world.chunk.TicketSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrismChunksTest {
    private PrismCoreBlock.Core active(BlockPos pos) {
        var block=ModBlocks.PRISM_CORE.get();
        return block.newBlockEntity(pos,block.defaultBlockState().setValue(PrismCoreBlock.PHASE,PrismCoreBlock.ACTIVE));
    }

    @Test void allCoreOffsetsKeepTheReturnPointOnTheWalkableDiskAndInTheSameChunk() {
        for (int x=-16;x<16;x++) for (int z=-16;z<16;z++) {
            var pos=new BlockPos(x,96,z);
            var target=PrismChunks.returnPoint(pos);
            assertEquals(new ChunkPos(pos),new ChunkPos(target));
            assertTrue(PrismPlatforms.walkable(target.below().subtract(pos)));
            assertEquals(25,pos.distSqr(target.below()));
        }
        var world=mock(ServerLevel.class);
        var point=PrismChunks.returnPoint(new BlockPos(-16,77,-1));
        var floor=PrismPartBlock.hide(Blocks.AIR.defaultBlockState(),true);
        var hidden=PrismPartBlock.hide(Blocks.SEA_LANTERN.defaultBlockState(),false);
        when(world.getWorldBorder()).thenReturn(new WorldBorder());
        when(world.getBlockState(any())).thenAnswer(call -> point.below().equals(call.getArgument(0)) ? floor : hidden);
        assertEquals(point,PrismTravel.findLanding(world,point));
    }

    @Test void ticketIsAcquiredOnceAndReleasedOnRemovalButSurvivesShutdown() {
        var world=mock(ServerLevel.class);
        var pos=new BlockPos(-16,77,-1);
        try (var tickets=mockStatic(PrismChunks.class)) {
            var core=active(pos);
            core.setLevel(world);
            core.tick(world,core.getBlockState());
            core.tick(world,core.getBlockState());
            tickets.verify(() -> PrismChunks.force(world,pos,true),times(1));
            core.onChunkUnloaded();
            core.setRemoved();
            tickets.verify(() -> PrismChunks.force(world,pos,false),never());
            var restored=active(pos);
            restored.setLevel(world);
            restored.tick(world,restored.getBlockState());
            restored.setRemoved();
            tickets.verify(() -> PrismChunks.force(world,pos,false),times(1));
        }
    }

    @Test void startupPurgesStaleOwnersWithoutDisturbingOtherCores() {
        var world=mock(ServerLevel.class);
        var helper=mock(TicketHelper.class);
        var p=new BlockPos(0,90,0);
        var set=new TicketSet(LongSets.EMPTY_SET,LongSets.singleton(new ChunkPos(p).toLong()));
        when(helper.getBlockTickets()).thenReturn(Map.of(p,set,p.east(),set,p.west(),set));
        var current=active(p);
        var block=ModBlocks.PRISM_CORE.get();
        var idle=block.newBlockEntity(p.east(),block.defaultBlockState());
        when(world.getBlockEntity(p)).thenReturn(current);
        when(world.getBlockEntity(p.east())).thenReturn(idle);
        PrismChunks.validate(world,helper);
        verify(helper,never()).removeAllTickets(p);
        verify(helper).removeAllTickets(p.east());
        verify(helper).removeAllTickets(p.west());
    }
}
