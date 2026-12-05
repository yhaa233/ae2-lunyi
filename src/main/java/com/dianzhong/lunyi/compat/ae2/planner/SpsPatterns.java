package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.util.function.IntSupplier;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/** Mekanism executes SPS conversion directly in its multiblock tick. */
final class SpsPatterns {
    private static final IntSupplier INPUT_PER_OUTPUT = config();

    private static IntSupplier config() {
        if (!ModList.get().isLoaded("mekanism") || !ModList.get().isLoaded("appmek")) return null;
        try {
            var general = Class.forName("mekanism.common.config.MekanismConfig").getField("general").get(null);
            Object setting = general.getClass().getField("spsInputPerAntimatter").get(general);
            var read = java.lang.invoke.MethodHandles.publicLookup().unreflect(
                    setting.getClass().getMethod("getOrDefault")).bindTo(setting);
            return java.lang.invoke.MethodHandleProxies.asInterfaceInstance(IntSupplier.class, read);
        } catch (ReflectiveOperationException | LinkageError ex) {
            com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("Cannot read the Mekanism SPS conversion ratio", ex);
            return null;
        }
    }

    private static boolean chemical(AEKey key, String id) {
        return key.getType() != null && "appmek:chemical".equals(String.valueOf(key.getType().getId()))
                && id.equals(String.valueOf(key.getId()));
    }

    static @Nullable RecipeValidator.Check check(IPatternDetails pattern) {
        if (INPUT_PER_OUTPUT == null || pattern.getOutputs().isEmpty()
                || !chemical(pattern.getOutputs().getFirst().what(), "mekanism:antimatter")) return null;
        var inputs = pattern.getInputs();
        if (inputs.length == 0) return null;
        long polonium = 0;
        try {
            for (var input : inputs) {
                var options = input.getPossibleInputs();
                if (options.length != 1 || !chemical(options[0].what(), "mekanism:polonium")) return null;
                if (options[0].amount() <= 0 || input.getMultiplier() <= 0) return RecipeValidator.Check.STALE;
                polonium = Math.addExact(polonium, Math.multiplyExact(options[0].amount(), input.getMultiplier()));
            }
            long output = pattern.getOutputs().getFirst().amount();
            int ratio = INPUT_PER_OUTPUT.getAsInt();
            return pattern.getOutputs().size() == 1 && output > 0 && ratio > 0
                    && polonium == Math.multiplyExact(output, ratio) ? RecipeValidator.Check.OK : RecipeValidator.Check.STALE;
        } catch (ArithmeticException e) {
            return RecipeValidator.Check.STALE;
        }
    }
}
