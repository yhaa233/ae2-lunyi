package com.dianzhong.lunyi.compat.jei;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import mezz.jei.api.recipe.IRecipeManager;
import org.junit.jupiter.api.Test;

class AstralJeiSyncTest {

    @Test
    void rotaryDirectionsResolveFluidAndChemicalSidesCorrectly() {
        assertFalse(AstralJeiCategory.inputPreferChemical("mekanism:rotary_fluid_to_chemical"));
        assertTrue(AstralJeiCategory.outputPreferChemical("mekanism:rotary_fluid_to_chemical"));

        assertTrue(AstralJeiCategory.inputPreferChemical("mekanism:rotary_chemical_to_fluid"));
        assertFalse(AstralJeiCategory.outputPreferChemical("mekanism:rotary_chemical_to_fluid"));
    }

    @Test
    void incrementalRefreshNeverHidesUnchangedRecipesAndReplacesModifiedOnes() {
        AstralJeiRecipe unchanged = new AstralJeiRecipe(
                "minecraft:iron_ingot_from_blasting",
                "minecraft:blasting",
                List.of(new AstralJeiRecipe.SlotEntry(List.of("minecraft:raw_iron"), 1)),
                List.of(new AstralJeiRecipe.OutputEntry("minecraft:iron_ingot", 1)),
                false);
        AstralJeiRecipe oldSmithing = new AstralJeiRecipe(
                "minecraft:netherite_sword_smithing",
                "minecraft:smithing_transform",
                List.of(new AstralJeiRecipe.SlotEntry(List.of("minecraft:diamond_sword"), 1)),
                List.of(new AstralJeiRecipe.OutputEntry("minecraft:netherite_sword", 1)),
                false);
        AstralJeiRecipe patchedSmithing = new AstralJeiRecipe(
                "minecraft:netherite_sword_smithing",
                "minecraft:smithing_transform",
                List.of(
                        new AstralJeiRecipe.SlotEntry(List.of("minecraft:diamond_sword"), 1),
                        new AstralJeiRecipe.SlotEntry(List.of("minecraft:netherite_upgrade_smithing_template"), 1),
                        new AstralJeiRecipe.SlotEntry(List.of("minecraft:netherite_ingot"), 1)),
                List.of(new AstralJeiRecipe.OutputEntry("minecraft:netherite_sword", 1)),
                false);

        IRecipeManager manager = mock(IRecipeManager.class);
        AstralJeiSync.syncCategoryRecipes(
                manager,
                AstralJeiCategory.NORMAL_TYPE,
                List.of(unchanged, oldSmithing),
                List.of(unchanged, patchedSmithing),
                true);

        // 只隐藏旧版 smithing，绝不隐藏未变化的 unchanged
        verify(manager).hideRecipes(AstralJeiCategory.NORMAL_TYPE, List.of(oldSmithing));
        verify(manager).addRecipes(AstralJeiCategory.NORMAL_TYPE, List.of(patchedSmithing));
        verify(manager).unhideRecipes(AstralJeiCategory.NORMAL_TYPE, List.of(patchedSmithing));
        verifyNoMoreInteractions(manager);
    }
}
