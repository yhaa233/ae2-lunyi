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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 曜轮浑仪成型后的隐形实体外壳方块（纯展示用途，无任何 AE2/机器功能，无额外方块实体）。
 * <p>
 * 完整保留原方块的碰撞箱、发光度、掉落物与中键吸取结果；结构拆毁或主控核心被破坏时自动还原为原始方块。
 */
public final class ArmillaryPartBlock extends Block {
    // 持久化材质调色板：对应 solar_armillary.nbt 中除 armillary_keystone 外的全部 21 种建筑材料
    private static final List<String> MATERIALS = List.of(
            "minecraft:polished_blackstone",
            "minecraft:deepslate_bricks",
            "minecraft:cut_copper",
            "ae2_lunyi:precision_assembly",
            "ae2_lunyi:industrial_casing",
            "ae2_lunyi:armillary_solar_truss",
            "minecraft:copper_bulb",
            "minecraft:shroomlight",
            "ae2_lunyi:armillary_corona_beacon",
            "minecraft:gold_block",
            "minecraft:orange_stained_glass",
            "minecraft:gilded_blackstone",
            "ae2_lunyi:wheelchair_cpu",
            "minecraft:smooth_quartz",
            "ae2_lunyi:armillary_wing_plating",
            "ae2_lunyi:orbital_vent",
            "ae2_lunyi:armillary_amber_vault",
            "ae2_lunyi:reinforced_casing",
            "ae2_lunyi:armillary_gyro_drum",
            "minecraft:yellow_stained_glass",
            "ae2_lunyi:holographic_core"
    );
    private static final int COPPER_BULB_IDX = MATERIALS.indexOf("minecraft:copper_bulb");
    private static final int SHROOMLIGHT_IDX = MATERIALS.indexOf("minecraft:shroomlight");
    private static final int CORONA_IDX = MATERIALS.indexOf("ae2_lunyi:armillary_corona_beacon");
    private static final int VAULT_IDX = MATERIALS.indexOf("ae2_lunyi:armillary_amber_vault");
    private static final IntegerProperty MATERIAL = IntegerProperty.create("material", 0, MATERIALS.size() - 1);

    private static final class Palette {
        static final List<BlockState> STATES = buildStates();

        private static List<BlockState> buildStates() {
            List<BlockState> out = new ArrayList<>(MATERIALS.size());
            for (String id : MATERIALS) {
                BlockState s = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).defaultBlockState();
                if ("minecraft:copper_bulb".equals(id) && s.hasProperty(CopperBulbBlock.LIT)) {
                    s = s.setValue(CopperBulbBlock.LIT, true).setValue(CopperBulbBlock.POWERED, false);
                }
                out.add(s);
            }
            return List.copyOf(out);
        }
    }

    public ArmillaryPartBlock(Properties properties) {
        super(properties.lightLevel(state -> {
            int m = state.getValue(MATERIAL);
            if (m == SHROOMLIGHT_IDX || m == COPPER_BULB_IDX || m == CORONA_IDX) return 15;
            if (m == VAULT_IDX) return 9;
            return 0;
        }));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(MATERIAL);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    public static BlockState original(BlockState state) {
        if (state.getBlock() instanceof ArmillaryPartBlock) {
            return Palette.STATES.get(state.getValue(MATERIAL));
        }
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

    private record Change(BlockPos offset, BlockState plain, BlockState assembled) {}
    private static final Map<Direction, List<Change>> CHANGES = new EnumMap<>(Direction.class);

    private static List<Change> changes(Direction facing) {
        BuilderPlan plan = BuilderPlan.armillary(facing);
        if (plan == null) return List.of();
        List<Change> list = new ArrayList<>(plan.blocks().size());
        BlockPos center = BlockPos.ZERO.relative(facing, ArmillaryKeystoneBlock.FRONT_OFFSET);
        for (var cell : plan.blocks()) {
            BlockState plain = cell.state();
            if (plain.getBlock() instanceof ArmillaryKeystoneBlock) continue;
            int index = Palette.STATES.indexOf(plain);
            if (index < 0) continue;
            BlockPos local = cell.offset().subtract(center);
            BlockState assembled = ModBlocks.ARMILLARY_PART.get().defaultBlockState().setValue(MATERIAL, index);
            list.add(new Change(local, plain, assembled));
        }
        return List.copyOf(list);
    }

    static void apply(Level level, BlockPos keystonePos, Direction facing, boolean formed) {
        BlockPos floor = keystonePos.below(ArmillaryKeystoneBlock.KEYSTONE_Y);
        for (Change change : CHANGES.computeIfAbsent(facing, ArmillaryPartBlock::changes)) {
            BlockPos pos = floor.offset(change.offset());
            BlockState current = level.getBlockState(pos);
            if (formed) {
                if (current == change.assembled() || !BuilderPlan.same(current, change.plain())) continue;
                level.setBlock(pos, change.assembled(), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
            } else {
                if (current != change.assembled()) continue;
                level.setBlock(pos, change.plain(), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
            }
        }
    }
}
