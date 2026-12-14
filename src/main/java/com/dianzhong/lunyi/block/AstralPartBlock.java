package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** An assembled block keeps its material for drops, repairs and disassembly. No extra block entities. */
public final class AstralPartBlock extends Block {
    // Persistent palette. Append only. All entries have a single state and no block entity.
    private static final List<String> MATERIALS = List.of("minecraft:deepslate_tiles", "minecraft:polished_blackstone",
            "minecraft:gold_block", "minecraft:orange_concrete", "minecraft:sea_lantern", "minecraft:polished_deepslate",
            "ae2_lunyi:reinforced_casing", "ae2_lunyi:orbital_vent", "ae2_lunyi:orbital_core",
            "minecraft:amethyst_block", "minecraft:purple_stained_glass", "ae2_lunyi:industrial_casing",
            "ae2_lunyi:precision_assembly", "ae2_lunyi:brushed_steel_panel");
    private static final int LANTERN = MATERIALS.indexOf("minecraft:sea_lantern");
    private static final IntegerProperty MATERIAL = IntegerProperty.create("material", 0, MATERIALS.size()-1);
    private static final DirectionProperty FACING = BlockStateProperties.FACING;

    private static final Map<Direction, VoxelShape> SHAPES = new EnumMap<>(Direction.class);
    static {
        for (var direction : Direction.values()) SHAPES.put(direction, shape(direction));
    }

    // Resolve after mod block registration. Validation only needs a lookup by index.
    private static class Palette {
        static final List<BlockState> STATES = MATERIALS.stream()
                .map(id -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState()).toList();
    }

    public AstralPartBlock(Properties properties) {
        super(properties.lightLevel(state -> state.getValue(MATERIAL) == LANTERN ? 15 : 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MATERIAL, FACING);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    private static VoxelShape shape(Direction up) {
        if (up.getAxis().isVertical()) return Shapes.block();
        // A regular cached block shape works with vanilla and replacement collision engines.
        VoxelShape stairs = Shapes.empty();
        for (int i = 0; i < 4; i++) {
            int x = 8 + (4*i-6)*up.getStepX();
            int z = 8 + (4*i-6)*up.getStepZ();
            int dx = up.getStepX() == 0 ? 8 : 2;
            int dz = up.getStepZ() == 0 ? 8 : 2;
            stairs = Shapes.or(stairs, box(x-dx, 0, z-dz, x+dx, 4*i+4, z+dz));
        }
        return stairs;
    }

    public static BlockState original(BlockState state) {
        if (state.getBlock() instanceof AstralPartBlock) {
            return Palette.STATES.get(state.getValue(MATERIAL));
        }
        if (state.getBlock() instanceof HolographicCoreBlock) return state.setValue(HolographicCoreBlock.INTEGRATED, false);
        return state;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return original(state).getDrops(params);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return new ItemStack(original(state).getBlock());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        // 仅四个窗口与中心腔体的结构件（FACING == UP）支持打开全息矩阵核心界面，入口台阶不触发
        if (state.getValue(FACING) != Direction.UP) {
            return InteractionResult.PASS;
        }
        var corePos = findNearestIntegratedCore(level, pos);
        if (corePos == null) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide() && level.getBlockEntity(corePos) instanceof HolographicCoreBlock.Core core) {
            HolographicCoreBlock.openMenu(player, core, pos);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Nullable
    static BlockPos findNearestIntegratedCore(Level level, BlockPos origin) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos candidate : BlockPos.betweenClosed(origin.offset(-8, -2, -8), origin.offset(8, 1, 8))) {
            BlockState candidateState = level.getBlockState(candidate);
            if (candidateState.getBlock() instanceof HolographicCoreBlock
                    && candidateState.getValue(HolographicCoreBlock.INTEGRATED)) {
                double dist = candidate.distSqr(origin);
                if (dist < bestDist) {
                    bestDist = dist;
                    best = candidate.immutable();
                }
            }
        }
        return best;
    }

    static List<BlockPos> corePositions(BlockPos anchor, Direction facing) {
        BlockPos floor = anchor.below(9);
        return CORE_OFFSETS.computeIfAbsent(facing, dir -> CHANGES.computeIfAbsent(dir, AstralPartBlock::changes)
                .stream().filter(c -> c.plain.getBlock() instanceof HolographicCoreBlock)
                .map(Change::offset).toList()).stream().map(floor::offset).toList();
    }

    private record Change(BlockPos offset, BlockState plain, BlockState assembled) {}
    private static final Map<Direction, List<Change>> CHANGES = new EnumMap<>(Direction.class);
    private static final Map<Direction, List<BlockPos>> CORE_OFFSETS = new EnumMap<>(Direction.class);

    private static List<Change> changes(Direction facing) {
        var changes = new ArrayList<Change>();
        var center = BlockPos.ZERO.relative(facing, 17);
        for (var cell : BuilderPlan.globe(facing).blocks()) {
            var p = cell.offset().subtract(center);
            int x = Math.abs(p.getX()), z = Math.abs(p.getZ());
            int radius = Math.max(x,z), lateral = Math.min(x,z);
            boolean ramp = lateral <= 2 && radius >= 15 && radius <= 17 && p.getY() == 17-radius;
            boolean chamber = lateral <= 3 && radius <= 8 && p.getY() >= 4 && p.getY() <= 7;
            var plain = cell.state();
            BlockState assembled;
            if (plain.getBlock() instanceof HolographicCoreBlock) {
                assembled = plain.setValue(HolographicCoreBlock.INTEGRATED, true);
            } else {
                int index = Palette.STATES.indexOf(plain);
                if (index < 0 || plain.hasBlockEntity()) continue;
                // UP is reserved for interactive windows. DOWN hides the rest of the static shell.
                Direction up = !ramp ? (chamber ? Direction.UP : Direction.DOWN) : x > z
                        ? (p.getX() > 0 ? Direction.WEST : Direction.EAST)
                        : (p.getZ() > 0 ? Direction.NORTH : Direction.SOUTH);
                assembled = ModBlocks.ASTRAL_PART.get().defaultBlockState().setValue(MATERIAL, index).setValue(FACING, up);
            }
            changes.add(new Change(p, plain, assembled));
        }
        return List.copyOf(changes);
    }

    static void apply(Level level, BlockPos anchor, Direction facing, boolean formed) {
        var floor = anchor.below(9);
        for (var change : CHANGES.computeIfAbsent(facing, AstralPartBlock::changes)) {
            var pos = floor.offset(change.offset);
            var expected = formed ? change.plain : change.assembled;
            if (level.getBlockState(pos) != expected) continue;
            level.setBlock(pos, formed ? change.assembled : change.plain, UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
        }
    }
}
