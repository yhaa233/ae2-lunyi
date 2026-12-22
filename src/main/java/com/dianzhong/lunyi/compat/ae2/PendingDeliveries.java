package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;

/**
 * 待交付队列。
 * <p>
 * 其它 CPU 推送样板时，产物先记在这里，等这批合成结束（连续若干 tick 没有新的推送）再一次性
 * 写入网络；本模组轮椅核心与星渊仪的整批任务（{@code entry.job() != null}）在下单瞬间已全部完成
 * 计算与扣料，当 tick 末尾即可立即直投回网。
 * <p>
 * 支持无上限 {@link HugeCount} 与 {@link BigInteger} 直投：优先一次性直投银河之心
 * （{@link InfiniteStorageCell}，支持任意位数与符号级数量），其次引力科技黑洞盘 / AE2TS 宇宙盘。
 */
public final class PendingDeliveries {
    private static final int IDLE_TICKS = 5;
    private static final int MAX_AGE_TICKS = 10;
    private static final int MAX_RETRIES = 5;
    private static final int MAX_FALLBACK_CHUNKS = 64;

    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private record Entry(IGrid grid, AEKey key, long amount, BigInteger bigAmount, HugeCount hugeAmount,
                         long lastTick, long createdAt, int retries, FastCraftJob job) {
        HugeCount effectiveHuge() {
            if (hugeAmount != null) return hugeAmount;
            if (bigAmount != null) return HugeCount.of(bigAmount);
            return HugeCount.of(amount);
        }

        BigInteger effectiveAmount() {
            return bigAmount != null ? bigAmount : BigInteger.valueOf(amount);
        }

        boolean isHuge() {
            return hugeAmount != null;
        }

        boolean isBig() {
            return bigAmount != null && hugeAmount == null;
        }
    }

    private static final List<Entry> ENTRIES = new ArrayList<>();

    private PendingDeliveries() {
    }

    public static synchronized void add(IGrid grid, AEKey key, long amount, long tick) {
        if (grid == null || key == null || amount <= 0) {
            return;
        }
        for (int i = 0; i < ENTRIES.size(); i++) {
            Entry entry = ENTRIES.get(i);
            if (entry.job() == null && entry.grid() == grid && entry.key().equals(key)) {
                if (entry.isHuge()) {
                    ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, null, entry.hugeAmount().add(amount),
                            tick, entry.createdAt(), entry.retries(), null));
                } else if (!entry.isBig() && amount <= Long.MAX_VALUE - entry.amount()) {
                    ENTRIES.set(i, new Entry(grid, key, entry.amount() + amount, null, null,
                            tick, entry.createdAt(), entry.retries(), null));
                } else {
                    BigInteger merged = entry.effectiveAmount().add(BigInteger.valueOf(amount));
                    ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, merged, null,
                            tick, entry.createdAt(), entry.retries(), null));
                }
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, amount, null, null, tick, tick, 0, null));
    }

    public static synchronized void addBig(IGrid grid, AEKey key, BigInteger amount, long tick) {
        if (grid == null || key == null || amount == null || amount.signum() <= 0) {
            return;
        }
        if (amount.bitLength() <= 63) {
            add(grid, key, amount.longValueExact(), tick);
            return;
        }
        for (int i = 0; i < ENTRIES.size(); i++) {
            Entry entry = ENTRIES.get(i);
            if (entry.job() == null && entry.grid() == grid && entry.key().equals(key)) {
                if (entry.isHuge()) {
                    ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, null, entry.hugeAmount().add(amount),
                            tick, entry.createdAt(), entry.retries(), null));
                } else {
                    BigInteger merged = entry.effectiveAmount().add(amount);
                    ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, merged, null,
                            tick, entry.createdAt(), entry.retries(), null));
                }
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, amount, null, tick, tick, 0, null));
    }

    public static synchronized void addHuge(IGrid grid, AEKey key, HugeCount amount, long tick) {
        if (grid == null || key == null || amount == null || amount.signum() <= 0) {
            return;
        }
        if (amount.fitsUnsignedPositiveLong()) {
            add(grid, key, amount.clampToLong(), tick);
            return;
        }
        for (int i = 0; i < ENTRIES.size(); i++) {
            Entry entry = ENTRIES.get(i);
            if (entry.job() == null && entry.grid() == grid && entry.key().equals(key)) {
                HugeCount merged = entry.effectiveHuge().add(amount);
                ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, null, merged,
                        tick, entry.createdAt(), entry.retries(), null));
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, null, amount, tick, tick, 0, null));
    }

    static synchronized void addJob(IGrid grid, FastCraftJob job, Map<AEKey, Long> outputs, long tick) {
        job.awaiting(outputs.size());
        outputs.forEach((key, amount) -> ENTRIES.add(new Entry(grid, key, amount, null, null, tick, tick, 0, job)));
    }

    static synchronized void addJobBig(IGrid grid, FastCraftJob job, Map<AEKey, BigInteger> outputs, long tick) {
        int count = 0;
        for (BigInteger amount : outputs.values()) {
            if (amount != null && amount.signum() > 0) count++;
        }
        job.awaiting(count);
        outputs.forEach((key, amount) -> {
            if (amount == null || amount.signum() <= 0) return;
            if (amount.bitLength() <= 63) {
                ENTRIES.add(new Entry(grid, key, amount.longValueExact(), null, null, tick, tick, 0, job));
            } else {
                ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, amount, null, tick, tick, 0, job));
            }
        });
    }

    static synchronized void addJobHuge(IGrid grid, FastCraftJob job, Map<AEKey, HugeCount> outputs, long tick) {
        int count = 0;
        for (HugeCount amount : outputs.values()) {
            if (amount != null && amount.signum() > 0) count++;
        }
        job.awaiting(count);
        outputs.forEach((key, amount) -> {
            if (amount == null || amount.signum() <= 0) return;
            if (amount.fitsUnsignedPositiveLong()) {
                ENTRIES.add(new Entry(grid, key, amount.clampToLong(), null, null, tick, tick, 0, job));
            } else {
                ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, null, amount, tick, tick, 0, job));
            }
        });
    }

    /** 每 tick 调用一次：把这批已经结束的产物写进网络。 */
    public static synchronized void flush(long tick, java.util.function.Consumer<String> log) {
        List<Entry> ready = new ArrayList<>();
        ListIterator<Entry> iterator = ENTRIES.listIterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            boolean jobReady = entry.job() != null && tick >= entry.lastTick();
            boolean idle = tick - entry.lastTick() >= IDLE_TICKS;
            boolean tooOld = tick - entry.createdAt() >= MAX_AGE_TICKS;
            if (!jobReady && !idle && !tooOld) {
                continue;
            }
            ready.add(entry);
            iterator.remove();
        }
        for (Entry entry : ready) {
            if (entry.isHuge()) {
                flushHugeEntry(entry, tick, log);
            } else if (entry.isBig()) {
                flushBigEntry(entry, tick, log);
            } else {
                flushLongEntry(entry, tick, log);
            }
        }
    }

    private static void flushLongEntry(Entry entry, long tick, java.util.function.Consumer<String> log) {
        long inserted = 0;
        boolean finished = true;
        try {
            long requested = entry.job() == null ? 0 : entry.job().requestedPortion(entry.key(), entry.amount());
            if (requested > 0) inserted = entry.job().sendToRequester(entry.key(), requested);
            long surplus = entry.amount() - requested;
            if (surplus > 0) {
                inserted += entry.grid().getStorageService().getInventory().insert(entry.key(), surplus,
                        Actionable.MODULATE, IActionSource.empty());
            }
        } catch (RuntimeException e) {
            log.accept("pending delivery deferred: " + e);
        }
        if (inserted < entry.amount()) {
            long rest = entry.amount() - inserted;
            if (entry.job() == null && entry.retries() + 1 >= MAX_RETRIES) {
                log.accept("pending delivery dropped after " + MAX_RETRIES + " retries: " + rest + "x " + entry.key());
            } else {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), rest, null, null, tick, tick, entry.retries() + 1, entry.job()));
                finished = false;
            }
        }
        if (entry.job() != null) entry.job().onDelivery(entry.key(), inserted, finished);
    }

    private static void flushBigEntry(Entry entry, long tick, java.util.function.Consumer<String> log) {
        BigInteger total = entry.effectiveAmount();
        BigInteger remaining = total;
        boolean finished = true;
        try {
            if (entry.job() != null && remaining.signum() > 0) {
                long cap = remaining.min(MAX_LONG).longValueExact();
                long requested = entry.job().requestedPortion(entry.key(), cap);
                if (requested > 0) {
                    long sent = entry.job().sendToRequester(entry.key(), requested);
                    if (sent > 0) {
                        remaining = remaining.subtract(BigInteger.valueOf(sent));
                    }
                }
            }
            if (remaining.signum() > 0) {
                BigInteger direct = insertBigDirectly(entry.grid(), entry.key(), remaining);
                remaining = remaining.subtract(direct);
            }
            if (remaining.signum() > 0) {
                var storage = entry.grid().getStorageService().getInventory();
                for (int chunkIdx = 0; chunkIdx < MAX_FALLBACK_CHUNKS && remaining.signum() > 0; chunkIdx++) {
                    long chunk = remaining.min(MAX_LONG).longValueExact();
                    long fallback = storage.insert(entry.key(), chunk, Actionable.MODULATE, IActionSource.empty());
                    if (fallback <= 0L) {
                        break;
                    }
                    remaining = remaining.subtract(BigInteger.valueOf(fallback));
                    if (fallback < chunk) {
                        break;
                    }
                }
            }
        } catch (RuntimeException e) {
            log.accept("pending big delivery deferred: " + e);
        }
        BigInteger deliveredBig = total.subtract(remaining);
        if (remaining.signum() > 0) {
            if (entry.job() == null && entry.retries() + 1 >= MAX_RETRIES) {
                log.accept("pending delivery dropped after " + MAX_RETRIES + " retries: "
                        + HugeCount.of(remaining).formatShort() + "x " + entry.key());
            } else if (remaining.bitLength() <= 63) {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), remaining.longValueExact(), null, null, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            } else {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), Long.MAX_VALUE, remaining, null, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            }
        }
        if (entry.job() != null) {
            entry.job().onBigDelivery(entry.key(), deliveredBig, finished);
        }
    }

    private static void flushHugeEntry(Entry entry, long tick, java.util.function.Consumer<String> log) {
        HugeCount total = entry.effectiveHuge();
        HugeCount remaining = total;
        boolean finished = true;
        try {
            if (entry.job() != null && remaining.signum() > 0) {
                long cap = remaining.clampToLong();
                long requested = entry.job().requestedPortion(entry.key(), cap);
                if (requested > 0) {
                    long sent = entry.job().sendToRequester(entry.key(), requested);
                    if (sent > 0) {
                        remaining = remaining.subtract(sent);
                    }
                }
            }
            if (remaining.signum() > 0) {
                HugeCount direct = insertHugeDirectly(entry.grid(), entry.key(), remaining);
                remaining = remaining.subtract(direct);
            }
            if (remaining.signum() > 0) {
                var storage = entry.grid().getStorageService().getInventory();
                for (int chunkIdx = 0; chunkIdx < MAX_FALLBACK_CHUNKS && remaining.signum() > 0; chunkIdx++) {
                    long chunk = remaining.clampToLong();
                    if (chunk <= 0L) break;
                    long fallback = storage.insert(entry.key(), chunk, Actionable.MODULATE, IActionSource.empty());
                    if (fallback <= 0L) {
                        break;
                    }
                    remaining = remaining.subtract(fallback);
                    if (fallback < chunk) {
                        break;
                    }
                }
            }
        } catch (RuntimeException e) {
            log.accept("pending huge delivery deferred: " + e);
        }
        HugeCount deliveredHuge = total.subtract(remaining);
        if (remaining.signum() > 0) {
            if (entry.job() == null && entry.retries() + 1 >= MAX_RETRIES) {
                log.accept("pending delivery dropped after " + MAX_RETRIES + " retries: "
                        + remaining.formatShort() + "x " + entry.key());
            } else if (remaining.fitsUnsignedPositiveLong()) {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), remaining.clampToLong(), null, null, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            } else {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), Long.MAX_VALUE, null, remaining, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            }
        }
        if (entry.job() != null) {
            entry.job().onHugeDelivery(entry.key(), deliveredHuge, finished);
        }
    }

    /** 优先扫描网格内所有驱动器/存储中的银河之心、黑洞盘/BigStorage、宇宙盘进行 BigInteger 直投。 */
    static BigInteger insertBigDirectly(IGrid grid, AEKey key, BigInteger amount) {
        return MeInfiniteCellBridge.insertBigDirectly(grid, key, amount);
    }

    /** 优先扫描网格内所有银河之心与大数存储进行无上限 {@link HugeCount} 直投。 */
    static HugeCount insertHugeDirectly(IGrid grid, AEKey key, HugeCount amount) {
        return MeInfiniteCellBridge.insertHugeDirectly(grid, key, amount);
    }

    /** Finish already-crafted outputs while the network and the requester's inventory are still live. */
    public static synchronized void finishBeforeSave(java.util.function.Consumer<String> log) {
        flush(Long.MAX_VALUE - IDLE_TICKS, log);
        for (Entry e : List.copyOf(ENTRIES)) {
            if (e.job() != null) e.job().cancelJob();
        }
        flush(Long.MAX_VALUE, log);
    }

    /** 服务器关闭或切换存档时清空，避免跨存档残留。 */
    public static synchronized void clear() {
        for (Entry entry : ENTRIES) {
            if (entry.job() != null) entry.job().cancelJob();
        }
        ENTRIES.clear();
    }
}
