package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.*;
import com.dianzhong.lunyi.ae2lunyi;
import java.lang.reflect.Method;
import java.util.*;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/** Optional, typed interface to the effective MMCR recipes indexed by creat-id. */
public final class MmcrPatterns {
    private record Api(Method match, Method hasOutput, Method containsRecipe, Method generation) {}
    private static final Api API = load();
    private MmcrPatterns() {}

    private static Api load() {
        if (!ModList.get().isLoaded("mmcr") || !ModList.get().isLoaded("creat_id")) return null;
        try {
            Class<?> c = Class.forName("com.dianzhong.creatid.MmcrIndex");
            return new Api(c.getMethod("match", Map.class, Map.class), c.getMethod("hasOutput", String.class),
                    c.getMethod("containsRecipe", String.class), c.getMethod("generation"));
        } catch (ReflectiveOperationException e) {
            ae2lunyi.LOGGER.warn("Installed creat-id has no MMCR recipe index", e);
            return null;
        }
    }

    private static Object query(Method method, Object... args) {
        try {
            return method.invoke(null, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot query MMCR recipe index", e);
        }
    }

    static long generation() { return API == null ? 0 : (long) query(API.generation); }
    static boolean indexedRecipe(String id) { return API != null && (boolean) query(API.containsRecipe, id); }
    static boolean hasOutput(AEKey key) {
        if (API == null) return false;
        String id = name(key);
        return id != null && (boolean) query(API.hasOutput, id);
    }

    private static @Nullable String name(AEKey key) {
        if (key.getId() == null) return null;
        String kind;
        if (key instanceof AEItemKey) kind = "item";
        else if (key instanceof AEFluidKey fluid) {
            if (!fluid.equals(AEFluidKey.of(fluid.getFluid()))) return null;
            kind = "fluid";
        }
        else if (key.getType() != null && "appmek:chemical".equals(String.valueOf(key.getType().getId()))) kind = "chemical";
        else return null;
        if (!(key instanceof AEFluidKey) && key.hasComponents()) return null;
        return kind + "/" + key.getId();
    }

    /** Null means no matching recipe. A match returns the encoded inputs that must be returned. */
    public static @Nullable Map<AEKey,Long> retained(IPatternDetails pattern) {
        if (API == null || pattern instanceof appeng.crafting.pattern.AECraftingPattern
                || pattern.getOutputs().isEmpty() || !hasOutput(pattern.getOutputs().getFirst().what())) return null;
        Map<String,Long> inputs = new LinkedHashMap<>();
        Map<String,Long> outputs = new LinkedHashMap<>();
        Map<String,AEKey> keys = new HashMap<>();
        for (var input : pattern.getInputs()) {
            var options = input.getPossibleInputs();
            if (options.length == 0) return null;
            var stack = options[0];
            if (stack.amount() <= 0 || input.getMultiplier() <= 0) return null;
            String id = name(stack.what());
            if (id == null) return null;
            keys.put(id, stack.what());
            inputs.merge(id, Math.multiplyExact(stack.amount(), input.getMultiplier()), Math::addExact);
        }
        for (GenericStack stack : pattern.getOutputs()) {
            if (stack.amount() <= 0) return null;
            String id = name(stack.what());
            if (id == null) return null;
            outputs.merge(id, stack.amount(), Math::addExact);
        }
        Object result = query(API.match, inputs, outputs);
        if (!(result instanceof Map<?,?> matched)) return null;
        Map<AEKey,Long> retained = new LinkedHashMap<>();
        matched.forEach((id, amount) -> retained.put(Objects.requireNonNull(keys.get(id)), (Long) amount));
        return retained;
    }
}
