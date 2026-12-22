package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪无限合成 CPU。
 * <p>
 * 特点：
 * <ul>
 *   <li>容量无 {@code long} 总量上限：内部使用 {@link BigInteger} 统计已占字节，空闲 CPU 永远保持
 *       {@link Long#MAX_VALUE} 可用，不会因为并发任务过多而返回 {@code CPU_TOO_SMALL}。</li>
 *   <li>并发 / 协同处理器无上限：永远暴露 {@link Integer#MAX_VALUE}，不受轮椅线程配置限制。</li>
 *   <li>任务拆分与全速交付：每笔下单独立生成一条虚拟 CPU，所有产物（物品/流体/化学品/FE）直返 AE2。</li>
 * </ul>
 */
public final class AstralCpu implements ICraftingCPU, FastCraftJob {
    private static final Map<IGrid, Pool> POOLS = Collections.synchronizedMap(new WeakHashMap<>());

    public static Pool pool(IGrid grid) {
        return POOLS.computeIfAbsent(grid, Pool::new);
    }

    static void clearPools() {
        POOLS.clear();
    }

    public static final class Pool {
        private final AstralCpu available = new AstralCpu(this, null, HugeCount.ZERO, 0L, 0L);
        private final Set<AstralCpu> jobs = new LinkedHashSet<>();
        private BigInteger activeBytes = BigInteger.ZERO;
        private long nextId = 1L;

        private Pool(IGrid ignored) {}

        public synchronized List<AstralCpu> jobs() {
            return List.copyOf(jobs);
        }

        public AstralCpu available() {
            return available;
        }

        public synchronized boolean contains(AstralCpu cpu) {
            return available == cpu || jobs.contains(cpu);
        }

        public synchronized BigInteger activeBytes() {
            return activeBytes;
        }

        /** 无限容量预约：不受 long 总量上限约束，永远不会因容量不足拒绝任务。 */
        public synchronized AstralCpu reserve(GenericStack output, long bytes) {
            return reserveHuge(output, output == null ? HugeCount.ZERO : HugeCount.of(output.amount()), bytes);
        }

        /** 支持任意 BigInteger 数量的无限容量预约。 */
        public synchronized AstralCpu reserve(GenericStack output, BigInteger exactAmount, long bytes) {
            return reserveHuge(output, exactAmount != null && exactAmount.signum() > 0
                    ? HugeCount.of(exactAmount)
                    : (output == null ? HugeCount.ZERO : HugeCount.of(output.amount())), bytes);
        }

        /** 支持任意无上限 HugeCount 数量的无限容量预约。 */
        public synchronized AstralCpu reserveHuge(GenericStack output, HugeCount exactAmount, long bytes) {
            long needed = Math.max(1L, bytes);
            HugeCount requested = exactAmount != null && exactAmount.signum() > 0
                    ? exactAmount
                    : (output == null ? HugeCount.ZERO : HugeCount.of(output.amount()));
            AstralCpu cpu = new AstralCpu(this, output, requested, needed, nextId++);
            activeBytes = activeBytes.add(BigInteger.valueOf(needed));
            jobs.add(cpu);
            return cpu;
        }

        private synchronized void release(AstralCpu cpu) {
            if (jobs.remove(cpu)) {
                activeBytes = activeBytes.subtract(BigInteger.valueOf(cpu.bytes)).max(BigInteger.ZERO);
            }
        }
    }

    private final Pool pool;
    @Nullable
    private final GenericStack output;
    private final HugeCount exactRequested;
    private final long bytes;
    private final long id;
    private final long started = System.nanoTime();
    private int pendingKeys;
    private long delivered;
    private HugeCount exactDelivered = HugeCount.ZERO;
    @Nullable
    private CraftingLink cpuLink;
    private long requesterRemaining;

    private AstralCpu(Pool pool, @Nullable GenericStack output, HugeCount exactRequested, long bytes, long id) {
        this.pool = pool;
        this.output = output;
        this.exactRequested = exactRequested;
        this.bytes = bytes;
        this.id = id;
    }

    @Override
    public CraftingLink connectRequester(CraftingService service, ICraftingRequester requester) {
        var uuid = UUID.randomUUID();
        this.cpuLink = new CraftingLink(
                CraftingCpuHelper.generateLinkData(uuid, false, false), this);
        var link = new CraftingLink(
                CraftingCpuHelper.generateLinkData(uuid, false, true), requester);
        service.addLink(this.cpuLink);
        service.addLink(link);
        this.requesterRemaining = this.output == null ? 0L : this.output.amount();
        return link;
    }

    @Override
    public long requestedPortion(AEKey key, long amount) {
        return this.cpuLink != null && !this.cpuLink.isCanceled()
                && this.output != null && key.equals(this.output.what())
                ? Math.min(this.requesterRemaining, amount) : 0L;
    }

    @Override
    public long sendToRequester(AEKey key, long amount) {
        if (this.cpuLink == null) {
            return 0L;
        }
        long accepted = this.cpuLink.insert(key, amount, Actionable.MODULATE);
        this.requesterRemaining -= accepted;
        return accepted;
    }

    @Override
    public void awaiting(int keys) {
        this.pendingKeys = keys;
    }

    @Override
    public void onDelivery(AEKey key, long inserted, boolean finished) {
        if (this.cpuLink != null && this.requesterRemaining == 0 && !this.cpuLink.isDone() && !this.cpuLink.isCanceled()) {
            this.cpuLink.markDone();
        }
        if (this.output != null && this.output.what().equals(key) && inserted > 0L) {
            this.exactDelivered = this.exactDelivered.add(inserted).min(this.exactRequested);
            this.delivered = this.exactDelivered.clampToLong();
        }
        if (finished && --this.pendingKeys <= 0) {
            this.pool.release(this);
        }
    }

    @Override
    public void onBigDelivery(AEKey key, BigInteger inserted, boolean finished) {
        onHugeDelivery(key, inserted == null ? HugeCount.ZERO : HugeCount.of(inserted), finished);
    }

    @Override
    public void onHugeDelivery(AEKey key, HugeCount inserted, boolean finished) {
        if (this.cpuLink != null && this.requesterRemaining == 0 && !this.cpuLink.isDone() && !this.cpuLink.isCanceled()) {
            this.cpuLink.markDone();
        }
        if (this.output != null && this.output.what().equals(key) && inserted != null && inserted.signum() > 0) {
            this.exactDelivered = this.exactDelivered.add(inserted).min(this.exactRequested);
            this.delivered = this.exactDelivered.clampToLong();
        }
        if (finished && --this.pendingKeys <= 0) {
            this.pool.release(this);
        }
    }

    public HugeCount exactRequestedHuge() {
        return this.exactRequested;
    }

    public HugeCount exactDeliveredHuge() {
        return this.exactDelivered;
    }

    public BigInteger exactRequested() {
        BigInteger bi = this.exactRequested.toBigIntegerOrNull(36_000);
        return bi != null ? bi : InfiniteCellData.MAX_SAFE_WIRE_BIGINT;
    }

    public BigInteger exactDelivered() {
        BigInteger bi = this.exactDelivered.toBigIntegerOrNull(36_000);
        return bi != null ? bi : InfiniteCellData.MAX_SAFE_WIRE_BIGINT;
    }

    @Override
    public boolean isBusy() {
        return this.output != null && this.pool.contains(this);
    }

    @Override
    public @Nullable CraftingJobStatus getJobStatus() {
        return isBusy() && this.output != null
                ? new CraftingJobStatus(this.output, this.output.amount(), this.delivered, System.nanoTime() - this.started)
                : null;
    }

    @Override
    public void cancelJob() {
        if (this.cpuLink != null && !this.cpuLink.isDone()) {
            this.cpuLink.cancel();
        }
        this.pool.release(this);
    }

    @Override
    public long getAvailableStorage() {
        return this.output == null ? Long.MAX_VALUE : this.bytes;
    }

    @Override
    public int getCoProcessors() {
        return Integer.MAX_VALUE;
    }

    @Override
    public Component getName() {
        return this.output == null
                ? Component.translatable("block.ae2_lunyi.astral_projector")
                : Component.translatable("gui.ae2_lunyi.astral_job", this.id);
    }

    @Override
    public CpuSelectionMode getSelectionMode() {
        return CpuSelectionMode.ANY;
    }
}
