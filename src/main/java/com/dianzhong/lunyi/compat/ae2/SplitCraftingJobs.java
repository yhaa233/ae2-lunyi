package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.*;
import appeng.api.networking.events.GridCraftingCpuChange;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Independent AE2 execution engines for plans that need their original providers or substitutions. */
public final class SplitCraftingJobs {
    public interface Cluster {
        void ae2lunyi$bind(WheelchairCpuBlockEntity core, long bytes, Component name);
        boolean ae2lunyi$isJob();
    }

    private record Job(long id, CraftingCPUCluster cpu) {}
    private final WheelchairCpuBlockEntity core;
    private final List<Job> jobs = new ArrayList<>();
    private long nextId;
    private ListTag pending;

    public SplitCraftingJobs(WheelchairCpuBlockEntity core) { this.core = core; }

    private Job create(long id, long bytes) {
        var pos = core.getBlockPos();
        var cpu = new CraftingCPUCluster(pos, pos);
        ((Cluster) (Object) cpu).ae2lunyi$bind(core, bytes, Component.translatable("gui.ae2_lunyi.split_job", id));
        return new Job(id, cpu);
    }

    public ICraftingSubmitResult submit(IGrid grid, ICraftingPlan plan, IActionSource source, ICraftingRequester requester) {
        long bytes = Math.max(1, plan.bytes());
        if (bytes > WheelchairCpu.pool(grid).available().getAvailableStorage()) return CraftingSubmitResult.CPU_TOO_SMALL;
        var job = create(++nextId, bytes);
        jobs.add(job);
        try {
            return job.cpu.submitJob(grid, plan, source, requester);
        } finally {
            if (drained(job)) jobs.remove(job);
            else changed();
        }
    }

    private static boolean drained(Job job) {
        return !job.cpu.isBusy() && job.cpu.craftingLogic.getInventory().list.isEmpty();
    }

    private void changed() {
        core.setChanged();
        var node = core.getActionableNode();
        if (node != null) node.getGrid().postEvent(new GridCraftingCpuChange(node));
    }

    public void prune() { if (jobs.removeIf(SplitCraftingJobs::drained)) changed(); }

    public void forEach(java.util.function.Consumer<CraftingCPUCluster> action) {
        jobs.forEach(job -> action.accept(job.cpu));
    }

    public long remaining(long free) {
        for (var job : jobs) free = Math.max(0, free - job.cpu.getAvailableStorage());
        return free;
    }

    public void save(CompoundTag data, HolderLookup.Provider registries) {
        data.putLong("nextSplitCpuId", nextId);
        if (pending != null) {
            data.put("splitCpuJobs", pending.copy());
            return;
        }
        var entries = new ListTag();
        for (var job : jobs) {
            var entry = new CompoundTag();
            job.cpu.writeToNBT(entry, registries);
            entry.putLong("id", job.id);
            entry.putLong("bytes", job.cpu.getAvailableStorage());
            entries.add(entry);
        }
        data.put("splitCpuJobs", entries);
    }

    public void load(CompoundTag data) {
        jobs.clear();
        nextId = data.getLong("nextSplitCpuId");
        pending = data.getList("splitCpuJobs", Tag.TAG_COMPOUND).copy();
    }

    public void restore() {
        if (pending == null || core.getLevel() == null) return;
        for (var raw : pending) {
            var entry = (CompoundTag) raw;
            var job = create(entry.getLong("id"), Math.max(1, entry.getLong("bytes")));
            job.cpu.readFromNBT(entry, core.getLevel().registryAccess());
            jobs.add(job);
        }
        pending = null;
        if (!jobs.isEmpty()) changed();
    }

    public void breakJobs() {
        var level = core.getLevel();
        restore();
        if (level == null || level.isClientSide || jobs.isEmpty()) return;
        List<ItemStack> drops = new ArrayList<>();
        for (var job : jobs) {
            job.cpu.cancelJob();
            var inventory = job.cpu.craftingLogic.getInventory();
            for (var entry : inventory.list) {
                entry.getKey().addDrops(entry.getLongValue(), drops, level, core.getBlockPos());
            }
            inventory.clear();
        }
        jobs.clear();
        for (var stack : drops) net.minecraft.world.level.block.Block.popResource(level, core.getBlockPos(), stack);
        changed();
    }
}
