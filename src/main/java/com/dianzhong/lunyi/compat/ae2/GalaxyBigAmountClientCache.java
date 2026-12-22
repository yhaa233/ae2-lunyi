package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import appeng.api.stacks.AEKey;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端 ME 终端超大数缓存（仅存储超过 {@code Long.MAX_VALUE} 的精确总量）。
 */
public final class GalaxyBigAmountClientCache {
    private static volatile int activeContainerId = -1;
    private static final Map<AEKey, BigInteger> AMOUNTS = new ConcurrentHashMap<>();

    private GalaxyBigAmountClientCache() {}

    public static void apply(GalaxyBigAmountSyncPayload payload) {
        if (payload.fullReset() || payload.containerId() != activeContainerId) {
            AMOUNTS.clear();
            activeContainerId = payload.containerId();
        }
        for (GalaxyBigAmountSyncPayload.Entry entry : payload.entries()) {
            if (entry.amount().signum() <= 0) {
                AMOUNTS.remove(entry.key());
            } else {
                AMOUNTS.put(entry.key(), entry.amount());
            }
        }
    }

    @Nullable
    public static BigInteger get(int containerId, @Nullable AEKey key) {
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
