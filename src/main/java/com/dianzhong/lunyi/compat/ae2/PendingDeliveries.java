package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;

import java.util.ArrayList;
import java.util.ListIterator;
import java.util.List;

/**
 * 待交付队列。
 * <p>
 * 其它 CPU 推送样板时，产物先记在这里，等这批合成结束（连续若干 tick 没有新的推送）再一次性
 * 写入网络；否则每做一步就立刻出现在终端里，玩家会误以为任务已经完成而反复取消。
 * <p>
 * 即使任务中途被取消，这里的东西也不会丢——它仍然会在超时后交付。
 * <p>
 * 如果存储满了导致插入不完整，剩余量重新入队最多重试 {@link #MAX_RETRIES} 次，
 * 超过才丢弃并记警告，不会无声无息地丢物品。
 */
public final class PendingDeliveries {
    /** 连续多少 tick（0.25 秒）没有新的推送，就认为这批合成结束了。 */
    private static final int IDLE_TICKS = 5;

    /** 单个物品最多在队列里滞留这么多 tick（0.5 秒），超过就强制交付，避免持续推送导致永不交付。 */
    private static final int MAX_AGE_TICKS = 10;

    /** 插入被存储拒绝时最多重试的次数，超过视为永久拒绝并记警告后丢弃。 */
    private static final int MAX_RETRIES = 5;

    private record Entry(IGrid grid, AEKey key, long amount, long lastTick, long createdAt, int retries,
                         WheelchairCpu job) {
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
            if (entry.job() == null && entry.grid() == grid && entry.key().equals(key) && amount <= Long.MAX_VALUE - entry.amount()) {
                ENTRIES.set(i, new Entry(grid, key, entry.amount() + amount, tick, entry.createdAt(), entry.retries(), null));
                return;
            }
        }
        ENTRIES.add(new Entry(grid, key, amount, tick, tick, 0, null));
    }

    static synchronized void addJob(IGrid grid, WheelchairCpu job, java.util.Map<AEKey, Long> outputs, long tick) {
        job.awaiting(outputs.size());
        outputs.forEach((key, amount) -> ENTRIES.add(new Entry(grid, key, amount, tick, tick, 0, job)));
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
                    ENTRIES.add(new Entry(entry.grid(), entry.key(), rest, tick, tick, entry.retries() + 1, entry.job()));
                    finished = false;
                }
            }
            if (entry.job() != null) entry.job().onDelivery(entry.key(), inserted, finished);
        }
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
