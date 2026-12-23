package com.dianzhong.lunyi.compat.ae2.planner;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StockReservePolicyTest {

    @Test
    void nonePolicyPassesStockThroughUnchanged() {
        assertEquals(BigInteger.valueOf(500L),
                StockReservePolicy.NONE.applyReserve(null, BigInteger.valueOf(500L), null));
    }

    @Test
    void fixedReserveProtectsBaseMaterialsAndClampsAtZero() {
        var policy = StockReservePolicy.fixed(64L);
        assertEquals(BigInteger.valueOf(36L), policy.applyReserve(null, BigInteger.valueOf(100L), null));
        assertEquals(BigInteger.ZERO, policy.applyReserve(null, BigInteger.valueOf(50L), null));
        assertNull(policy.applyReserve(null, null, null)); // 无限供应不受扣减
    }

    @Test
    void percentReserveRetainsTenPercentAndWorksOnHugeCounts() {
        var policy = StockReservePolicy.percent(10);
        assertEquals(BigInteger.valueOf(900L), policy.applyReserve(null, BigInteger.valueOf(1000L), null));
        assertEquals(HugeCount.of(900L), policy.applyReserveHuge(null, HugeCount.of(1000L), null));
        assertNull(policy.applyReserveHuge(null, null, null));
    }

    @Test
    void modeFromIdResolvesLegacyAndCanonicalIds() {
        assertEquals(StockReservePolicy.Mode.FIXED, StockReservePolicy.Mode.fromId("64"));
        assertEquals(StockReservePolicy.Mode.FIXED, StockReservePolicy.Mode.fromId("fixed"));
        assertEquals(StockReservePolicy.Mode.PERCENT, StockReservePolicy.Mode.fromId("10%"));
        assertEquals(StockReservePolicy.Mode.GLOBAL, StockReservePolicy.Mode.fromId("global"));
        assertEquals(StockReservePolicy.Mode.NONE, StockReservePolicy.Mode.fromId("unknown"));
        assertEquals("全局表 (2)",
                StockReservePolicy.global(Map.of("minecraft:iron_ingot", 64L, "minecraft:gold_ingot", 32L)).describe());
    }
}
