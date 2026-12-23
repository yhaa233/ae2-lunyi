package com.dianzhong.lunyi.compat.ae2.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CompressorAndCountedPatternValidatorTest {

    @AfterEach
    void tearDown() {
        RecipeValidator.clearCache();
    }

    /** 模拟 Extended Crafting 量子压缩机配方（getIngredients + getInputCount + getCatalyst）。 */
    public static final class CompressorRecipe implements Recipe<RecipeInput> {
        private final Ingredient input;
        private final int inputCount;
        private final ItemStack catalyst;
        private final ItemStack output;

        CompressorRecipe(Ingredient input, int inputCount, ItemStack catalyst, ItemStack output) {
            this.input = input;
            this.inputCount = inputCount;
            this.catalyst = catalyst;
            this.output = output;
        }

        public int getInputCount() {
            return inputCount;
        }

        public ItemStack getCatalyst() {
            return catalyst;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return NonNullList.of(Ingredient.EMPTY, input);
        }

        @Override
        public boolean matches(RecipeInput inv, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(RecipeInput inv, HolderLookup.Provider registries) {
            return output.copy();
        }

        @Override
        public boolean canCraftInDimensions(int w, int h) {
            return true;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return output.copy();
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return null;
        }

        @Override
        public RecipeType<?> getType() {
            return null;
        }
    }

    /** 模拟带 SizedIngredient 与流体输入的普通机器配方。 */
    public static final class FakeFluidPressRecipe implements Recipe<RecipeInput> {
        private final SizedIngredient itemInput;
        private final FluidStack fluidInput;
        private final ItemStack output;

        FakeFluidPressRecipe(SizedIngredient itemInput, FluidStack fluidInput, ItemStack output) {
            this.itemInput = itemInput;
            this.fluidInput = fluidInput;
            this.output = output;
        }

        public SizedIngredient getInput() {
            return itemInput;
        }

        public FluidStack getFluidInput() {
            return fluidInput;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return NonNullList.of(Ingredient.EMPTY, itemInput.ingredient());
        }

        @Override
        public boolean matches(RecipeInput inv, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(RecipeInput inv, HolderLookup.Provider registries) {
            return output.copy();
        }

        @Override
        public boolean canCraftInDimensions(int w, int h) {
            return true;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return output.copy();
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return null;
        }

        @Override
        public RecipeType<?> getType() {
            return null;
        }
    }

    @Test
    void blocksOneItemPlusCatalystCompressorExploitAndAcceptsFullCount() {
        ItemStack coalSingularity = namedSingularity("coal");
        ItemStack diamondSingularity = namedSingularity("diamond");
        ItemStack catalyst = new ItemStack(Items.NETHER_STAR);

        CompressorRecipe coalRecipe = new CompressorRecipe(
                Ingredient.of(Items.COAL), 10000, catalyst, coalSingularity);
        CompressorRecipe diamondRecipe = new CompressorRecipe(
                Ingredient.of(Items.DIAMOND), 10000, catalyst, diamondSingularity);
        CompressorRecipe smallIronRecipe = new CompressorRecipe(
                Ingredient.of(Items.IRON_INGOT), 500, catalyst, namedSingularity("iron"));

        ResourceLocation coalId = ResourceLocation.fromNamespaceAndPath("extendedcrafting", "coal_singularity");
        ResourceLocation diamondId = ResourceLocation.fromNamespaceAndPath("extendedcrafting", "diamond_singularity");
        ResourceLocation ironId = ResourceLocation.fromNamespaceAndPath("extendedcrafting", "iron_singularity");

        RecipeHolder<?> coalHolder = new RecipeHolder<>(coalId, coalRecipe);
        RecipeHolder<?> diamondHolder = new RecipeHolder<>(diamondId, diamondRecipe);
        RecipeHolder<?> ironHolder = new RecipeHolder<>(ironId, smallIronRecipe);

        Level level = mockLevelWithRecipes(List.of(coalHolder, diamondHolder, ironHolder));

        // 1. 漏洞复现：原量子压缩配方 1 煤炭 + 1 催化剂 -> 1 煤炭奇点，必须拦截！
        IPatternDetails onePlusCatalyst = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1),
                        new GenericStack(AEItemKey.of(Items.COAL), 1)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, onePlusCatalyst));

        // 2. 不足数量：9999 煤炭 -> 1 煤炭奇点，必须拦截！
        IPatternDetails shortCount = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 9999)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, shortCount));

        // 3. 合法星渊仪样板：10000 煤炭 -> 1 煤炭奇点，必须放行
        IPatternDetails validTenThousand = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 10000)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, validTenThousand));

        // 4. 带催化剂的合法样板：10000 煤炭 + 1 催化剂 -> 1 煤炭奇点，放行
        IPatternDetails validWithCatalyst = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1),
                        new GenericStack(AEItemKey.of(Items.COAL), 10000)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, validWithCatalyst));

        // 5. 按比例放大的合法样板：20000 煤炭 -> 2 煤炭奇点，放行
        IPatternDetails validScaled = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 20000)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 2)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, validScaled));

        // 6. 超额声明：10000 煤炭 -> 2 煤炭奇点，必须拦截！
        IPatternDetails overclaim = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 10000)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 2)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, overclaim));

        // 7. 夹带催化剂作为副产物：10000 煤炭 + 1 催化剂 -> 1 煤炭奇点 + 1 催化剂，必须拦截！
        IPatternDetails smuggleCatalyst = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1),
                        new GenericStack(AEItemKey.of(Items.COAL), 10000)),
                List.of(new GenericStack(AEItemKey.of(coalSingularity), 1),
                        new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, smuggleCatalyst));

        // 8. 奇点组件狸猫换太子：10000 煤炭 -> 1 钻石奇点，必须拦截！
        IPatternDetails wrongSingularity = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 10000)),
                List.of(new GenericStack(AEItemKey.of(diamondSingularity), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, wrongSingularity));

        // 9. 小数量压缩配方（<= 4096）：1 铁 + 1 催化剂 拦截，500 铁 放行
        ItemStack ironSingularity = namedSingularity("iron");
        IPatternDetails smallExploit = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1),
                        new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1)),
                List.of(new GenericStack(AEItemKey.of(ironSingularity), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, smallExploit));

        IPatternDetails smallValid = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.IRON_INGOT), 500)),
                List.of(new GenericStack(AEItemKey.of(ironSingularity), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, smallValid));
    }

    @Test
    void enforcesSizedIngredientCountsAndFluidInputsOnGenericMachines() {
        FakeFluidPressRecipe pressRecipe = new FakeFluidPressRecipe(
                SizedIngredient.of(Items.GOLD_INGOT, 8),
                new FluidStack(Fluids.WATER, 1000),
                new ItemStack(Items.GOLD_BLOCK, 1));
        RecipeHolder<?> holder = new RecipeHolder<>(
                ResourceLocation.fromNamespaceAndPath("test", "fluid_press"), pressRecipe);
        Level level = mockLevelWithRecipes(List.of(holder));

        // 1. 仅 1 金锭（旧逻辑丢弃 SizedIngredient 数量且忽略流体）-> 拦截
        IPatternDetails oneGold = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_INGOT), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_BLOCK), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, oneGold));

        // 2. 8 金锭但缺少 1000mB 水 -> 拦截
        IPatternDetails missingWater = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_INGOT), 8)),
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_BLOCK), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, missingWater));

        // 3. 8 金锭 + 1000mB 水 -> 放行
        IPatternDetails valid = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_INGOT), 8),
                        new GenericStack(AEFluidKey.of(Fluids.WATER), 1000)),
                List.of(new GenericStack(AEItemKey.of(Items.GOLD_BLOCK), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, valid));
    }

    /** 模拟 Re-Avaritia ShapelessTableCraftingRecipe -> InfinityCatalystCraftRecipe 惰性填充模式。 */
    public static class FakeShapelessTableRecipe implements Recipe<RecipeInput> {
        public final NonNullList<Ingredient> inputs;
        public final ItemStack result;

        FakeShapelessTableRecipe(NonNullList<Ingredient> inputs, ItemStack result) {
            this.inputs = inputs;
            this.result = result;
        }

        public NonNullList<Ingredient> getInputs() {
            return this.inputs;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return this.inputs;
        }

        @Override
        public boolean matches(RecipeInput inv, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(RecipeInput inv, HolderLookup.Provider registries) {
            return result.copy();
        }

        @Override
        public boolean canCraftInDimensions(int w, int h) {
            return true;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return result;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return null;
        }

        @Override
        public RecipeType<?> getType() {
            return null;
        }
    }

    public static final class FakeLazyInfinityCatalystRecipe extends FakeShapelessTableRecipe {
        private final NonNullList<Ingredient> originalInputs;
        private boolean loaded;

        FakeLazyInfinityCatalystRecipe(NonNullList<Ingredient> originalInputs, ItemStack result) {
            super(NonNullList.create(), result);
            this.originalInputs = originalInputs;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            if (!loaded) {
                super.getIngredients().clear();
                super.getIngredients().addAll(originalInputs);
                loaded = true;
            }
            return super.getIngredients();
        }
    }

    @Test
    void acceptsSingleSetOfMaterialsForLazyInfinityCatalystAndShapelessTableRecipes() {
        NonNullList<Ingredient> orig = NonNullList.of(
                Ingredient.EMPTY,
                Ingredient.of(Items.DIAMOND),
                Ingredient.of(Items.NETHERITE_INGOT),
                Ingredient.of(Items.NETHER_STAR),
                Ingredient.of(Items.DRAGON_EGG));
        FakeLazyInfinityCatalystRecipe lazyRecipe = new FakeLazyInfinityCatalystRecipe(
                orig, new ItemStack(Items.BEACON, 1));
        RecipeHolder<?> holder = new RecipeHolder<>(
                ResourceLocation.fromNamespaceAndPath("avaritia", "infinity_catalyst_eternal"), lazyRecipe);
        Level level = mockLevelWithRecipes(List.of(holder));

        // 1 份材料必须直接通过（冷态首次校验）
        IPatternDetails oneEach = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1),
                        new GenericStack(AEItemKey.of(Items.NETHERITE_INGOT), 1),
                        new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1),
                        new GenericStack(AEItemKey.of(Items.DRAGON_EGG), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.BEACON), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, oneEach));

        // 热态再次校验同样通过
        RecipeValidator.clearCache();
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, oneEach));

        // 缺少任一材料必须拦截
        IPatternDetails missingOne = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1),
                        new GenericStack(AEItemKey.of(Items.NETHERITE_INGOT), 1),
                        new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.BEACON), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, missingOne));
    }

    @Test
    void slotMatchDeductsConsumedAmountsAcrossDuplicateSlots() {
        List<String> fourCoalSlots = List.of(
                "minecraft:coal#1", "minecraft:coal#1", "minecraft:coal#1", "minecraft:coal#1");
        assertFalse(RecipeValidator.slotMatchScaled(fourCoalSlots, List.of("minecraft:coal#1"), 1L));
        assertFalse(RecipeValidator.slotMatchScaled(fourCoalSlots, List.of("minecraft:coal#3"), 1L));
        assertTrue(RecipeValidator.slotMatchScaled(fourCoalSlots, List.of("minecraft:coal#4"), 1L));

        // 单槽优先消耗，再匹配标签槽
        List<String> mixed = List.of(
                "minecraft:oak_planks|minecraft:birch_planks#2",
                "minecraft:oak_planks#1");
        assertFalse(RecipeValidator.slotMatchScaled(mixed, List.of("minecraft:oak_planks#2"), 1L));
        assertTrue(RecipeValidator.slotMatchScaled(mixed,
                List.of("minecraft:oak_planks#1", "minecraft:birch_planks#2"), 1L));
    }

    private static ItemStack namedSingularity(String variant) {
        ItemStack stack = new ItemStack(Items.ENDER_PEARL, 1);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("singularity:" + variant));
        return stack;
    }

    private static Level mockLevelWithRecipes(List<RecipeHolder<?>> holders) {
        Level level = mock(Level.class);
        net.minecraft.world.item.crafting.RecipeManager manager =
                mock(net.minecraft.world.item.crafting.RecipeManager.class);
        when(level.getRecipeManager()).thenReturn(manager);
        when(level.registryAccess()).thenReturn(RegistryAccess.EMPTY);
        when(manager.getRecipes()).thenReturn(holders);
        for (RecipeHolder<?> holder : holders) {
            doReturn(Optional.of(holder)).when(manager).byKey(holder.id());
        }
        return level;
    }

    private static IPatternDetails processingPattern(List<GenericStack> inputs, List<GenericStack> outputs) {
        IPatternDetails pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput[] arr = new IPatternDetails.IInput[inputs.size()];
        for (int i = 0; i < inputs.size(); i++) {
            GenericStack gs = inputs.get(i);
            arr[i] = new IPatternDetails.IInput() {
                @Override
                public GenericStack[] getPossibleInputs() {
                    return new GenericStack[]{new GenericStack(gs.what(), 1)};
                }

                @Override
                public long getMultiplier() {
                    return gs.amount();
                }

                @Override
                public boolean isValid(AEKey input, Level level) {
                    return input.equals(gs.what());
                }

                @Override
                public AEKey getRemainingKey(AEKey template) {
                    return null;
                }
            };
        }
        when(pattern.getInputs()).thenReturn(arr);
        when(pattern.getOutputs()).thenReturn(outputs);
        when(pattern.getDefinition()).thenReturn(null);
        return pattern;
    }
}
