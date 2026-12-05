package com.dianzhong.lunyi.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.*;
import cn.howxu.mmcr.api.recipe.*;
import cn.howxu.mmcr.api.recipe.component.DataComponentPredicateSet;
import com.dianzhong.creatid.*;
import com.dianzhong.lunyi.compat.ae2.planner.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MmcrIntegrationTest {
    @Test void spsValidatesConfiguredPoloniumAndDeliversAntimatter() {
        var level = mock(net.minecraft.world.level.Level.class);
        var polonium = me.ramidzkh.mekae2.ae2.MekanismKey.of(new mekanism.api.chemical.ChemicalStack(
                mekanism.common.registries.MekanismChemicals.POLONIUM, 1));
        var antimatter = me.ramidzkh.mekae2.ae2.MekanismKey.of(new mekanism.api.chemical.ChemicalStack(
                mekanism.common.registries.MekanismChemicals.ANTIMATTER, 1));
        int ratio = mekanism.common.config.MekanismConfig.general.spsInputPerAntimatter.getOrDefault();
        var output = new GenericStack(antimatter, 1);
        for (var pair : List.of(new long[]{ratio, 1}, new long[]{ratio - 1, 1}, new long[]{ratio, 2},
                new long[]{ratio * 2L, 2})) {
            var item = appeng.api.crafting.PatternDetailsHelper.encodeProcessingPattern(
                    List.of(new GenericStack(polonium, pair[0])), List.of(new GenericStack(antimatter, pair[1])));
            var details = appeng.api.crafting.PatternDetailsHelper.decodePattern(item, level);
            boolean valid = pair[0] == ratio * pair[1];
            assertEquals(valid ? RecipeValidator.Check.OK : RecipeValidator.Check.STALE, RecipeValidator.check(level, details));
            if (valid) {
                var index = PatternIndex.ofCandidates(Map.of(antimatter, List.of(new PatternIndex.Candidate(details, antimatter, pair[1], true))));
                var plan = CraftPlanner2.plan(output, 10, k -> k.equals(polonium) ? 10L * ratio : 0, index, level, 20);
                assertTrue(plan.success());
                assertEquals(Map.of(polonium, 10L * ratio), plan.baseNeeds());
                assertEquals(Map.of(antimatter, 10L), plan.deliveries());
            }
        }
    }

    @Test void packProcessingPatternsFor256mAndAntimatter() {
        var registry = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var item64 = registry.getOptional(ResourceLocation.parse("ae2omnicells:quantum_omni_cell_component_64m")).orElseThrow();
        var item256 = registry.getOptional(ResourceLocation.parse("ae2omnicells:quantum_omni_cell_component_256m")).orElseThrow();
        var processor = registry.getOptional(ResourceLocation.parse("ae2omnicells:multidimensional_expansion_processor")).orElseThrow();
        var pellet = registry.getOptional(ResourceLocation.parse("mekanism:pellet_antimatter")).orElseThrow();
        var chem = new mekanism.api.chemical.ChemicalStack(mekanism.common.registries.MekanismChemicals.ANTIMATTER, 1000);
        var oxidizer = new mekanism.api.recipes.basic.BasicChemicalOxidizerRecipe(
                mekanism.api.recipes.ingredients.creator.IngredientCreatorAccess.item().from(pellet), chem);
        var holder = new net.minecraft.world.item.crafting.RecipeHolder<>(ResourceLocation.parse("mekanism:processing/lategame/antimatter/from_pellet"), oxidizer);
        var pool = ResourceLocation.parse("mmcr:advanced_component_assembly_machine");
        var id = ResourceLocation.parse("mmcr:quantum_omni_cell_component_256m");
        var basis = MachineRecipeBuilder.recipe(id).recipePool(pool).duration(20).inputEnergy(1_000_000)
                .inputItem(Ingredient.of(Items.REDSTONE), 4).inputItem(Ingredient.of(item64), 1)
                .inputItem(Ingredient.of(processor), 1).outputItem(item256, 1).build();
        RecipeRegistry.replaceDynamic(Map.of(id, MachineRecipe.fromCanonical(id, pool, 20,
                basis.requirements(), List.of(), List.of(), 0, 4, true, true, false, Set.of())), pool::equals);
        var server = mock(MinecraftServer.class);
        var manager = mock(RecipeManager.class);
        when(manager.getRecipes()).thenReturn(List.of(holder));
        when(manager.byKey(holder.id())).thenReturn(Optional.of(holder));
        when(server.getRecipeManager()).thenReturn(manager);
        RecipeIndex.build(server);
        var level = mock(net.minecraft.world.level.Level.class);
        when(level.getRecipeManager()).thenReturn(manager);
        var materials = List.of(new GenericStack(AEItemKey.of(Items.REDSTONE), 4), new GenericStack(AEItemKey.of(item64), 1), new GenericStack(AEItemKey.of(processor), 1));
        var output = new GenericStack(AEItemKey.of(item256), 1);
        var encoded = appeng.api.crafting.PatternDetailsHelper.encodeProcessingPattern(materials, List.of(output));
        var assembly = appeng.api.crafting.PatternDetailsHelper.decodePattern(encoded, level);
        assertNotNull(assembly);
        assertEquals(Map.of(), MmcrPatterns.retained(assembly));
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, assembly));
        var chemical = new GenericStack(me.ramidzkh.mekae2.ae2.MekanismKey.of(chem), 1000);
        var converted = appeng.api.crafting.PatternDetailsHelper.encodeProcessingPattern(
                List.of(new GenericStack(AEItemKey.of(pellet), 1)), List.of(chemical));
        var oxidation = appeng.api.crafting.PatternDetailsHelper.decodePattern(converted, level);
        assertNotNull(oxidation);
        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, oxidation));
        // A repeat order after the old 200-tick expiry must not scan recipes again.
        clearInvocations(manager);
        try (var lifecycle = mockStatic(net.neoforged.neoforge.server.ServerLifecycleHooks.class)) {
            lifecycle.when(net.neoforged.neoforge.server.ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            when(server.getTickCount()).thenReturn(1200);
            assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, oxidation));
            verifyNoInteractions(manager);
        }
        // Exercise the same provider entry point that AE2 calls for the local steps in a mixed order.
        var grid = mock(appeng.api.networking.IGrid.class);
        var core = mock(com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.class);
        var node = mock(appeng.api.networking.IGridNode.class);
        var main = mock(appeng.api.networking.IManagedGridNode.class);
        var networkStorage = mock(appeng.api.networking.storage.IStorageService.class);
        var inventory = mock(appeng.api.storage.MEStorage.class);
        when(core.getLevel()).thenReturn(level);
        when(core.getMainNode()).thenReturn(main);
        when(main.getNode()).thenReturn(node);
        when(node.getGrid()).thenReturn(grid);
        when(grid.getStorageService()).thenReturn(networkStorage);
        when(networkStorage.getInventory()).thenReturn(inventory);
        when(inventory.insert(any(), anyLong(), any(), any())).thenAnswer(call -> call.getArgument(1));
        var provider = new com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider(core);
        try {
            for (var step : List.of(assembly, oxidation)) {
                var supplied = Arrays.stream(step.getInputs()).map(slot -> {
                    var counter = new KeyCounter();
                    var input = slot.getPossibleInputs()[0];
                    counter.add(input.what(), input.amount() * slot.getMultiplier());
                    return counter;
                }).toArray(KeyCounter[]::new);
                assertTrue(provider.pushPattern(step, supplied));
            }
            verifyNoInteractions(inventory);
            com.dianzhong.lunyi.compat.ae2.PendingDeliveries.flush(Long.MAX_VALUE, message -> fail(message));
            verify(inventory).insert(eq(output.what()), eq(1L), eq(appeng.api.config.Actionable.MODULATE), any());
            verify(inventory).insert(eq(chemical.what()), eq(1000L), eq(appeng.api.config.Actionable.MODULATE), any());
            verifyNoMoreInteractions(inventory);
        } finally {
            com.dianzhong.lunyi.compat.ae2.PendingDeliveries.clear();
        }
    }
    @Test void terminalSearchAndDynamicSlots() throws Exception {
        var pattern = mock(IPatternDetails.class);
        var input = mock(IPatternDetails.IInput.class);
        var water = new GenericStack(AEFluidKey.of(Fluids.WATER), 1000);
        var lava = new GenericStack(AEFluidKey.of(Fluids.LAVA), 1000);
        when(input.getPossibleInputs()).thenReturn(new GenericStack[]{water, lava});
        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{input});
        when(pattern.getOutputs()).thenReturn(List.of(new GenericStack(AEItemKey.of(Items.QUARTZ), 1)));
        String text = com.dianzhong.lunyi.compat.ae2.PatternSearchText.withMaterials("石英", pattern);
        for (String term : List.of("石英", "minecraft:water", "minecraft:lava", "minecraft:quartz",
                water.what().getDisplayName().getString().toLowerCase(Locale.ROOT))) assertTrue(text.contains(term), term);
        var inv = new com.dianzhong.lunyi.compat.ae2.PatternListInventory(new ArrayList<>(), null);
        inv.setItemDirect(0, Items.QUARTZ.getDefaultInstance());
        inv.setItemDirect(1, net.minecraft.world.item.ItemStack.EMPTY);
        assertEquals(2, inv.size());
        assertTrue(inv.getStackInSlot(1).isEmpty());
        var menu = Class.forName("appeng.menu.implementations.PatternAccessTermMenu");
        assertTrue(Arrays.stream(menu.getDeclaredMethods()).anyMatch(m -> m.getName().contains("resizeTrackers")));
    }
    @Test void crystalCatalystAndDistillationUseTheEffectiveMmcrRegistry() {
        var id = ResourceLocation.parse("mmcr:test_crystal");
        var pool = ResourceLocation.parse("mmcr:test_pool");
        var def = MachineRecipeBuilder.recipe(id).recipePool(pool).duration(20)
                .inputItem(Ingredient.of(Items.QUARTZ), 1, DataComponentPredicateSet.EMPTY, 0f)
                .inputFluid(Fluids.WATER, 1_000_000)
                .outputItem(Items.QUARTZ, Integer.MAX_VALUE).build();
        var crystal = MachineRecipe.fromCanonical(id, pool, 20, def.requirements(), List.of(), List.of(),
                0, 1, false, true, false, Set.of());
        var id2 = ResourceLocation.parse("mmcr:test_still");
        var still = MachineRecipeBuilder.recipe(id2).recipePool(pool).duration(20)
                .inputFluid(Fluids.WATER, 1_000_000_000).outputFluid(Fluids.LAVA, 100_000_000).build();
        RecipeRegistry.replaceDynamic(Map.of(id, crystal, id2, MachineRecipe.fromCanonical(id2, pool, 20,
                still.requirements(), List.of(), List.of(), 0, 1, false, true, false, Set.of())), pool::equals);
        assertTrue(RecipeRegistry.effectiveSnapshot().containsKey(id));
        var server = mock(MinecraftServer.class);
        var manager = mock(RecipeManager.class);
        when(server.getRecipeManager()).thenReturn(manager);
        RecipeIndex.build(server);
        assertTrue(RecipeIndex.producersOf("minecraft:quartz").contains(id.toString()));
        assertEquals(List.of("minecraft:quartzx2147483647"), RecipeIndex.outputAmountsOf(id.toString()));
        assertEquals(Map.of("item/minecraft:quartz", 1L), MmcrIndex.match(Map.of("fluid/minecraft:water", 1_000_000L, "item/minecraft:quartz", 1L), Map.of("item/minecraft:quartz", (long) Integer.MAX_VALUE)), RecipeIndex.slotsOf(id.toString()).toString());
        assertEquals(Map.of(), MmcrIndex.match(Map.of("fluid/minecraft:water", 1_000_000_000L),
                Map.of("fluid/minecraft:lava", 100_000_000L)));
        assertNull(MmcrIndex.match(Map.of("fluid/minecraft:water", 999_999_999L),
                Map.of("fluid/minecraft:lava", 100_000_000L)));
        var quartz = AEItemKey.of(Items.QUARTZ);
        var water = AEFluidKey.of(Fluids.WATER);
        var out = new GenericStack(quartz, Integer.MAX_VALUE);
        var pattern = mock(IPatternDetails.class);
        var a = input(new GenericStack(quartz, 1));
        var b = input(new GenericStack(water, 1_000_000));
        when(pattern.getInputs()).thenReturn(new IPatternDetails.IInput[]{a,b});
        when(pattern.getOutputs()).thenReturn(List.of(out));
        assertEquals(Map.of(quartz, 1L), MmcrPatterns.retained(pattern));
        var index = PatternIndex.ofCandidates(Map.of(quartz, List.of(new PatternIndex.Candidate(pattern,
                quartz, Integer.MAX_VALUE, true))));
        long request = 2L * Integer.MAX_VALUE;
        var plan = CraftPlanner2.plan(out, request, key -> key.equals(quartz) ? 1L : 2_000_000L, index, null, 512);
        assertTrue(plan.success());
        assertEquals(Map.of(quartz, 1L, water, 2_000_000L), plan.baseNeeds());
        assertEquals(Map.of(quartz, request + 1), plan.deliveries());
        assertFalse(CraftPlanner2.plan(out, request, key -> key.equals(quartz) ? 0L : 2_000_000L,
                index, null, 512).success());
    }
    private IPatternDetails.IInput input(GenericStack value) {
        var in = mock(IPatternDetails.IInput.class);
        when(in.getPossibleInputs()).thenReturn(new GenericStack[]{value});
        when(in.getMultiplier()).thenReturn(1L);
        return in;
    }
}



