package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ChildCraftingSimulationState;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.planner.MmcrPatterns;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.mixin.SplitJobAccess;
import net.minecraft.world.level.Level;

/** Execute one ready local batch from this child's AE2 reservation. */
public final class SplitBatchCrafting {
    private SplitBatchCrafting() {}

    public static boolean run(CraftingCpuLogic cpu, SplitJobAccess job, CraftingService service,
                              IEnergyService energy, Level level) {
        var tasks = job.ae2lunyi$tasks().entrySet().iterator();
        while (tasks.hasNext()) {
            var task = tasks.next();
            var pattern = task.getKey();
            long remaining = task.getValue().ae2lunyi$count();
            if (remaining < 2 || pattern.getOutputs().size() != 1 || !hasLocalProvider(service, pattern)) continue;

            var inventory = cpu.getInventory();
            var remainders = new KeyCounter();
            var chosen = CraftingCpuHelper.extractPatternInputs(pattern, new ChildCraftingSimulationState(inventory),
                    level, new KeyCounter(), remainders);
            if (chosen == null || !remainders.isEmpty()) continue;
            if (RecipeValidator.check(level, pattern) != RecipeValidator.Check.OK) continue;
            var retained = MmcrPatterns.retained(pattern);
            if (retained != null && !retained.isEmpty()) continue;

            var output = pattern.getOutputs().getFirst();
            if (output.amount() <= 0) continue;
            long copies = Math.min(remaining, Long.MAX_VALUE / output.amount());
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
            }
            for (var entry : perCraft) {
                if (entry.getLongValue() > 0) {
                    copies = Math.min(copies, inventory.list.get(entry.getKey()) / entry.getLongValue());
                }
            }
            // Leave room for the output even if the requester's inventory refuses it.
            long room = Long.MAX_VALUE - inventory.list.get(output.what());
            copies = Math.min(copies, room / output.amount());
            long waitingRoom = Long.MAX_VALUE - job.ae2lunyi$waitingFor().list.get(output.what());
            copies = Math.min(copies, waitingRoom / output.amount());
            if (copies < 2) continue;
            double unitPower = CraftingCpuHelper.calculatePatternPower(chosen);
            if (unitPower > 0) {
                double available = energy.extractAEPower(unitPower * copies, Actionable.SIMULATE, PowerMultiplier.CONFIG);
                copies = Math.min(copies, (long) (available / unitPower));
            }
            if (copies < 2) continue;

            for (var entry : perCraft) {
                inventory.extract(entry.getKey(), entry.getLongValue() * copies, Actionable.MODULATE);
            }
            energy.extractAEPower(unitPower * copies, Actionable.MODULATE, PowerMultiplier.CONFIG);
            if (copies == remaining) tasks.remove();
            else task.getValue().ae2lunyi$count(remaining - copies);

            long produced = output.amount() * copies;
            long requested = output.what().equals(cpu.getFinalJobOutput().what())
                    ? Math.min(job.ae2lunyi$remainingAmount(), produced) : produced;
            job.ae2lunyi$waitingFor().insert(output.what(), requested, Actionable.MODULATE);
            produced -= cpu.insert(output.what(), requested, Actionable.MODULATE);
            if (produced > 0) inventory.insert(output.what(), produced, Actionable.MODULATE);
            return true;
        }
        return false;
    }

    private static boolean hasLocalProvider(CraftingService service, IPatternDetails pattern) {
        for (var provider : service.getProviders(pattern)) {
            if (provider instanceof CoreCraftingProvider || provider instanceof WheelchairProvider) {
                var node = ((IActionHost) provider).getActionableNode();
                if (node != null && node.isActive() && !provider.isBusy()) return true;
            }
        }
        return false;
    }
}
