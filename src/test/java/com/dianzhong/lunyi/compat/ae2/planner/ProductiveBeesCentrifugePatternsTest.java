package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductiveBeesCentrifugePatternsTest {

    /** 模拟 Productive Bees 的 TagOutputRecipe$ChancedOutput。 */
    public record FakeChancedOutput(Ingredient ingredient, int min, int max, float chance) {}

    /** 模拟 Productive Bees 的 CentrifugeRecipe：只从 RecipeInput 槽 1 读取并做组件精确匹配。 */
    public static final class FakeCentrifugeRecipe implements Recipe<RecipeInput> {
        public final ItemStack expectedInput;
        public final SizedFluidIngredient fluidOutput;
        private final Map<ItemStack, FakeChancedOutput> outputs;
        private final FluidStack resolvedFluid;

        FakeCentrifugeRecipe(ItemStack expectedInput, Map<ItemStack, FakeChancedOutput> outputs,
                             FluidStack resolvedFluid) {
            this.expectedInput = expectedInput;
            this.outputs = outputs;
            this.resolvedFluid = resolvedFluid;
            this.fluidOutput = resolvedFluid.isEmpty()
                    ? null
                    : SizedFluidIngredient.of(resolvedFluid);
        }

        public Map<ItemStack, FakeChancedOutput> getRecipeOutputs() {
            return outputs;
        }

        public FluidStack getFluidOutputs() {
            return resolvedFluid;
        }

        @Override
        public boolean matches(RecipeInput input, Level level) {
            return ItemStack.isSameItemSameComponents(input.getItem(1), expectedInput);
        }

        @Override
        public ItemStack assemble(RecipeInput input, HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return false;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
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

    private static ItemStack taggedComb(String beeType) {
        ItemStack stack = new ItemStack(Items.HONEYCOMB);
        CompoundTag tag = new CompoundTag();
        tag.putString("bee_type", beeType);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static IPatternDetails pattern(List<GenericStack> inputs, List<GenericStack> outputs) {
        IPatternDetails details = mock(IPatternDetails.class);
        IPatternDetails.IInput[] array = new IPatternDetails.IInput[inputs.size()];
        for (int i = 0; i < inputs.size(); i++) {
            GenericStack stack = inputs.get(i);
            IPatternDetails.IInput in = mock(IPatternDetails.IInput.class);
            when(in.getPossibleInputs()).thenReturn(new GenericStack[]{stack});
            when(in.getMultiplier()).thenReturn(1L);
            array[i] = in;
        }
        when(details.getInputs()).thenReturn(array);
        when(details.getOutputs()).thenReturn(outputs);
        return details;
    }

    @Test
    void matchesSingleCombWithItemsFluidByproductOmissionAndBatchScaling() {
        Level level = mock(Level.class);
        ItemStack ironComb = taggedComb("productivebees:iron");
        ItemStack diamondComb = taggedComb("productivebees:diamond");

        Map<ItemStack, FakeChancedOutput> ironOutputs = new LinkedHashMap<>();
        ironOutputs.put(new ItemStack(Items.RAW_IRON),
                new FakeChancedOutput(Ingredient.of(Items.RAW_IRON), 1, 2, 0.5F));
        ironOutputs.put(new ItemStack(Items.HONEY_BOTTLE),
                new FakeChancedOutput(Ingredient.of(Items.HONEY_BOTTLE), 1, 1, 1.0F));
        ResourceLocation ironId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/honeycomb_iron");
        var ironHolder = new RecipeHolder<>(ironId,
                new FakeCentrifugeRecipe(ironComb, ironOutputs, new FluidStack(Fluids.WATER, 100)));

        Map<ItemStack, FakeChancedOutput> diamondOutputs = new LinkedHashMap<>();
        diamondOutputs.put(new ItemStack(Items.DIAMOND),
                new FakeChancedOutput(Ingredient.of(Items.DIAMOND), 1, 1, 0.25F));
        ResourceLocation diamondId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/honeycomb_diamond");
        var diamondHolder = new RecipeHolder<>(diamondId,
                new FakeCentrifugeRecipe(diamondComb, diamondOutputs, new FluidStack(Fluids.LAVA, 100)));

        List<RecipeHolder<?>> recipes = List.of(ironHolder, diamondHolder);

        // 1. 单蜜脾：主产物 + 副产物 + 流体（按 max 上限）
        var fullPattern = pattern(
                List.of(new GenericStack(AEItemKey.of(ironComb), 1)),
                List.of(
                        new GenericStack(AEItemKey.of(Items.RAW_IRON), 2),
                        new GenericStack(AEItemKey.of(Items.HONEY_BOTTLE), 1),
                        new GenericStack(AEFluidKey.of(Fluids.WATER), 100)));
        assertEquals(ironId, ProductiveBeesCentrifugePatterns.match(level, fullPattern, recipes));

        // 2. 省略副产物和流体，只留主产物
        var primaryOnly = pattern(
                List.of(new GenericStack(AEItemKey.of(ironComb), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.RAW_IRON), 1)));
        assertEquals(ironId, ProductiveBeesCentrifugePatterns.match(level, primaryOnly, recipes));

        // 3. 只取流体输出
        var fluidOnly = pattern(
                List.of(new GenericStack(AEItemKey.of(diamondComb), 1)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.LAVA), 100)));
        assertEquals(diamondId, ProductiveBeesCentrifugePatterns.match(level, fluidOnly, recipes));

        // 4. 批处理放大（4 蜜脾 -> 1 钻石，或 4 蜜脾 -> 4 钻石）
        var scaledDiamond = pattern(
                List.of(new GenericStack(AEItemKey.of(diamondComb), 4)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 4)));
        assertEquals(diamondId, ProductiveBeesCentrifugePatterns.match(level, scaledDiamond, recipes));

        // 5. 错误蜜蜂组件（铁蜜脾试图出钻石）：必须拒绝
        var wrongBee = pattern(
                List.of(new GenericStack(AEItemKey.of(ironComb), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, wrongBee, recipes));

        // 6. 夹带无关副产物：必须拒绝
        var smuggled = pattern(
                List.of(new GenericStack(AEItemKey.of(ironComb), 1)),
                List.of(
                        new GenericStack(AEItemKey.of(Items.RAW_IRON), 1),
                        new GenericStack(AEItemKey.of(Items.DIAMOND), 1)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, smuggled, recipes));

        // 7. 拆分槽位重复索取超额产物（1 钻石脾要 1+1=2 钻石）：必须拒绝
        var splitOverclaim = pattern(
                List.of(new GenericStack(AEItemKey.of(diamondComb), 1)),
                List.of(
                        new GenericStack(AEItemKey.of(Items.DIAMOND), 1),
                        new GenericStack(AEItemKey.of(Items.DIAMOND), 1)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, splitOverclaim, recipes));
    }

    @Test
    void matchesCombBlockAtFourTimesScaleAndRejectsOverclaim() {
        Level level = mock(Level.class);
        Map<ItemStack, FakeChancedOutput> vanillaOutputs = new LinkedHashMap<>();
        vanillaOutputs.put(new ItemStack(Items.SUGAR),
                new FakeChancedOutput(Ingredient.of(Items.SUGAR), 1, 1, 1.0F));
        ResourceLocation vanillaId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/honeycomb");
        var vanillaHolder = new RecipeHolder<>(vanillaId,
                new FakeCentrifugeRecipe(new ItemStack(Items.HONEYCOMB), vanillaOutputs,
                        new FluidStack(Fluids.WATER, 100)));
        List<RecipeHolder<?>> recipes = List.of(vanillaHolder);

        // 1 蜜脾块 = 4 蜜脾 -> 最多 4 物品 + 400mB 流体
        var validBlock = pattern(
                List.of(new GenericStack(AEItemKey.of(Items.HONEYCOMB_BLOCK), 1)),
                List.of(
                        new GenericStack(AEItemKey.of(Items.SUGAR), 4),
                        new GenericStack(AEFluidKey.of(Fluids.WATER), 400)));
        assertEquals(vanillaId, ProductiveBeesCentrifugePatterns.match(level, validBlock, recipes));

        // 物品超额（5 > 4）拒绝
        var overItem = pattern(
                List.of(new GenericStack(AEItemKey.of(Items.HONEYCOMB_BLOCK), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.SUGAR), 5)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, overItem, recipes));

        // 流体超额（401 > 400）拒绝
        var overFluid = pattern(
                List.of(new GenericStack(AEItemKey.of(Items.HONEYCOMB_BLOCK), 1)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.WATER), 401)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, overFluid, recipes));
    }

    @Test
    void directCombBlockRecipeDoesNotFallbackToFourTimesSingleComb() {
        Level level = mock(Level.class);
        Map<ItemStack, FakeChancedOutput> singleOutputs = Map.of(
                new ItemStack(Items.BLAZE_POWDER),
                new FakeChancedOutput(Ingredient.of(Items.BLAZE_POWDER), 1, 1, 1.0F));
        Map<ItemStack, FakeChancedOutput> blockOutputs = Map.of(
                new ItemStack(Items.BLAZE_ROD),
                new FakeChancedOutput(Ingredient.of(Items.BLAZE_ROD), 1, 1, 0.5F));

        ResourceLocation singleId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/comb_single");
        ResourceLocation blockId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/comb_block");
        List<RecipeHolder<?>> recipes = List.of(
                new RecipeHolder<>(singleId, new FakeCentrifugeRecipe(
                        new ItemStack(Items.HONEYCOMB), singleOutputs, new FluidStack(Fluids.LAVA, 100))),
                new RecipeHolder<>(blockId, new FakeCentrifugeRecipe(
                        new ItemStack(Items.HONEYCOMB_BLOCK), blockOutputs, new FluidStack(Fluids.LAVA, 100))));

        // 直接蜜块配方：1 块 -> 1 烈焰棒（合法）
        var validDirect = pattern(
                List.of(new GenericStack(AEItemKey.of(Items.HONEYCOMB_BLOCK), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.BLAZE_ROD), 1)));
        assertEquals(blockId, ProductiveBeesCentrifugePatterns.match(level, validDirect, recipes));

        // 直接蜜块配方不得享受 4 倍放大（1 块 -> 4 烈焰棒，拒绝）
        var overDirect = pattern(
                List.of(new GenericStack(AEItemKey.of(Items.HONEYCOMB_BLOCK), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.BLAZE_ROD), 4)));
        assertNull(ProductiveBeesCentrifugePatterns.match(level, overDirect, recipes));
    }

    @Test
    void matchesTagOutputVariantWhenIngredientCoversOutput() {
        Level level = mock(Level.class);
        ItemStack comb = taggedComb("productivebees:brass");
        // 假设首选栈是 GOLD_NUGGET，但标签 Ingredient 同时包含 IRON_NUGGET
        Map<ItemStack, FakeChancedOutput> outputs = Map.of(
                new ItemStack(Items.GOLD_NUGGET),
                new FakeChancedOutput(Ingredient.of(Items.GOLD_NUGGET, Items.IRON_NUGGET), 4, 6, 1.0F));
        ResourceLocation brassId = ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge/honeycomb_brass");
        List<RecipeHolder<?>> recipes = List.of(
                new RecipeHolder<>(brassId, new FakeCentrifugeRecipe(comb, outputs, FluidStack.EMPTY)));

        var altVariant = pattern(
                List.of(new GenericStack(AEItemKey.of(comb), 1)),
                List.of(new GenericStack(AEItemKey.of(Items.IRON_NUGGET), 6)));
        assertEquals(brassId, ProductiveBeesCentrifugePatterns.match(level, altVariant, recipes));
    }
}
