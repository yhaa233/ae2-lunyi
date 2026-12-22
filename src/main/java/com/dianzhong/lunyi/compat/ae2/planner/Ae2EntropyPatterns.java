package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.recipes.entropy.EntropyRecipe;
import com.dianzhong.lunyi.compat.jei.AstralJeiRecipe;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidType;
import org.jetbrains.annotations.Nullable;

/**
 * AE2 熵变机械臂（{@code ae2:entropy} / {@link EntropyRecipe}）配方校验与星渊仪 JEI 配方导出。
 * <p>
 * {@link EntropyRecipe} 既不覆写 {@code getIngredients()} 也不覆写 {@code getResultItem()}，
 * 而是通过 {@code getInput()}（{@code BlockInput}/{@code FluidInput}）与
 * {@code getOutput()}（{@code BlockOutput}/{@code FluidOutput}/{@code drops}）声明方块/流体/掉落物转换。
 * 本适配器：
 * <ul>
 *   <li>将方块映射为对应物品（1 个），将流体归一化为源流体（{@code FlowingFluid#getSource()}，1000 mB），支持按比例缩放批处理样板；</li>
 *   <li>允许可选携带 {@code ae2:entropy_manipulator} 且输入输出数量相等（防刷工具），默认无需携带；</li>
 *   <li>严格拦截超领与夹带无关产物；</li>
 *   <li>为星渊仪 JEI 普通配方分类导出全部可产出的熵变机械臂配方，方便直接查配方并 {@code +} 编码样板。</li>
 * </ul>
 */
public final class Ae2EntropyPatterns {
    public static final String RECIPE_TYPE_ID = "ae2:entropy";
    public static final ResourceLocation ENTROPY_TYPE_ID = ResourceLocation.fromNamespaceAndPath("ae2", "entropy");
    private static final String ENTROPY_MANIPULATOR_ID = "ae2:entropy_manipulator";
    private static final String ENTROPY_RECIPE_CLASS = "appeng.recipes.entropy.EntropyRecipe";
    private static final long BUCKET_MB = FluidType.BUCKET_VOLUME;

    private Ae2EntropyPatterns() {}

    /** 归一化后的单条熵变配方（纯数据，便于校验、JEI 导出与单元测试）。 */
    public record NormalizedRecipe(
            ResourceLocation id,
            Map<ResourceKeyRef, Long> inputs,
            Map<ResourceKeyRef, Long> outputs
    ) {
        public boolean isUsable() {
            return !inputs.isEmpty() && !outputs.isEmpty();
        }
    }

    /** 统一标识一个物品或流体（区分命名空间注册表类别，避免同名物品与流体混淆）。 */
    public record ResourceKeyRef(boolean isFluid, ResourceLocation id) {
        public static ResourceKeyRef item(ResourceLocation id) {
            return new ResourceKeyRef(false, id);
        }

        public static ResourceKeyRef fluid(ResourceLocation id) {
            return new ResourceKeyRef(true, id);
        }
    }

    public static boolean supports(Class<?> type) {
        return type != null && ENTROPY_RECIPE_CLASS.equals(type.getName());
    }

    /** 检查当前世界中是否存在产出 {@code wanted} 的熵变机械臂配方（用于精确区分 STALE 与 FORGED）。 */
    public static boolean hasProducer(@Nullable Level level, @Nullable AEKey wanted) {
        if (level == null || wanted == null) {
            return false;
        }
        ResourceKeyRef target = toKeyRef(wanted);
        if (target == null) {
            return false;
        }
        for (NormalizedRecipe recipe : loadRecipes(level)) {
            if (recipe.outputs().containsKey(target)) {
                return true;
            }
        }
        return false;
    }

    /** 校验一条处理样板是否匹配任意已注册的 AE2 熵变机械臂配方；不匹配返回 {@code null}。 */
    @Nullable
    public static ResourceLocation match(@Nullable Level level, @Nullable IPatternDetails pattern) {
        if (level == null || pattern == null) {
            return null;
        }
        return match(pattern, loadRecipes(level));
    }

    /** 包内可见，供单元测试注入模拟熵变配方列表。 */
    @Nullable
    static ResourceLocation match(@Nullable IPatternDetails pattern, Collection<NormalizedRecipe> recipes) {
        if (pattern == null || recipes == null || recipes.isEmpty()) {
            return null;
        }
        List<GenericStack> patternOutputs = pattern.getOutputs();
        if (patternOutputs.isEmpty()) {
            return null;
        }
        Map<ResourceKeyRef, Long> outTotals = new LinkedHashMap<>();
        for (GenericStack out : patternOutputs) {
            if (out == null || out.amount() <= 0L) {
                return null;
            }
            ResourceKeyRef ref = toKeyRef(out.what());
            if (ref == null) {
                return null;
            }
            outTotals.merge(ref, out.amount(), Ae2EntropyPatterns::saturatingAdd);
        }

        IPatternDetails.IInput[] rawInputs = pattern.getInputs();
        if (rawInputs == null || rawInputs.length == 0) {
            return null;
        }
        List<PatternSlot> patternSlots = new ArrayList<>(rawInputs.length);
        for (IPatternDetails.IInput input : rawInputs) {
            if (input == null || input.getMultiplier() <= 0L) {
                return null;
            }
            GenericStack[] possible = input.getPossibleInputs();
            if (possible == null || possible.length == 0) {
                return null;
            }
            List<ResourceKeyRef> alts = new ArrayList<>(possible.length);
            long minAmt = Long.MAX_VALUE;
            for (GenericStack opt : possible) {
                if (opt == null || opt.amount() <= 0L) {
                    return null;
                }
                ResourceKeyRef ref = toKeyRef(opt.what());
                if (ref == null) {
                    return null;
                }
                alts.add(ref);
                minAmt = Math.min(minAmt, opt.amount());
            }
            if (alts.isEmpty() || minAmt == Long.MAX_VALUE) {
                return null;
            }
            long slotTotal;
            try {
                slotTotal = Math.multiplyExact(minAmt, input.getMultiplier());
            } catch (ArithmeticException ex) {
                return null;
            }
            patternSlots.add(new PatternSlot(alts, slotTotal));
        }

        // 若样板选择性携带了熵变机械臂本身，要求输入与输出数量匹配（不消耗、也不能多产）
        ResourceKeyRef manipulatorRef = ResourceKeyRef.item(ResourceLocation.parse(ENTROPY_MANIPULATOR_ID));
        long outManipulators = outTotals.getOrDefault(manipulatorRef, 0L);
        long inManipulators = 0L;
        List<PatternSlot> materialSlots = new ArrayList<>(patternSlots.size());
        for (PatternSlot slot : patternSlots) {
            if (slot.alternatives().size() == 1 && manipulatorRef.equals(slot.alternatives().getFirst())) {
                inManipulators = saturatingAdd(inManipulators, slot.amount());
            } else {
                materialSlots.add(slot);
            }
        }
        if (outManipulators > inManipulators) {
            return null;
        }
        Map<ResourceKeyRef, Long> materialOutputs = new LinkedHashMap<>(outTotals);
        if (outManipulators > 0L) {
            materialOutputs.remove(manipulatorRef);
        }
        if (materialOutputs.isEmpty() || materialSlots.isEmpty()) {
            return null;
        }

        for (NormalizedRecipe recipe : recipes) {
            if (!recipe.isUsable()) {
                continue;
            }
            if (matchesNormalized(recipe, materialSlots, materialOutputs)) {
                return recipe.id();
            }
        }
        return null;
    }

    private record PatternSlot(List<ResourceKeyRef> alternatives, long amount) {}

    private static boolean matchesNormalized(NormalizedRecipe recipe,
                                             List<PatternSlot> patternSlots,
                                             Map<ResourceKeyRef, Long> patternOutputs) {
        // 1. 所有样板产物都必须来自该条熵变配方，并据此计算所需最小缩放倍率
        long requiredScale = 1L;
        for (var outEntry : patternOutputs.entrySet()) {
            Long perCraft = recipe.outputs().get(outEntry.getKey());
            if (perCraft == null || perCraft <= 0L) {
                return false;
            }
            long needScale = Math.ceilDiv(outEntry.getValue(), perCraft);
            if (needScale > requiredScale) {
                requiredScale = needScale;
            }
        }

        // 2. 汇总样板输入（按各候选 ID 聚合），且禁止夹带无关输入原料
        Map<ResourceKeyRef, Long> available = new LinkedHashMap<>();
        for (PatternSlot slot : patternSlots) {
            boolean matchesAnyRecipeInput = false;
            for (ResourceKeyRef alt : slot.alternatives()) {
                if (recipe.inputs().containsKey(alt)) {
                    matchesAnyRecipeInput = true;
                    available.merge(alt, slot.amount(), Ae2EntropyPatterns::saturatingAdd);
                }
            }
            if (!matchesAnyRecipeInput) {
                return false;
            }
        }

        // 3. 校验配方的每一项输入都已按缩放倍率满足
        for (var inEntry : recipe.inputs().entrySet()) {
            long need;
            try {
                need = Math.multiplyExact(inEntry.getValue(), requiredScale);
            } catch (ArithmeticException ex) {
                return false;
            }
            if (available.getOrDefault(inEntry.getKey(), 0L) < need) {
                return false;
            }
        }
        return true;
    }

    /** 枚举当前世界中所有可产出的 AE2 熵变机械臂配方，用于同步到星渊仪 JEI 普通配方分类。 */
    public static List<AstralJeiRecipe> collectJeiRecipes(@Nullable Level level) {
        if (level == null) {
            return List.of();
        }
        return toJeiRecipes(loadRecipes(level));
    }

    /** 包内可见，供单元测试校验 JEI 导出结构。 */
    static List<AstralJeiRecipe> toJeiRecipes(Collection<NormalizedRecipe> recipes) {
        if (recipes == null || recipes.isEmpty()) {
            return List.of();
        }
        List<AstralJeiRecipe> out = new ArrayList<>(recipes.size());
        for (NormalizedRecipe recipe : recipes) {
            if (!recipe.isUsable()) {
                continue;
            }
            List<AstralJeiRecipe.SlotEntry> inputs = new ArrayList<>(recipe.inputs().size());
            for (var e : recipe.inputs().entrySet()) {
                inputs.add(new AstralJeiRecipe.SlotEntry(List.of(e.getKey().id().toString()), e.getValue()));
            }
            List<AstralJeiRecipe.OutputEntry> outputs = new ArrayList<>(recipe.outputs().size());
            for (var e : recipe.outputs().entrySet()) {
                outputs.add(new AstralJeiRecipe.OutputEntry(e.getKey().id().toString(), e.getValue()));
            }
            out.add(new AstralJeiRecipe(
                    recipe.id().toString(),
                    RECIPE_TYPE_ID,
                    List.copyOf(inputs),
                    List.copyOf(outputs),
                    false));
        }
        return List.copyOf(out);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static List<NormalizedRecipe> loadRecipes(Level level) {
        RecipeType<?> type = BuiltInRegistries.RECIPE_TYPE.get(ENTROPY_TYPE_ID);
        if (type == null) {
            return List.of();
        }
        Collection<? extends RecipeHolder<?>> holders = level.getRecipeManager().getAllRecipesFor((RecipeType) type);
        if (holders.isEmpty()) {
            return List.of();
        }
        List<NormalizedRecipe> list = new ArrayList<>(holders.size());
        for (RecipeHolder<?> holder : holders) {
            if (holder.value() instanceof EntropyRecipe entropy) {
                NormalizedRecipe normalized = normalize(holder.id(), entropy);
                if (normalized != null && normalized.isUsable()) {
                    list.add(normalized);
                }
            }
        }
        return list;
    }

    @Nullable
    static NormalizedRecipe normalize(ResourceLocation id, EntropyRecipe recipe) {
        Map<ResourceKeyRef, Long> inputs = new LinkedHashMap<>();
        EntropyRecipe.Input in = recipe.getInput();
        if (in != null) {
            if (in.block().isPresent()) {
                ResourceLocation blockItemId = blockItemId(in.block().get().block());
                if (blockItemId != null) {
                    inputs.merge(ResourceKeyRef.item(blockItemId), 1L, Ae2EntropyPatterns::saturatingAdd);
                }
            }
            if (in.fluid().isPresent()) {
                ResourceLocation fluidId = sourceFluidId(in.fluid().get().fluid());
                if (fluidId != null) {
                    inputs.merge(ResourceKeyRef.fluid(fluidId), BUCKET_MB, Ae2EntropyPatterns::saturatingAdd);
                }
            }
        }

        Map<ResourceKeyRef, Long> outputs = new LinkedHashMap<>();
        EntropyRecipe.Output out = recipe.getOutput();
        if (out != null) {
            if (out.block().isPresent()) {
                ResourceLocation blockItemId = blockItemId(out.block().get().block());
                if (blockItemId != null) {
                    outputs.merge(ResourceKeyRef.item(blockItemId), 1L, Ae2EntropyPatterns::saturatingAdd);
                }
            }
            if (out.fluid().isPresent()) {
                ResourceLocation fluidId = sourceFluidId(out.fluid().get().fluid());
                if (fluidId != null) {
                    outputs.merge(ResourceKeyRef.fluid(fluidId), BUCKET_MB, Ae2EntropyPatterns::saturatingAdd);
                }
            }
            if (out.drops() != null) {
                for (ItemStack drop : out.drops()) {
                    if (drop == null || drop.isEmpty()) {
                        continue;
                    }
                    ResourceLocation dropId = BuiltInRegistries.ITEM.getKey(drop.getItem());
                    if (dropId != null && drop.getItem() != Items.AIR) {
                        outputs.merge(ResourceKeyRef.item(dropId), (long) drop.getCount(),
                                Ae2EntropyPatterns::saturatingAdd);
                    }
                }
            }
        }

        if (inputs.isEmpty() || outputs.isEmpty()) {
            return null;
        }
        return new NormalizedRecipe(id, Map.copyOf(inputs), Map.copyOf(outputs));
    }

    @Nullable
    private static ResourceLocation blockItemId(@Nullable Block block) {
        if (block == null || block == Blocks.AIR) {
            return null;
        }
        Item item = block.asItem();
        if (item == Items.AIR) {
            return null;
        }
        return BuiltInRegistries.ITEM.getKey(item);
    }

    @Nullable
    private static ResourceLocation sourceFluidId(@Nullable Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) {
            return null;
        }
        Fluid normalized = normalizeFluid(fluid);
        if (normalized == Fluids.EMPTY) {
            return null;
        }
        return BuiltInRegistries.FLUID.getKey(normalized);
    }

    static Fluid normalizeFluid(Fluid fluid) {
        if (fluid instanceof FlowingFluid flowing && !fluid.isSource(fluid.defaultFluidState())) {
            Fluid source = flowing.getSource();
            if (source != null && source != Fluids.EMPTY) {
                return source;
            }
        }
        return fluid;
    }

    @Nullable
    private static ResourceKeyRef toKeyRef(@Nullable AEKey key) {
        if (key instanceof AEItemKey itemKey) {
            Item item = itemKey.getItem();
            if (item == Items.AIR) {
                return null;
            }
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            return id != null ? ResourceKeyRef.item(id) : null;
        }
        if (key instanceof AEFluidKey fluidKey) {
            ResourceLocation id = sourceFluidId(fluidKey.getFluid());
            return id != null ? ResourceKeyRef.fluid(id) : null;
        }
        return null;
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }
}
