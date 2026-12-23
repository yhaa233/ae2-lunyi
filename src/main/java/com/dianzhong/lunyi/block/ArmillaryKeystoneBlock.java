package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.jetbrains.annotations.Nullable;

/**
 * 曜轮浑仪主控基石（纯展示多方块核心，不提供任何 AE2 网格、合成核心或容器功能）。
 * <p>
 * 位于 49×59×49 中心对称结构的正中央 (0, 4, 0)。结构搭建完整后自动成型：
 * 隐藏静态建筑方块并启用高精 3D 旋转星环、悬浮晶核、中心光柱与星轨几何冠动画渲染。
 */
public final class ArmillaryKeystoneBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public static final int FRONT_OFFSET = 24;
    public static final int KEYSTONE_Y = 4;

    public ArmillaryKeystoneBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(ACTIVE) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide() && !next.is(this) && state.getValue(ACTIVE)) {
            ArmillaryPartBlock.apply(level, pos, state.getValue(FACING), false);
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Keystone(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != ModBlocks.ARMILLARY_KEYSTONE_BE.get()) return null;
        return (w, pos, current, be) -> ((Keystone) be).tick(w, pos, current);
    }

    public static BlockPos originFor(BlockPos keystonePos, Direction facing) {
        return keystonePos.relative(facing.getOpposite(), FRONT_OFFSET).below(KEYSTONE_Y);
    }

    /** 立即校验并尝试成型（供一键搭建器完成后瞬间激活，免去等待 20 tick）。 */
    public static boolean tryFormNow(Level level, BlockPos keystonePos) {
        if (level.isClientSide()) return false;
        BlockState state = level.getBlockState(keystonePos);
        if (!(state.getBlock() instanceof ArmillaryKeystoneBlock)) return false;
        Direction facing = state.getValue(FACING);
        BuilderPlan plan = BuilderPlan.armillary(facing);
        if (plan == null) return false;
        BlockPos origin = originFor(keystonePos, facing);
        if (!Keystone.footprintLoaded(level, keystonePos)) return false;
        boolean formed = plan.matches(level, origin);
        if (formed != state.getValue(ACTIVE)) {
            ArmillaryPartBlock.apply(level, keystonePos, facing, formed);
            level.setBlock(keystonePos, state.setValue(ACTIVE, formed), Block.UPDATE_CLIENTS);
        }
        return formed;
    }

    public static final class Keystone extends BlockEntity {
        public Keystone(BlockPos pos, BlockState state) {
            super(ModBlocks.ARMILLARY_KEYSTONE_BE.get(), pos, state);
        }

        void tick(Level level, BlockPos pos, BlockState state) {
            if (Math.floorMod(level.getGameTime() + pos.asLong(), 20L) != 0L) return;
            tryFormNow(level, pos);
        }

        private static boolean footprintLoaded(Level level, BlockPos center) {
            int minCx = (center.getX() - FRONT_OFFSET) >> 4;
            int maxCx = (center.getX() + FRONT_OFFSET) >> 4;
            int minCz = (center.getZ() - FRONT_OFFSET) >> 4;
            int maxCz = (center.getZ() + FRONT_OFFSET) >> 4;
            var source = level.getChunkSource();
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    if (source.getChunkNow(cx, cz) == null) return false;
                }
            }
            return true;
        }
    }
}
