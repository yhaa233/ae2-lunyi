package com.dianzhong.lunyi.compat.ae2.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.compat.jei.AstralJeiRecipe;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class Ae2csGrowthPatternsTest {

    private static IPatternDetails mockPattern(List<GenericStack> inputs, List<GenericStack> outputs) {
        IPatternDetails pattern = mock(IPatternDetails.class);
        IPatternDetails.IInput[] wrapped = new IPatternDetails.IInput[inputs.size()];
        for (int i = 0; i < inputs.size(); i++) {
            GenericStack st = inputs.get(i);
            IPatternDetails.IInput in = mock(IPatternDetails.IInput.class);
            when(in.getPossibleInputs()).thenReturn(new GenericStack[]{st});
            when(in.getMultiplier()).thenReturn(1L);
            wrapped[i] = in;
        }
        when(pattern.getInputs()).thenReturn(wrapped);
        when(pattern.getOutputs()).thenReturn(outputs);
        return pattern;
    }

    @Test
    void validatesSingleBatchAndSplitSeedGrowthAndRejectsOverclaim() {
        Map<Item, Item> seeds = Map.of(Items.WHEAT_SEEDS, Items.DIAMOND);

        // 1 种子 -> 1 高纯水晶
        var single = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 1L)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 1L)));
        var res1 = Ae2csGrowthPatterns.match(single, seeds::get);
        assertNotNull(res1);
        assertEquals(RecipeValidator.Check.OK, res1.verdict());

        // 64 种子 -> 64 高纯水晶（批处理样板）
        var batch = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 64L)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 64L)));
        var res64 = Ae2csGrowthPatterns.match(batch, seeds::get);
        assertNotNull(res64);
        assertEquals(RecipeValidator.Check.OK, res64.verdict());

        // 多槽叠加：8 + 8 -> 16
        var split = mockPattern(
                List.of(
                        new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 8L),
                        new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 8L)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 16L)));
        var resSplit = Ae2csGrowthPatterns.match(split, seeds::get);
        assertNotNull(resSplit);
        assertEquals(RecipeValidator.Check.OK, resSplit.verdict());

        // 超领伪造：1 种子 -> 2 高纯水晶，必须判为 STALE
        var overclaim = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 1L)),
                List.of(new GenericStack(AEItemKey.of(Items.DIAMOND), 2L)));
        var resOver = Ae2csGrowthPatterns.match(overclaim, seeds::get);
        assertNotNull(resOver);
        assertEquals(RecipeValidator.Check.STALE, resOver.verdict());

        // 非匹配输出返回 null，交回常规校验
        var wrongOut = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.WHEAT_SEEDS), 1L)),
                List.of(new GenericStack(AEItemKey.of(Items.EMERALD), 1L)));
        assertNull(Ae2csGrowthPatterns.match(wrongOut, seeds::get));
    }

    @Test
    void collectsJeiRecipesForGrowthChamberSeedsAndLocalizesSourceType() {
        Map<Item, Item> seeds = Map.of(Items.WHEAT_SEEDS, Items.DIAMOND);
        List<AstralJeiRecipe> recipes = Ae2csGrowthPatterns.collectJeiRecipes(seeds::get);
        assertEquals(1, recipes.size());
        AstralJeiRecipe r = recipes.getFirst();
        assertEquals("ae2cs:crystal_growth/wheat_seeds", r.id());
        assertEquals(Ae2csGrowthPatterns.RECIPE_TYPE_ID, r.type());
        assertFalse(r.multiblock());
        assertEquals(List.of("minecraft:wheat_seeds"), r.inputs().getFirst().ids());
        assertEquals(1L, r.inputs().getFirst().amount());
        assertEquals("minecraft:diamond", r.outputs().getFirst().id());
        assertEquals(1L, r.outputs().getFirst().amount());
    }
}
