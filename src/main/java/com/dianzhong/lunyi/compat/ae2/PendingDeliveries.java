package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.cells.StorageCell;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;

/**
 * 待交付队列。
 * <p>
 * 其它 CPU 推送样板时，产物先记在这里，等这批合成结束（连续若干 tick 没有新的推送）再一次性
 * 写入网络；否则每做一步就立刻出现在终端里，玩家会误以为任务已经完成而反复取消。
 * <p>
 * 即使任务中途被取消，这里的东西也不会丢——它仍然会在超时后交付。
 * <p>
 * 支持 {@link BigInteger} 超大数直投：当交付量超过 {@code Long.MAX_VALUE} 或网格内存在银河之心
 * （{@link InfiniteStorageCell}）时，优先直投大数接口避免被 AE2 单次 {@code long} 封顶。
 */
public final class PendingDeliveries {
    /** 连续多少 tick（0.25 秒）没有新的推送，就认为这批合成结束了。 */
    private static final int IDLE_TICKS = 5;

    /** 单个物品最多在队列里滞留这么多 tick（0.5 秒），超过就强制交付，避免持续推送导致永不交付。 */
    private static final int MAX_AGE_TICKS = 10;

    /** 插入被存储拒绝时最多重试的次数，超过视为永久拒绝并记警告后丢弃。 */
    private static final int MAX_RETRIES = 5;

    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private record Entry(IGrid grid, AEKey key, long amount, BigInteger bigAmount, long lastTick, long createdAt,
                         int retries, FastCraftJob job) {
        BigInteger effectiveAmount() {
            return bigAmount != null ? bigAmount : BigInteger.valueOf(amount);
        }

        boolean isBig() {
            return bigAmount != null;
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
                if (!entry.isBig() && amount <= Long.MAX_VALUE - entry.amount()) {
                    ENTRIES.set(i, new Entry(grid, key, entry.amount() + amount, null, tick, entry.createdAt(),
                            entry.retries(), null));
                } else {
                    BigInteger merged = entry.effectiveAmount().add(BigInteger.valueOf(amount));
                    ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, merged, tick, entry.createdAt(),
                            entry.retries(), null));
                }
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, amount, null, tick, tick, 0, null));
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
                BigInteger merged = entry.effectiveAmount().add(amount);
                ENTRIES.set(i, new Entry(grid, key, Long.MAX_VALUE, merged, tick, entry.createdAt(),
                        entry.retries(), null));
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, amount, tick, tick, 0, null));
    }

    static synchronized void addJob(IGrid grid, FastCraftJob job, java.util.Map<AEKey, Long> outputs, long tick) {
        job.awaiting(outputs.size());
        outputs.forEach((key, amount) -> ENTRIES.add(new Entry(grid, key, amount, null, tick, tick, 0, job)));
    }

    static synchronized void addJobBig(IGrid grid, FastCraftJob job, java.util.Map<AEKey, BigInteger> outputs, long tick) {
        int count = 0;
        for (BigInteger amount : outputs.values()) {
            if (amount != null && amount.signum() > 0) count++;
        }
        job.awaiting(count);
        outputs.forEach((key, amount) -> {
            if (amount == null || amount.signum() <= 0) return;
            if (amount.bitLength() <= 63) {
                ENTRIES.add(new Entry(grid, key, amount.longValueExact(), null, tick, tick, 0, job));
            } else {
                ENTRIES.add(new Entry(grid, key, Long.MAX_VALUE, amount, tick, tick, 0, job));
            }
        });
    }

    /** 每 tick 调用一次：把这批已经结束的产物写进网络。 */
    public static synchronized void flush(long tick, java.util.function.Consumer<String> log) {
        List<Entry> ready = new ArrayList<>();
        ListIterator<Entry> iterator = ENTRIES.listIterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            boolean idle = tick - entry.lastTick() >= IDLE_TICKS;
            boolean tooOld = tick - entry.createdAt() >= MAX_AGE_TICKS;
            if (!idle && !tooOld) {
                continue;
            }
            ready.add(entry);
            iterator.remove();
        }
        for (Entry entry : ready) {
            if (!entry.isBig()) {
                flushLongEntry(entry, tick, log);
            } else {
                flushBigEntry(entry, tick, log);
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
                ENTRIES.add(new Entry(entry.grid(), entry.key(), rest, null, tick, tick, entry.retries() + 1, entry.job()));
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
                long chunk = remaining.min(MAX_LONG).longValueExact();
                long fallback = entry.grid().getStorageService().getInventory().insert(entry.key(), chunk,
                        Actionable.MODULATE, IActionSource.empty());
                if (fallback > 0) {
                    remaining = remaining.subtract(BigInteger.valueOf(fallback));
                }
            }
        } catch (RuntimeException e) {
            log.accept("pending big delivery deferred: " + e);
        }
        BigInteger deliveredBig = total.subtract(remaining);
        if (remaining.signum() > 0) {
            if (entry.job() == null && entry.retries() + 1 >= MAX_RETRIES) {
                log.accept("pending delivery dropped after " + MAX_RETRIES + " retries: " + remaining + "x " + entry.key());
            } else if (remaining.bitLength() <= 63) {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), remaining.longValueExact(), null, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            } else {
                ENTRIES.add(new Entry(entry.grid(), entry.key(), Long.MAX_VALUE, remaining, tick, tick,
                        entry.retries() + 1, entry.job()));
                finished = false;
            }
        }
        if (entry.job() != null) {
            long deliveredLong = deliveredBig.min(MAX_LONG).longValue();
            entry.job().onDelivery(entry.key(), deliveredLong, finished);
        }
    }

    /** 优先扫描网格内驱动器/箱子中的银河之心进行 BigInteger 直投。 */
    private static BigInteger insertBigDirectly(IGrid grid, AEKey key, BigInteger amount) {
        if (amount.signum() <= 0) {
            return BigInteger.ZERO;
        }
        BigInteger remaining = amount;
        for (IChestOrDrive drive : grid.getMachines(IChestOrDrive.class)) {
            if (!drive.isPowered()) {
                continue;
            }
            int slots = drive.getCellCount();
            for (int i = 0; i < slots && remaining.signum() > 0; i++) {
                StorageCell raw = drive.getOriginalCellInventory(i);
                InfiniteStorageCell cell = TwinStarStorageCompat.unwrapCell(raw);
                if (cell != null) {
                    BigInteger accepted = cell.insertBig(key, remaining, false);
                    if (accepted.signum() > 0) {
                        remaining = remaining.subtract(accepted);
                    }
                }
            }
            if (remaining.signum() <= 0) {
                break;
            }
        }
        return amount.subtract(remaining);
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
