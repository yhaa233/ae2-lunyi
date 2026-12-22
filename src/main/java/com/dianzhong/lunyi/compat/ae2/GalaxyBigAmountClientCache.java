package com.dianzhong.lunyi.compat.ae2;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端 ME 终端超大数缓存（支持任意无上限 {@link HugeCount}）。
 */
public final class GalaxyBigAmountClientCache {
    private static volatile int activeContainerId = -1;
    private static final Map<AEKey, HugeCount> AMOUNTS = new ConcurrentHashMap<>();

    private GalaxyBigAmountClientCache() {}

    public static void apply(GalaxyBigAmountSyncPayload payload) {
        if (payload.fullReset() || payload.containerId() != activeContainerId) {
            AMOUNTS.clear();
            activeContainerId = payload.containerId();
        }
        for (GalaxyBigAmountSyncPayload.Entry entry : payload.entries()) {
            if (entry.amount() == null || entry.amount().signum() <= 0) {
                AMOUNTS.remove(entry.key());
            } else {
                AMOUNTS.put(entry.key(), entry.amount());
            }
        }
    }

    @Nullable
    public static HugeCount get(int containerId, @Nullable AEKey key) {
        if (key == null || containerId != activeContainerId) {
            return null;
        }
        return AMOUNTS.get(key);
    }

    public static void clear() {
        activeContainerId = -1;
        AMOUNTS.clear();
    }
}
