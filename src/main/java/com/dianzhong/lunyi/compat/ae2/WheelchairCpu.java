package com.dianzhong.lunyi.compat.ae2;

import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.me.service.CraftingService;
import appeng.api.config.Actionable;
import java.util.UUID;
import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** One available CPU per network, plus one CPU for each order awaiting delivery. */
public final class WheelchairCpu implements ICraftingCPU, FastCraftJob {
    private static final Map<IGrid, Pool> POOLS = Collections.synchronizedMap(new WeakHashMap<>());

    public static Pool pool(IGrid grid) {
        return POOLS.computeIfAbsent(grid, Pool::new);
    }

    static void clearPools() {
        POOLS.clear();
    }

    public static final class Pool {
        private final java.lang.ref.WeakReference<IGrid> grid;
        private Pool(IGrid grid) { this.grid = new java.lang.ref.WeakReference<>(grid); }

        private synchronized long availableBytes() {
            long remaining = freeBytes;
            var network = grid.get();
            if (network != null) {
                for (var core : network.getMachines(com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.class)) {
                    remaining = core.splitJobs().remaining(remaining);
                }
            }
            return remaining;
        }
        private final WheelchairCpu available = new WheelchairCpu(this, null, 0, 0);
        private final Set<WheelchairCpu> jobs = new LinkedHashSet<>();
        private long freeBytes = Long.MAX_VALUE;
        private long nextId = 1;

        public synchronized List<WheelchairCpu> jobs() {
            return List.copyOf(jobs);
        }

        public WheelchairCpu available() {
            return available;
        }

        public synchronized boolean contains(WheelchairCpu cpu) {
            return available == cpu || jobs.contains(cpu);
        }

        @Nullable
        synchronized WheelchairCpu reserve(GenericStack output, long bytes) {
            long needed = Math.max(1, bytes);
            if (needed > availableBytes()) return null;
            WheelchairCpu cpu = new WheelchairCpu(this, output, needed, nextId++);
            freeBytes -= needed;
            jobs.add(cpu);
            return cpu;
        }

        private synchronized void release(WheelchairCpu cpu) {
            if (jobs.remove(cpu)) freeBytes += cpu.bytes;
        }
    }

    private final Pool pool;
    private final GenericStack output;
    private final long bytes;
    private final long id;
    private final long started = System.nanoTime();
    private int pendingKeys;
    private long delivered;
    private CraftingLink cpuLink;
    private long requesterRemaining;

    @Override
    public CraftingLink connectRequester(CraftingService service,
                                                  ICraftingRequester requester) {
        var uuid = UUID.randomUUID();
        cpuLink = new CraftingLink(
                CraftingCpuHelper.generateLinkData(uuid, false, false), this);
        var link = new CraftingLink(
                CraftingCpuHelper.generateLinkData(uuid, false, true), requester);
        service.addLink(cpuLink);
        service.addLink(link);
        requesterRemaining = output.amount();
        return link;
    }

    @Override
    public long requestedPortion(AEKey key, long amount) {
        return cpuLink != null && !cpuLink.isCanceled() && key.equals(output.what())
                ? Math.min(requesterRemaining, amount) : 0;
    }

    @Override
    public long sendToRequester(AEKey key, long amount) {
        long accepted = cpuLink.insert(key, amount, Actionable.MODULATE);
        requesterRemaining -= accepted;
        return accepted;
    }

    private WheelchairCpu(Pool pool, @Nullable GenericStack output, long bytes, long id) {
        this.pool = pool;
        this.output = output;
        this.bytes = bytes;
        this.id = id;
    }

    @Override
    public void awaiting(int keys) {
        pendingKeys = keys;
    }

    @Override
    public void onDelivery(AEKey key, long inserted, boolean finished) {
        if (cpuLink != null && requesterRemaining == 0 && !cpuLink.isDone() && !cpuLink.isCanceled()) cpuLink.markDone();
        if (output.what().equals(key)) delivered += Math.min(inserted, output.amount() - delivered);
        if (finished && --pendingKeys == 0) pool.release(this);
    }

    @Override public boolean isBusy() { return output != null && pool.contains(this); }
    @Override public @Nullable CraftingJobStatus getJobStatus() {
        return isBusy() ? new CraftingJobStatus(output, output.amount(), delivered, System.nanoTime() - started) : null;
    }

    // Crafting already consumed the ingredients. Keep delivering the finished goods on cancellation.
    @Override public void cancelJob() {
        if (cpuLink != null && !cpuLink.isDone()) cpuLink.cancel();
        pool.release(this);
    }
    @Override public long getAvailableStorage() {
        synchronized (pool) {
            return output == null ? pool.availableBytes() : bytes;
        }
    }
    @Override public int getCoProcessors() { return com.dianzhong.lunyi.Config.getWheelchairCpuThreadsInt(); }
    @Override public Component getName() {
        return output == null ? Component.translatable("block.ae2_lunyi.wheelchair_cpu")
                : Component.translatable("gui.ae2_lunyi.split_job", id);
    }
    @Override public CpuSelectionMode getSelectionMode() { return CpuSelectionMode.ANY; }
}
