package com.dianzhong.lunyi.compat.ae2.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CatalystPatternValidatorTest {

    @AfterEach
    void tearDown() {
        RecipeValidator.clearCache();
    }

    @Test
    void recognizesPhilosophersStoneAndSelfReturningItemsAsCatalysts() {
        assertTrue(RecipeValidator.allCatalyst("projecte:philosophers_stone"));
        assertTrue(RecipeValidator.allCatalyst("mysticalagriculture:master_infusion_crystal"));
        assertFalse(RecipeValidator.allCatalyst("minecraft:coal"));

        ItemStack selfReturning = mock(ItemStack.class);
        when(selfReturning.isEmpty()).thenReturn(false);
        when(selfReturning.getItem()).thenReturn(Items.NETHER_STAR);
        when(selfReturning.hasCraftingRemainingItem()).thenReturn(true);
        when(selfReturning.getCraftingRemainingItem()).thenReturn(new ItemStack(Items.NETHER_STAR));
        assertTrue(RecipeValidator.isSelfReturningCatalyst(selfReturning));

        assertFalse(RecipeValidator.isSelfReturningCatalyst(new ItemStack(Items.WATER_BUCKET)));
        assertFalse(RecipeValidator.isSelfReturningCatalyst(new ItemStack(Items.COAL)));
    }

    @Test
    void processingPatternAcceptsOmittedCatalystAndReturnedRemainderAndBlocksDuplication() {
        ItemStack selfReturning = mock(ItemStack.class);
        when(selfReturning.isEmpty()).thenReturn(false);
        when(selfReturning.getItem()).thenReturn(Items.NETHER_STAR);
        when(selfReturning.hasCraftingRemainingItem()).thenReturn(true);
        when(selfReturning.getCraftingRemainingItem()).thenReturn(new ItemStack(Items.NETHER_STAR));

        Ingredient catalystIng = mock(Ingredient.class);
        when(catalystIng.isEmpty()).thenReturn(false);
        when(catalystIng.getItems()).thenReturn(new ItemStack[]{selfReturning});
        when(catalystIng.test(any())).thenAnswer(inv -> {
            ItemStack st = inv.getArgument(0);
            return st != null && st.is(Items.NETHER_STAR);
        });

        // 配方 1：1 自返还催化剂 + 4 煤炭 -> 1 钻石（模拟贤者之石 + 4 煤炭 -> 炼金煤炭）
        NonNullList<Ingredient> catalystRecipeIngredients = NonNullList.create();
        catalystRecipeIngredients.add(catalystIng);
        for (int i = 0; i < 4; i++) {
            catalystRecipeIngredients.add(Ingredient.of(Items.COAL));
        }
        CraftingRecipe catalystRecipe = new ShapelessRecipe(
                "", CraftingBookCategory.MISC, new ItemStack(Items.DIAMOND, 1), catalystRecipeIngredients);
        RecipeHolder<?> catalystHolder = new RecipeHolder<>(
                ResourceLocation.fromNamespaceAndPath("test", "catalyst_coal"), catalystRecipe);

        // 配方 2：1 水桶 + 4 煤炭 -> 1 绿宝石（水桶有原版合成剩余物：空桶）
        NonNullList<Ingredient> remainderRecipeIngredients = NonNullList.create();
        remainderRecipeIngredients.add(Ingredient.of(Items.WATER_BUCKET));
        for (int i = 0; i < 4; i++) {
            remainderRecipeIngredients.add(Ingredient.of(Items.COAL));
        }
        CraftingRecipe remainderRecipe = new ShapelessRecipe(
                "", CraftingBookCategory.MISC, new ItemStack(Items.EMERALD, 1), remainderRecipeIngredients);
        RecipeHolder<?> remainderHolder = new RecipeHolder<>(
                ResourceLocation.fromNamespaceAndPath("test", "bucket_emerald"), remainderRecipe);

        Level level = mock(Level.class);
        RecipeManager manager = mock(RecipeManager.class);
        when(level.getRecipeManager()).thenReturn(manager);
        when(level.registryAccess()).thenReturn(RegistryAccess.EMPTY);
        when(manager.getRecipes()).thenReturn(List.of(catalystHolder, remainderHolder));

        // 1. 省去不消耗催化剂的处理样板：4 煤炭 -> 1 钻石（合法）
        IPatternDetails omitted = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 4)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, omitted));

        // 2. 输入不含催化剂却试图输出催化剂（防凭空刷取）
        IPatternDetails freeCatalyst = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.COAL), 4)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1),
                        new GenericStack(AEItemKey.of(Items.NETHER_STAR), 1)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, freeCatalyst));

        // 3. 输入带容器物品且输出返还容器剩余物：1 水桶 + 4 煤炭 -> 1 绿宝石 + 1 空桶（合法）
        IPatternDetails returnedBucket = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WATER_BUCKET), 1),
                        new GenericStack(AEItemKey.of(Items.COAL), 4)),
                List.of(new GenericStack(AEItemKey.of(Items.EMERALD), 1),
                        new GenericStack(AEItemKey.of(Items.BUCKET), 1)));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, returnedBucket));

        // 4. 输入 1 个水桶却试图输出 2 个空桶（防翻倍刷取）
        IPatternDetails dupedBucket = processingPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WATER_BUCKET), 1),
                        new GenericStack(AEItemKey.of(Items.COAL), 4)),
                List.of(new GenericStack(AEItemKey.of(Items.EMERALD), 1),
                        new GenericStack(AEItemKey.of(Items.BUCKET), 2)));
        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, dupedBucket));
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
