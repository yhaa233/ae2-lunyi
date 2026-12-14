package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

class PrismAscentTest {
    @Test
    void oldFormedMachineGainsPlatformsAndHousingAndCleansUpAfterReload() {
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        var state = ModBlocks.PRISM_CORE.get().defaultBlockState().setValue(PrismCoreBlock.PHASE, PrismCoreBlock.ACTIVE)
                .setValue(PrismCoreBlock.FACING,Direction.EAST);
        var anchor = new BlockPos(-23,82,41);
        var origin = anchor.west(48).below(16);
        var world = new HashMap<BlockPos,BlockState>();
        var plain = new HashMap<BlockPos,BlockState>();
        for (var b : BuilderPlan.prism(Direction.EAST).blocks()) {
            var p = origin.offset(b.offset());
            if (p.equals(anchor)) continue;
            plain.put(p,b.state());
            world.put(p,PrismPartBlock.hide(b.state(),p.getY() == anchor.getY() && p.distSqr(anchor) <= 100));
        }
        var block = ModBlocks.PRISM_CORE.get();
        var core = block.newBlockEntity(anchor,state);
        when(level.hasChunk(anyInt(),anyInt())).thenReturn(true);
        when(level.getGameTime()).thenReturn(Math.floorMod(-anchor.asLong(),40L));
        when(level.getBlockState(any())).thenAnswer(c -> world.getOrDefault(c.getArgument(0),Blocks.AIR.defaultBlockState()));
        when(level.setBlock(any(),any(),anyInt())).thenAnswer(c -> {
            BlockPos p = c.getArgument(0);
            BlockState s = c.getArgument(1);
            if (s.isAir()) world.remove(p); else world.put(p.immutable(),s);
            return true;
        });
        var occupied = anchor.offset(30,-8,30);
        var inside = anchor.offset(12,-4,0);
        var player = mock(ServerPlayer.class,withSettings().stubOnly());
        when(player.getBoundingBox()).thenReturn(new AABB(occupied));
        var secondPlayer = mock(ServerPlayer.class,withSettings().stubOnly());
        when(secondPlayer.getBoundingBox()).thenReturn(new AABB(inside));
        when(level.players()).thenReturn(List.of(player,secondPlayer));
        var chest = occupied.east();
        var water = occupied.west();
        world.put(chest,Blocks.CHEST.defaultBlockState());
        world.put(water,Blocks.WATER.defaultBlockState());
        for (int t = 0; t < 16; t++) core.tick(level,state);
        assertFalse(world.containsKey(occupied));
        assertTrue(world.getOrDefault(inside,Blocks.AIR.defaultBlockState()).getCollisionShape(level,inside).isEmpty());
        var exit = anchor.offset(17,-6,0);
        assertTrue(world.getOrDefault(exit,Blocks.AIR.defaultBlockState()).getCollisionShape(level,exit).isEmpty());
        when(level.players()).thenReturn(List.of());
        when(level.getGameTime()).thenReturn(Math.floorMod(1-anchor.asLong(),40L));
        for (int t = 0; t < 14; t++) core.tick(level,state);
        assertSame(Blocks.CHEST.defaultBlockState(),world.get(chest));
        assertSame(Blocks.WATER.defaultBlockState(),world.get(water));
        for (int y=-7; y<0; y++) {
            for (int i=0; i<16; i++) {
                double a = i*Math.PI/8;
                var rib = anchor.offset((int)Math.round(17*Math.sin(a)),y,(int)Math.round(17*Math.cos(a)));
                var part = world.get(rib);
                assertSame(Shapes.block(),part.getCollisionShape(level,rib));
                assertTrue(part.getShape(level,rib).isEmpty());
            }
            for (int x=-12; x<=12; x++) {
                var p = anchor.offset(x,y,0);
                assertSame(Shapes.block(),world.get(p).getCollisionShape(level,p));
            }
        }
        for (int dy : new int[]{-8,0,100}) {
            double radius = dy == -8 ? 55 : dy == 0 ? 18 : 58.5;
            for (int x = -59; x <= 59; x++) {
                for (int z = -59; z <= 59; z++) {
                    var p = anchor.offset(x,dy,z);
                    if (p.equals(anchor) || p.equals(chest) || p.equals(water)) continue;
                    var s = world.getOrDefault(p,Blocks.AIR.defaultBlockState());
                    var shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE,p);
                    if (Math.hypot(x,z) > radius) {
                        assertTrue(shape.isEmpty());
                    } else {
                        assertSame(Shapes.block(),shape);
                        assertEquals(RenderShape.INVISIBLE,s.getRenderShape());
                        assertTrue(s.getShape(EmptyBlockGetter.INSTANCE,p).isEmpty());
                        assertFalse(s.isSuffocating(EmptyBlockGetter.INSTANCE,p));
                    }
                }
            }
        }
        var tag = new CompoundTag();
        core.saveAdditional(tag, RegistryAccess.EMPTY);
        var reloaded = block.newBlockEntity(anchor,state);
        reloaded.loadAdditional(tag,RegistryAccess.EMPTY);
        when(level.getBlockEntity(anchor)).thenReturn(reloaded);
        world.put(occupied,Blocks.DIAMOND_BLOCK.defaultBlockState());
        block.onRemove(state,level,anchor,Blocks.AIR.defaultBlockState(),false);
        plain.put(chest,Blocks.CHEST.defaultBlockState());
        plain.put(water,Blocks.WATER.defaultBlockState());
        plain.put(occupied,Blocks.DIAMOND_BLOCK.defaultBlockState());
        assertEquals(plain,world);
    }

    @Test
    void actualBlockCollisionFollowsTheModelEvenAtLaunchSpeed() {
        var level = mock(ServerLevel.class);
        var cores = new CopyOnWriteArraySet<PrismCoreBlock.Core>();
        when(level.getData(ModBlocks.PRISM_CORES.get())).thenReturn(cores);
        when(level.hasData(ModBlocks.PRISM_CORES.get())).thenReturn(true);
        var anchor = new BlockPos(-39,42,173);
        var block = ModBlocks.PRISM_CORE.get();
        var state = block.defaultBlockState().setValue(PrismCoreBlock.PHASE,PrismCoreBlock.ACTIVE);
        var core = block.newBlockEntity(anchor,state);
        core.setLevel(level);
        core.onLoad();
        var part = PrismPartBlock.hide(Blocks.AIR.defaultBlockState(),true);
        var tip = anchor.offset(0,-8,50);
        var diagonal = anchor.offset(-35,-8,35);
        assertSame(Shapes.block(),part.getCollisionShape(level,tip));
        assertTrue(part.getCollisionShape(level,diagonal).isEmpty());
        when(level.getGameTime()).thenReturn(150L);
        assertSame(Shapes.block(),part.getCollisionShape(level,anchor.offset(-19,-8,46)));
        assertTrue(part.getCollisionShape(level,anchor.offset(19,-8,46)).isEmpty());
        when(level.getGameTime()).thenReturn(300L);
        assertTrue(part.getCollisionShape(level,tip).isEmpty());
        assertSame(Shapes.block(),part.getCollisionShape(level,diagonal));
        assertTrue(part.getCollisionShape(level,anchor.offset(16,0,3)).isEmpty());
        assertSame(Shapes.block(),part.getCollisionShape(level,anchor.offset(17,0,0)));
        assertSame(Shapes.block(),part.getCollisionShape(level,anchor.south(5)));
        assertSame(Shapes.block(),part.getCollisionShape(level,anchor.above(100).south(12)));
        for (var facing : Direction.Plane.HORIZONTAL) {
            core.setBlockState(state.setValue(PrismCoreBlock.FACING,facing));
            var tag = new CompoundTag();
            tag.putLong("prismIgnition",500L);
            core.loadAdditional(tag,RegistryAccess.EMPTY);
            for (int t=0; t<=PrismJump.REST; t+=7) {
                when(level.getGameTime()).thenReturn(500L+t);
                double a = Math.toRadians(180-facing.toYRot())-(500+t)*Math.PI/1200-PrismJump.spin(t);
                int x=(int)Math.round(47*Math.sin(a)), z=(int)Math.round(47*Math.cos(a));
                assertFalse(part.getCollisionShape(level,anchor.offset(x,-8,z)).isEmpty());
                assertSame(Shapes.block(),part.getCollisionShape(level,anchor.offset(x,100,z)));
            }
        }
        verify(level,never()).setBlock(any(),any(),anyInt());
        core.onChunkUnloaded();
        assertTrue(cores.isEmpty());
    }

    @Test
    void dedicatedBuilderOwnsAllRotationsAndNoWorldgenEntryRemains() {
        assertNull(getClass().getResource("/data/ae2_lunyi/worldgen/structure/prism_ascent.json"));
        assertNull(getClass().getResource("/data/ae2_lunyi/worldgen/template_pool/prism_ascent.json"));
        assertNull(GoldenScepterItem.findStructure(mock(ServerLevel.class), "ae2_lunyi:prism_ascent"));
        assertFalse(ModItems.MULTIBLOCK_BUILDER.get().isPrism());
        var builder = ModItems.PRISM_BUILDER.get();
        assertTrue(builder.isPrism());
        for (var dir : Direction.Plane.HORIZONTAL) {
            var plan = builder.plan(dir);
            assertNotNull(plan);
            assertEquals(37439, plan.blocks().size());
            assertEquals(37439, plan.blocks().stream().map(b -> b.offset()).distinct().count());
            var core = plan.blocks().stream().filter(b -> b.state().hasBlockEntity()).toList();
            assertEquals(1,core.size());
            assertTrue(core.getFirst().state().is(ModBlocks.PRISM_CORE.get()));
            assertEquals(dir,core.getFirst().state().getValue(PrismCoreBlock.FACING));
            assertEquals(BlockPos.ZERO.relative(dir,48).above(16),core.getFirst().offset());
            assertTrue(plan.blocks().stream().anyMatch(b -> b.offset().equals(BlockPos.ZERO)));
        }
    }

    @Test
    void formationResumesAfterLoadingAndOnlyRestoresUnchangedMaterials() {
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        var plan = BuilderPlan.prism(Direction.WEST);
        var anchor = new BlockPos(-48,16,0);
        var states = new HashMap<BlockPos, BlockState>();
        for (var b : plan.blocks()) states.put(b.offset(), b.state());
        var initial = new HashMap<>(states);
        when(level.getGameTime()).thenReturn(Math.floorMod(-anchor.asLong(),40L));
        when(level.getBlockState(any())).thenAnswer(call -> states.getOrDefault(call.getArgument(0), Blocks.AIR.defaultBlockState()));
        when(level.setBlock(any(),any(),anyInt())).thenAnswer(call -> {
            BlockPos pos = call.getArgument(0);
            states.put(pos.immutable(),call.getArgument(1));
            return true;
        });
        var block = ModBlocks.PRISM_CORE.get();
        var core = block.newBlockEntity(anchor,states.get(anchor));
        core.tick(level,states.get(anchor));
        assertEquals(initial, states);
        when(level.hasChunk(anyInt(),anyInt())).thenReturn(true);
        core.tick(level,states.get(anchor));
        core.tick(level,states.get(anchor));
        assertEquals(PrismCoreBlock.FORMING,states.get(anchor).getValue(PrismCoreBlock.PHASE));
        assertTrue(states.values().stream().anyMatch(s -> s.is(ModBlocks.PRISM_PART.get())));
        block.onRemove(states.get(anchor),level,anchor,Blocks.AIR.defaultBlockState(),false);
        states.put(anchor,initial.get(anchor));
        assertEquals(initial,states);
        for (int i = 0; i < 40; i++) {
            if (i == 8) core = block.newBlockEntity(anchor,states.get(anchor));
            core.tick(level,states.get(anchor));
            if (states.get(anchor).getValue(PrismCoreBlock.PHASE) == PrismCoreBlock.ACTIVE) break;
        }
        assertEquals(PrismCoreBlock.ACTIVE,states.get(anchor).getValue(PrismCoreBlock.PHASE));
        assertEquals(37438,states.values().stream().filter(s -> s.is(ModBlocks.PRISM_PART.get())).count());
        var broken = plan.blocks().getLast().offset();
        states.put(broken,Blocks.DIRT.defaultBlockState());
        for (int i = 0; i < 35; i++) core.tick(level,states.get(anchor));
        initial.put(broken,Blocks.DIRT.defaultBlockState());
        assertEquals(initial,states);
        // A hand-placed controller in the wrong direction recognizes an existing build.
        states.put(broken,plan.blocks().getLast().state());
        states.put(anchor,block.defaultBlockState());
        core.tick(level,states.get(anchor));
        assertEquals(Direction.WEST,states.get(anchor).getValue(PrismCoreBlock.FACING));
        assertEquals(PrismCoreBlock.FORMING,states.get(anchor).getValue(PrismCoreBlock.PHASE));
    }
}
