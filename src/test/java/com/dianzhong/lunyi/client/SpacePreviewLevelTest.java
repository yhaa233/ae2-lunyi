package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.network.SpacePreviewPayload;
import java.util.Arrays;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

class SpacePreviewLevelTest {
    @Test
    void earlyPagesCanBeReadAndLaterPagesFillSectionBoundaries() {
        var view = new SpacePreviewLevel(mock(BlockAndTintGetter.class));
        var p = new BlockPos(15, 0, 0);
        var state = Blocks.STONE.defaultBlockState();
        var first = view.append(new ScepterPreviewPayload(5, false, List.of(new GhostBlock(p, state))));
        assertEquals(1, first.size());
        assertTrue(view.getBlockState(p.east()).isAir());
        assertTrue(Block.shouldRenderFace(state, view, p, Direction.EAST, p.east()));
        var cells = view.cells(BlockPos.ZERO);
        assertEquals(1, cells.occupied.cardinality());
        var next = view.append(new ScepterPreviewPayload(5, true,
                List.of(new GhostBlock(p.east(), state), new GhostBlock(p.above(), state))));
        assertEquals(2, next.size());
        assertEquals(2, cells.occupied.cardinality());
        assertEquals(16, view.bounds.maxX());
        assertFalse(Block.shouldRenderFace(state, view, p, Direction.EAST, p.east()));
        assertSame(state, view.rotated(net.minecraft.world.level.block.Rotation.CLOCKWISE_90)
                .getBlockState(new BlockPos(0, 0, 16)));
    }

    @Test
    void sparseStructureAcrossNegativeSectionBoundaryRetainsFacingAndBottomCorner() {
        var view = new SpacePreviewLevel(mock(BlockAndTintGetter.class));
        var p = new BlockPos(33, 4, 81);
        var state = Blocks.OAK_STAIRS.defaultBlockState();
        view.append(new com.dianzhong.lunyi.network.ScepterPreviewPayload(42, true, java.util.List.of(
                new com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock(p, state),
                new com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock(BlockPos.ZERO, Blocks.STONE.defaultBlockState()))));
        for (var rotation : net.minecraft.world.level.block.Rotation.values()) {
            var spun = view.rotated(rotation);
            assertSame(state.rotate(rotation), spun.getBlockState(p.rotate(rotation)));
            assertTrue(spun.bounds.isInside(p.rotate(rotation)));
            assertTrue(spun.getBlockState(BlockPos.ZERO).is(Blocks.STONE));
            assertTrue(spun.getBlockState(p.rotate(rotation).below()).isAir());
        }
    }


    @Test
    void neighboursAcrossSlicesAndTintUseTheCorrectCoordinates() {
        var destination = mock(BlockAndTintGetter.class);
        var first = new BlockState[SpacePreviewPayload.SLICE_SIZE];
        Arrays.fill(first, Blocks.STONE.defaultBlockState());
        first[first.length - 1] = Blocks.GRASS_BLOCK.defaultBlockState();
        var second = new BlockState[64 * 64];
        Arrays.fill(second, Blocks.GLASS.defaultBlockState());
        var lower = new SpacePreviewPayload(1, 64, 17, 64, 0, first);
        var upper = new SpacePreviewPayload(1, 64, 17, 64, first.length, second);
        var view = new SpacePreviewLevel(destination, lower);
        assertFalse(view.append(upper));
        assertTrue(view.append(lower));
        assertFalse(view.complete());
        assertTrue(view.append(upper));
        assertTrue(view.complete());

        var grass = new BlockPos(63, 15, 63);
        var origin = new BlockPos(-342, 253, 296);
        view.beginSection(origin);
        assertTrue(view.getBlockState(grass).is(Blocks.GRASS_BLOCK));
        assertTrue(view.getBlockState(grass.above()).is(Blocks.GLASS));
        assertTrue(view.getBlockState(grass.east()).isAir());
        assertTrue(Block.shouldRenderFace(view.getBlockState(grass), view, grass, Direction.UP, grass.above()));
        assertFalse(Block.shouldRenderFace(view.getBlockState(grass), view, grass, Direction.DOWN, grass.below()));

        ColorResolver resolver = (biome, x, z) -> 0;
        when(destination.getBlockTint(origin.offset(grass), resolver)).thenReturn(0x80BD47);
        assertEquals(0x80BD47, view.getBlockTint(grass, resolver));
        assertTrue(view.usedTint());
        view.beginSection(origin.north());
        when(destination.getBlockTint(origin.north().offset(grass), resolver)).thenReturn(0x52AB28);
        assertEquals(0x52AB28, view.getBlockTint(grass, resolver));
    }
}
