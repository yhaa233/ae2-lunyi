package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class LongCraftAmountHelperTest {

    @Test
    void acceptsPositiveValuesUpToLongMaxValue() {
        assertFalse(LongCraftAmountHelper.canUseNativeLong(null));
        assertFalse(LongCraftAmountHelper.canUseNativeLong(BigInteger.ZERO));
        assertFalse(LongCraftAmountHelper.canUseNativeLong(BigInteger.valueOf(-1L)));

        assertTrue(LongCraftAmountHelper.canUseNativeLong(BigInteger.ONE));
        assertTrue(LongCraftAmountHelper.canUseNativeLong(BigInteger.valueOf(Integer.MAX_VALUE)));
        assertTrue(LongCraftAmountHelper.canUseNativeLong(BigInteger.valueOf(1_000_000_000_008L)));
        assertTrue(LongCraftAmountHelper.canUseNativeLong(BigInteger.valueOf(Long.MAX_VALUE)));

        assertFalse(LongCraftAmountHelper.canUseNativeLong(BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE)));
    }

    @Test
    void computesMissingAmountSafelyInLongRange() {
        long requested = 1_000_000_000_008L;
        assertEquals(requested, LongCraftAmountHelper.computeTargetAmount(requested, false, 500_000_000_000L));
        assertEquals(500_000_000_008L, LongCraftAmountHelper.computeTargetAmount(requested, true, 500_000_000_000L));
        assertEquals(0L, LongCraftAmountHelper.computeTargetAmount(requested, true, requested));
        assertEquals(0L, LongCraftAmountHelper.computeTargetAmount(requested, true, requested + 100L));
        assertEquals(requested, LongCraftAmountHelper.computeTargetAmount(requested, true, -50L));
    }
}
