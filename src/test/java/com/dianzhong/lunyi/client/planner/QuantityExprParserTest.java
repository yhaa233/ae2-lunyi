package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

class QuantityExprParserTest {

    @Test
    void parsesPureArbitraryPrecisionAndUnlimitedScientificCounts() {
        String big = "12345678901234567890123456789012345";
        var res = QuantityExprParser.parse(big);
        assertTrue(res.ok());
        assertFalse(res.restockMode());
        assertEquals(HugeCount.of(new BigInteger(big)), res.value());

        // 真正无上限：1e100、1e100000、1e100000000 与 10^50000 毫秒级解析
        var r100 = QuantityExprParser.parse("1e100");
        assertTrue(r100.ok());
        assertEquals(HugeCount.powerOfTen(100L), r100.value());

        var r100k = QuantityExprParser.parse("2.5e100000");
        assertTrue(r100k.ok());
        assertEquals(HugeCount.ofTerm(BigInteger.valueOf(25), HugeCount.Exponent.ordinary(99999L)), r100k.value());

        var r100m = QuantityExprParser.parse("1e100000000");
        assertTrue(r100m.ok());
        assertEquals(HugeCount.powerOfTen(100_000_000L), r100m.value());

        var rPow = QuantityExprParser.parse("10^50000");
        assertTrue(rPow.ok());
        assertEquals(HugeCount.powerOfTen(50000L), rPow.value());

        var rMulHuge = QuantityExprParser.parse("2e10000 * 5e20000");
        assertTrue(rMulHuge.ok());
        assertEquals(HugeCount.powerOfTen(30001L), rMulHuge.value());
    }

    @Test
    void parsesUnitsAndDecimalsAndArithmetic() {
        assertEquals(HugeCount.of(100_000_000_000L), QuantityExprParser.parse("100G").value());
        assertEquals(HugeCount.of(1_500_000L), QuantityExprParser.parse("1.5M").value());
        assertEquals(HugeCount.powerOfTen(12L), QuantityExprParser.parse("1e12").value());
        assertEquals(HugeCount.ofTerm(BigInteger.TWO, HugeCount.Exponent.ordinary(18L)), QuantityExprParser.parse("2E").value());

        var r1 = QuantityExprParser.parse("64*27+32");
        assertTrue(r1.ok());
        assertEquals(HugeCount.of(64 * 27 + 32), r1.value());

        var r2 = QuantityExprParser.parse("=1.5M");
        assertTrue(r2.ok());
        assertTrue(r2.restockMode());
        assertEquals(HugeCount.of(1_500_000L), r2.value());

        var r3 = QuantityExprParser.parse("(10K + 5K) * 2 / 3");
        assertTrue(r3.ok());
        assertEquals(HugeCount.of(10_000L), r3.value());
    }

    @Test
    void returnsFriendlyChineseErrorsForInvalidInputs() {
        var empty = QuantityExprParser.parse("   ");
        assertFalse(empty.ok());
        assertTrue(empty.errorMessage().contains("大于 0"));

        var div0 = QuantityExprParser.parse("64/0");
        assertFalse(div0.ok());
        assertTrue(div0.errorMessage().contains("除以 0"));

        var badChar = QuantityExprParser.parse("10 + abc");
        assertFalse(badChar.ok());
        assertNotNull(badChar.errorMessage());

        var unclosed = QuantityExprParser.parse("(64*2");
        assertFalse(unclosed.ok());
        assertTrue(unclosed.errorMessage().contains("括号"));
    }

    @Test
    void computesRestockNetAmountAndAutoSwitchesToScientificNotationAt1e12() {
        assertEquals(HugeCount.of(80L),
                QuantityExprParser.computeNetAmount(HugeCount.of(100L), true, HugeCount.of(20L)));
        assertEquals(HugeCount.ZERO,
                QuantityExprParser.computeNetAmount(HugeCount.of(100L), true, HugeCount.of(150L)));
        assertEquals(HugeCount.ZERO,
                QuantityExprParser.computeNetAmount(HugeCount.of(100L), true, null));

        // 10^12 以下：常规紧凑 / 千分位展示
        assertEquals("100G", QuantityExprParser.formatCompact(HugeCount.of(100_000_000_000L)));
        assertEquals("1,234,567", QuantityExprParser.formatFull(HugeCount.of(1_234_567L)));
        assertEquals("2 组 + 1 个", QuantityExprParser.formatStacks(HugeCount.of(129L), false));
        assertEquals("2 桶 + 500 mB", QuantityExprParser.formatStacks(HugeCount.of(2500L), true));

        // 10^12 及以上：自动切换清晰科学计数法
        assertEquals("1e12", QuantityExprParser.formatCompact(HugeCount.powerOfTen(12L)));
        assertEquals("1.25e15", QuantityExprParser.formatFull(HugeCount.of(1_250_000_000_000_000L)));
        assertEquals("1e100000", QuantityExprParser.formatCompact(HugeCount.powerOfTen(100_000L)));
        assertEquals("2.5e100000", QuantityExprParser.formatFull(
                HugeCount.ofTerm(BigInteger.valueOf(25), HugeCount.Exponent.ordinary(99999L))));
    }
}
