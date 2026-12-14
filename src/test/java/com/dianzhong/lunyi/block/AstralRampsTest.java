package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class AstralRampsTest {
    @Test
    void walkFromGroundToDeckAtEachEntrance() throws Exception {
        var anchor = new BlockPos(-431, 262, 40);
        var floor = anchor.below(9);
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        var player = mock(ServerPlayer.class);
        var cells = new HashMap<BlockPos, BlockState>();
        when(level.getBlockState(any())).thenAnswer(call -> {
            BlockPos p = call.getArgument(0);
            return cells.getOrDefault(p, p.getY() < floor.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        });
        when(level.setBlock(any(), any(), anyInt())).thenAnswer(call -> {
            BlockState state = call.getArgument(1);
            if (state.isAir()) cells.remove(call.getArgument(0));
            else cells.put(call.getArgument(0), state);
            return true;
        });
        when(level.hasChunk(anyInt(), anyInt())).thenReturn(true);
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        when(player.level()).thenReturn(level);
        when(player.maxUpStep()).thenReturn(.6F);
        when(player.onGround()).thenReturn(true);
        var field = Entity.class.getDeclaredField("level");
        field.setAccessible(true);
        field.set(player, level);
        var collide = Entity.class.getDeclaredMethod("collide", Vec3.class);
        collide.setAccessible(true);
        when(player.getMainHandItem()).thenReturn(ItemStack.EMPTY);
        when(level.getChunkForCollisions(anyInt(), anyInt())).thenReturn(level);
        for (var entry : BuilderPlan.globe(Direction.NORTH).blocks()) {
            cells.put(floor.south(17).offset(entry.offset()), entry.state());
        }
        var original = Map.copyOf(cells);
        AstralPartBlock.apply(level, anchor, Direction.NORTH, true);
        var fill = new AstralVolume();
        fill.begin(Direction.NORTH);
        for (int i = 0; i < 60; i++) fill.fillBatch(level, anchor);
        assertTrue(cells.get(floor.above(28)).is(ModBlocks.ASTRAL_COLLISION.get()));
        int steps = 0;
        for (var cell : cells.entrySet()) {
            var pos = cell.getKey();
            var state = cell.getValue();
            var shape = state.getCollisionShape(level, pos);
            if (state.is(ModBlocks.ASTRAL_PART.get()) && pos.getY() < floor.getY()+3
                    && state.getValue(BlockStateProperties.FACING).getAxis().isHorizontal()) {
                steps++;
                assertEquals(RenderShape.INVISIBLE, state.getRenderShape());
                assertEquals(4, shape.toAabbs().size());
            }
        }
        assertEquals(60, steps);
        when(level.getBlockCollisions(eq(player), any())).thenCallRealMethod();
        for (var dir : Direction.Plane.HORIZONTAL) {
            var axis = Vec3.atLowerCornerOf(dir.getNormal());
            var across = Vec3.atLowerCornerOf(dir.getClockWise().getNormal());
            for (int lane = -2; lane <= 2; lane++) {
                var feet = Vec3.atBottomCenterOf(floor).add(axis.scale(18)).add(across.scale(lane));
                var body = new AABB(feet.x-.3, feet.y, feet.z-.3, feet.x+.3, feet.y+1.8, feet.z+.3);
                var walk = axis.scale(-.215).add(0, -.08, 0);
                for (int step = 0; step < 21; step++) {
                    when(player.getBoundingBox()).thenReturn(body);
                    Vec3 moved = (Vec3)collide.invoke(player, walk);
                    assertTrue(moved.y <= .6 && moved.horizontalDistance() > .001, dir + " lane " + lane + " step " + step);
                    body = body.move(moved);
                }
                assertEquals(256, body.minY, 1e-5);
            }
        }
        fill.clear(level, anchor);
        AstralPartBlock.apply(level, anchor, Direction.NORTH, false);
        assertEquals(original, cells);
    }
}
