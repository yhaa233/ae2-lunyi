package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.*;
import appeng.api.networking.events.GridCraftingCpuChange;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Independent AE2 execution engines for plans that need their original providers or substitutions. */
public final class SplitCraftingJobs {
    public interface Host extends IActionHost {
        BlockPos pos();
        @Nullable Level level();
        void markHostDirty();
        boolean unlimitedCapacity();
        int coProcessors();
        Component jobName(long id);
    }

    public interface Cluster {
        void ae2lunyi$bind(WheelchairCpuBlockEntity core, long bytes, Component name);
        default void ae2lunyi$bindHost(Host host, long bytes, Component name) {}
        boolean ae2lunyi$isJob();
    }

    private record Job(long id, CraftingCPUCluster cpu) {}
    @Nullable private final WheelchairCpuBlockEntity legacyCore;
    private final Host host;
    private final List<Job> jobs = new ArrayList<>();
    private long nextId;
    private ListTag pending;

    public SplitCraftingJobs(WheelchairCpuBlockEntity core) {
        this.legacyCore = core;
        this.host = new Host() {
            @Override public BlockPos pos() { return core.getBlockPos(); }
            @Override public @Nullable Level level() { return core.getLevel(); }
            @Override public void markHostDirty() { core.setChanged(); }
            @Override public boolean unlimitedCapacity() { return false; }
            @Override public int coProcessors() { return Config.getWheelchairCpuThreadsInt(); }
            @Override public Component jobName(long id) { return Component.translatable("gui.ae2_lunyi.split_job", id); }
            @Override public @Nullable IGridNode getActionableNode() { return core.getActionableNode(); }
        };
    }

    public SplitCraftingJobs(Host host) {
        this.legacyCore = null;
        this.host = host;
    }

    private Job create(long id, long bytes) {
        var pos = host.pos();
        var cpu = new CraftingCPUCluster(pos, pos);
        var name = host.jobName(id);
        if (legacyCore != null) {
            ((Cluster) (Object) cpu).ae2lunyi$bind(legacyCore, bytes, name);
        } else {
            ((Cluster) (Object) cpu).ae2lunyi$bindHost(host, bytes, name);
        }
        return new Job(id, cpu);
    }

    public ICraftingSubmitResult submit(IGrid grid, ICraftingPlan plan, IActionSource source, ICraftingRequester requester) {
        long bytes = Math.max(1, plan.bytes());
        if (!host.unlimitedCapacity() && bytes > WheelchairCpu.pool(grid).available().getAvailableStorage()) {
            return CraftingSubmitResult.CPU_TOO_SMALL;
        }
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
        host.markHostDirty();
        var node = host.getActionableNode();
        if (node != null && node.getGrid() != null) node.getGrid().postEvent(new GridCraftingCpuChange(node));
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
        var level = host.level();
        if (pending == null || level == null) return;
        for (var raw : pending) {
            var entry = (CompoundTag) raw;
            var job = create(entry.getLong("id"), Math.max(1, entry.getLong("bytes")));
            job.cpu.readFromNBT(entry, level.registryAccess());
            jobs.add(job);
        }
        pending = null;
        if (!jobs.isEmpty()) changed();
    }

    public void breakJobs() {
        var level = host.level();
        restore();
        if (level == null || level.isClientSide || jobs.isEmpty()) return;
        var pos = host.pos();
        List<ItemStack> drops = new ArrayList<>();
        for (var job : jobs) {
            job.cpu.cancelJob();
            var inventory = job.cpu.craftingLogic.getInventory();
            for (var entry : inventory.list) {
                entry.getKey().addDrops(entry.getLongValue(), drops, level, pos);
            }
            inventory.clear();
        }
        jobs.clear();
        for (var stack : drops) net.minecraft.world.level.block.Block.popResource(level, pos, stack);
        changed();
    }
}
