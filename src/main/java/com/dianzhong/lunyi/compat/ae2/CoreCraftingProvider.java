package com.dianzhong.lunyi.compat.ae2;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Pattern provider for the planning phase.
 * Advertises only patterns that pass RecipeValidator (strict mode).
 * pushPattern validates via RecipeValidator before accepting an external push.
 */
public final class CoreCraftingProvider implements ICraftingProvider, IActionHost {
    private final WheelchairCpuBlockEntity core;

    public CoreCraftingProvider(WheelchairCpuBlockEntity core) {
        this.core = core;
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return decode(core.getPatterns(), core.getLevel());
    }

    @Override public int getPatternPriority() { return Integer.MAX_VALUE; }

    static List<IPatternDetails> decode(List<ItemStack> stacks, Level level) {
        if (level == null) return List.of();
        List<IPatternDetails> out = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            IPatternDetails details = PatternDetailsHelper.decodePattern(stack, level);
            if (details == null) continue;
            if (RecipeValidator.check(level, details) != RecipeValidator.Check.OK) {
                continue;
            }
            out.add(details);
        }
        return out;
    }

    @Override
    public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
        return push(getActionableNode(), core.getLevel(), details, inputs);
    }

    static boolean push(IGridNode node, Level level, IPatternDetails details, KeyCounter[] inputs) {
        if (node == null || node.getGrid() == null || level == null) return false;
        if (RecipeValidator.check(level, details) != RecipeValidator.Check.OK) {
            ae2lunyi.LOGGER.info("Wheelchair core: refused an invalid pattern push from another CPU");
            return false;
        }
        try {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            long tick = server == null ? 0L : server.getTickCount();
            var retained = com.dianzhong.lunyi.compat.ae2.planner.MmcrPatterns.retained(details);
            if (retained != null) {
                for (var entry : retained.entrySet()) {
                    long left = entry.getValue();
                    for (KeyCounter input : inputs) left -= Math.min(left, input.get(entry.getKey()));
                    if (left > 0) return false;
                }
                retained.forEach((key, amount) -> PendingDeliveries.add(node.getGrid(), key, amount, tick));
            }
            // Return container remainders (e.g., glass bottle from honey bottle, bucket, infusion crystal).
            IPatternDetails.IInput[] patternInputs = details.getInputs();
            if (inputs != null && patternInputs != null) {
                int slots = Math.min(patternInputs.length, inputs.length);
                for (int i = 0; i < slots; i++) {
                    KeyCounter supplied = inputs[i];
                    if (supplied == null) continue;
                    IPatternDetails.IInput spec = patternInputs[i];
                    for (var entry : supplied) {
                        long qty = entry.getLongValue();
                        if (qty <= 0) continue;
                        var rem = spec.getRemainingKey(entry.getKey());
                        if (rem == null) continue;
                        long remCount = qty / unitAmount(spec, entry.getKey());
                        if (remCount > 0) {
                            PendingDeliveries.add(node.getGrid(), rem, remCount, tick);
                        }
                    }
                }
            }
            for (GenericStack out : details.getOutputs()) {
                PendingDeliveries.add(node.getGrid(), out.what(), out.amount(), tick);
            }
            return true;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.error("Wheelchair core: pushPattern failed", t);
            return false;
        }
    }

    private static long unitAmount(IPatternDetails.IInput spec, appeng.api.stacks.AEKey suppliedKey) {
        GenericStack[] possible = spec.getPossibleInputs();
        if (possible == null || possible.length == 0) return 1L;
        for (GenericStack option : possible) {
            if (option != null && suppliedKey.matches(option) && option.amount() > 0) {
                return option.amount();
            }
        }
        return Math.max(1L, possible[0].amount());
    }

    @Override
    public boolean isBusy() { return false; }

    @Override
    public IGridNode getActionableNode() {
        return this.core.getMainNode().getNode();
    }
}
