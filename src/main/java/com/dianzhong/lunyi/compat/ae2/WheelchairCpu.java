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
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import java.math.BigInteger;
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
        private Pool(IGrid ignored) {}

        private final WheelchairCpu available = new WheelchairCpu(this, null, HugeCount.ZERO, 0, 0);
        private final Set<WheelchairCpu> jobs = new LinkedHashSet<>();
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

        synchronized WheelchairCpu reserve(GenericStack output, long bytes) {
            return reserveHuge(output, output == null ? HugeCount.ZERO : HugeCount.of(output.amount()), bytes);
        }

        synchronized WheelchairCpu reserve(GenericStack output, BigInteger exactAmount, long bytes) {
            return reserveHuge(output, exactAmount != null && exactAmount.signum() > 0
                    ? HugeCount.of(exactAmount)
                    : (output == null ? HugeCount.ZERO : HugeCount.of(output.amount())), bytes);
        }

        synchronized WheelchairCpu reserveHuge(GenericStack output, HugeCount exactAmount, long bytes) {
            long needed = Math.max(1, bytes);
            HugeCount requested = exactAmount != null && exactAmount.signum() > 0
                    ? exactAmount
                    : (output == null ? HugeCount.ZERO : HugeCount.of(output.amount()));
            WheelchairCpu cpu = new WheelchairCpu(this, output, requested, needed, nextId++);
            jobs.add(cpu);
            return cpu;
        }

        private synchronized void release(WheelchairCpu cpu) {
            jobs.remove(cpu);
        }
    }

    private final Pool pool;
    private final GenericStack output;
    private final HugeCount exactRequested;
    private final long bytes;
    private final long id;
    private final long started = System.nanoTime();
    private int pendingKeys;
    private long delivered;
    private HugeCount exactDelivered = HugeCount.ZERO;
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

    private WheelchairCpu(Pool pool, @Nullable GenericStack output, HugeCount exactRequested, long bytes, long id) {
        this.pool = pool;
        this.output = output;
        this.exactRequested = exactRequested;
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
        if (output != null && output.what().equals(key) && inserted > 0L) {
            exactDelivered = exactDelivered.add(inserted).min(exactRequested);
            delivered = exactDelivered.clampToLong();
        }
        if (finished && --pendingKeys <= 0) pool.release(this);
    }

    @Override
    public void onBigDelivery(AEKey key, BigInteger inserted, boolean finished) {
        onHugeDelivery(key, inserted == null ? HugeCount.ZERO : HugeCount.of(inserted), finished);
    }

    @Override
    public void onHugeDelivery(AEKey key, HugeCount inserted, boolean finished) {
        if (cpuLink != null && requesterRemaining == 0 && !cpuLink.isDone() && !cpuLink.isCanceled()) cpuLink.markDone();
        if (output != null && output.what().equals(key) && inserted != null && inserted.signum() > 0) {
            exactDelivered = exactDelivered.add(inserted).min(exactRequested);
            delivered = exactDelivered.clampToLong();
        }
        if (finished && --pendingKeys <= 0) pool.release(this);
    }

    public HugeCount exactRequestedHuge() { return exactRequested; }

    public HugeCount exactDeliveredHuge() { return exactDelivered; }

    public BigInteger exactRequested() {
        BigInteger bi = exactRequested.toBigIntegerOrNull(36_000);
        return bi != null ? bi : InfiniteCellData.MAX_SAFE_WIRE_BIGINT;
    }

    public BigInteger exactDelivered() {
        BigInteger bi = exactDelivered.toBigIntegerOrNull(36_000);
        return bi != null ? bi : InfiniteCellData.MAX_SAFE_WIRE_BIGINT;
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
        // AE2TS treats exactly Long.MAX_VALUE as unlimited, even while other jobs run.
        return output == null ? Long.MAX_VALUE : bytes;
    }
    @Override public int getCoProcessors() { return Integer.MAX_VALUE; }
    @Override public Component getName() {
        return output == null ? Component.translatable("block.ae2_lunyi.wheelchair_cpu")
                : Component.translatable("gui.ae2_lunyi.split_job", id);
    }
    @Override public CpuSelectionMode getSelectionMode() { return CpuSelectionMode.ANY; }
}
