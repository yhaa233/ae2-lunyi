package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.AstralCraftingProvider;
import com.dianzhong.lunyi.compat.ae2.CoreCraftingProvider;
import com.dianzhong.lunyi.compat.ae2.WheelchairProvider;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/** Only the recipes selected by AE2 for this particular order. */
public final class PatternIndex {
    public record Candidate(IPatternDetails pattern, AEKey output, long perCraftYield, boolean fromCore) {}
    private final Map<AEKey, List<Candidate>> index;

    private PatternIndex(Map<AEKey, List<Candidate>> index) {
        this.index = Map.copyOf(index);
    }

    public static PatternIndex ofCandidates(Map<AEKey, List<Candidate>> candidates) {
        return new PatternIndex(candidates);
    }

    /** A mixed or emitted job needs a real AE2 CPU to wait for its physical providers. */
    public static @Nullable PatternIndex forCorePlan(ICraftingPlan plan, CraftingService service) {
        if (plan.simulation() || !plan.emittedItems().isEmpty() || plan.patternTimes().isEmpty()) return null;
        Map<AEKey, List<Candidate>> candidates = new LinkedHashMap<>();
        List<IPatternDetails> patterns = new ArrayList<>();
        for (var pattern : plan.patternTimes().keySet()) {
            boolean local = false;
            for (var provider : service.getProviders(pattern)) {
                if (provider instanceof CoreCraftingProvider || provider instanceof WheelchairProvider
                        || provider instanceof AstralCraftingProvider) {
                    local = true;
                    break;
                }
            }
            if (!local) return null;
            for (var input : pattern.getInputs()) {
                // AE2 knows which substitution it reserved. The fast planner uses a single concrete input.
                if (input.getPossibleInputs().length != 1) return null;
            }
            var outputs = pattern.getOutputs();
            if (outputs.isEmpty()) continue;
            patterns.add(pattern);
            var primary = outputs.getFirst();
            var list = candidates.computeIfAbsent(primary.what(), ignored -> new ArrayList<>());
            if (!list.isEmpty()) return null;
            list.add(new Candidate(pattern, primary.what(), primary.amount(), true));
        }
        // Index secondary outputs only when no primary pattern already produces that item,
        // so byproduct-returning patterns do not conflict with dedicated seed recipes.
        Map<AEKey, List<Candidate>> secondary = new LinkedHashMap<>();
        for (var pattern : patterns) {
            var outputs = pattern.getOutputs();
            var primaryKey = outputs.getFirst().what();
            for (int i = 1; i < outputs.size(); i++) {
                var output = outputs.get(i);
                if (output.what().equals(primaryKey) || candidates.containsKey(output.what())) continue;
                var list = secondary.computeIfAbsent(output.what(), ignored -> new ArrayList<>());
                if (!list.isEmpty()) return null;
                list.add(new Candidate(pattern, output.what(), output.amount(), true));
            }
        }
        candidates.putAll(secondary);
        return candidates.containsKey(plan.finalOutput().what()) ? new PatternIndex(candidates) : null;
    }

    public List<Candidate> forOutput(AEKey key) {
        return index.getOrDefault(key, List.of());
    }
}
