package com.dianzhong.lunyi.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.compat.CreatIdCompat;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OverloadRecipeTest {
    @AfterEach void reset() { RecipeValidator.clearCache(); }

    @Test void indexOnlyRecipesKeepSeparateHintsForTwoPatternsWithTheSameOutput() {
        var level = mock(Level.class);
        var manager = mock(RecipeManager.class);
        when(level.getRecipeManager()).thenReturn(manager);
        var coal = pattern(level, List.of(stack(Items.COAL, 4)), 1);
        var iron = pattern(level, List.of(stack(Items.IRON_INGOT, 2)), 1);
        try (var index = mockStatic(CreatIdCompat.class)) {
            index.when(() -> CreatIdCompat.producersOf("minecraft:emerald"))
                    .thenReturn(List.of("test:coal", "test:iron"));
            index.when(() -> CreatIdCompat.produces("minecraft:emerald")).thenReturn(true);
            index.when(() -> CreatIdCompat.slotsOf("test:coal")).thenReturn(List.of("minecraft:coal#4"));
            index.when(() -> CreatIdCompat.slotsOf("test:iron")).thenReturn(List.of("minecraft:iron_ingot#2"));
            assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, iron));
            assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, coal));
            RecipeValidator.recipesReloaded();
            clearInvocations(manager);
            assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, iron));
            verify(manager, only()).byKey(ResourceLocation.parse("test:iron"));
            clearInvocations(manager);
            assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, coal));
            verify(manager, only()).byKey(ResourceLocation.parse("test:coal"));
            assertEquals(RecipeValidator.Check.UNKNOWN,
                    RecipeValidator.check(level, pattern(level, List.of(stack(Items.DIRT, 1)), 1)));
        }
    }

    @Test void laterFactoryRecipesAreMatchedAndRecheckedById() throws Exception {
        var pack = Path.of(System.getProperty("packModsDir"));
        try (var jars = Files.newDirectoryStream(pack, "ae2lt-*.jar")) {
            var it = jars.iterator();
            org.junit.jupiter.api.Assumptions.assumeTrue(it.hasNext(), "Requires AE2 Lightning Tech");
            // Load just the recipe API, without starting the mod's unrelated machines or client integrations.
            try (var loader = new URLClassLoader(new URL[]{it.next().toUri().toURL()}, getClass().getClassLoader())) {
                var serializer = (RecipeSerializer<?>) loader.loadClass("com.moakiee.ae2lt.machine.overloadfactory.recipe."
                        + "OverloadProcessingRecipe$Serializer").getConstructor().newInstance();
                var level = mock(Level.class);
                var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
                when(level.registryAccess()).thenReturn(registries);
                var manager = mock(RecipeManager.class);
                when(level.getRecipeManager()).thenReturn(manager);
                for (String name : List.of("overload_alloy", "overload_processor")) {
                    var id = ResourceLocation.parse("ae2lt:overload_processing/" + name);
                    String json;
                    try (var stream = loader.getResourceAsStream("data/ae2lt/recipe/" + id.getPath() + ".json")) {
                        assertNotNull(stream);
                        json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    // Stand-ins for unregistered AE2LT items and the pack's silicon tag in this test world.
                    json = json.replace("ae2lt:" + name + "\"", "minecraft:emerald\"")
                            .replace("ae2lt:overload_crystal_block", "minecraft:quartz_block")
                            .replace("\"tag\": \"c:storage_blocks/silicon\"", "\"item\": \"minecraft:clay\"");
                    var ops = registries.createSerializationContext(JsonOps.INSTANCE);
                    var recipe = serializer.codec().codec().parse(ops, JsonParser.parseString(json)).getOrThrow();
                    var valid = new RecipeHolder<>(id, recipe);
                    var firstId = ResourceLocation.parse("test:first");
                    var other = serializer.codec().codec().parse(ops, JsonParser.parseString(
                            json.replace("minecraft:copper_ingot", "minecraft:coal")
                                    .replace("minecraft:quartz_block", "minecraft:coal"))).getOrThrow();
                    var first = new RecipeHolder<>(firstId, other);
                    when(manager.byKey(firstId)).thenReturn(Optional.of(first));
                    when(manager.byKey(id)).thenReturn(Optional.of(valid));
                    when(manager.getRecipes()).thenReturn(List.of(first, valid));
                    boolean alloy = name.equals("overload_alloy");
                    var inputs = alloy ? List.of(stack(Items.COPPER_INGOT, 9), stack(Items.IRON_INGOT, 9),
                            stack(Items.GOLD_INGOT, 9), stack(Items.AMETHYST_BLOCK, 1), stack(Items.ENDER_EYE, 1),
                            stack(Items.DIAMOND, 3)) : List.of(stack(Items.QUARTZ_BLOCK, 4),
                            stack(Items.REDSTONE_BLOCK, 4), stack(Items.CLAY, 4));
                    int yield = alloy ? 27 : 36;
                    var pattern = pattern(level, inputs, yield);
                    try (var index = mockStatic(CreatIdCompat.class)) {
                        index.when(() -> CreatIdCompat.producersOf("minecraft:emerald"))
                                .thenReturn(List.of(firstId.toString(), id.toString()));
                        clearInvocations(manager);
                        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, pattern));
                        var order = inOrder(manager);
                        order.verify(manager).byKey(firstId);
                        order.verify(manager).byKey(id);
                        RecipeValidator.recipesReloaded();
                        clearInvocations(manager);
                        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, pattern));
                        verify(manager, only()).byKey(id);
                        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, pattern(level, inputs, yield + 1)));
                        var shortInputs = new java.util.ArrayList<>(inputs);
                        var required = inputs.getLast();
                        shortInputs.set(inputs.size() - 1, new GenericStack(required.what(), required.amount() - 1));
                        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, pattern(level, shortInputs, yield)));

                        // Swap the recipes under the two IDs, then remove the remaining match.
                        when(manager.byKey(id)).thenReturn(Optional.of(new RecipeHolder<>(id, other)));
                        when(manager.byKey(firstId)).thenReturn(Optional.of(new RecipeHolder<>(firstId, recipe)));
                        RecipeValidator.recipesReloaded();
                        assertEquals(RecipeValidator.Check.OK, RecipeValidator.check(level, pattern));
                        when(manager.byKey(firstId)).thenReturn(Optional.empty());
                        when(manager.getRecipes()).thenReturn(List.of(new RecipeHolder<>(id, other)));
                        RecipeValidator.recipesReloaded();
                        assertEquals(RecipeValidator.Check.STALE, RecipeValidator.check(level, pattern));
                    }
                    RecipeValidator.clearCache();
                }
            }
        }
    }

    private static GenericStack stack(Item item, int amount) { return new GenericStack(AEItemKey.of(item), amount); }

    private static IPatternDetails pattern(Level level, List<GenericStack> inputs, int amount) {
        var encoded = PatternDetailsHelper.encodeProcessingPattern(inputs, List.of(stack(Items.EMERALD, amount)));
        return PatternDetailsHelper.decodePattern(encoded, level);
    }
}
