package com.dianzhong.lunyi.compat.ae2.planner;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.CreatIdCompat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Shared recipe validation for the planner and crafting providers. */
public final class RecipeValidator {

    public enum Check {
        OK, STALE, FORGED, UNKNOWN
    }

    private record Verdict(Check result, @Nullable ResourceLocation recipeId) {
        Verdict(Check result) { this(result, null); }
    }

    private record CachedCheck(long tick, long generation, long reload, long indexRev, Verdict verdict, boolean stable) {}
    private static volatile long recipeReload;
    private static final Map<AEKey, CachedCheck> CACHE = new ConcurrentHashMap<>();
    private static final int CACHE_TICKS = 200;

    private RecipeValidator() {}

    /** Cached entry point. Research-locked outputs are ALWAYS rejected regardless of strict validation config. */
    public static Check check(Level level, IPatternDetails details) {
        if (level == null || details == null) {
            return Check.OK;
        }
        if (hasLockedResearchOutput(level, details)) {
            return Check.FORGED;
        }
        if (!com.dianzhong.lunyi.Config.STRICT_PATTERN_VALIDATION.get()) {
            return Check.OK;
        }
        var sps = SpsPatterns.check(details);
        if (sps != null) return sps;
        AEKey key = details.getDefinition();
        if (key == null) {
            return compute(level, details, null).result;
        }
        long now = currentTick();
        CachedCheck state = CACHE.get(key);
        long generation = MmcrPatterns.generation();
        long reload = recipeReload;
        long indexRev = CreatIdCompat.revision();
        if (state != null && reload == state.reload && generation == state.generation && indexRev == state.indexRev && now >= state.tick
                && (state.stable || now - state.tick < CACHE_TICKS)) {
            return state.verdict.result;
        }
        Verdict verdict = compute(level, details, state == null ? null : state.verdict.recipeId);
        boolean stable = details instanceof appeng.crafting.pattern.AECraftingPattern || verdict.result == Check.STALE
                || (!details.getOutputs().isEmpty() && Boolean.TRUE.equals(
                        CreatIdCompat.produces(details.getOutputs().getFirst().what().getId().toString())));
        CACHE.put(key, new CachedCheck(now, generation, reload, indexRev, verdict, stable));
        return verdict.result;
    }

    /** 判断样板任意产物是否属于当前世界尚未解锁研究门控的物品（阻断处理样板与合成样板跳过研究）。 */
    public static boolean hasLockedResearchOutput(@Nullable Level level, @Nullable IPatternDetails details) {
        if (details == null) {
            return false;
        }
        for (GenericStack out : details.getOutputs()) {
            if (out != null && out.what() instanceof AEItemKey itemKey
                    && com.dianzhong.lunyi.block.AstralResearchData.isItemResearchLocked(level, itemKey.getId())) {
                return true;
            }
        }
        return false;
    }

    /** Force-evict one entry (call when a pattern is re-encoded). */
    public static void invalidate(AEKey key) {
        if (key != null) CACHE.remove(key);
    }

    /** Keep matched IDs as lookup hints, but revalidate against the newly loaded recipes. */
    public static void recipesReloaded() {
        recipeReload++;
    }

    public static void clearCache() {
        CACHE.clear();
    }

    private static long currentTick() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? 0L : server.getTickCount();
    }

    private static Verdict compute(Level level, IPatternDetails details, @Nullable ResourceLocation hint) {
        if (!com.dianzhong.lunyi.Config.STRICT_PATTERN_VALIDATION.get() || level == null) {
            return new Verdict(Check.OK);
        }
        var outputs = details.getOutputs();
        if (outputs.isEmpty()) {
            return new Verdict(Check.FORGED);
        }
        // useless_mod omniversal patterns come from the mold system and cannot be verified here;
        // accept them as-is and craft them ourselves instead of handing them to other CPUs
        String detailsClass = details.getClass().getName();
        if (detailsClass.contains("OmniversalPattern") || detailsClass.contains("sorrowmist.useless")) {
            ae2lunyi.LOGGER.info("Wheelchair CPU: {} is an omniversal pattern, skipping validation",
                    outputs.get(0).what());
            return new Verdict(Check.OK);
        }

        AEKey wanted = outputs.get(0).what();
        if (MmcrPatterns.retained(details) != null) return new Verdict(Check.OK);
        boolean itemOutput = wanted instanceof AEItemKey;
        boolean verbose = com.dianzhong.lunyi.Config.LOG_VALIDATION.get();

        // byproducts must be produced by the very recipe that produces the primary output,
        // otherwise a pattern could smuggle an unrelated item in as a secondary output
        List<String> patternOutputIds = new ArrayList<>();
        for (GenericStack out : outputs) {
            patternOutputIds.add(String.valueOf(out.what().getId()));
        }

        // index is positive evidence only; a missing entry does not prove the pattern is forged
        Boolean indexed = com.dianzhong.lunyi.compat.CreatIdCompat.produces(String.valueOf(wanted.getId()));
        if (verbose) {
            ae2lunyi.LOGGER.info("validate {} indexed={} patternIn={}",
                    wanted, indexed, patternInputIds(details));
        }

        List<ItemStack> patternInputs = itemOutput ? patternInputStacks(details) : null;

        // crafting pattern: it stores the recipe id it was encoded from
        if (details instanceof appeng.crafting.pattern.AECraftingPattern craftingPattern) {
            var encoded = craftingPattern.getDefinition()
                    .get(appeng.api.ids.AEComponents.ENCODED_CRAFTING_PATTERN);
            if (encoded == null) {
                return new Verdict(Check.FORGED);
            }
            var holder = level.getRecipeManager().byKey(encoded.recipeId()).orElse(null);
            if (!(holder != null && holder.value() instanceof CraftingRecipe sourceRecipe)) {
                return new Verdict(Check.STALE);
            }
            if (sourceRecipe instanceof com.dianzhong.lunyi.recipe.ResearchLockedShapedRecipe locked
                    && !locked.isUnlocked(level)) {
                return new Verdict(Check.STALE);
            }
            if (patternInputs == null) {
                return new Verdict(Check.OK);
            }
            var ingredients = sourceRecipe.getIngredients().stream().filter(x -> !x.isEmpty()).toList();
            if (ingredients.size() != patternInputs.size()) {
                return new Verdict(Check.STALE);
            }
            List<ItemStack> pool = new ArrayList<>(patternInputs);
            for (Ingredient ingredient : ingredients) {
                int found = -1;
                for (int i = 0; i < pool.size(); i++) {
                    if (ingredient.test(pool.get(i))) {
                        found = i;
                        break;
                    }
                }
                if (found < 0) {
                    return new Verdict(Check.STALE);
                }
                pool.remove(found);
            }
            return new Verdict(Check.OK);
        }

        var centrifugeMatch = ProductiveBeesCentrifugePatterns.match(level, details);
        if (centrifugeMatch != null) {
            return matched(centrifugeMatch, wanted, verbose);
        }

        var ae2csGrowthMatch = Ae2csGrowthPatterns.match(details);
        if (ae2csGrowthMatch != null) {
            if (ae2csGrowthMatch.verdict() == Check.OK && ae2csGrowthMatch.recipeId() != null) {
                return matched(ae2csGrowthMatch.recipeId(), wanted, verbose);
            }
            return new Verdict(ae2csGrowthMatch.verdict());
        }

        var entropyMatch = Ae2EntropyPatterns.match(level, details);
        if (entropyMatch != null) {
            return matched(entropyMatch, wanted, verbose);
        }

        var patternIds = patternInputIds(details);
        var patternSlots = patternInputSlots(details);
        var manager = level.getRecipeManager();
        var indexedIds = new LinkedHashSet<>(CreatIdCompat.producersOf(wanted.getId().toString()));
        var preferred = new LinkedHashSet<ResourceLocation>();
        if (hint != null) preferred.add(hint);
        for (String id : indexedIds) {
            var location = ResourceLocation.tryParse(id);
            if (location != null) preferred.add(location);
        }
        boolean sawCandidate = MmcrPatterns.hasOutput(wanted) || Ae2EntropyPatterns.hasProducer(level, wanted);
        // Prefer the server's recipe over a potentially incomplete index snapshot.
        for (var id : preferred) {
            var holder = manager.byKey(id).orElse(null);
            if (holder == null) {
                var rotaryBase = stripRotaryDirectionSuffix(id);
                if (rotaryBase != null) {
                    var baseHolder = manager.byKey(rotaryBase).orElse(null);
                    if (baseHolder != null && isMekanismRotaryRecipe(baseHolder.value())) {
                        indexedIds.remove(id.toString());
                        sawCandidate = true;
                        if (matchesMekanismRotary(baseHolder.value(), details)) {
                            return matched(rotaryBase, wanted, verbose);
                        }
                        continue;
                    }
                }
            }
            if (MmcrPatterns.indexedRecipe(id.toString())) {
                indexedIds.remove(id.toString());
                continue;
            }
            if (holder != null && (OverloadProcessingPatterns.supports(holder.value().getClass())
                    || ProductiveBeesCentrifugePatterns.supports(holder.value().getClass())
                    || isCompressorRecipe(holder.value())
                    || isMekanismRotaryRecipe(holder.value()))) {
                indexedIds.remove(id.toString());
                if (ProductiveBeesCentrifugePatterns.supports(holder.value().getClass())) {
                    sawCandidate = true;
                }
            }
            if (holder != null && isProducer(level, holder, wanted)) {
                sawCandidate = true;
                if (matchesRecipe(level, holder, details, patternInputs, patternIds, patternSlots, patternOutputIds)) {
                    return matched(id, wanted, verbose);
                }
            } else if (holder != null && hasComponentMismatchProducer(level, holder.value(), wanted)) {
                indexedIds.remove(id.toString());
            }
            if (id.equals(hint) && indexedIds.remove(id.toString())
                    && matchesIndex(id.toString(), wanted, outputs, patternIds, patternSlots, patternOutputIds)) {
                return matched(id, wanted, verbose);
            }
        }
        // The optional index can omit valid modded recipes.
        for (var holder : manager.getRecipes()) {
            if (preferred.contains(holder.id()) || !isProducer(level, holder, wanted)) continue;
            sawCandidate = true;
            if (matchesRecipe(level, holder, details, patternInputs, patternIds, patternSlots, patternOutputIds)) {
                return matched(holder.id(), wanted, verbose);
            }
        }
        for (String producer : indexedIds) {
            var id = ResourceLocation.tryParse(producer);
            if (id != null && matchesIndex(producer, wanted, outputs, patternIds, patternSlots, patternOutputIds)) {
                return matched(id, wanted, verbose);
            }
        }

        if (sawCandidate) {
            if (verbose) {
                ae2lunyi.LOGGER.info("validate {} is stale: a recipe exists but this pattern does not match it",
                        wanted);
            }
            return new Verdict(Check.STALE);
        }
        if (indexed != null) {
            if (!indexed) {
                // 服务端索引完全查不到：先问一次客户端 JEI（补空，不推翻任何已有判定）
                // 组件变体（药水、附魔物等）：JEI 只能证明“有配方”，无法校验材料，
                // 为了不让“少材料也能做”成为漏洞，这里直接拒绝
                if (String.valueOf(wanted).contains("component")) {
                    if (verbose) {
                        ae2lunyi.LOGGER.info("validate {} rejected: component variant, materials cannot be verified", wanted);
                    }
                    return new Verdict(Check.FORGED);
                }
                String itemId = String.valueOf(wanted.getId());
                if (com.dianzhong.lunyi.compat.jei.JeiFallback.isCached(itemId)) {
                    if (com.dianzhong.lunyi.compat.jei.JeiFallback.cachedFound(itemId)) {
                        if (verbose) {
                            ae2lunyi.LOGGER.info("validate {} accepted: JEI knows a recipe", wanted);
                        }
                        return new Verdict(Check.OK);
                    }
                } else {
                    String kind = "item";
                    String id = itemId;
                    String nbt = "";
                    if (wanted instanceof appeng.api.stacks.AEItemKey itemKey) {
                        var stack = itemKey.getReadOnlyStack();
                        var tag = stack.save(net.minecraft.core.RegistryAccess.EMPTY);
                        nbt = tag.toString();
                    } else if (wanted instanceof appeng.api.stacks.AEFluidKey fluidKey) {
                        kind = "fluid";
                    } else {
                        kind = "chemical";
                    }
                    com.dianzhong.lunyi.compat.jei.JeiFallback.request(itemId, kind, id, nbt);
                }
                // no recipe anywhere produces this item: forged
                if (verbose) {
                    ae2lunyi.LOGGER.info("validate {} rejected: no recipe anywhere", wanted);
                }
                return new Verdict(Check.FORGED);
            }
            // a recipe exists, but its inputs could not be matched above: do not trust it blindly
            if (verbose) {
                ae2lunyi.LOGGER.info("validate {} unknown: index has a recipe but inputs did not match", wanted);
            }
            return new Verdict(Check.UNKNOWN);
        }
        if (verbose) {
            ae2lunyi.LOGGER.info("validate {} unknown: index unavailable", wanted);
        }
        return new Verdict(Check.UNKNOWN);
    }

    private static Verdict matched(ResourceLocation id, AEKey wanted, boolean verbose) {
        if (verbose) ae2lunyi.LOGGER.info("validate {} matched recipe {}", wanted, id);
        return new Verdict(Check.OK, id);
    }

    private static boolean isProducer(Level level, RecipeHolder<?> holder, AEKey wanted) {
        var type = holder.value().getClass();
        return !type.getName().equals("cn.howxu.mmcr.api.recipe.MachineRecipe")
                && !ProductiveBeesCentrifugePatterns.supports(type)
                && !Ae2EntropyPatterns.supports(type)
                && recipeProduces(level, holder.value(), wanted);
    }

    private static boolean matchesRecipe(Level level, RecipeHolder<?> holder, IPatternDetails details,
                                         @Nullable List<ItemStack> patternInputs, List<String> patternIds,
                                         List<String> patternSlots, List<String> patternOutputIds) {
        var recipe = holder.value();
        var outputs = details.getOutputs();
        var wanted = outputs.getFirst().what();
        boolean verbose = com.dianzhong.lunyi.Config.LOG_VALIDATION.get();
        if (OverloadProcessingPatterns.supports(recipe.getClass())) {
            return OverloadProcessingPatterns.matches(level, recipe, details);
        }
        if (isCompressorRecipe(recipe)) {
            return matchesCompressor(level, holder, details, patternSlots);
        }
        if (isMekanismRotaryRecipe(recipe)) {
            return matchesMekanismRotary(recipe, details);
        }
        if (patternInputs == null) {
            var recipeIds = recipeInputIds(recipe);
            // the recipe must be fully covered by the pattern; tags are resolved by index slots
            var producerSlots = com.dianzhong.lunyi.compat.CreatIdCompat
                    .slotsOf(String.valueOf(holder.id()));
            boolean ok;
            if (!producerSlots.isEmpty()) {
                ok = slotMatch(producerSlots, patternSlots);
            } else {
                var countedSlots = recipeCountedSlots(recipe);
                if (!countedSlots.isEmpty()) {
                    ok = slotMatch(countedSlots, patternSlots);
                } else {
                    ok = !recipeIds.isEmpty() && subsetMatch(recipeIds, patternIds);
                }
            }
            if (verbose) {
                ae2lunyi.LOGGER.info("mixed check {} recipe={} patternIn={} recipeIn={} -> {}",
                        wanted, holder.id(), patternIds, recipeIds, ok ? "PASS" : "no-match");
            }
            return ok && outputsCovered(recipeOutputIds(level, recipe), patternOutputIds)
                    && !overclaims(recipeOutputAmount(level, recipe, wanted), outputs);
        }

        if (recipe instanceof CraftingRecipe craftingRecipe) {
            if (craftingRecipe instanceof com.dianzhong.lunyi.recipe.ResearchLockedShapedRecipe locked
                    && !locked.isUnlocked(level)) {
                return false;
            }
            var ingredients = craftingRecipe.getIngredients().stream()
                    .filter(ing -> !ing.isEmpty())
                    .toList();
            List<Ingredient> requiredIngredients = new ArrayList<>(ingredients.size());
            List<Ingredient> optionalCatalysts = new ArrayList<>();
            for (Ingredient ingredient : ingredients) {
                if (isSelfReturningCatalystIngredient(ingredient)) {
                    optionalCatalysts.add(ingredient);
                } else {
                    requiredIngredients.add(ingredient);
                }
            }
            List<ItemStack> pool = new ArrayList<>(patternInputs);
            Map<String, Long> remainderCaps = new java.util.HashMap<>();
            for (Ingredient ingredient : requiredIngredients) {
                int found = findMatchingStack(pool, ingredient);
                if (found < 0) {
                    return false;
                }
                recordCraftingRemainder(pool.remove(found), remainderCaps);
            }
            for (Ingredient catalyst : optionalCatalysts) {
                int found = findMatchingStack(pool, catalyst);
                if (found >= 0) {
                    recordCraftingRemainder(pool.remove(found), remainderCaps);
                }
            }
            if (!pool.isEmpty()) {
                return false;
            }
            Set<String> primaryRecipeOuts = recipeOutputIds(level, recipe);
            Set<String> allowedOutputs = new HashSet<>(primaryRecipeOuts);
            allowedOutputs.addAll(remainderCaps.keySet());
            if (!outputsCovered(allowedOutputs, patternOutputIds)
                    || overclaims(recipeOutputAmount(level, recipe, wanted), outputs)) {
                return false;
            }
            Map<String, Long> claimedRemainders = new java.util.HashMap<>();
            for (GenericStack out : outputs) {
                String outId = String.valueOf(out.what().getId());
                if (!primaryRecipeOuts.contains(outId)) {
                    claimedRemainders.merge(outId, out.amount(), Long::sum);
                }
            }
            for (var entry : claimedRemainders.entrySet()) {
                if (entry.getValue() > remainderCaps.getOrDefault(entry.getKey(), 0L)) {
                    return false;
                }
            }
            return true;
        }

        // EnderIO soul binding: getIngredients() reports [input, barrier, input] because the
        // soul slot is dynamic, so match against input()/output() instead of the generic path
        if (recipe.getClass().getName().contains("SoulBindingRecipe")) {
            Object rawInput = null;
            try {
                var method = recipe.getClass().getMethod("input");
                if (method.getParameterCount() == 0) {
                    rawInput = method.invoke(recipe);
                }
            } catch (Throwable ignored) {
                // fall through to the generic path
            }
            if (rawInput instanceof Ingredient ingredient
                    && patternInputs.stream().anyMatch(ingredient::test)
                    && soulMatches(recipe, patternInputs, ingredient)
                    && outputsCovered(recipeOutputIds(level, recipe), patternOutputIds)
                    && !overclaims(recipeOutputAmount(level, recipe, wanted), outputs)) {
                if (verbose) {
                    ae2lunyi.LOGGER.info("soul-binding check {} recipe={} -> PASS", wanted, holder.id());
                }
                return true;
            }
            if (verbose) {
                ae2lunyi.LOGGER.info("soul-binding check {} recipe={} -> no-match", wanted, holder.id());
            }
            return false;
        }

        // 通用机器配方：优先使用 creat-id 的带数量/流体/化学品槽位，避免 getIngredients()/getCatalyst() 丢失真实数量（如压缩机、SizedIngredient、带流体机器）
        var producerSlots = com.dianzhong.lunyi.compat.CreatIdCompat.slotsOf(String.valueOf(holder.id()));
        if (!producerSlots.isEmpty()) {
            return slotMatch(producerSlots, patternSlots)
                    && outputsCovered(recipeOutputIds(level, recipe), patternOutputIds)
                    && !overclaims(recipeOutputAmount(level, recipe, wanted), outputs);
        }

        // 未接入 creat-id 时的兜底：按带真实数量的槽位比对，避免 ItemStack/SizedIngredient 丢失数量或忽略流体输入
        List<String> countedSlots = recipeCountedSlots(recipe);
        if (!countedSlots.isEmpty()) {
            return slotMatch(countedSlots, patternSlots)
                    && outputsCovered(recipeOutputIds(level, recipe), patternOutputIds)
                    && !overclaims(recipeOutputAmount(level, recipe, wanted), outputs);
        }

        List<ItemStack> machineInputs = recipeInputs(recipe);
        // unreadable inputs must NOT count as a match: fall through to the index, which has slots
        return !machineInputs.isEmpty() && sameMultiset(patternInputs, machineInputs)
                && outputsCovered(recipeOutputIds(level, recipe), patternOutputIds)
                && !overclaims(recipeOutputAmount(level, recipe, wanted), outputs);
    }

    /** 判断是否为 Mekanism 回旋式气液转换机（双向流体↔化学品）配方。 */
    static boolean isMekanismRotaryRecipe(Object recipe) {
        if (recipe == null) {
            return false;
        }
        for (Class<?> c = recipe.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().equals("mekanism.api.recipes.RotaryRecipe")) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static ResourceLocation stripRotaryDirectionSuffix(ResourceLocation id) {
        String path = id.getPath();
        if (path.endsWith("/fluid_to_chemical")) {
            return ResourceLocation.tryBuild(id.getNamespace(),
                    path.substring(0, path.length() - "/fluid_to_chemical".length()));
        }
        if (path.endsWith("/chemical_to_fluid")) {
            return ResourceLocation.tryBuild(id.getNamespace(),
                    path.substring(0, path.length() - "/chemical_to_fluid".length()));
        }
        return null;
    }

    /**
     * 校验 Mekanism 回旋式气液转换机双向配方：
     * 严格区分「化学品 → 流体」与「流体 → 化学品」两个方向，避免同 ID 流体/化学品互相伪造循环。
     */
    private static boolean matchesMekanismRotary(Object recipe, IPatternDetails details) {
        List<GenericStack> outputs = details.getOutputs();
        if (outputs.size() != 1) {
            return false;
        }
        GenericStack primaryOut = outputs.getFirst();
        if (primaryOut == null || primaryOut.amount() <= 0L) {
            return false;
        }
        AEKey outKey = primaryOut.what();
        if (outKey instanceof AEItemKey) {
            return false;
        }
        boolean outputIsFluid = outKey instanceof appeng.api.stacks.AEFluidKey;
        String outId = String.valueOf(outKey.getId());
        try {
            if (outputIsFluid) {
                if (!Boolean.TRUE.equals(recipe.getClass().getMethod("hasChemicalToFluid").invoke(recipe))) {
                    return false;
                }
                Object fluidOuts = recipe.getClass().getMethod("getFluidOutputDefinition").invoke(recipe);
                long recipeOutAmt = amountOf(fluidOuts, outId);
                if (recipeOutAmt <= 0L) {
                    return false;
                }
                long scale = Math.ceilDiv(primaryOut.amount(), recipeOutAmt);
                Object chemIn = recipe.getClass().getMethod("getChemicalInput").invoke(recipe);
                List<String> reqSlots = new ArrayList<>();
                collectCountedSlots(chemIn, reqSlots, 0);
                if (reqSlots.isEmpty()) {
                    return false;
                }
                // 仅提取样板中的化学品输入（绝不能用同 ID 流体充当化学品）
                List<String> chemPatternSlots = patternSlotsByKind(details, false);
                return slotMatchScaled(reqSlots, chemPatternSlots, scale);
            } else {
                if (!Boolean.TRUE.equals(recipe.getClass().getMethod("hasFluidToChemical").invoke(recipe))) {
                    return false;
                }
                Object chemOuts = recipe.getClass().getMethod("getChemicalOutputDefinition").invoke(recipe);
                long recipeOutAmt = amountOf(chemOuts, outId);
                if (recipeOutAmt <= 0L) {
                    return false;
                }
                long scale = Math.ceilDiv(primaryOut.amount(), recipeOutAmt);
                Object fluidIn = recipe.getClass().getMethod("getFluidInput").invoke(recipe);
                List<String> reqSlots = new ArrayList<>();
                collectCountedSlots(fluidIn, reqSlots, 0);
                if (reqSlots.isEmpty()) {
                    return false;
                }
                // 仅提取样板中的流体输入（绝不能用同 ID 化学品充当流体）
                List<String> fluidPatternSlots = patternSlotsByKind(details, true);
                return slotMatchScaled(reqSlots, fluidPatternSlots, scale);
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static List<String> patternSlotsByKind(IPatternDetails details, boolean wantFluid) {
        List<String> out = new ArrayList<>();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            LinkedHashSet<String> ids = new LinkedHashSet<>();
            long amount = Long.MAX_VALUE;
            for (GenericStack option : possible) {
                AEKey what = option.what();
                if (what instanceof AEItemKey) {
                    continue;
                }
                boolean isFluid = what instanceof appeng.api.stacks.AEFluidKey;
                if (isFluid != wantFluid) {
                    continue;
                }
                ids.add(String.valueOf(what.getId()));
                amount = Math.min(amount, option.amount());
            }
            if (!ids.isEmpty()) {
                long total = (amount == Long.MAX_VALUE ? 1L : amount) * input.getMultiplier();
                out.add(String.join("|", ids) + "#" + total);
            }
        }
        return out;
    }

    /** 判断是否为量子压缩机 / 中子态素压缩机等独立计数压缩配方。 */
    static boolean isCompressorRecipe(Object recipe) {
        if (recipe == null) {
            return false;
        }
        Class<?> cls = recipe.getClass();
        String name = cls.getName();
        if (name.equals("com.blakebr0.extendedcrafting.crafting.recipe.CompressorRecipe")
                || name.equals("committee.nova.mods.avaritia.common.crafting.recipe.CompressorRecipe")) {
            return true;
        }
        return cls.getSimpleName().equals("CompressorRecipe")
                && (hasNoArgMethod(cls, "getInputCount") || hasMethod(cls, "getCount", int.class));
    }

    /**
     * 校验压缩机配方（如 Extended Crafting 量子压缩机、Avaritia 中子态素压缩机）：
     * 强制要求样板输入满足真实压缩数量（如 10000 个物品），杜绝“1 个物品 + 催化剂 -> 1 个奇点”绕过；
     * 同时对所有产物做完整输出校验（含奇点 DataComponents）。
     */
    private static boolean matchesCompressor(Level level, RecipeHolder<?> holder,
                                             IPatternDetails details, List<String> patternSlots) {
        Object recipe = holder.value();
        List<String> requiredSlots = extractCompressorSlots(recipe);
        if (requiredSlots.isEmpty()) {
            requiredSlots = com.dianzhong.lunyi.compat.CreatIdCompat.slotsOf(String.valueOf(holder.id()));
        }
        if (requiredSlots.isEmpty()) {
            return false;
        }
        List<GenericStack> outputs = details.getOutputs();
        if (outputs.isEmpty()) {
            return false;
        }
        long totalClaimed = 0L;
        for (GenericStack out : outputs) {
            if (out == null || out.amount() <= 0L || !recipeProduces(level, recipe, out.what())) {
                return false;
            }
            try {
                totalClaimed = Math.addExact(totalClaimed, out.amount());
            } catch (ArithmeticException ex) {
                return false;
            }
        }
        long recipeOutAmount = Math.max(1L, recipeOutputAmount(level, recipe, outputs.getFirst().what()));
        long scale = Math.ceilDiv(totalClaimed, recipeOutAmount);
        return slotMatchScaled(requiredSlots, patternSlots, scale);
    }

    static List<String> extractCompressorSlots(Object recipe) {
        List<String> out = new ArrayList<>();
        Class<?> cls = recipe.getClass();
        // 1. 优先尝试按槽位取数的 getCount(int) + getIngredients()
        if (hasMethod(cls, "getCount", int.class)) {
            try {
                Object rawIngredients = cls.getMethod("getIngredients").invoke(recipe);
                Method getCount = cls.getMethod("getCount", int.class);
                if (rawIngredients instanceof List<?> list && !list.isEmpty()) {
                    for (int i = 0; i < list.size(); i++) {
                        Object rawCount = getCount.invoke(recipe, i);
                        long count = rawCount instanceof Number n ? Math.max(1L, n.longValue()) : 1L;
                        List<String> nested = new ArrayList<>();
                        collectCountedSlots(list.get(i), nested, 0);
                        for (String slot : nested) {
                            out.add(scaleSlotCount(slot, count));
                        }
                    }
                    if (!out.isEmpty()) {
                        return out;
                    }
                }
            } catch (Throwable ignored) {
                // 回退到 getInputCount()
            }
        }
        // 2. 尝试 getInputCount() + (getInput() 或 getIngredients())
        if (hasNoArgMethod(cls, "getInputCount")) {
            try {
                Object rawCount = cls.getMethod("getInputCount").invoke(recipe);
                long count = rawCount instanceof Number n ? Math.max(1L, n.longValue()) : 1L;
                Object input = null;
                if (hasNoArgMethod(cls, "getInput")) {
                    input = cls.getMethod("getInput").invoke(recipe);
                }
                if (input == null && hasNoArgMethod(cls, "getIngredients")) {
                    Object rawIngredients = cls.getMethod("getIngredients").invoke(recipe);
                    Object catalyst = hasNoArgMethod(cls, "getCatalyst")
                            ? cls.getMethod("getCatalyst").invoke(recipe)
                            : null;
                    if (rawIngredients instanceof List<?> list && !list.isEmpty()) {
                        for (Object ing : list) {
                            if (ing == null || (list.size() > 1 && isSameAsCatalyst(ing, catalyst))) {
                                continue;
                            }
                            List<String> nested = new ArrayList<>();
                            collectCountedSlots(ing, nested, 0);
                            for (String slot : nested) {
                                out.add(scaleSlotCount(slot, count));
                            }
                        }
                        if (!out.isEmpty()) {
                            return out;
                        }
                    }
                }
                if (input != null) {
                    List<String> nested = new ArrayList<>();
                    collectCountedSlots(input, nested, 0);
                    for (String slot : nested) {
                        out.add(scaleSlotCount(slot, count));
                    }
                    if (!out.isEmpty()) {
                        return out;
                    }
                }
            } catch (Throwable ignored) {
                // 无法读取则返回空，绝不回退到 1 个物品匹配
            }
        }
        return out;
    }

    private static boolean isSameAsCatalyst(Object ingredientObj, @Nullable Object catalyst) {
        if (catalyst == null) {
            return false;
        }
        if (ingredientObj == catalyst) {
            return true;
        }
        if (ingredientObj instanceof Ingredient ing) {
            if (catalyst instanceof ItemStack catStack && !catStack.isEmpty()) {
                ItemStack[] items = ing.getItems();
                return items.length == 1 && ItemStack.isSameItem(items[0], catStack);
            }
            if (catalyst instanceof Ingredient catIng) {
                ItemStack[] a = ing.getItems();
                ItemStack[] b = catIng.getItems();
                if (a.length == 1 && b.length == 1) {
                    return ItemStack.isSameItem(a[0], b[0]);
                }
            }
        }
        return false;
    }

    private static boolean hasNoArgMethod(Class<?> cls, String name) {
        try {
            cls.getMethod(name);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasMethod(Class<?> cls, String name, Class<?>... paramTypes) {
        try {
            cls.getMethod(name, paramTypes);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String scaleSlotCount(String slot, long count) {
        int at = slot.lastIndexOf('#');
        String ids = at > 0 ? slot.substring(0, at) : slot;
        return ids + "#" + Math.max(1L, count);
    }

    private static boolean matchesIndex(String id, AEKey wanted, List<GenericStack> outputs,
                                        List<String> patternIds, List<String> patternSlots, List<String> patternOutputIds) {
        if (!indexOutputsCovered(id, patternOutputIds)) {
            return false;
        }
        long scale = requiredIndexScale(id, outputs);
        if (scale < 1L) {
            return false;
        }
        var slots = CreatIdCompat.slotsOf(id);
        if (!slots.isEmpty()) {
            return slotMatchScaled(slots, patternSlots, scale);
        }
        var inputs = CreatIdCompat.inputsOf(id);
        if (inputs.isEmpty() || !subsetMatch(inputs, patternIds)) {
            return false;
        }
        return !overclaims(indexOutputAmount(id, wanted), outputs);
    }

    /**
     * 计算样板相对于索引配方需要的最小倍数（支持多方块/反应堆样板按比例放大编码，
     * 例如 1000 mB 聚变燃料 → 200M FE 或 1000 mB 裂变燃料 + 水 → 核废料 + 蒸汽）。
     * 若样板数量非法或溢出则返回 0。
     */
    private static long requiredIndexScale(String recipeId, List<GenericStack> outputs) {
        long scale = 1L;
        for (GenericStack out : outputs) {
            if (out.amount() <= 0L) {
                return 0L;
            }
            long recipeAmt = indexOutputAmount(recipeId, out.what());
            if (recipeAmt > 0L) {
                long needScale = Math.ceilDiv(out.amount(), recipeAmt);
                if (needScale > scale) {
                    scale = needScale;
                }
            }
        }
        return scale;
    }

    private static final ClassValue<List<Method>> OUTPUT_METHODS = new ClassValue<>() {
        @Override protected List<Method> computeValue(Class<?> type) {
            List<Method> methods = new ArrayList<>();
            for (Method method : type.getMethods()) {
                String name = method.getName();
                if (method.getParameterCount() > 1) continue;
                if (name.equals("output") || name.equals("outputs") || name.equals("result") || name.equals("results")
                        || (OverloadProcessingPatterns.supports(type) && (name.equals("itemResults") || name.equals("fluidResult")))
                        || (name.startsWith("get") && (name.contains("Output") || name.contains("Result")))) {
                    methods.add(method);
                }
            }
            return List.copyOf(methods);
        }
    };

    private static boolean recipeProduces(Level level, Object recipe, AEKey wanted) {
        var registries = level.registryAccess();
        for (Method method : OUTPUT_METHODS.get(recipe.getClass())) {
            if (method.getParameterCount() == 1 && !method.getParameterTypes()[0].isInstance(registries)) continue;
            try {
                Object result = method.getParameterCount() == 0
                        ? method.invoke(recipe)
                        : method.invoke(recipe, registries);
                if (stackMatches(result, wanted)) {
                    return true;
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return false;
    }

    private static boolean stackMatches(Object result, AEKey wanted) {
        if (result == null) {
            return false;
        }
        if (result instanceof ItemStack stack) {
            if (stack.isEmpty() || !(wanted instanceof AEItemKey itemKey)) {
                return false;
            }
            var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (key == null || !key.toString().equals(String.valueOf(wanted.getId()))) {
                return false;
            }
            return componentsCompatible(stack, itemKey.getReadOnlyStack());
        }
        if (result instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (stackMatches(item, wanted)) {
                    return true;
                }
            }
            return false;
        }
        if (!(wanted instanceof AEItemKey)) {
            String id = nonItemId(result);
            return id != null && id.equals(String.valueOf(wanted.getId()));
        }
        return false;
    }

    /**
     * 当配方自身声明的产物带有显式 DataComponents（如奇点的 singularity_id、药水效果、蜜蜂类型等）时，
     * 要求样板产物上这些组件也完全一致，防止用煤炭奇点配方去通过钻石/下界合金奇点样板的校验。
     * 若配方产物本身不带任何组件补丁，则仍按物品 ID 宽松匹配（兼容充能工具/NBT 变体）。
     */
    private static boolean componentsCompatible(ItemStack recipeOut, ItemStack wantedStack) {
        var patch = recipeOut.getComponentsPatch();
        if (patch == null || patch.isEmpty()) {
            return true;
        }
        for (var entry : patch.entrySet()) {
            var type = entry.getKey();
            var expected = entry.getValue();
            if (expected.isPresent()) {
                Object actual = wantedStack.get(type);
                if (!java.util.Objects.equals(expected.get(), actual)) {
                    return false;
                }
            } else if (wantedStack.has(type)) {
                return false;
            }
        }
        return true;
    }

    /** 判断配方是否产出同一物品 ID 但 DataComponents 不一致的物品（用于阻止回退到无组件的索引误匹配）。 */
    private static boolean hasComponentMismatchProducer(Level level, Object recipe, AEKey wanted) {
        if (!(wanted instanceof AEItemKey itemKey)) {
            return false;
        }
        String wantedId = String.valueOf(wanted.getId());
        var registries = level.registryAccess();
        for (Method method : OUTPUT_METHODS.get(recipe.getClass())) {
            if (method.getParameterCount() == 1 && !method.getParameterTypes()[0].isInstance(registries)) continue;
            try {
                Object result = method.getParameterCount() == 0
                        ? method.invoke(recipe)
                        : method.invoke(recipe, registries);
                if (hasComponentMismatchValue(result, wantedId, itemKey.getReadOnlyStack())) {
                    return true;
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return false;
    }

    private static boolean hasComponentMismatchValue(Object result, String wantedId, ItemStack wantedStack) {
        if (result == null) {
            return false;
        }
        if (result instanceof ItemStack stack) {
            if (stack.isEmpty()) {
                return false;
            }
            var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            return key != null && key.toString().equals(wantedId) && !componentsCompatible(stack, wantedStack);
        }
        if (result instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (hasComponentMismatchValue(item, wantedId, wantedStack)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static String nonItemId(Object value) {
        String mekId = com.dianzhong.lunyi.compat.MekanismCompat.chemicalId(value);
        if (mekId != null) {
            return mekId;
        }
        String cls = value.getClass().getSimpleName();
        try {
            if (cls.contains("FluidStack")) {
                Object fluid = value.getClass().getMethod("getFluid").invoke(value);
                if (fluid instanceof Fluid f) {
                    var key = BuiltInRegistries.FLUID.getKey(f);
                    return key == null ? null : key.toString();
                }
            }
            if (cls.contains("ChemicalStack")) {
                try {
                    Object holder = value.getClass().getMethod("getChemicalHolder").invoke(value);
                    Object optKey = holder.getClass().getMethod("unwrapKey").invoke(holder);
                    if (optKey instanceof java.util.Optional<?> opt && opt.isPresent()) {
                        Object key = opt.get();
                        Object loc = key.getClass().getMethod("location").invoke(key);
                        if (loc != null) {
                            return String.valueOf(loc);
                        }
                    }
                } catch (Throwable ignoredHolder) {
                    // fall through to the legacy path
                }
                Object chemical = value.getClass().getMethod("getChemical").invoke(value);
                if (chemical != null) {
                    for (String name : new String[]{"getRegistryName", "getId", "getName"}) {
                        try {
                            Object id = chemical.getClass().getMethod(name).invoke(chemical);
                            if (id != null) {
                                return extractId(id);
                            }
                        } catch (Throwable ignored) {
                            // try next accessor
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // unknown structure
        }
        // last resort: scan the object description for a namespaced id
        var matcher = java.util.regex.Pattern
                .compile("([a-z0-9_.-]+:[a-z0-9_/.-]+)")
                .matcher(String.valueOf(value));
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String extractId(Object id) {
        String text = String.valueOf(id);
        var matcher = java.util.regex.Pattern
                .compile("([a-z0-9_.-]+:[a-z0-9_/.-]+)")
                .matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        int slash = text.lastIndexOf('/');
        return slash >= 0 ? text.substring(slash + 1) : text;
    }

    private static long nonItemAmount(Object value) {
        long mekAmount = com.dianzhong.lunyi.compat.MekanismCompat.chemicalAmount(value);
        if (mekAmount > 0) {
            return mekAmount;
        }
        for (String name : new String[]{"getAmount", "amount"}) {
            try {
                Object amount = value.getClass().getMethod(name).invoke(value);
                if (amount instanceof Number number) {
                    return number.longValue();
                }
            } catch (Throwable ignored) {
                // try next accessor
            }
        }
        return 1L;
    }

    /** 按带真实数量的槽位提取机器配方输入（支持 ItemStack count、SizedIngredient、流体/化学品等）。 */
    private static List<String> recipeCountedSlots(Object recipe) {
        List<String> out = new ArrayList<>();
        List<Method> richMethods = new ArrayList<>();
        for (Method method : recipe.getClass().getMethods()) {
            if (method.getParameterCount() != 0 || !isRichInputMethod(method)) {
                continue;
            }
            richMethods.add(method);
        }
        richMethods.sort(java.util.Comparator.comparing(Method::getName));
        Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<String> populatedProps = new HashSet<>();
        boolean foundPrimaryItemMethod = false;
        for (Method method : richMethods) {
            String prop = canonicalInputProperty(method.getName());
            if (populatedProps.contains(prop)) {
                continue;
            }
            try {
                Object val = method.invoke(recipe);
                if (val == null || seen.contains(val)) {
                    continue;
                }
                int before = out.size();
                collectCountedSlots(val, out, 0);
                // 仅在真正产出槽位后才记入 seen，避免惰性初始化的空列表（如 Avaritia InfinityCatalystCraftRecipe）
                // 阻塞后续 getIngredients() 读取同一实例。
                if (out.size() > before) {
                    seen.add(val);
                    populatedProps.add(prop);
                    String low = method.getName().toLowerCase(java.util.Locale.ROOT);
                    boolean isCatalystOnly = low.equals("getcatalyst") || low.equals("catalyst");
                    if (!isCatalystOnly && hasAnyItemSlot(out.subList(before, out.size()))) {
                        foundPrimaryItemMethod = true;
                    }
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        if (!foundPrimaryItemMethod) {
            try {
                Method getIngredients = recipe.getClass().getMethod("getIngredients");
                if (getIngredients.getParameterCount() == 0) {
                    Object raw = getIngredients.invoke(recipe);
                    if (raw != null && !seen.contains(raw)) {
                        int before = out.size();
                        collectCountedSlots(raw, out, 0);
                        if (out.size() > before) {
                            seen.add(raw);
                        }
                    }
                }
            } catch (Throwable ignored) {
                // no getIngredients
            }
        }
        return out;
    }

    private static String canonicalInputProperty(String methodName) {
        String low = methodName.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("get") && low.length() > 3) {
            return low.substring(3);
        }
        return low;
    }

    private static boolean isRichInputMethod(Method method) {
        Class<?> ret = method.getReturnType();
        if (ret == void.class || ret.isPrimitive() || Number.class.isAssignableFrom(ret)
                || ret == Boolean.class || ret == String.class || ret == ResourceLocation.class
                || ret.isEnum() || net.minecraft.network.chat.Component.class.isAssignableFrom(ret)) {
            return false;
        }
        String low = method.getName().toLowerCase(java.util.Locale.ROOT);
        if (low.equals("getingredients") || low.equals("getvalidinputs") || low.equals("getinputslist")
                || low.equals("getinputdisplay") || low.equals("getdisplayinput")
                || low.equals("getinputitems") || low.equals("getinputfluids")
                || low.equals("getremainingitems")
                || low.contains("output") || low.contains("result")
                || low.startsWith("is") || low.startsWith("has") || low.startsWith("can")
                || low.startsWith("test") || low.startsWith("match") || low.startsWith("decrement")
                || low.endsWith("count") || low.endsWith("amount") || low.endsWith("mode")
                || low.endsWith("cost") || low.endsWith("chance") || low.endsWith("time")
                || low.endsWith("energy") || low.endsWith("tier") || low.endsWith("display")) {
            return false;
        }
        return low.contains("input") || low.equals("getcatalyst") || low.equals("catalyst")
                || low.equals("getingredient") || low.equals("ingredient")
                || low.equals("getfluid") || low.equals("fluid") || low.equals("getfluidingredients");
    }

    private static boolean hasAnyItemSlot(List<String> slots) {
        for (String slot : slots) {
            String[] parts = splitSlot(slot);
            if (parts == null) {
                continue;
            }
            for (String raw : parts[0].split("\\|")) {
                ResourceLocation rl = ResourceLocation.tryParse(raw.trim());
                if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)
                        && BuiltInRegistries.ITEM.get(rl) != net.minecraft.world.item.Items.AIR) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collectCountedSlots(Object value, List<String> out, int depth) {
        if (value == null || depth > 5) {
            return;
        }
        if (value instanceof java.util.Optional<?> opt) {
            opt.ifPresent(v -> collectCountedSlots(v, out, depth + 1));
            return;
        }
        if (value instanceof ItemStack stack) {
            if (!stack.isEmpty()) {
                var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (key != null) {
                    out.add(key + "#" + Math.max(1, stack.getCount()));
                }
            }
            return;
        }
        if (value instanceof net.neoforged.neoforge.fluids.FluidStack fs) {
            if (!fs.isEmpty()) {
                var key = BuiltInRegistries.FLUID.getKey(fs.getFluid());
                if (key != null) {
                    out.add(key + "#" + Math.max(1, fs.getAmount()));
                }
            }
            return;
        }
        if (value instanceof net.neoforged.neoforge.fluids.crafting.FluidIngredient fi) {
            var stacks = fi.getStacks();
            if (stacks.length > 0) {
                LinkedHashSet<String> ids = new LinkedHashSet<>();
                long amt = 1L;
                for (var fs : stacks) {
                    if (!fs.isEmpty()) {
                        var key = BuiltInRegistries.FLUID.getKey(fs.getFluid());
                        if (key != null) {
                            ids.add(key.toString());
                            amt = Math.max(amt, fs.getAmount());
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    out.add(String.join("|", ids) + "#" + amt);
                }
            }
            return;
        }
        if (value instanceof Ingredient ingredient) {
            var items = ingredient.getItems();
            if (items.length > 0) {
                LinkedHashSet<String> ids = new LinkedHashSet<>();
                long count = 1L;
                try {
                    Object custom = ingredient.getCustomIngredient();
                    if (custom != null) {
                        count = Math.max(count, readPositiveCount(custom, 1L));
                    }
                } catch (Throwable ignored) {
                    // plain Ingredient
                }
                for (ItemStack item : items) {
                    if (!item.isEmpty()) {
                        var key = BuiltInRegistries.ITEM.getKey(item.getItem());
                        if (key != null) {
                            ids.add(key.toString());
                            count = Math.max(count, item.getCount());
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    out.add(String.join("|", ids) + "#" + count);
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectCountedSlots(item, out, depth + 1);
            }
            return;
        }
        if (value instanceof Object[] array) {
            for (Object item : array) {
                collectCountedSlots(item, out, depth + 1);
            }
            return;
        }
        for (String accessor : new String[]{"ingredient", "getIngredient", "getBaseIngredient", "fluid", "getFluid"}) {
            try {
                Method m = value.getClass().getMethod(accessor);
                if (m.getParameterCount() != 0) {
                    continue;
                }
                Object inner = m.invoke(value);
                if (inner != null && inner != value) {
                    long count = readPositiveCount(value, -1L);
                    boolean fluidWrapper = inner instanceof net.neoforged.neoforge.fluids.crafting.FluidIngredient
                            || inner instanceof net.neoforged.neoforge.fluids.FluidStack
                            || inner instanceof Fluid
                            || value.getClass().getName().toLowerCase(java.util.Locale.ROOT).contains("fluid");
                    List<String> nested = new ArrayList<>();
                    collectCountedSlots(inner, nested, depth + 1);
                    if (!nested.isEmpty()) {
                        for (String slot : nested) {
                            String[] parts = splitSlot(slot);
                            if (parts == null) {
                                continue;
                            }
                            long base = parseAmount(parts[1]);
                            long finalAmt;
                            if (count > 0L) {
                                if (fluidWrapper) {
                                    finalAmt = count;
                                } else {
                                    try {
                                        finalAmt = Math.multiplyExact(base, count);
                                    } catch (ArithmeticException ex) {
                                        finalAmt = Long.MAX_VALUE;
                                    }
                                }
                            } else {
                                finalAmt = base;
                            }
                            out.add(parts[0] + "#" + Math.max(1L, finalAmt));
                        }
                        return;
                    }
                }
            } catch (Throwable ignored) {
                // try next accessor
            }
        }
        try {
            Object reps = value.getClass().getMethod("getRepresentations").invoke(value);
            if (reps instanceof Iterable<?> iterableReps) {
                LinkedHashSet<String> ids = new LinkedHashSet<>();
                long amt = 1L;
                for (Object rep : iterableReps) {
                    if (rep instanceof ItemStack stack && !stack.isEmpty()) {
                        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                        if (key != null) {
                            ids.add(key.toString());
                            amt = Math.max(amt, stack.getCount());
                        }
                    } else {
                        String id = nonItemId(rep);
                        if (id != null) {
                            ids.add(id);
                            amt = Math.max(amt, nonItemAmount(rep));
                        }
                    }
                }
                if (!ids.isEmpty()) {
                    out.add(String.join("|", ids) + "#" + amt);
                }
                return;
            }
        } catch (Throwable ignored) {
            // not a representation wrapper
        }
        String cls = value.getClass().getSimpleName();
        if (cls.contains("Stack") || cls.contains("Fluid") || cls.contains("Chemical") || cls.contains("Gas")) {
            String id = nonItemId(value);
            if (id != null) {
                out.add(id + "#" + Math.max(1L, nonItemAmount(value)));
            }
        }
    }

    private static long readPositiveCount(Object target, long fallback) {
        for (String name : new String[]{"count", "getCount", "amount", "getAmount"}) {
            try {
                Method m = target.getClass().getMethod(name);
                if (m.getParameterCount() != 0) {
                    continue;
                }
                Object raw = m.invoke(target);
                if (raw instanceof Number n && n.longValue() > 0L) {
                    return n.longValue();
                }
            } catch (Throwable ignored) {
                // try next
            }
        }
        return fallback;
    }

    private static List<ItemStack> recipeInputs(Object recipe) {
        List<ItemStack> out = new ArrayList<>();
        List<Method> richMethods = new ArrayList<>();
        for (Method method : recipe.getClass().getMethods()) {
            if (method.getParameterCount() != 0 || !isRichInputMethod(method)) {
                continue;
            }
            richMethods.add(method);
        }
        richMethods.sort(java.util.Comparator.comparing(Method::getName));
        Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<String> populatedProps = new HashSet<>();
        boolean foundPrimary = false;
        for (Method method : richMethods) {
            String prop = canonicalInputProperty(method.getName());
            if (populatedProps.contains(prop)) {
                continue;
            }
            try {
                Object val = method.invoke(recipe);
                if (val == null || seen.contains(val)) {
                    continue;
                }
                int before = out.size();
                collectStacks(val, out);
                if (out.size() > before) {
                    seen.add(val);
                    populatedProps.add(prop);
                    String low = method.getName().toLowerCase(java.util.Locale.ROOT);
                    if (!low.equals("getcatalyst") && !low.equals("catalyst")) {
                        foundPrimary = true;
                    }
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        if (!foundPrimary) {
            try {
                Method getIngredients = recipe.getClass().getMethod("getIngredients");
                if (getIngredients.getParameterCount() == 0) {
                    Object raw = getIngredients.invoke(recipe);
                    if (raw != null && !seen.contains(raw)) {
                        collectStacks(raw, out);
                    }
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return out;
    }

    private static void collectStacks(Object value, List<ItemStack> out) {
        if (value == null) {
            return;
        }
        if (value instanceof ItemStack stack) {
            if (!stack.isEmpty()) {
                out.add(stack);
            }
            return;
        }
        if (value instanceof Ingredient ingredient) {
            var items = ingredient.getItems();
            if (items.length > 0) {
                out.add(items[0]);
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectStacks(item, out);
            }
            return;
        }
        // NeoForge SizedIngredient: 里面包着一个 Ingredient
        for (String accessor : new String[]{"ingredient", "getIngredient"}) {
            try {
                Object inner = value.getClass().getMethod(accessor).invoke(value);
                if (inner != null && inner != value) {
                    collectStacks(inner, out);
                    return;
                }
            } catch (Throwable ignored) {
                // 换下一个方法名
            }
        }
        try {
            Object reps = value.getClass().getMethod("getRepresentations").invoke(value);
            if (reps instanceof Iterable<?> iterableReps) {
                for (Object rep : iterableReps) {
                    collectStacks(rep, out);
                }
            }
        } catch (Throwable ignored) {
            // not an ingredient wrapper
        }
    }

    private static List<String> patternInputIds(IPatternDetails details) {
        List<String> out = new ArrayList<>();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            String id = String.valueOf(possible[0].what().getId());
            long amount = possible[0].amount() * input.getMultiplier();
            out.add(id + "#" + amount);
        }
        return out;
    }

    private static List<String> recipeInputIds(Object recipe) {
        List<String> out = new ArrayList<>();
        List<Method> richMethods = new ArrayList<>();
        for (Method method : recipe.getClass().getMethods()) {
            if (method.getParameterCount() != 0 || !isRichInputMethod(method)) {
                continue;
            }
            richMethods.add(method);
        }
        richMethods.sort(java.util.Comparator.comparing(Method::getName));
        Set<Object> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Set<String> populatedProps = new HashSet<>();
        boolean foundPrimary = false;
        for (Method method : richMethods) {
            String prop = canonicalInputProperty(method.getName());
            if (populatedProps.contains(prop)) {
                continue;
            }
            try {
                Object val = method.invoke(recipe);
                if (val == null || seen.contains(val)) {
                    continue;
                }
                int before = out.size();
                collectIds(val, out);
                if (out.size() > before) {
                    seen.add(val);
                    populatedProps.add(prop);
                    String low = method.getName().toLowerCase(java.util.Locale.ROOT);
                    if (!low.equals("getcatalyst") && !low.equals("catalyst")) {
                        foundPrimary = true;
                    }
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        if (!foundPrimary) {
            try {
                Method getIngredients = recipe.getClass().getMethod("getIngredients");
                if (getIngredients.getParameterCount() == 0) {
                    Object raw = getIngredients.invoke(recipe);
                    if (raw != null && !seen.contains(raw)) {
                        collectIds(raw, out);
                    }
                }
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return out;
    }

    private static void collectIds(Object value, List<String> out) {
        if (value == null) {
            return;
        }
        if (value instanceof ItemStack stack) {
            if (!stack.isEmpty()) {
                var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (key != null) {
                    out.add(key.toString());
                }
            }
            return;
        }
        if (value instanceof Ingredient ingredient) {
            var items = ingredient.getItems();
            if (items.length > 0) {
                var key = BuiltInRegistries.ITEM.getKey(items[0].getItem());
                if (key != null) {
                    out.add(key.toString());
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectIds(item, out);
            }
            return;
        }
        // NeoForge SizedIngredient
        for (String accessor : new String[]{"ingredient", "getIngredient"}) {
            try {
                Object inner = value.getClass().getMethod(accessor).invoke(value);
                if (inner != null && inner != value) {
                    collectIds(inner, out);
                    return;
                }
            } catch (Throwable ignored) {
                // 换下一个方法名
            }
        }
        try {
            Object reps = value.getClass().getMethod("getRepresentations").invoke(value);
            if (reps instanceof Iterable<?> iterableReps) {
                for (Object rep : iterableReps) {
                    collectIds(rep, out);
                }
                return;
            }
        } catch (Throwable ignored) {
            // not an ingredient wrapper
        }
        String id = nonItemId(value);
        if (id != null) {
            out.add(id + "#" + nonItemAmount(value));
        }
    }

    @Nullable
    private static List<ItemStack> patternInputStacks(IPatternDetails details) {
        List<ItemStack> out = new ArrayList<>();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            if (!(possible[0].what() instanceof AEItemKey itemKey)) {
                return null;
            }
            long amount = possible[0].amount() * input.getMultiplier();
            // Large processing patterns use counted slots, not an ItemStack allocation per unit.
            if (amount <= 0 || amount > 4096 - out.size()) return null;
            for (long i = 0; i < amount; i++) {
                out.add(itemKey.toStack(1));
            }
        }
        return out;
    }

    /** Pattern inputs grouped per slot: "idA|idB#amount". */
    private static List<String> patternInputSlots(IPatternDetails details) {
        List<String> out = new ArrayList<>();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            LinkedHashSet<String> ids = new LinkedHashSet<>();
            long amount = Long.MAX_VALUE;
            for (GenericStack option : possible) {
                ids.add(String.valueOf(option.what().getId()));
                amount = Math.min(amount, option.amount());
            }
            long total = (amount == Long.MAX_VALUE ? 1 : amount) * input.getMultiplier();
            out.add(String.join("|", ids) + "#" + total);
        }
        return out;
    }

    /** Every recipe slot must be covered by a pattern slot with an intersecting id and enough amount. */
    /** 只参与、不会被消耗的催化剂：校验时不算必需材料（含动态检测自返还容器物品）。 */
    private static final java.util.Set<String> CATALYSTS = java.util.Set.of(
            "mysticalagriculture:infusion_crystal",
            "mysticalagriculture:master_infusion_crystal",
            "mysticalagriculture:awakened_supremium_essence_crystal",
            "projecte:philosophers_stone");

    private static int findMatchingStack(List<ItemStack> pool, Ingredient ingredient) {
        for (int i = 0; i < pool.size(); i++) {
            if (ingredient.test(pool.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static void recordCraftingRemainder(ItemStack stack, Map<String, Long> remainderCaps) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (stack.hasCraftingRemainingItem()) {
            ItemStack rem = stack.getCraftingRemainingItem();
            if (!rem.isEmpty()) {
                var remKey = BuiltInRegistries.ITEM.getKey(rem.getItem());
                if (remKey != null) {
                    remainderCaps.merge(remKey.toString(), (long) Math.max(1, rem.getCount()), Long::sum);
                }
            }
            return;
        }
        var selfKey = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (selfKey != null && CATALYSTS.contains(selfKey.toString())) {
            remainderCaps.merge(selfKey.toString(), (long) Math.max(1, stack.getCount()), Long::sum);
        }
    }

    static boolean isSelfReturningCatalyst(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key != null && CATALYSTS.contains(key.toString())) {
            return true;
        }
        if (!stack.hasCraftingRemainingItem()) {
            return false;
        }
        ItemStack rem = stack.getCraftingRemainingItem();
        return !rem.isEmpty() && rem.is(stack.getItem());
    }

    private static boolean isSelfReturningCatalystIngredient(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        if (items.length == 0) {
            return false;
        }
        for (ItemStack item : items) {
            if (!isSelfReturningCatalyst(item)) {
                return false;
            }
        }
        return true;
    }

    static boolean allCatalyst(String ids) {
        boolean any = false;
        for (String id : ids.split("\\|")) {
            String trimmed = id.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            any = true;
            if (CATALYSTS.contains(trimmed)) {
                continue;
            }
            ResourceLocation rl = ResourceLocation.tryParse(trimmed);
            if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
                return false;
            }
            if (!isSelfReturningCatalyst(BuiltInRegistries.ITEM.get(rl).getDefaultInstance())) {
                return false;
            }
        }
        return any;
    }
    private static boolean slotMatch(List<String> recipeSlots, List<String> patternSlots) {
        return slotMatchScaled(recipeSlots, patternSlots, 1L);
    }

    static boolean slotMatchScaled(List<String> recipeSlots, List<String> patternSlots, long scale) {
        // patterns often split N copies into N single-item inputs, while the index keeps one slot of N,
        // so aggregate the pattern amounts per id before comparing
        java.util.Map<String, Long> remaining = new java.util.HashMap<>();
        for (String patternSlot : patternSlots) {
            String[] parts = splitSlot(patternSlot);
            if (parts == null) {
                continue;
            }
            long amount = parseAmount(parts[1]);
            for (String rawId : parts[0].split("\\|")) {
                String id = rawId.trim();
                if (id.isEmpty()) {
                    continue;
                }
                remaining.merge(id, amount, (a, b) -> {
                    try {
                        return Math.addExact(a, b);
                    } catch (ArithmeticException ex) {
                        return Long.MAX_VALUE;
                    }
                });
            }
        }
        record ParsedSlot(List<String> options, long need) {}
        List<ParsedSlot> required = new ArrayList<>(recipeSlots.size());
        for (String recipeSlot : recipeSlots) {
            String[] recipeParts = splitSlot(recipeSlot);
            if (recipeParts == null) {
                continue;
            }
            if (allCatalyst(recipeParts[0])) {
                // 只参与、不消耗的催化剂（注魔水晶等）：不算必需材料
                continue;
            }
            long baseNeed = parseAmount(recipeParts[1]);
            long need;
            try {
                need = Math.multiplyExact(baseNeed, scale);
            } catch (ArithmeticException ex) {
                return false;
            }
            List<String> options = new ArrayList<>();
            for (String rawId : recipeParts[0].split("\\|")) {
                String trimmed = rawId.trim();
                if (!trimmed.isEmpty()) {
                    options.add(trimmed);
                }
            }
            if (options.isEmpty()) {
                continue;
            }
            required.add(new ParsedSlot(options, need));
        }
        // 先匹配单物品槽再匹配多选标签槽，并在消耗后扣减剩余数量，防止 1 个物品重复满足多个同料槽位
        required.sort(java.util.Comparator.comparingInt(s -> s.options().size()));
        for (ParsedSlot slot : required) {
            String chosen = null;
            long bestAvail = -1L;
            for (String id : slot.options()) {
                long avail = remaining.getOrDefault(id, 0L);
                if (avail >= slot.need() && avail > bestAvail) {
                    chosen = id;
                    bestAvail = avail;
                }
            }
            if (chosen == null) {
                return false;
            }
            remaining.put(chosen, bestAvail - slot.need());
        }
        return true;
    }

    @Nullable
    private static String[] splitSlot(String slot) {
        int at = slot.lastIndexOf('#');
        if (at <= 0) {
            return new String[]{slot, "1"};
        }
        return new String[]{slot.substring(0, at), slot.substring(at + 1)};
    }

    private static boolean intersects(String idsA, String idsB) {
        for (String a : idsA.split("\\|")) {
            for (String b : idsB.split("\\|")) {
                if (a.equals(b)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static long parseAmount(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return 1L;
        }
    }
    /** Accessors that commonly wrap an ItemStack inside a mod-specific output record. */
    private static final String[] OUTPUT_ACCESSORS =
            {"getStack", "stack", "getItem", "item", "getChancedStack", "getResult", "result", "getValue",
             "value", "getOutput", "output", "left", "right", "getFirst", "getSecond"};

    /** Recursively dig out item stacks from a mod-specific output wrapper (depth-limited). */
    private static void collectOutputIdsDeep(Object value, Set<String> out, int depth) {
        if (value == null || depth > 3) {
            return;
        }
        if (value instanceof ItemStack stack) {
            if (!stack.isEmpty()) {
                var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (key != null) {
                    out.add(key.toString());
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectOutputIdsDeep(item, out, depth + 1);
            }
            return;
        }
        String id = nonItemId(value);
        if (id != null) {
            out.add(id);
            return;
        }
        for (String accessor : OUTPUT_ACCESSORS) {
            try {
                Object inner = value.getClass().getMethod(accessor).invoke(value);
                if (inner != null && inner != value) {
                    collectOutputIdsDeep(inner, out, depth + 1);
                    return;
                }
            } catch (Throwable ignored) {
                // try next accessor
            }
        }
    }
    /** All output ids a recipe object declares (by id, NBT-insensitive). */
    private static Set<String> recipeOutputIds(Level level, Object recipe) {
        Set<String> out = new HashSet<>();
        for (Method method : recipe.getClass().getMethods()) {
            String name = method.getName();
            // 覆盖 getOutput / getMainOutputDefinition / getSecondaryOutputDefinition 等常见命名
            boolean looksLikeOutput = name.equals("output") || name.equals("outputs")
                    || name.equals("result") || name.equals("results")
                    || name.equals("getResultItem") || name.equals("getResultStacks")
                    || (name.startsWith("get") && name.contains("Output"))
                    || (name.startsWith("get") && name.contains("Result"));
            if (!looksLikeOutput) {
                continue;
            }
            if (method.getParameterCount() > 1) {
                continue;
            }
            try {
                Object result = method.getParameterCount() == 0
                        ? method.invoke(recipe)
                        : method.invoke(recipe, level.registryAccess());
                collectOutputIdsDeep(result, out, 0);
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return out;
    }

    private static void collectOutputIds(Object value, Set<String> out) {
        if (value == null) {
            return;
        }
        if (value instanceof ItemStack stack) {
            if (!stack.isEmpty()) {
                var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
                if (key != null) {
                    out.add(key.toString());
                }
            }
            return;
        }
        if (value instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                collectOutputIds(item, out);
            }
            return;
        }
        String id = nonItemId(value);
        if (id != null) {
            out.add(id);
            return;
        }
        for (String accessor : new String[]{"getStack", "stack", "getItem", "item"}) {
            try {
                Object inner = value.getClass().getMethod(accessor).invoke(value);
                if (inner instanceof ItemStack innerStack && !innerStack.isEmpty()) {
                    var key = BuiltInRegistries.ITEM.getKey(innerStack.getItem());
                    if (key != null) {
                        out.add(key.toString());
                    }
                    return;
                }
            } catch (Throwable ignored) {
                // try next accessor
            }
        }
    }

    /** Every pattern output must be among the matched recipe outputs. */
    private static boolean outputsCovered(Set<String> recipeOutputs, List<String> patternOutputIds) {
        if (recipeOutputs.isEmpty()) {
            return true;   // recipe outputs unreadable, cannot verify
        }
        for (String id : patternOutputIds) {
            if (!recipeOutputs.contains(id)) {
                return false;
            }
        }
        return true;
    }

    private static boolean indexOutputsCovered(String recipeId, List<String> patternOutputIds) {
        List<String> recipeOutputs = com.dianzhong.lunyi.compat.CreatIdCompat.outputsOf(recipeId);
        if (recipeOutputs.isEmpty()) {
            return true;
        }
        for (String id : patternOutputIds) {
            if (!recipeOutputs.contains(id)) {
                return false;
            }
        }
        return true;
    }
    /** Max declared output amount of {@code wanted} in this recipe (0 when unreadable). */
    private static long recipeOutputAmount(Level level, Object recipe, AEKey wanted) {
        String id = String.valueOf(wanted.getId());
        long best = 0;
        for (Method method : recipe.getClass().getMethods()) {
            String name = method.getName();
            // 覆盖 getOutput / getMainOutputDefinition / getSecondaryOutputDefinition 等常见命名
            boolean looksLikeOutput = name.equals("output") || name.equals("outputs")
                    || name.equals("result") || name.equals("results")
                    || name.equals("getResultItem") || name.equals("getResultStacks")
                    || (name.startsWith("get") && name.contains("Output"))
                    || (name.startsWith("get") && name.contains("Result"));
            if (!looksLikeOutput) {
                continue;
            }
            if (method.getParameterCount() > 1) {
                continue;
            }
            try {
                Object result;
                if (method.getParameterCount() == 0) {
                    result = method.invoke(recipe);
                } else {
                    try {
                        result = method.invoke(recipe, level.registryAccess());
                    } catch (Throwable inner) {
                        result = method.invoke(recipe, new Object[]{null});
                    }
                }
                best = Math.max(best, amountOf(result, id));
            } catch (Throwable ignored) {
                // overload not usable
            }
        }
        return best;
    }

    private static long amountOf(Object value, String id) {
        if (value == null) {
            return 0;
        }
        if (value instanceof ItemStack stack) {
            if (stack.isEmpty()) {
                return 0;
            }
            var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            return key != null && key.toString().equals(id) ? stack.getCount() : 0;
        }
        if (value instanceof Iterable<?> iterable) {
            long best = 0;
            for (Object item : iterable) {
                best = Math.max(best, amountOf(item, id));
            }
            return best;
        }
        String other = nonItemId(value);
        if (id.equals(other)) {
            return nonItemAmount(value);
        }
        for (String accessor : new String[]{"getStack", "stack", "getItem", "item"}) {
            try {
                Object inner = value.getClass().getMethod(accessor).invoke(value);
                if (inner instanceof ItemStack innerStack && !innerStack.isEmpty()) {
                    var key = BuiltInRegistries.ITEM.getKey(innerStack.getItem());
                    if (key != null && key.toString().equals(id)) {
                        return innerStack.getCount();
                    }
                }
            } catch (Throwable ignored) {
                // try next accessor
            }
        }
        return 0;
    }

    private static long indexOutputAmount(String recipeId, AEKey wanted) {
        String id = String.valueOf(wanted.getId());
        long best = 0;
        var entries = com.dianzhong.lunyi.compat.CreatIdCompat.outputAmountsOf(recipeId);
        if (entries.isEmpty()) {
            entries = com.dianzhong.lunyi.compat.CreatIdCompat.outputsOf(recipeId);
        }
        for (String entry : entries) {
            int at = lastCountSeparator(entry);
            String entryId = at > 0 ? entry.substring(0, at) : entry;
            if (!entryId.equals(id)) {
                continue;
            }
            try {
                best = Math.max(best, at > 0 ? Long.parseLong(entry.substring(at + 1)) : 1L);
            } catch (Throwable ignored) {
                best = Math.max(best, 1L);
            }
        }
        return best;
    }

    private static int lastCountSeparator(String entry) {
        int at = entry.lastIndexOf('x');
        if (at <= 0 || at + 1 >= entry.length()) {
            return -1;
        }
        for (int i = at + 1; i < entry.length(); i++) {
            char c = entry.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
        }
        return at;
    }
    /** Pattern must not claim more per craft than the real recipe produces. */
    private static boolean overclaims(long recipeAmount, List<GenericStack> outputs) {
        boolean tooMuch = recipeAmount > 0 && !outputs.isEmpty()
                && outputs.get(0).amount() > recipeAmount;
        if (com.dianzhong.lunyi.Config.LOG_VALIDATION.get()) {
            ae2lunyi.LOGGER.info("overclaim check recipeAmount={} patternAmount={} -> {}",
                    recipeAmount, outputs.isEmpty() ? 0 : outputs.get(0).amount(),
                    tooMuch ? "REJECT" : "ok");
        }
        return tooMuch;
    }
    /** Every required id must be present in actual; extra ids in actual are allowed (tags). */
    private static boolean subsetMatch(List<String> required, List<String> actual) {
        Set<String> actualSet = new HashSet<>();
        for (String entry : actual) {
            int at = entry.indexOf('#');
            actualSet.add(at > 0 ? entry.substring(0, at) : entry);
        }
        if (actualSet.isEmpty()) {
            return false;
        }
        for (String entry : required) {
            int at = entry.indexOf('#');
            String id = at > 0 ? entry.substring(0, at) : entry;
            if (!actualSet.contains(id)) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameMultiset(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) {
            return false;
        }
        List<ItemStack> pool = new ArrayList<>(b);
        for (ItemStack want : a) {
            int found = -1;
            for (int i = 0; i < pool.size(); i++) {
                if (ItemStack.isSameItem(pool.get(i), want)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                return false;
            }
            pool.remove(found);
        }
        return true;
    }

    /**
     * 灵魂绑定：配方通过 entityType() 声明需要哪种生物的灵魂，而灵魂瓶的实体会存进物品组件里。
     * 这里要求样板里除了「被绑定物品」之外，至少还有一个输入的道具数据里带着该实体 id。
     */
    private static boolean soulMatches(Object recipe, List<ItemStack> patternInputs, Ingredient boundItem) {
        Object entityType = null;
        try {
            var method = recipe.getClass().getMethod("entityType");
            if (method.getParameterCount() == 0) {
                entityType = method.invoke(recipe);
            }
        } catch (Throwable ignored) {
            return true;   // 读不到实体要求就不额外限制
        }
        if (!(entityType instanceof java.util.Optional<?> optional) || optional.isEmpty()) {
            return true;
        }
        String wanted = String.valueOf(optional.get());
        // ResourceKey 的 toString 是 "ResourceKey[minecraft:entity_type / minecraft:zombie]"，
        // 只保留最后那段 id
        int slash = wanted.lastIndexOf('/');
        if (slash >= 0) {
            wanted = wanted.substring(slash + 1).replace("]", "").trim();
        }
        for (ItemStack stack : patternInputs) {
            if (stack.isEmpty() || boundItem.test(stack)) {
                continue;   // 跳过被绑定物品本身
            }
            if (String.valueOf(stack.getComponents()).contains(wanted)) {
                return true;
            }
        }
        return false;
    }
}
