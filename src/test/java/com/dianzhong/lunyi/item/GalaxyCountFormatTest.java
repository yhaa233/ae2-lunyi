package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;
import org.junit.jupiter.api.Test;

class GalaxyCountFormatTest {
    @Test
    void usesReadableUnitsAtBoundariesAndBeyondNamedPrefixes() {
        assertEquals("0", InfiniteStorageCellItem.formatStored(BigInteger.ZERO));
        assertEquals("999", InfiniteStorageCellItem.formatStored(BigInteger.valueOf(999)));
        assertEquals("1K", InfiniteStorageCellItem.formatStored(BigInteger.valueOf(1000)));
        assertEquals("1M", InfiniteStorageCellItem.formatStored(BigInteger.valueOf(999999)));
        assertEquals("1.2Z", InfiniteStorageCellItem.formatStored(BigInteger.valueOf(12).multiply(BigInteger.TEN.pow(20))));
        assertEquals("1e300", InfiniteStorageCellItem.formatStored(BigInteger.TEN.pow(300)));
    }
}
