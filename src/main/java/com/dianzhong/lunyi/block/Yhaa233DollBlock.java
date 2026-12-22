package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * 作者玩偶（yhaa233）方块：默认放置后持续旋转，右键可开关旋转并平滑停在当前朝向。
 */
public final class Yhaa233DollBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty SPINNING = BooleanProperty.create("spinning");
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    private static final VoxelShape SHAPE = Block.box(3.0D, 0.0D, 3.0D, 13.0D, 12.0D, 13.0D);

    public Yhaa233DollBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SPINNING, true)
                .setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SPINNING, WATERLOGGED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        FluidState fluidState = context.getLevel().getFluidState(context.getClickedPos());
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(SPINNING, true)
                .setValue(WATERLOGGED, fluidState.getType() == Fluids.WATER);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        boolean nextSpinning = !state.getValue(SPINNING);
        if (!level.isClientSide()) {
            level.setBlock(pos, state.setValue(SPINNING, nextSpinning), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof DollBlockEntity doll) {
                doll.setSpinning(nextSpinning, level.getGameTime());
            }
            level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS,
                    0.75F, nextSpinning ? 1.35F : 0.9F);
            player.displayClientMessage(Component.translatable(
                    nextSpinning ? "message.ae2_lunyi.yhaa233_doll.spin_on" : "message.ae2_lunyi.yhaa233_doll.spin_off"),
                    true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DollBlockEntity(pos, state);
    }

    /** 玩偶方块实体：记录平滑旋转相位与暂停时的朝向角度。 */
    public static final class DollBlockEntity extends BlockEntity {
        /** 旋转角速度（度 / tick）：4°/tick = 80°/秒，每 4.5 秒转完一圈。 */
        public static final float DEG_PER_TICK = 4.0F;

        private static final String TAG_BASE_YAW = "BaseYaw";
        private static final String TAG_SPIN_START_TICK = "SpinStartTick";
        private static final String TAG_INITIALIZED = "Initialized";

        private float baseYaw;
        private long spinStartTick;
        private boolean initialized;

        public DollBlockEntity(BlockPos pos, BlockState state) {
            super(ModBlocks.YHAA233_DOLL_BE.get(), pos, state);
        }

        public static float facingToYaw(Direction facing) {
            return switch (facing) {
                case WEST -> 90.0F;
                case SOUTH -> 180.0F;
                case EAST -> 270.0F;
                default -> 0.0F;
            };
        }

        public static float normalizeAngle(float angle) {
            float wrapped = angle % 360.0F;
            return wrapped < 0.0F ? wrapped + 360.0F : wrapped;
        }

        private void ensureInitialized(long gameTime) {
            if (!this.initialized) {
                this.baseYaw = facingToYaw(getBlockState().getValue(FACING));
                this.spinStartTick = gameTime;
                this.initialized = true;
            }
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (this.level != null && !this.initialized) {
                ensureInitialized(this.level.getGameTime());
            }
        }

        public void setSpinning(boolean spinning, long gameTime) {
            ensureInitialized(gameTime);
            if (!spinning) {
                this.baseYaw = normalizeAngle(this.baseYaw + (gameTime - this.spinStartTick) * DEG_PER_TICK);
            } else {
                this.spinStartTick = gameTime;
            }
            setChanged();
            if (this.level != null && !this.level.isClientSide()) {
                this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        public float computeYaw(long gameTime, float partialTick) {
            ensureInitialized(gameTime);
            BlockState state = getBlockState();
            if (!state.hasProperty(SPINNING) || !state.getValue(SPINNING)) {
                return this.baseYaw;
            }
            return normalizeAngle(this.baseYaw + ((gameTime - this.spinStartTick) + partialTick) * DEG_PER_TICK);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putFloat(TAG_BASE_YAW, this.baseYaw);
            tag.putLong(TAG_SPIN_START_TICK, this.spinStartTick);
            tag.putBoolean(TAG_INITIALIZED, this.initialized);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.contains(TAG_BASE_YAW)) {
                this.baseYaw = normalizeAngle(tag.getFloat(TAG_BASE_YAW));
                this.spinStartTick = tag.getLong(TAG_SPIN_START_TICK);
                this.initialized = tag.getBoolean(TAG_INITIALIZED);
            }
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
