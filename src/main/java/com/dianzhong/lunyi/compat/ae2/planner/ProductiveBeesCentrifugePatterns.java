package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 丰产蜜蜂（Productive Bees）离心机配方校验，支持全部蜜脾与蜜块：
 * <ul>
 *   <li>单蜜脾（含 {@code productivebees:configurable_honeycomb} 的 {@code bee_type} 组件、特殊蜜脾与原版蜜脾）；</li>
 *   <li>直接注册了蜜块配方的离心机配方（如烈焰蜜块、微风蜜块）；</li>
 *   <li>通过加热离心机 / 模块化离心机处理的蜜块（1 蜜块 = 4 蜜脾，所有物品与流体产出上限按 4 倍换算）；</li>
 *   <li>支持按倍率放大的批处理样板（如 4 蜜脾 -&gt; 1 产物、16 蜜块 -&gt; 64 产物），并严格校验输入组件与产物上限。</li>
 * </ul>
 */
final class ProductiveBeesCentrifugePatterns {
    private static final String CENTRIFUGE_RECIPE = "cy.jdkdigital.productivebees.common.recipe.CentrifugeRecipe";
    private static final String BEE_HELPER = "cy.jdkdigital.productivebees.util.BeeHelper";
    private static final ResourceLocation CENTRIFUGE_TYPE_ID =
            ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge");
    private static final ResourceLocation BEE_TYPE_COMPONENT_ID =
            ResourceLocation.fromNamespaceAndPath("productivebees", "bee_type");
    private static final TagKey<Item> STORAGE_BLOCK_HONEYCOMBS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "storage_blocks/honeycombs"));

    private static volatile boolean beeHelperChecked;
    private static volatile @Nullable Method beeHelperGetSingleComb;

    private ProductiveBeesCentrifugePatterns() {}

    static boolean supports(Class<?> type) {
        return CENTRIFUGE_RECIPE.equals(type.getName());
    }

    /** 校验一条处理样板是否匹配丰产蜜蜂离心机（蜜脾或蜜块）配方；不匹配时返回 {@code null}。 */
    static @Nullable ResourceLocation match(Level level, IPatternDetails pattern) {
        if (level == null || pattern == null) {
            return null;
        }
        Collection<? extends RecipeHolder<?>> recipes = centrifugeRecipes(level);
        if (recipes.isEmpty()) {
            return null;
        }
        return match(level, pattern, recipes);
    }

    /** 包内可见，便于单元测试直接传入测试配方集合。 */
    static @Nullable ResourceLocation match(Level level, IPatternDetails pattern,
                                            Collection<? extends RecipeHolder<?>> centrifugeRecipes) {
        if (centrifugeRecipes.isEmpty()) {
            return null;
        }
        List<GenericStack> outputs = pattern.getOutputs();
        if (outputs.isEmpty()) {
            return null;
        }
        for (GenericStack out : outputs) {
            if (out.amount() <= 0 || !(out.what() instanceof AEItemKey || out.what() instanceof AEFluidKey)) {
                return null;
            }
        }
        PatternCombInput input = extractInput(pattern);
        if (input == null) {
            return null;
        }

        // 1. 先按原输入直接匹配（单蜜脾，以及直接以蜜块为输入的特殊离心机配方如烈焰/微风蜜块）
        boolean hadDirectMatch = false;
        for (RecipeHolder<?> holder : centrifugeRecipes) {
            Object recipe = holder.value();
            if (allMatchDirect(level, recipe, input.options)) {
                hadDirectMatch = true;
                if (matchesOutputs(recipe, input.count, outputs)) {
                    return holder.id();
                }
            }
        }
        if (hadDirectMatch) {
            // 已经存在直接以该物品为输入的离心机配方（例如烈焰/微风蜜块），不得再拆成 4 蜜脾绕过其专属产物表
            return null;
        }

        // 2. 蜜块自动换算为单蜜脾（默认 1 蜜块 = 4 蜜脾），对齐加热离心机与 JEI/EMI 块离心配方
        List<ResolvedComb> resolved = new ArrayList<>(input.options.size());
        int multiplier = -1;
        for (ItemStack option : input.options) {
            ResolvedComb comb = resolveSingleComb(level, option);
            if (comb == null || comb.comb().isEmpty() || comb.multiplier() <= 0) {
                return null;
            }
            if (multiplier < 0) {
                multiplier = comb.multiplier();
            } else if (comb.multiplier() != multiplier) {
                return null;
            }
            resolved.add(comb);
        }

        long totalCombs;
        try {
            totalCombs = Math.multiplyExact(input.count, multiplier);
        } catch (ArithmeticException ex) {
            return null;
        }

        for (RecipeHolder<?> holder : centrifugeRecipes) {
            Object recipe = holder.value();
            boolean allMatch = true;
            for (ResolvedComb comb : resolved) {
                if (!matchesDirect(level, recipe, comb.comb())) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch && matchesOutputs(recipe, totalCombs, outputs)) {
                return holder.id();
            }
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Collection<? extends RecipeHolder<?>> centrifugeRecipes(Level level) {
        RecipeType<?> type = BuiltInRegistries.RECIPE_TYPE.get(CENTRIFUGE_TYPE_ID);
        if (type != null) {
            return level.getRecipeManager().getAllRecipesFor((RecipeType) type);
        }
        return List.of();
    }

    private record PatternCombInput(List<ItemStack> options, long count) {}

    private static @Nullable PatternCombInput extractInput(IPatternDetails pattern) {
        IPatternDetails.IInput[] inputs = pattern.getInputs();
        if (inputs.length == 0) {
            return null;
        }
        List<ItemStack> canonicalOptions = null;
        long totalCount = 0L;
        for (IPatternDetails.IInput input : inputs) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0 || input.getMultiplier() <= 0) {
                return null;
            }
            List<ItemStack> slotOptions = new ArrayList<>(possible.length);
            long slotAmount = -1L;
            for (GenericStack stack : possible) {
                if (!(stack.what() instanceof AEItemKey itemKey) || stack.amount() <= 0) {
                    return null;
                }
                if (slotAmount < 0) {
                    slotAmount = stack.amount();
                } else {
                    slotAmount = Math.min(slotAmount, stack.amount());
                }
                slotOptions.add(itemKey.toStack(1));
            }
            long slotTotal;
            try {
                slotTotal = Math.multiplyExact(slotAmount, input.getMultiplier());
                totalCount = Math.addExact(totalCount, slotTotal);
            } catch (ArithmeticException ex) {
                return null;
            }
            if (canonicalOptions == null) {
                canonicalOptions = slotOptions;
            } else if (!sameOptionSet(canonicalOptions, slotOptions)) {
                return null;
            }
        }
        if (canonicalOptions == null || totalCount <= 0L) {
            return null;
        }
        return new PatternCombInput(canonicalOptions, totalCount);
    }

    private static boolean sameOptionSet(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.isSameItemSameComponents(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean allMatchDirect(Level level, Object recipe, List<ItemStack> options) {
        for (ItemStack option : options) {
            if (!matchesDirect(level, recipe, option)) {
                return false;
            }
        }
        return true;
    }

    /**
     * CentrifugeRecipe#matches 从 RecipeInput 的 1 号槽读取输入物品，
     * 并同时校验 Ingredient#test 与 ItemStack.isSameItemSameComponents。
     */
    @SuppressWarnings("unchecked")
    private static boolean matchesDirect(Level level, Object recipe, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (recipe instanceof Recipe<?> mcRecipe) {
            try {
                RecipeInput slot1 = new RecipeInput() {
                    @Override
                    public ItemStack getItem(int index) {
                        return index == 1 ? stack : ItemStack.EMPTY;
                    }

                    @Override
                    public int size() {
                        return 2;
                    }
                };
                return ((Recipe<RecipeInput>) mcRecipe).matches(slot1, level);
            } catch (Throwable ex) {
                ae2lunyi.LOGGER.debug("CentrifugeRecipe.matches failed for {}", stack, ex);
                return false;
            }
        }
        return false;
    }

    private record ResolvedComb(ItemStack comb, int multiplier) {}

    private static @Nullable ResolvedComb resolveSingleComb(Level level, ItemStack blockStack) {
        if (blockStack.isEmpty()) {
            return null;
        }
        // 1. 优先调用丰产蜜蜂自带的 BeeHelper.getSingleComb
        ItemStack fromBeeHelper = invokeBeeHelperGetSingleComb(blockStack);
        if (!fromBeeHelper.isEmpty() && !ItemStack.isSameItemSameComponents(fromBeeHelper, blockStack)) {
            return new ResolvedComb(fromBeeHelper.copyWithCount(1), 4);
        }

        // 2. 内置映射兜底（原版蜜脾块与丰产蜜蜂全部内建蜜块）
        ItemStack fallback = resolveKnownCombBlock(blockStack);
        if (!fallback.isEmpty()) {
            return new ResolvedComb(fallback, 4);
        }

        // 3. 第三方附属添加的 c:storage_blocks/honeycombs 蜜块：按其 1->N 拆解合成配方换算
        if (blockStack.is(STORAGE_BLOCK_HONEYCOMBS)) {
            return resolveUnpackCraftingComb(level, blockStack);
        }
        return null;
    }

    private static ItemStack invokeBeeHelperGetSingleComb(ItemStack stack) {
        if (!beeHelperChecked) {
            beeHelperChecked = true;
            try {
                Class<?> helper = Class.forName(BEE_HELPER);
                beeHelperGetSingleComb = helper.getMethod("getSingleComb", ItemStack.class);
            } catch (Throwable ignored) {
                beeHelperGetSingleComb = null;
            }
        }
        Method method = beeHelperGetSingleComb;
        if (method == null) {
            return ItemStack.EMPTY;
        }
        try {
            Object result = method.invoke(null, stack);
            return result instanceof ItemStack out ? out : ItemStack.EMPTY;
        } catch (Throwable ex) {
            ae2lunyi.LOGGER.debug("BeeHelper.getSingleComb failed for {}", stack, ex);
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack resolveKnownCombBlock(ItemStack blockStack) {
        if (blockStack.is(Items.HONEYCOMB_BLOCK)) {
            return new ItemStack(Items.HONEYCOMB);
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(blockStack.getItem());
        if (itemId == null || !"productivebees".equals(itemId.getNamespace())) {
            return ItemStack.EMPTY;
        }
        String targetPath = switch (itemId.getPath()) {
            case "configurable_comb" -> "configurable_honeycomb";
            case "comb_ghostly" -> "honeycomb_ghostly";
            case "comb_milky" -> "honeycomb_milky";
            case "comb_powdery" -> "honeycomb_powdery";
            default -> null;
        };
        if (targetPath == null) {
            return ItemStack.EMPTY;
        }
        Item combItem = BuiltInRegistries.ITEM.getOptional(
                ResourceLocation.fromNamespaceAndPath("productivebees", targetPath)).orElse(null);
        if (combItem == null || combItem == Items.AIR) {
            return ItemStack.EMPTY;
        }
        ItemStack comb = new ItemStack(combItem, 1);
        if ("configurable_comb".equals(itemId.getPath())) {
            copyBeeTypeComponent(blockStack, comb);
        }
        return comb;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void copyBeeTypeComponent(ItemStack from, ItemStack to) {
        DataComponentType beeType = BuiltInRegistries.DATA_COMPONENT_TYPE.get(BEE_TYPE_COMPONENT_ID);
        if (beeType != null) {
            Object value = from.get(beeType);
            if (value != null) {
                to.set(beeType, value);
            }
        } else {
            to.applyComponents(from.getComponentsPatch());
        }
    }

    private static @Nullable ResolvedComb resolveUnpackCraftingComb(Level level, ItemStack blockStack) {
        try {
            CraftingInput craftingInput = CraftingInput.of(1, 1, List.of(blockStack.copyWithCount(1)));
            var holders = level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING);
            for (RecipeHolder<CraftingRecipe> holder : holders) {
                CraftingRecipe recipe = holder.value();
                if (!recipe.matches(craftingInput, level)) {
                    continue;
                }
                ItemStack assembled = recipe.assemble(craftingInput, level.registryAccess());
                if (!assembled.isEmpty() && assembled.getCount() > 0
                        && !ItemStack.isSameItemSameComponents(assembled, blockStack)) {
                    return new ResolvedComb(assembled.copyWithCount(1), assembled.getCount());
                }
            }
        } catch (Throwable ignored) {
            // 某些测试环境里未初始化完整的 CraftingRecipe 列表，忽略即可
        }
        return null;
    }

    private static final class ItemBucket {
        final ItemStack stack;
        final @Nullable Ingredient ingredient;
        long remaining;

        ItemBucket(ItemStack stack, @Nullable Ingredient ingredient, long remaining) {
            this.stack = stack;
            this.ingredient = ingredient;
            this.remaining = remaining;
        }
    }

    private static boolean matchesOutputs(Object recipe, long totalCombs, List<GenericStack> patternOutputs) {
        List<ItemBucket> itemBuckets = new ArrayList<>();
        try {
            Object rawOutputs = recipe.getClass().getMethod("getRecipeOutputs").invoke(recipe);
            if (rawOutputs instanceof Map<?, ?> outputMap) {
                for (Map.Entry<?, ?> entry : outputMap.entrySet()) {
                    if (!(entry.getKey() instanceof ItemStack stack) || stack.isEmpty()) {
                        continue;
                    }
                    Object chanced = entry.getValue();
                    int max = readMax(chanced);
                    if (max <= 0) {
                        continue;
                    }
                    Ingredient ingredient = readIngredient(chanced);
                    long capacity = Math.multiplyExact(totalCombs, max);
                    mergeBucket(itemBuckets, stack, ingredient, capacity);
                }
            }
        } catch (ReflectiveOperationException | ArithmeticException ex) {
            ae2lunyi.LOGGER.debug("Could not read CentrifugeRecipe item outputs", ex);
            return false;
        }

        FluidIngredient fluidIngredient = null;
        FluidStack resolvedFluid = FluidStack.EMPTY;
        long fluidRemaining = 0L;
        try {
            Field fluidField = recipe.getClass().getField("fluidOutput");
            Object rawFluidOutput = fluidField.get(recipe);
            if (rawFluidOutput instanceof SizedFluidIngredient sized
                    && sized.amount() > 0 && !sized.ingredient().isEmpty()) {
                fluidIngredient = sized.ingredient();
                fluidRemaining = Math.multiplyExact(totalCombs, sized.amount());
            }
        } catch (NoSuchFieldException ignored) {
            // 测试 stub 或兼容子类可能只暴露 getFluidOutputs()
        } catch (ReflectiveOperationException | ArithmeticException ex) {
            ae2lunyi.LOGGER.debug("Could not read CentrifugeRecipe.fluidOutput", ex);
            return false;
        }

        try {
            Object rawFluid = recipe.getClass().getMethod("getFluidOutputs").invoke(recipe);
            if (rawFluid instanceof FluidStack fluid && !fluid.isEmpty()) {
                resolvedFluid = fluid;
                if (fluidRemaining <= 0L) {
                    fluidRemaining = Math.multiplyExact(totalCombs, fluid.getAmount());
                }
            }
        } catch (NoSuchMethodException ignored) {
            // 无 getFluidOutputs 时仅使用 fluidOutput 字段
        } catch (ReflectiveOperationException | ArithmeticException ex) {
            ae2lunyi.LOGGER.debug("Could not read CentrifugeRecipe.getFluidOutputs()", ex);
            return false;
        }

        for (GenericStack output : patternOutputs) {
            long need = output.amount();
            if (need <= 0L) {
                return false;
            }
            if (output.what() instanceof AEItemKey itemKey) {
                ItemStack outStack = itemKey.toStack(1);
                need = consumeExact(itemBuckets, outStack, need);
                if (need > 0L && outStack.getComponentsPatch().isEmpty()) {
                    need = consumeByIngredient(itemBuckets, outStack, need);
                }
                if (need > 0L) {
                    return false;
                }
            } else if (output.what() instanceof AEFluidKey fluidKey) {
                FluidStack outFluid = fluidKey.toStack(1);
                boolean fluidMatches = (fluidIngredient != null && fluidIngredient.test(outFluid))
                        || (!resolvedFluid.isEmpty() && FluidStack.isSameFluidSameComponents(resolvedFluid, outFluid));
                if (!fluidMatches || need > fluidRemaining) {
                    return false;
                }
                fluidRemaining -= need;
            } else {
                return false;
            }
        }
        return true;
    }

    private static void mergeBucket(List<ItemBucket> buckets, ItemStack stack,
                                    @Nullable Ingredient ingredient, long capacity) {
        for (ItemBucket existing : buckets) {
            if (ItemStack.isSameItemSameComponents(existing.stack, stack)) {
                existing.remaining = Math.addExact(existing.remaining, capacity);
                return;
            }
        }
        buckets.add(new ItemBucket(stack, ingredient, capacity));
    }

    private static long consumeExact(List<ItemBucket> buckets, ItemStack target, long need) {
        for (ItemBucket bucket : buckets) {
            if (bucket.remaining <= 0L) {
                continue;
            }
            if (ItemStack.isSameItemSameComponents(bucket.stack, target)) {
                long take = Math.min(bucket.remaining, need);
                bucket.remaining -= take;
                need -= take;
                if (need == 0L) {
                    return 0L;
                }
            }
        }
        return need;
    }

    private static long consumeByIngredient(List<ItemBucket> buckets, ItemStack target, long need) {
        for (ItemBucket bucket : buckets) {
            if (bucket.remaining <= 0L || bucket.ingredient == null
                    || !bucket.stack.getComponentsPatch().isEmpty()) {
                continue;
            }
            if (bucket.ingredient.test(target)) {
                long take = Math.min(bucket.remaining, need);
                bucket.remaining -= take;
                need -= take;
                if (need == 0L) {
                    return 0L;
                }
            }
        }
        return need;
    }

    private static int readMax(@Nullable Object chancedOutput) throws ReflectiveOperationException {
        if (chancedOutput == null) {
            return 0;
        }
        Object value = chancedOutput.getClass().getMethod("max").invoke(chancedOutput);
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static @Nullable Ingredient readIngredient(@Nullable Object chancedOutput) {
        if (chancedOutput == null) {
            return null;
        }
        try {
            Object value = chancedOutput.getClass().getMethod("ingredient").invoke(chancedOutput);
            return value instanceof Ingredient ingredient ? ingredient : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
