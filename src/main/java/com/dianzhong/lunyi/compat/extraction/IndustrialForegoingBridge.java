package com.dianzhong.lunyi.compat.extraction;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

/**
 * 工业先锋（{@code industrialforegoing}）与工业先锋拓展（{@code ifeu}）无编译依赖提取桥。
 * <p>
 * 支持以下 5 条催化不消耗流体提取链路（按工业先锋原版单次产量倍率）：
 * <ol>
 *   <li>以太气体（{@code industrialforegoing:ether_gas}，10 mB）：3 凋零骷髅头 + 4 灵魂沙 + 紫色镭射聚焦透镜；</li>
 *   <li>粉红粘液（{@code industrialforegoing:pink_slime}，100 mB）：任意生物刷怪蛋 + 粉红色镭射聚焦透镜；</li>
 *   <li>胶乳（{@code industrialforegoing:latex}，100 mB）：任意原木（{@code #minecraft:logs}）+ 白色镭射聚焦透镜；</li>
 *   <li>液态幽匿物质（{@code ifeu:liquid_sculk_matter}，10 mB，需 {@code ifeu}）：幽匿尖啸体 + 幽匿镭射聚焦透镜；</li>
 *   <li>液态龙息（{@code ifeu:liquid_dragon_breath}，10 mB，需 {@code ifeu}）：龙蛋 + 龙镭射聚焦透镜。</li>
 * </ol>
 */
public final class IndustrialForegoingBridge {
    public static final int RECIPE_ETHER_GAS = 0;
    public static final int RECIPE_PINK_SLIME = 1;
    public static final int RECIPE_LATEX = 2;
    public static final int RECIPE_SCULK_MATTER = 3;
    public static final int RECIPE_DRAGON_BREATH = 4;
    public static final int TOTAL_RECIPE_COUNT = 5;
    public static final int BASE_RECIPE_COUNT = 3;

    public static final String FLUID_ETHER_GAS = "industrialforegoing:ether_gas";
    public static final String FLUID_PINK_SLIME = "industrialforegoing:pink_slime";
    public static final String FLUID_LATEX = "industrialforegoing:latex";
    public static final String FLUID_SCULK_MATTER = "ifeu:liquid_sculk_matter";
    public static final String FLUID_DRAGON_BREATH = "ifeu:liquid_dragon_breath";

    public static final int BASE_AMOUNT_ETHER_GAS = 10;
    public static final int BASE_AMOUNT_PINK_SLIME = 100;
    public static final int BASE_AMOUNT_LATEX = 100;
    public static final int BASE_AMOUNT_SCULK_MATTER = 10;
    public static final int BASE_AMOUNT_DRAGON_BREATH = 10;

    private static final List<String> PURPLE_LENS_IDS = List.of(
            "industrialforegoing:purple_laser_lens", "industrialforegoing:laser_lens10");
    private static final List<String> PINK_LENS_IDS = List.of(
            "industrialforegoing:pink_laser_lens", "industrialforegoing:laser_lens6");
    private static final List<String> WHITE_LENS_IDS = List.of(
            "industrialforegoing:white_laser_lens", "industrialforegoing:laser_lens0");
    private static final List<String> SCULK_LENS_IDS = List.of(
            "ifeu:laser_lens_sculk", "ifeu:sculk_laser_lens");
    private static final List<String> DRAGON_LENS_IDS = List.of(
            "ifeu:laser_lens_dragon", "ifeu:dragon_laser_lens");

    public record ExtractionOutput(int recipeIndex, String fluidId, FluidStack fluid, int baseAmount) {}

    public record ExtractionSpec(
            int index,
            String id,
            String fluidId,
            int baseAmount,
            boolean requiresIfeu,
            int accentColor
    ) {}

    public static final List<ExtractionSpec> SPECS = List.of(
            new ExtractionSpec(RECIPE_ETHER_GAS, "ether_gas", FLUID_ETHER_GAS, BASE_AMOUNT_ETHER_GAS, false, 0xFFB87AFF),
            new ExtractionSpec(RECIPE_PINK_SLIME, "pink_slime", FLUID_PINK_SLIME, BASE_AMOUNT_PINK_SLIME, false, 0xFFFF8EC6),
            new ExtractionSpec(RECIPE_LATEX, "latex", FLUID_LATEX, BASE_AMOUNT_LATEX, false, 0xFFEAE6D2),
            new ExtractionSpec(RECIPE_SCULK_MATTER, "liquid_sculk_matter", FLUID_SCULK_MATTER, BASE_AMOUNT_SCULK_MATTER, true, 0xFF3AD9CC),
            new ExtractionSpec(RECIPE_DRAGON_BREATH, "liquid_dragon_breath", FLUID_DRAGON_BREATH, BASE_AMOUNT_DRAGON_BREATH, true, 0xFFE667FF)
    );

    private IndustrialForegoingBridge() {}

    public static boolean isLoaded() {
        return ModList.get() != null && ModList.get().isLoaded("industrialforegoing");
    }

    public static boolean isIfeuLoaded() {
        return isLoaded() && ModList.get() != null && ModList.get().isLoaded("ifeu");
    }

    public static List<ExtractionSpec> availableSpecs(boolean ifeuLoaded) {
        return ifeuLoaded ? SPECS : SPECS.subList(0, BASE_RECIPE_COUNT);
    }

    /** 评估催化槽内当前满足的所有提取线路，返回位掩码（bit i 对应 {@link #SPECS} 第 i 项）。 */
    public static int evaluateActiveMask(Container catalysts, boolean ifeuLoaded) {
        if (catalysts == null) {
            return 0;
        }
        int skulls = 0;
        int soulSand = 0;
        boolean purpleLens = false;
        boolean spawnEgg = false;
        boolean pinkLens = false;
        boolean log = false;
        boolean whiteLens = false;
        boolean sculkShrieker = false;
        boolean sculkLens = false;
        boolean dragonEgg = false;
        boolean dragonLens = false;

        for (int i = 0; i < catalysts.getContainerSize(); i++) {
            ItemStack st = catalysts.getItem(i);
            if (st.isEmpty()) {
                continue;
            }
            Item item = st.getItem();
            int cnt = st.getCount();
            if (item == Items.WITHER_SKELETON_SKULL) {
                skulls += cnt;
            } else if (item == Items.SOUL_SAND) {
                soulSand += cnt;
            } else if (item == Items.SCULK_SHRIEKER) {
                sculkShrieker = true;
            } else if (item == Items.DRAGON_EGG) {
                dragonEgg = true;
            } else if (item instanceof SpawnEggItem) {
                spawnEgg = true;
            } else if (st.is(ItemTags.LOGS)) {
                log = true;
            } else {
                ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
                if (rl != null) {
                    String id = rl.toString();
                    if (PURPLE_LENS_IDS.contains(id)) {
                        purpleLens = true;
                    } else if (PINK_LENS_IDS.contains(id)) {
                        pinkLens = true;
                    } else if (WHITE_LENS_IDS.contains(id)) {
                        whiteLens = true;
                    } else if (SCULK_LENS_IDS.contains(id)) {
                        sculkLens = true;
                    } else if (DRAGON_LENS_IDS.contains(id)) {
                        dragonLens = true;
                    }
                }
            }
        }

        int mask = 0;
        if (skulls >= 3 && soulSand >= 4 && purpleLens) {
            mask |= (1 << RECIPE_ETHER_GAS);
        }
        if (spawnEgg && pinkLens) {
            mask |= (1 << RECIPE_PINK_SLIME);
        }
        if (log && whiteLens) {
            mask |= (1 << RECIPE_LATEX);
        }
        if (ifeuLoaded) {
            if (sculkShrieker && sculkLens) {
                mask |= (1 << RECIPE_SCULK_MATTER);
            }
            if (dragonEgg && dragonLens) {
                mask |= (1 << RECIPE_DRAGON_BREATH);
            }
        }
        return mask;
    }

    /** 根据激活掩码解析本周期需要向 ME 网络输出的所有流体模板。 */
    public static List<ExtractionOutput> resolveActiveOutputs(Container catalysts, boolean ifeuLoaded) {
        int mask = evaluateActiveMask(catalysts, ifeuLoaded);
        if (mask == 0) {
            return List.of();
        }
        List<ExtractionOutput> out = new ArrayList<>();
        for (ExtractionSpec spec : availableSpecs(ifeuLoaded)) {
            if ((mask & (1 << spec.index())) == 0) {
                continue;
            }
            FluidStack fluid = resolveFluidTemplate(spec.fluidId());
            if (!fluid.isEmpty()) {
                out.add(new ExtractionOutput(spec.index(), spec.fluidId(), fluid, spec.baseAmount()));
            }
        }
        return out;
    }

    /** 判断某物品是否属于提取催化物（用于 Shift 快速转移自动识别）。 */
    public static boolean isRelevantCatalyst(ItemStack stack, boolean ifeuLoaded) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        if (item == Items.WITHER_SKELETON_SKULL || item == Items.SOUL_SAND
                || item instanceof SpawnEggItem || stack.is(ItemTags.LOGS)) {
            return true;
        }
        if (ifeuLoaded && (item == Items.SCULK_SHRIEKER || item == Items.DRAGON_EGG)) {
            return true;
        }
        ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
        if (rl == null) {
            return false;
        }
        String id = rl.toString();
        if (PURPLE_LENS_IDS.contains(id) || PINK_LENS_IDS.contains(id) || WHITE_LENS_IDS.contains(id)) {
            return true;
        }
        return ifeuLoaded && (SCULK_LENS_IDS.contains(id) || DRAGON_LENS_IDS.contains(id));
    }

    public static FluidStack resolveFluidTemplate(String fluidId) {
        ResourceLocation rl = ResourceLocation.tryParse(fluidId);
        if (rl == null || !BuiltInRegistries.FLUID.containsKey(rl)) {
            return FluidStack.EMPTY;
        }
        Fluid fluid = BuiltInRegistries.FLUID.get(rl);
        if (fluid == Fluids.EMPTY) {
            return FluidStack.EMPTY;
        }
        return new FluidStack(fluid, 1);
    }

    @Nullable
    public static String resolveFirstExistingItem(List<String> candidates) {
        for (String id : candidates) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl) && BuiltInRegistries.ITEM.get(rl) != Items.AIR) {
                return id;
            }
        }
        return candidates.isEmpty() ? null : candidates.getFirst();
    }

    public static String purpleLensId() {
        return resolveFirstExistingItem(PURPLE_LENS_IDS);
    }

    public static String pinkLensId() {
        return resolveFirstExistingItem(PINK_LENS_IDS);
    }

    public static String whiteLensId() {
        return resolveFirstExistingItem(WHITE_LENS_IDS);
    }

    public static String sculkLensId() {
        return resolveFirstExistingItem(SCULK_LENS_IDS);
    }

    public static String dragonLensId() {
        return resolveFirstExistingItem(DRAGON_LENS_IDS);
    }
}
