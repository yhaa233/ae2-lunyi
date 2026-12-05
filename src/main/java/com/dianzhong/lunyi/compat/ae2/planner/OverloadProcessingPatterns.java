package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;

/** AE2LT's generic ingredient list omits counts. Use the factory's own one-craft matcher. */
final class OverloadProcessingPatterns {
    private static final String RECIPE = "com.moakiee.ae2lt.machine.overloadfactory.recipe.OverloadProcessingRecipe";

    private OverloadProcessingPatterns() {}

    static boolean supports(Class<?> type) {
        return RECIPE.equals(type.getName());
    }

    @SuppressWarnings("unchecked")
    static boolean matches(Level level, Recipe<?> recipe, IPatternDetails pattern) {
        var type = recipe.getClass();
        try {
            var loader = type.getClassLoader();
            var slot = loader.loadClass(RECIPE + "Input$SlotStack").getConstructor(int.class, ItemStack.class);
            var input = loader.loadClass(RECIPE + "Input").getConstructor(List.class, FluidStack.class);
            var items = new ArrayList<>();
            var fluid = FluidStack.EMPTY;
            for (var entry : pattern.getInputs()) {
                var options = entry.getPossibleInputs();
                if (options.length != 1 || options[0].amount() <= 0 || entry.getMultiplier() <= 0) return false;
                int amount = Math.toIntExact(Math.multiplyExact(options[0].amount(), entry.getMultiplier()));
                if (options[0].what() instanceof AEItemKey key) {
                    if (items.size() == 9) return false;
                    items.add(slot.newInstance(items.size(), key.toStack(amount)));
                } else if (options[0].what() instanceof AEFluidKey key) {
                    if (!fluid.isEmpty()) return false;
                    fluid = key.toStack(amount);
                }
            }
            var supplied = (RecipeInput) input.newInstance(items, fluid);
            if (!((Recipe<RecipeInput>) recipe).matches(supplied, level)) return false;

            Map<AEKey, Long> available = new HashMap<>();
            for (var stack : (List<ItemStack>) type.getMethod("itemResults").invoke(recipe)) {
                if (!stack.isEmpty()) available.merge(AEItemKey.of(stack), (long) stack.getCount(), Long::sum);
            }
            var resultFluid = (FluidStack) type.getMethod("fluidResult").invoke(recipe);
            if (!resultFluid.isEmpty()) available.put(AEFluidKey.of(resultFluid), (long) resultFluid.getAmount());
            for (var output : pattern.getOutputs()) {
                long remaining = available.getOrDefault(output.what(), 0L);
                if (output.amount() <= 0 || output.amount() > remaining) return false;
                available.put(output.what(), remaining - output.amount());
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            ae2lunyi.LOGGER.debug("Could not validate AE2LT overload processing recipe", ex);
            return false;
        } catch (ArithmeticException ex) {
            return false;
        }
    }
}
