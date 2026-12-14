package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ChildCraftingSimulationState;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.planner.MmcrPatterns;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.mixin.SplitJobAccess;
import net.minecraft.world.level.Level;

/** Execute ready local batches from this child's AE2 reservation (including multi-output and remainder patterns). */
public final class SplitBatchCrafting {
    private static final int MAX_BATCHES_PER_TICK = 64;

    private SplitBatchCrafting() {}

    public static boolean run(CraftingCpuLogic cpu, SplitJobAccess job, CraftingService service,
                              IEnergyService energy, Level level) {
        boolean any = false;
        for (int round = 0; round < MAX_BATCHES_PER_TICK; round++) {
            GenericStack finalOutput = cpu.getFinalJobOutput();
            if (finalOutput == null) break;
            if (!runOnce(cpu, job, service, energy, level, finalOutput.what())) break;
            any = true;
        }
        return any;
    }

    private static boolean runOnce(CraftingCpuLogic cpu, SplitJobAccess job, CraftingService service,
                                   IEnergyService energy, Level level, AEKey finalKey) {
        var tasks = job.ae2lunyi$tasks().entrySet().iterator();
        while (tasks.hasNext()) {
            var task = tasks.next();
            var pattern = task.getKey();
            long remaining = task.getValue().ae2lunyi$count();
            if (remaining < 2 || pattern.getOutputs().isEmpty() || !hasLocalProvider(service, pattern)) continue;

            var inventory = cpu.getInventory();
            var expectedOutputs = new KeyCounter();
            var remainders = new KeyCounter();
            var chosen = CraftingCpuHelper.extractPatternInputs(pattern, new ChildCraftingSimulationState(inventory),
                    level, expectedOutputs, remainders);
            if (chosen == null || expectedOutputs.isEmpty()) continue;
            if (finalKey != null && remainders.get(finalKey) > 0) continue;
            if (RecipeValidator.check(level, pattern) != RecipeValidator.Check.OK) continue;
            var retained = MmcrPatterns.retained(pattern);
            if (retained != null && !retained.isEmpty()) continue;

            long copies = remaining;
            var perCraft = new KeyCounter();
            for (var slot : chosen) {
                for (var entry : slot) {
                    long amount = entry.getLongValue();
                    if (amount < 0 || Long.MAX_VALUE - perCraft.get(entry.getKey()) < amount) {
                        copies = 0;
                        break;
                    }
                    perCraft.add(entry.getKey(), amount);
                }
                if (copies == 0) break;
            }
            if (copies < 2) continue;

            for (var entry : perCraft) {
                long need = entry.getLongValue();
                if (need <= 0) continue;
                long have = inventory.list.get(entry.getKey());
                if (have < need) {
                    copies = 0;
                    break;
                }
                long ret = remainders.get(entry.getKey());
                if (ret < need) {
                    long netNeed = need - ret;
                    copies = Math.min(copies, 1L + (have - need) / netNeed);
                }
            }
            if (copies < 2) continue;

            // Leave room for every output and any net remainder addition so nothing can overflow Long.MAX_VALUE.
            var totalAdded = new KeyCounter();
            for (var entry : expectedOutputs) {
                long outAmt = entry.getLongValue();
                if (outAmt <= 0) {
                    copies = 0;
                    break;
                }
                copies = Math.min(copies, Long.MAX_VALUE / outAmt);
                long waitingRoom = Long.MAX_VALUE - job.ae2lunyi$waitingFor().list.get(entry.getKey());
                copies = Math.min(copies, waitingRoom / outAmt);
                if (Long.MAX_VALUE - totalAdded.get(entry.getKey()) < outAmt) {
                    copies = 0;
                    break;
                }
                totalAdded.add(entry.getKey(), outAmt);
            }
            if (copies < 2) continue;

            for (var entry : remainders) {
                long remAmt = entry.getLongValue();
                if (remAmt <= 0) continue;
                long netAdd = remAmt - perCraft.get(entry.getKey());
                if (netAdd > 0) {
                    if (Long.MAX_VALUE - totalAdded.get(entry.getKey()) < netAdd) {
                        copies = 0;
                        break;
                    }
                    totalAdded.add(entry.getKey(), netAdd);
                }
            }
            if (copies < 2) continue;

            for (var entry : totalAdded) {
                long added = entry.getLongValue();
                if (added <= 0) continue;
                copies = Math.min(copies, Long.MAX_VALUE / added);
                long room = Long.MAX_VALUE - inventory.list.get(entry.getKey());
                copies = Math.min(copies, room / added);
            }
            if (copies < 2) continue;

            double unitPower = CraftingCpuHelper.calculatePatternPower(chosen);
            if (unitPower > 0) {
                double available = energy.extractAEPower(unitPower * copies, Actionable.SIMULATE, PowerMultiplier.CONFIG);
                copies = Math.min(copies, (long) (available / unitPower));
            }
            if (copies < 2) continue;

            for (var entry : perCraft) {
                long need = entry.getLongValue();
                long ret = remainders.get(entry.getKey());
                if (need > ret) {
                    inventory.extract(entry.getKey(), (need - ret) * copies, Actionable.MODULATE);
                }
            }
            for (var entry : remainders) {
                long remAmt = entry.getLongValue();
                long need = perCraft.get(entry.getKey());
                if (remAmt > need) {
                    inventory.insert(entry.getKey(), (remAmt - need) * copies, Actionable.MODULATE);
                }
            }
            if (unitPower > 0) {
                energy.extractAEPower(unitPower * copies, Actionable.MODULATE, PowerMultiplier.CONFIG);
            }
            if (copies == remaining) tasks.remove();
            else task.getValue().ae2lunyi$count(remaining - copies);

            // Deliver byproducts/intermediates first so cpu.insert(finalKey) calling finishJob(true)
            // sees every secondary output already in cpu.inventory and never runs against a cleared job.
            long finalPerCraft = 0L;
            for (var entry : expectedOutputs) {
                AEKey key = entry.getKey();
                long perOut = entry.getLongValue();
                if (key.equals(finalKey)) {
                    finalPerCraft = perOut;
                    continue;
                }
                long produced = perOut * copies;
                job.ae2lunyi$waitingFor().insert(key, produced, Actionable.MODULATE);
                produced -= cpu.insert(key, produced, Actionable.MODULATE);
                if (produced > 0) inventory.insert(key, produced, Actionable.MODULATE);
            }
            if (finalPerCraft > 0L) {
                long produced = finalPerCraft * copies;
                long requested = Math.min(job.ae2lunyi$remainingAmount(), produced);
                if (requested > 0L) {
                    job.ae2lunyi$waitingFor().insert(finalKey, requested, Actionable.MODULATE);
                    produced -= cpu.insert(finalKey, requested, Actionable.MODULATE);
                }
                if (produced > 0L) inventory.insert(finalKey, produced, Actionable.MODULATE);
            }
            return true;
        }
        return false;
    }

    private static boolean hasLocalProvider(CraftingService service, IPatternDetails pattern) {
        for (var provider : service.getProviders(pattern)) {
            if (provider instanceof CoreCraftingProvider || provider instanceof WheelchairProvider
                    || provider instanceof AstralCraftingProvider) {
                var node = ((IActionHost) provider).getActionableNode();
                if (node != null && node.isActive() && !provider.isBusy()) return true;
            }
        }
        return false;
    }
}
