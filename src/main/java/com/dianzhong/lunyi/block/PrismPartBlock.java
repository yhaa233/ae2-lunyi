package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Invisible structure materials and collision carriers. Air represents a gap filled by the core. */
public final class PrismPartBlock extends Block {
    // These indices are saved in chunks. Append new materials at the end.
    private static final List<Block> MATERIALS = List.of(
            Blocks.SEA_LANTERN, Blocks.OCHRE_FROGLIGHT, Blocks.PEARLESCENT_FROGLIGHT, Blocks.VERDANT_FROGLIGHT,
            Blocks.GOLD_BLOCK, Blocks.POLISHED_BLACKSTONE, Blocks.QUARTZ_BLOCK, Blocks.POLISHED_DEEPSLATE,
            Blocks.PURPUR_BLOCK, Blocks.AMETHYST_BLOCK, Blocks.BLUE_ICE, Blocks.LIGHT_BLUE_CONCRETE,
            Blocks.PINK_CONCRETE, Blocks.MAGENTA_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.LIGHT_BLUE_STAINED_GLASS,
            Blocks.PINK_STAINED_GLASS, Blocks.WHITE_STAINED_GLASS, Blocks.PURPLE_STAINED_GLASS,
            Blocks.MAGENTA_STAINED_GLASS, Blocks.CYAN_STAINED_GLASS, Blocks.YELLOW_STAINED_GLASS,
            Blocks.BLUE_STAINED_GLASS, Blocks.ORANGE_STAINED_GLASS, Blocks.LIME_STAINED_GLASS, Blocks.AIR);
    private static final IntegerProperty MATERIAL = IntegerProperty.create("material", 0, MATERIALS.size()-1);
    private static final BooleanProperty FLOOR = BooleanProperty.create("floor");
    public static final IntegerProperty PORT = IntegerProperty.create("port", 0, 2);

    public static PrismCoreBlock.Core controller(Level level, BlockPos pos, BlockState state) {
        int port = state.getValue(PORT);
        if (port == 0) return null;
        var anchor = pos.above(16).west(port == 2 ? 3 : 0);
        if (level.isLoaded(anchor) && level.getBlockEntity(anchor) instanceof PrismCoreBlock.Core core
                && core.active()) return core;
        return null;
    }

    public PrismPartBlock() {
        super(Properties.of().dynamicShape().noOcclusion().noTerrainParticles().strength(-1, 6)
                .pushReaction(PushReaction.BLOCK).lightLevel(s -> s.getValue(MATERIAL) < 4 ? 15 : 0)
                .isViewBlocking((s,l,p) -> false).isSuffocating((s,l,p) -> false)
                .isValidSpawn((s,l,p,t) -> false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MATERIAL, FLOOR, PORT);
    }

    static BlockState hide(BlockState state, boolean floor) {
        int index = MATERIALS.indexOf(state.getBlock());
        if (index < 0 || state != state.getBlock().defaultBlockState())
            throw new IllegalArgumentException("Unsupported prism component " + state);
        return ModBlocks.PRISM_PART.get().defaultBlockState().setValue(MATERIAL, index).setValue(FLOOR, floor);
    }

    public static BlockState original(BlockState state) {
        return MATERIALS.get(state.getValue(MATERIAL)).defaultBlockState();
    }

    static BlockState withFloor(BlockState state) {
        return state.setValue(FLOOR, true);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(PORT) == 0 ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PORT) == 0 ? Shapes.empty() : Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!state.getValue(FLOOR)) return Shapes.empty();
        return level instanceof Level world ? PrismCollision.shape(world,pos) : Shapes.block();
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return original(state).getDrops(params);
    }
}
