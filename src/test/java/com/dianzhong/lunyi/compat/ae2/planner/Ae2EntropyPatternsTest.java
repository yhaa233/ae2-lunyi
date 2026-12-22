package com.dianzhong.lunyi.compat.ae2.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.compat.jei.AstralJeiRecipe;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;

class Ae2EntropyPatternsTest {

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
    void validatesBlockToFluidFluidToBlockDropsAndBatchScaling() {
        var stoneToLava = new Ae2EntropyPatterns.NormalizedRecipe(
                ResourceLocation.fromNamespaceAndPath("ftb", "ae2/lava"),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.item(ResourceLocation.parse("minecraft:stone")), 1L),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.fluid(ResourceLocation.parse("minecraft:lava")), 1000L));
        var waterToIce = new Ae2EntropyPatterns.NormalizedRecipe(
                ResourceLocation.fromNamespaceAndPath("ae2", "entropy/cool/water_ice"),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.fluid(ResourceLocation.parse("minecraft:water")), 1000L),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.item(ResourceLocation.parse("minecraft:ice")), 1L));
        var waterToSnowball = new Ae2EntropyPatterns.NormalizedRecipe(
                ResourceLocation.fromNamespaceAndPath("ae2", "entropy/cool/flowing_water_snowball"),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.fluid(ResourceLocation.parse("minecraft:water")), 1000L),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.item(ResourceLocation.parse("minecraft:snowball")), 1L));
        List<Ae2EntropyPatterns.NormalizedRecipe> recipes = List.of(stoneToLava, waterToIce, waterToSnowball);

        // 1 石头 -> 1000 mB 岩浆
        var p1 = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.STONE), 1L)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.LAVA), 1000L)));
        assertEquals(stoneToLava.id(), Ae2EntropyPatterns.match(p1, recipes));

        // 64 石头 -> 64000 mB 岩浆（批处理缩放）
        var pBatch = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.STONE), 64L)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.LAVA), 64000L)));
        assertEquals(stoneToLava.id(), Ae2EntropyPatterns.match(pBatch, recipes));

        // 拆分槽位：32 + 32 石头 -> 64000 mB 岩浆
        var pSplit = mockPattern(
                List.of(
                        new GenericStack(AEItemKey.of(Items.STONE), 32L),
                        new GenericStack(AEItemKey.of(Items.STONE), 32L)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.LAVA), 64000L)));
        assertEquals(stoneToLava.id(), Ae2EntropyPatterns.match(pSplit, recipes));

        // 1000 mB 水 -> 1 冰
        var pFluidToBlock = mockPattern(
                List.of(new GenericStack(AEFluidKey.of(Fluids.WATER), 1000L)),
                List.of(new GenericStack(AEItemKey.of(Items.ICE), 1L)));
        assertEquals(waterToIce.id(), Ae2EntropyPatterns.match(pFluidToBlock, recipes));

        // 流动水归一化为水源 -> 雪球
        var pFlowing = mockPattern(
                List.of(new GenericStack(AEFluidKey.of(Fluids.FLOWING_WATER), 2000L)),
                List.of(new GenericStack(AEItemKey.of(Items.SNOWBALL), 2L)));
        assertEquals(waterToSnowball.id(), Ae2EntropyPatterns.match(pFlowing, recipes));

        // 超领拦截：1 石头 -> 2000 mB 岩浆
        var pOver = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.STONE), 1L)),
                List.of(new GenericStack(AEFluidKey.of(Fluids.LAVA), 2000L)));
        assertNull(Ae2EntropyPatterns.match(pOver, recipes));

        // 夹带无关产物拦截：1 石头 -> 1000 mB 岩浆 + 1 钻石
        var pSmuggle = mockPattern(
                List.of(new GenericStack(AEItemKey.of(Items.STONE), 1L)),
                List.of(
                        new GenericStack(AEFluidKey.of(Fluids.LAVA), 1000L),
                        new GenericStack(AEItemKey.of(Items.DIAMOND), 1L)));
        assertNull(Ae2EntropyPatterns.match(pSmuggle, recipes));
    }

    @Test
    void exportsEntropyRecipesToAstralJeiFormat() {
        var stoneToLava = new Ae2EntropyPatterns.NormalizedRecipe(
                ResourceLocation.fromNamespaceAndPath("ftb", "ae2/lava"),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.item(ResourceLocation.parse("minecraft:stone")), 1L),
                Map.of(Ae2EntropyPatterns.ResourceKeyRef.fluid(ResourceLocation.parse("minecraft:lava")), 1000L));
        List<AstralJeiRecipe> jei = Ae2EntropyPatterns.toJeiRecipes(List.of(stoneToLava));
        assertEquals(1, jei.size());
        AstralJeiRecipe r = jei.getFirst();
        assertEquals("ftb:ae2/lava", r.id());
        assertEquals(Ae2EntropyPatterns.RECIPE_TYPE_ID, r.type());
        assertFalse(r.multiblock());
        assertEquals(List.of("minecraft:stone"), r.inputs().getFirst().ids());
        assertEquals(1L, r.inputs().getFirst().amount());
        assertEquals("minecraft:lava", r.outputs().getFirst().id());
        assertEquals(1000L, r.outputs().getFirst().amount());
    }
}
