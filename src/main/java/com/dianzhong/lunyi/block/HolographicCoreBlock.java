package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

public final class HolographicCoreBlock extends Block implements EntityBlock {
    public static final BooleanProperty INTEGRATED = BooleanProperty.create("integrated");

    public HolographicCoreBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(INTEGRATED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(INTEGRATED);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(INTEGRATED) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide() && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof Core core) {
            core.setOwner(player);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof Core core) {
            openMenu(player, core, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    static void openMenu(Player player, Core core, BlockPos interactionPos) {
        BlockPos corePos = core.getBlockPos();
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new HolographicCoreMenu(id, inv, core, interactionPos),
                Component.translatable("gui.ae2_lunyi.holographic_core.title")),
                buf -> buf.writeBlockPos(corePos));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide() && !next.is(this) && level.getBlockEntity(pos) instanceof Core core) {
            Ae2Compat.breakHolographicCoreSplitJobs(core.aeNodeBridge());
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    public Core newBlockEntity(BlockPos pos, BlockState state) {
        return new Core(pos, state);
    }

    /** 全息矩阵核心方块实体：负责定位渲染器并管理 AE2 网格节点生命周期。 */
    public static final class Core extends BlockEntity {
        private static final int[][] PROJECTOR_OFFSETS = {
                {7, 4, 0}, {-7, 4, 0}, {8, 4, 0}, {-8, 4, 0},
                {0, 4, 7}, {0, 4, -7}, {0, 4, 8}, {0, 4, -8}
        };

        @Nullable
        private final Object aeNodeBridge;

        public Core(BlockPos pos, BlockState state) {
            super(ModBlocks.HOLOGRAPHIC_CORE_BE.get(), pos, state);
            this.aeNodeBridge = Ae2Compat.createHolographicCoreNode(this);
        }

        public boolean isIntegrated() {
            BlockState state = this.getBlockState();
            return state.hasProperty(INTEGRATED) && state.getValue(INTEGRATED);
        }

        @Nullable
        public AstralProjectorBlock.Projector findProjector() {
            if (this.level == null || !isIntegrated()) {
                return null;
            }
            for (int[] off : PROJECTOR_OFFSETS) {
                BlockPos candidate = this.worldPosition.offset(off[0], off[1], off[2]);
                if (this.level.isLoaded(candidate)
                        && this.level.getBlockEntity(candidate) instanceof AstralProjectorBlock.Projector projector) {
                    return projector;
                }
            }
            return null;
        }

        @Nullable
        public Object aeNodeBridge() {
            return this.aeNodeBridge;
        }

        public Ae2Compat.HolographicCoreNetworkSnapshot networkSnapshot() {
            if (!isIntegrated()) {
                return Ae2Compat.HolographicCoreNetworkSnapshot.unformed();
            }
            return Ae2Compat.snapshotHolographicCore(this.aeNodeBridge);
        }

        void setOwner(Player player) {
            Ae2Compat.setHolographicCoreOwner(this.aeNodeBridge, player);
        }

        @Override
        public void setBlockState(BlockState blockState) {
            boolean wasIntegrated = isIntegrated();
            super.setBlockState(blockState);
            boolean nowIntegrated = isIntegrated();
            if (wasIntegrated != nowIntegrated) {
                if (this.level != null) {
                    this.level.invalidateCapabilities(this.worldPosition);
                }
                Ae2Compat.onHolographicCoreIntegratedChanged(this.aeNodeBridge, nowIntegrated);
                if (this.level != null) {
                    this.level.invalidateCapabilities(this.worldPosition);
                    if (!this.level.isClientSide()) {
                        this.level.updateNeighborsAt(this.worldPosition, blockState.getBlock());
                    }
                }
            }
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (this.level != null && !this.level.isClientSide() && isIntegrated()) {
                Ae2Compat.scheduleHolographicCoreNodeInit(this.aeNodeBridge);
            }
        }

        @Override
        public void onChunkUnloaded() {
            super.onChunkUnloaded();
            Ae2Compat.destroyHolographicCoreNode(this.aeNodeBridge);
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            Ae2Compat.destroyHolographicCoreNode(this.aeNodeBridge);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            Ae2Compat.saveHolographicCoreNode(this.aeNodeBridge, tag, registries);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            Ae2Compat.loadHolographicCoreNode(this.aeNodeBridge, tag);
        }
    }
}
