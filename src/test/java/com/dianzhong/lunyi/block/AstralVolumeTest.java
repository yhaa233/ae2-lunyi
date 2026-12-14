package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class AstralVolumeTest {
    @Test
    void invisibleCellsBlockMovementButNotCoreSelectionOrLight() {
        var level = EmptyBlockGetter.INSTANCE;
        var pos = BlockPos.ZERO;
        var block = ModBlocks.ASTRAL_COLLISION.get();
        for (int mask = 1; mask <= 255; mask++) {
            var state = block.forMask(mask);
            assertEquals(RenderShape.INVISIBLE, state.getRenderShape());
            assertTrue(state.getShape(level, pos).isEmpty());
            assertFalse(state.hasBlockEntity());
            assertFalse(state.isSuffocating(level, pos));
            assertEquals(0, state.getLightBlock(level, pos));
            var shape = state.getCollisionShape(level, pos);
            assertFalse(shape.isEmpty());
            double volume = shape.toAabbs().stream().mapToDouble(a -> a.getXsize()*a.getYsize()*a.getZsize()).sum();
            assertEquals(Integer.bitCount(mask) / 8.0, volume);
        }
    }

    @Test
    void protectsOccupiedSpacesAndOnlyClearsOwnedCellsAfterSave() {
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        var floor = new BlockPos(-70, 64, 30);
        var anchor = floor.above(9);
        var world = new HashMap<BlockPos, BlockState>();
        var filler = ModBlocks.ASTRAL_COLLISION.get();
        for (var cell : BuilderPlan.globe(Direction.EAST).blocks()) {
            world.put(floor.west(17).offset(cell.offset()), cell.state());
        }
        var missing = floor.offset(0, 5, 8);
        assertNotNull(world.remove(missing));
        var center = floor.above(28);
        world.put(center.north(), Blocks.WATER.defaultBlockState());
        world.put(center.east(), Blocks.CHEST.defaultBlockState());
        world.put(center.south(), filler.defaultBlockState());
        var before = Map.copyOf(world);
        when(level.hasChunk(anyInt(), anyInt())).thenReturn(true);
        when(level.getBlockState(any())).thenAnswer(c -> world.getOrDefault(c.getArgument(0), Blocks.AIR.defaultBlockState()));
        when(level.setBlock(any(), any(), anyInt())).thenAnswer(c -> {
            BlockState state = c.getArgument(1);
            if (state.isAir()) world.remove(c.getArgument(0));
            else world.put(c.getArgument(0), state);
            return true;
        });
        var player = mock(ServerPlayer.class);
        when(player.getBoundingBox()).thenReturn(new AABB(center));
        when(level.players()).thenReturn(List.of(player));
        var volume = new AstralVolume();
        volume.begin(Direction.EAST);
        for (int tick = 0; tick < 60; tick++) volume.fillBatch(level, anchor);
        assertFalse(world.containsKey(center));
        assertFalse(world.containsKey(missing));
        assertTrue(world.get(floor.offset(12, 6, 10)).is(filler));
        assertTrue(world.get(floor.offset(-10, 15, -10)).is(filler));
        assertTrue(world.get(floor.offset(6, 6, 6)).is(filler));
        assertTrue(world.get(floor.offset(8, 8, 0)).is(filler));
        assertTrue(world.get(floor.offset(15, 2, 4)).is(filler));
        assertFalse(world.containsKey(floor.offset(0, 3, 11)));
        when(level.players()).thenReturn(List.of());
        for (int tick = 0; tick < 60; tick++) volume.fillBatch(level, anchor);
        assertTrue(world.get(center).is(filler));
        assertTrue(world.get(center.west(12)).is(filler));
        assertFalse(world.containsKey(center.west(13)));
        assertFalse(world.containsKey(center.above(13)));
        assertTrue(world.size()-before.size() > 8000);
        before.forEach((pos, state) -> assertSame(state, world.get(pos)));
        var tag = new CompoundTag();
        volume.save(tag);
        var reloaded = new AstralVolume();
        reloaded.load(tag);
        world.put(center, Blocks.DIAMOND_BLOCK.defaultBlockState());
        reloaded.clear(level, anchor);
        assertSame(Blocks.DIAMOND_BLOCK.defaultBlockState(), world.remove(center));
        assertEquals(before, world);
    }
}
