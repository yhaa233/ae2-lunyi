package com.dianzhong.lunyi.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collision only. Empty selection lets clicks pass through to the real blocks and AE2 ports. */
public final class AstralCollisionBlock extends Block {
    private static final IntegerProperty MASK = IntegerProperty.create("mask", 1, 255);
    private static final VoxelShape[] SHAPES = new VoxelShape[256];

    static {
        SHAPES[0] = Shapes.empty();
        for (int mask = 1; mask <= 255; mask++) {
            int i = Integer.numberOfTrailingZeros(mask);
            int x = (i & 1)*8, y = ((i >> 1) & 1)*8, z = (i >> 2)*8;
            SHAPES[mask] = Shapes.or(SHAPES[mask & (mask-1)], box(x,y,z,x+8,y+8,z+8));
        }
        SHAPES[255] = Shapes.block();
    }

    public AstralCollisionBlock() {
        super(Properties.of().noOcclusion().noLootTable().noTerrainParticles().strength(-1, 3600000)
                .pushReaction(PushReaction.BLOCK).isViewBlocking((s,l,p) -> false)
                .isSuffocating((s,l,p) -> false).isValidSpawn((s,l,p,t) -> false));
        registerDefaultState(defaultBlockState().setValue(MASK, 255));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MASK);
    }

    BlockState forMask(int mask) {
        return defaultBlockState().setValue(MASK, mask);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(MASK)];
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }
}
