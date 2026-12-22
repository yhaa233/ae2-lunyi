package com.dianzhong.lunyi.compat.ae2.planner;

import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Lunyi 自研无上限精确整数引擎（符号表示 + 精确有理分母约分）。
 * <p>
 * 内部表示为：
 * <pre>
 *   value = ( sum_i c_i * 10^(e_i) ) / d
 * </pre>
 * 其中：
 * <ul>
 *   <li>普通指数 {@code ordinary(exp)} 支持任意非负 {@link BigInteger} 指数（如 {@code 1e100000}、
 *       {@code 1e100000000}、{@code 1e(10^256)} 及更大）；</li>
 *   <li>阿伏伽德罗塔指数 {@code avogadroTower(offset)} 表示 {@code (6.02e23)^(6.02e23) + offset}，
 *       与 AE2TS {@code ExactCount} 编码格式 100% 无损互转；</li>
 *   <li>支持任意 {@code long} / {@link BigInteger} 精确整除（向上/向下取整与精确取余）、加减乘、
 *       比较、O(1) 格式化，永不因位数超过 20,000 而展开失败或内存溢出。</li>
 * </ul>
 */
public final class HugeCount implements Comparable<HugeCount> {
    public static final BigInteger AVOGADRO = new BigInteger("602000000000000000000000");
    private static final BigInteger TEN = BigInteger.TEN;
    private static final BigInteger TWO = BigInteger.TWO;
    private static final BigInteger FIVE = BigInteger.valueOf(5L);
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigInteger MIN_LONG = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger THOUSAND = BigInteger.valueOf(1000L);
    private static final String[] UNITS = {"", "K", "M", "G", "T", "P", "E", "Z", "Y", "R", "Q"};
    private static final MathContext DISPLAY_MC = new MathContext(3, RoundingMode.HALF_UP);

    private static final Map<BigInteger, Map<BigInteger, Integer>> DIVISOR_FACTORS = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<BigInteger, Map<BigInteger, Integer>> eldest) {
                    return size() > 1024;
                }
            }
    );

    public record Exponent(boolean avogadroTower, BigInteger value) implements Comparable<Exponent> {
        public Exponent {
            Objects.requireNonNull(value, "value");
            if (!avogadroTower && value.signum() < 0) {
                throw new IllegalArgumentException("Negative ordinary exponent: " + value);
            }
        }

        public static final Exponent ZERO = new Exponent(false, BigInteger.ZERO);

        public static Exponent ordinary(BigInteger exp) {
            return exp.signum() == 0 ? ZERO : new Exponent(false, exp);
        }

        public static Exponent ordinary(long exp) {
            return exp == 0L ? ZERO : new Exponent(false, BigInteger.valueOf(exp));
        }

        public static Exponent tower(BigInteger offset) {
            return new Exponent(true, offset);
        }

        @Override
        public int compareTo(Exponent other) {
            if (this.avogadroTower != other.avogadroTower) {
                return this.avogadroTower ? 1 : -1;
            }
            return this.value.compareTo(other.value);
        }

        public String format() {
            if (!this.avogadroTower) {
                return this.value.toString();
            }
            if (this.value.signum() == 0) {
                return "((6.02e23)^(6.02e23))";
            }
            String sign = this.value.signum() > 0 ? "+" : "";
            return "((6.02e23)^(6.02e23)" + sign + this.value + ")";
        }
    }

    private static final Comparator<Exponent> EXPONENT_ORDER = Exponent::compareTo;

    public static final HugeCount ZERO = new HugeCount(Map.of(), Map.of());
    public static final HugeCount ONE = of(1L);
    public static final HugeCount TWO_COUNT = of(2L);
    public static final HugeCount LONG_MAX = of(Long.MAX_VALUE);

    private final TreeMap<Exponent, BigInteger> numerator;
    private final TreeMap<BigInteger, Integer> factors;
    private final BigInteger denominator;
    private volatile @Nullable Integer cachedSignum;

    private HugeCount(Map<Exponent, BigInteger> rawNumerator, Map<BigInteger, Integer> rawFactors) {
        this.numerator = new TreeMap<>(EXPONENT_ORDER);
        rawNumerator.forEach((exp, coeff) -> {
            if (exp != null && coeff != null && coeff.signum() != 0) {
                this.numerator.merge(exp, coeff, BigInteger::add);
            }
        });
        this.numerator.values().removeIf(c -> c.signum() == 0);

        this.factors = new TreeMap<>();
        if (!this.numerator.isEmpty() && rawFactors != null && !rawFactors.isEmpty()) {
            rawFactors.forEach((prime, pow) -> {
                if (prime != null && pow != null && pow > 0 && prime.compareTo(BigInteger.ONE) > 0) {
                    this.factors.merge(prime, pow, Math::addExact);
                }
            });
        }

        if (this.numerator.isEmpty() || this.factors.isEmpty()) {
            this.factors.clear();
            this.denominator = BigInteger.ONE;
            return;
        }

        // Factor out common prime factors between all numerator terms and denominator.
        BigInteger common = BigInteger.ZERO;
        for (BigInteger c : this.numerator.values()) {
            common = common.gcd(c.abs());
            if (common.equals(BigInteger.ONE)) {
                break;
            }
        }
        if (common.compareTo(BigInteger.ONE) > 0) {
            Iterator<Map.Entry<BigInteger, Integer>> it = this.factors.entrySet().iterator();
            while (it.hasNext() && common.compareTo(BigInteger.ONE) > 0) {
                Map.Entry<BigInteger, Integer> entry = it.next();
                BigInteger prime = entry.getKey();
                int pow = entry.getValue();
                int removed = 0;
                while (removed < pow && common.mod(prime).signum() == 0) {
                    common = common.divide(prime);
                    removed++;
                }
                if (removed > 0) {
                    BigInteger scale = prime.pow(removed);
                    this.numerator.replaceAll((e, c) -> c.divide(scale));
                    if (removed == pow) {
                        it.remove();
                    } else {
                        entry.setValue(pow - removed);
                    }
                }
            }
        }

        // Also cancel factors of 2 or 5 from positive exponents if all terms have exp >= 1.
        // Keeping exactness when denominator still contains 2 or 5 avoids denominator blow-up
        // in chains like 10^100000 / 8.
        if ((this.factors.containsKey(TWO) || this.factors.containsKey(FIVE)) && !this.numerator.isEmpty()) {
            Exponent minExp = this.numerator.firstKey();
            int pow2 = this.factors.getOrDefault(TWO, 0);
            int pow5 = this.factors.getOrDefault(FIVE, 0);
            int maxShift = Math.max(pow2, pow5);
            int shift = 0;
            if (minExp.avogadroTower()) {
                shift = maxShift;
            } else if (minExp.value().signum() > 0) {
                shift = minExp.value().compareTo(BigInteger.valueOf(maxShift)) >= 0
                        ? maxShift
                        : minExp.value().intValueExact();
            }
            if (shift > 0) {
                int cancel2 = Math.min(pow2, shift);
                int cancel5 = Math.min(pow5, shift);
                int remShift = Math.max(cancel2, cancel5);
                if (remShift > 0) {
                    BigInteger mul2 = TWO.pow(remShift - cancel2);
                    BigInteger mul5 = FIVE.pow(remShift - cancel5);
                    BigInteger factorMul = mul2.multiply(mul5);
                    BigInteger shiftBig = BigInteger.valueOf(remShift);
                    TreeMap<Exponent, BigInteger> shifted = new TreeMap<>(EXPONENT_ORDER);
                    for (Map.Entry<Exponent, BigInteger> e : this.numerator.entrySet()) {
                        Exponent ex = e.getKey();
                        Exponent nextExp = ex.avogadroTower()
                                ? Exponent.tower(ex.value().subtract(shiftBig))
                                : Exponent.ordinary(ex.value().subtract(shiftBig));
                        shifted.put(nextExp, e.getValue().multiply(factorMul));
                    }
                    this.numerator.clear();
                    this.numerator.putAll(shifted);
                    if (pow2 > 0) {
                        if (pow2 == cancel2) this.factors.remove(TWO);
                        else this.factors.put(TWO, pow2 - cancel2);
                    }
                    if (pow5 > 0) {
                        if (pow5 == cancel5) this.factors.remove(FIVE);
                        else this.factors.put(FIVE, pow5 - cancel5);
                    }
                }
            }
        }

        BigInteger denom = BigInteger.ONE;
        for (Map.Entry<BigInteger, Integer> entry : this.factors.entrySet()) {
            denom = denom.multiply(entry.getKey().pow(entry.getValue()));
        }
        this.denominator = denom;
    }

    public static HugeCount of(long value) {
        if (value == 0L) return ZERO;
        return new HugeCount(Map.of(Exponent.ZERO, BigInteger.valueOf(value)), Map.of());
    }

    public static HugeCount of(@Nullable BigInteger value) {
        if (value == null || value.signum() == 0) return ZERO;
        // Keep moderate integers directly at exponent 0 for fast arithmetic.
        if (value.bitLength() <= 256) {
            return new HugeCount(Map.of(Exponent.ZERO, value), Map.of());
        }
        // Strip trailing decimal zeros from large BigIntegers so powers of 10 stay compact.
        String str = value.abs().toString();
        int end = str.length();
        int trailing = 0;
        while (end - 1 - trailing > 0 && str.charAt(end - 1 - trailing) == '0') {
            trailing++;
        }
        if (trailing >= 16) {
            BigInteger mant = new BigInteger(str.substring(0, end - trailing));
            if (value.signum() < 0) mant = mant.negate();
            return new HugeCount(Map.of(Exponent.ordinary(trailing), mant), Map.of());
        }
        return new HugeCount(Map.of(Exponent.ZERO, value), Map.of());
    }

    public static HugeCount powerOfTen(BigInteger exponent) {
        return new HugeCount(Map.of(Exponent.ordinary(exponent), BigInteger.ONE), Map.of());
    }

    public static HugeCount powerOfTen(long exponent) {
        return new HugeCount(Map.of(Exponent.ordinary(exponent), BigInteger.ONE), Map.of());
    }

    public static HugeCount avogadroTower() {
        return new HugeCount(Map.of(Exponent.tower(BigInteger.ZERO), BigInteger.ONE), Map.of());
    }

    public static HugeCount ofTerm(BigInteger coefficient, Exponent exponent) {
        if (coefficient == null || coefficient.signum() == 0) return ZERO;
        return new HugeCount(Map.of(exponent, coefficient), Map.of());
    }

    // -----------------------------------------------------------------------
    // Core exact arithmetic
    // -----------------------------------------------------------------------

    public boolean isZero() {
        return signum() == 0;
    }

    public int signum() {
        Integer cached = this.cachedSignum;
        if (cached != null) return cached;
        TreeMap<Exponent, BigInteger> collapsed = collapsedTerms(this.numerator);
        int sig = collapsed.isEmpty() ? 0 : collapsed.lastEntry().getValue().signum();
        this.cachedSignum = sig;
        return sig;
    }

    public HugeCount negate() {
        return multiply(-1L);
    }

    public HugeCount add(HugeCount other) {
        if (other == null || other.isZero()) return this;
        if (this.isZero()) return other;
        if (this.denominator.equals(BigInteger.ONE) && other.denominator.equals(BigInteger.ONE)) {
            TreeMap<Exponent, BigInteger> merged = new TreeMap<>(EXPONENT_ORDER);
            merged.putAll(this.numerator);
            other.numerator.forEach((e, c) -> merged.merge(e, c, BigInteger::add));
            return new HugeCount(merged, Map.of());
        }
        TreeMap<BigInteger, Integer> mergedFactors = new TreeMap<>(this.factors);
        other.factors.forEach((prime, pow) -> mergedFactors.merge(prime, pow, Math::max));
        BigInteger gcd = this.denominator.gcd(other.denominator);
        BigInteger leftScale = other.denominator.divide(gcd);
        BigInteger rightScale = this.denominator.divide(gcd);
        TreeMap<Exponent, BigInteger> terms = new TreeMap<>(EXPONENT_ORDER);
        this.numerator.forEach((e, c) -> terms.merge(e, c.multiply(leftScale), BigInteger::add));
        other.numerator.forEach((e, c) -> terms.merge(e, c.multiply(rightScale), BigInteger::add));
        return new HugeCount(terms, mergedFactors);
    }

    public HugeCount add(long value) {
        return value == 0L ? this : add(of(value));
    }

    public HugeCount add(BigInteger value) {
        return value == null || value.signum() == 0 ? this : add(of(value));
    }

    public HugeCount subtract(HugeCount other) {
        return other == null || other.isZero() ? this : add(other.negate());
    }

    public HugeCount subtract(long value) {
        return value == 0L ? this : add(of(-value));
    }

    public HugeCount multiply(long value) {
        if (value == 0L || this.isZero()) return ZERO;
        if (value == 1L) return this;
        return multiply(BigInteger.valueOf(value));
    }

    public HugeCount multiply(BigInteger value) {
        if (value == null || value.signum() == 0 || this.isZero()) return ZERO;
        if (value.equals(BigInteger.ONE)) return this;
        TreeMap<Exponent, BigInteger> terms = new TreeMap<>(EXPONENT_ORDER);
        this.numerator.forEach((e, c) -> terms.put(e, c.multiply(value)));
        return new HugeCount(terms, this.factors);
    }

    public long remainder(long divisor) {
        if (divisor <= 0L) {
            throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        }
        if (divisor == 1L || this.isZero()) return 0L;
        return remainder(BigInteger.valueOf(divisor)).longValueExact();
    }

    public BigInteger remainder(BigInteger divisor) {
        if (divisor == null || divisor.signum() <= 0) {
            throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        }
        if (divisor.equals(BigInteger.ONE) || this.isZero()) return BigInteger.ZERO;
        Map<BigInteger, Integer> newFactors = multiplyFactors(this.factors, divisor);
        BigInteger modulus = this.denominator.multiply(divisor);
        BigInteger residue = numeratorRemainder(modulus, newFactors);
        BigInteger[] qr = residue.divideAndRemainder(this.denominator);
        if (qr[1].signum() != 0) {
            throw new IllegalStateException("HugeCount does not represent an exact integer");
        }
        return qr[0];
    }

    public HugeCount divideFloor(long divisor) {
        if (divisor <= 0L) throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        if (divisor == 1L || this.isZero()) return this;
        return divideFloor(BigInteger.valueOf(divisor));
    }

    public HugeCount divideFloor(BigInteger divisor) {
        if (divisor == null || divisor.signum() <= 0) {
            throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        }
        if (divisor.equals(BigInteger.ONE) || this.isZero()) return this;
        // Fast path for plain ordinary BigInteger at exponent 0.
        if (this.denominator.equals(BigInteger.ONE)
                && this.numerator.size() == 1
                && this.numerator.containsKey(Exponent.ZERO)) {
            BigInteger v = this.numerator.get(Exponent.ZERO);
            BigInteger[] qr = v.divideAndRemainder(divisor);
            BigInteger q = qr[1].signum() < 0 ? qr[0].subtract(BigInteger.ONE) : qr[0];
            return of(q);
        }
        BigInteger rem = remainder(divisor);
        HugeCount reduced = rem.signum() == 0 ? this : this.subtract(of(rem));
        return new HugeCount(reduced.numerator, multiplyFactors(reduced.factors, divisor));
    }

    public HugeCount divideCeiling(long divisor) {
        if (divisor <= 0L) throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        if (divisor == 1L || this.isZero()) return this;
        return divideCeiling(BigInteger.valueOf(divisor));
    }

    public HugeCount divideCeiling(BigInteger divisor) {
        if (divisor == null || divisor.signum() <= 0) {
            throw new IllegalArgumentException("Divisor must be positive: " + divisor);
        }
        if (divisor.equals(BigInteger.ONE) || this.isZero()) return this;
        if (this.denominator.equals(BigInteger.ONE)
                && this.numerator.size() == 1
                && this.numerator.containsKey(Exponent.ZERO)) {
            BigInteger v = this.numerator.get(Exponent.ZERO);
            BigInteger[] qr = v.divideAndRemainder(divisor);
            BigInteger q = qr[1].signum() > 0 ? qr[0].add(BigInteger.ONE) : qr[0];
            return of(q);
        }
        BigInteger rem = remainder(divisor);
        HugeCount adjusted = rem.signum() == 0 ? this : this.add(of(divisor.subtract(rem)));
        return new HugeCount(adjusted.numerator, multiplyFactors(adjusted.factors, divisor));
    }

    @Override
    public int compareTo(HugeCount other) {
        if (this == other) return 0;
        return this.subtract(other).signum();
    }

    public HugeCount min(HugeCount other) {
        return this.compareTo(other) <= 0 ? this : other;
    }

    public HugeCount max(HugeCount other) {
        return this.compareTo(other) >= 0 ? this : other;
    }

    public boolean fitsLong() {
        return this.subtract(of(MIN_LONG)).signum() >= 0
                && this.subtract(of(MAX_LONG)).signum() <= 0;
    }

    public boolean fitsUnsignedPositiveLong() {
        return this.signum() > 0 && this.compareTo(LONG_MAX) <= 0;
    }

    public long clampToLong() {
        if (this.signum() <= 0) return 0L;
        if (this.compareTo(LONG_MAX) >= 0) return Long.MAX_VALUE;
        BigInteger exact = toBigIntegerOrNull(32);
        return exact == null ? Long.MAX_VALUE : exact.longValueExact();
    }

    /**
     * 当十进制位数 {@code <= maxDigits} 时展开为精确 {@link BigInteger}，否则安全返回 {@code null}（绝不抛异常）。
     */
    public @Nullable BigInteger toBigIntegerOrNull(int maxDigits) {
        if (maxDigits < 1) return null;
        if (this.numerator.isEmpty()) return BigInteger.ZERO;
        if (this.denominator.equals(BigInteger.ONE)
                && this.numerator.size() == 1
                && this.numerator.containsKey(Exponent.ZERO)) {
            BigInteger val = this.numerator.get(Exponent.ZERO);
            return approxDigits(val) <= maxDigits ? val : null;
        }
        TreeMap<Exponent, BigInteger> terms = collapsedTerms(this.numerator);
        if (terms.isEmpty()) return BigInteger.ZERO;
        int denomDigits = approxDigits(this.denominator);
        long digitBudget = (long) maxDigits + denomDigits + 4L;

        BigInteger sum = BigInteger.ZERO;
        for (Map.Entry<Exponent, BigInteger> entry : terms.entrySet()) {
            Exponent exp = entry.getKey();
            if (exp.avogadroTower()) return null;
            if (exp.value().compareTo(BigInteger.valueOf(digitBudget)) > 0) return null;
            int zeros = exp.value().intValueExact();
            if ((long) approxDigits(entry.getValue()) + zeros > digitBudget) return null;
            sum = sum.add(entry.getValue().multiply(TEN.pow(zeros)));
        }
        BigInteger[] qr = sum.divideAndRemainder(this.denominator);
        if (qr[1].signum() != 0) {
            throw new IllegalStateException("HugeCount does not represent an exact integer");
        }
        if (approxDigits(qr[0]) > maxDigits + 1) {
            return null;
        }
        return qr[0].abs().toString().length() <= maxDigits ? qr[0] : null;
    }

    /** 估算近似十进制位数，用于安全展开与 O(1) 格式化。 */
    public BigInteger estimatedDecimalExponent() {
        TreeMap<Exponent, BigInteger> terms = collapsedTerms(this.numerator);
        if (terms.isEmpty()) return BigInteger.ZERO;
        Map.Entry<Exponent, BigInteger> top = terms.lastEntry();
        Exponent exp = top.getKey();
        if (exp.avogadroTower()) return BigInteger.valueOf(Long.MAX_VALUE);
        int coeffDigits = approxDigits(top.getValue());
        int denomDigits = approxDigits(this.denominator);
        BigInteger est = exp.value().add(BigInteger.valueOf((long) coeffDigits - denomDigits));
        return est.max(BigInteger.ZERO);
    }

    // -----------------------------------------------------------------------
    // Compact lossless serialization (100% wire-compatible with AE2TS ExactCount)
    // -----------------------------------------------------------------------

    public String encode() {
        StringBuilder sb = new StringBuilder();
        this.factors.forEach((prime, power) -> sb.append(prime).append(':').append(power).append(','));
        sb.append('|');
        this.numerator.forEach((e, c) -> sb.append(c).append(':')
                .append(e.avogadroTower() ? 'm' : 'n').append(':')
                .append(e.value()).append(','));
        return sb.toString();
    }

    public static HugeCount decode(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Null HugeCount encoding");
        }
        int sep = text.indexOf('|');
        if (sep < 0 || text.indexOf('|', sep + 1) >= 0) {
            throw new IllegalArgumentException("Invalid HugeCount encoding");
        }
        String factorPart = text.substring(0, sep);
        String termPart = text.substring(sep + 1);

        TreeMap<BigInteger, Integer> factors = new TreeMap<>();
        if (!factorPart.isEmpty()) {
            for (String item : factorPart.split(",")) {
                if (item.isEmpty()) continue;
                int colon = item.indexOf(':');
                if (colon <= 0 || colon >= item.length() - 1) {
                    throw new IllegalArgumentException("Invalid factor entry");
                }
                BigInteger prime = new BigInteger(item.substring(0, colon));
                int power = Integer.parseInt(item.substring(colon + 1));
                if (prime.compareTo(TWO) < 0 || power <= 0) {
                    throw new IllegalArgumentException("Invalid factor value");
                }
                factors.merge(prime, power, Math::addExact);
            }
        }

        TreeMap<Exponent, BigInteger> terms = new TreeMap<>(EXPONENT_ORDER);
        if (!termPart.isEmpty()) {
            for (String term : termPart.split(",")) {
                if (term.isEmpty()) continue;
                int c1 = term.indexOf(':');
                int c2 = c1 >= 0 ? term.indexOf(':', c1 + 1) : -1;
                if (c1 <= 0 || c2 <= c1 + 1 || c2 >= term.length() - 1) {
                    throw new IllegalArgumentException("Invalid term entry");
                }
                BigInteger coeff = new BigInteger(term.substring(0, c1));
                String kind = term.substring(c1 + 1, c2);
                BigInteger expVal = new BigInteger(term.substring(c2 + 1));
                boolean tower;
                if ("m".equals(kind)) {
                    tower = true;
                } else if ("n".equals(kind)) {
                    tower = false;
                } else {
                    throw new IllegalArgumentException("Unknown exponent kind: " + kind);
                }
                terms.merge(new Exponent(tower, expVal), coeff, BigInteger::add);
            }
        }
        return new HugeCount(terms, factors);
    }

    /**
     * O(1) 极速短格式显示（绝不展开 10 万位大整数）：
     * <ul>
     *   <li>{@code < 10^33}：使用 K/M/G/T/P/E/Z/Y/R/Q 单位；</li>
     *   <li>普通超大数：形如 {@code 1e100000}、{@code 8e100000000}、{@code 1.25e50000}；</li>
     *   <li>阿伏伽德罗塔数：形如 {@code 8e((6.02e23)^(6.02e23))}。</li>
     * </ul>
     */
    public String formatShort() {
        if (this.isZero()) return "0";
        int sig = signum();
        if (sig < 0) return "-" + negate().formatShort();

        BigInteger small = toBigIntegerOrNull(33);
        if (small != null) {
            if (small.compareTo(THOUSAND) < 0) {
                return small.toString();
            }
            BigDecimal rounded = new BigDecimal(small).round(DISPLAY_MC);
            int exp = rounded.precision() - 1 - rounded.scale();
            int group = exp / 3;
            if (group < UNITS.length) {
                return rounded.movePointLeft(group * 3).stripTrailingZeros().toPlainString() + UNITS[group];
            }
            return rounded.movePointLeft(exp).stripTrailingZeros().toPlainString() + "e" + exp;
        }

        TreeMap<Exponent, BigInteger> terms = collapsedTerms(this.numerator);
        Map.Entry<Exponent, BigInteger> top = terms.lastEntry();
        if (top == null) return "0";

        Exponent topExp = top.getKey();
        BigInteger topCoeff = top.getValue();

        // Compute leading ~6 significant digits of (topCoeff / denominator) without expanding 10^exp.
        BigDecimal numDec = leadingDecimal(topCoeff, 12);
        BigDecimal denDec = leadingDecimal(this.denominator, 12);
        BigDecimal ratio = numDec.divide(denDec, new MathContext(6, RoundingMode.HALF_UP));
        int numLen = exactDecimalDigits(topCoeff);
        int denLen = exactDecimalDigits(this.denominator);
        BigDecimal scaled = ratio.round(DISPLAY_MC);
        int shift = (scaled.precision() - 1 - scaled.scale()) + (numLen - denLen);
        BigDecimal mantissa = scaled.movePointLeft(scaled.precision() - 1 - scaled.scale()).stripTrailingZeros();

        BigInteger totalExp = topExp.value().add(BigInteger.valueOf(shift));
        String expStr = topExp.avogadroTower()
                ? Exponent.tower(totalExp).format()
                : totalExp.toString();
        return mantissa.toPlainString() + "e" + expStr;
    }

    @Override
    public String toString() {
        return formatShort();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof HugeCount other)) return false;
        return this.compareTo(other) == 0;
    }

    @Override
    public int hashCode() {
        if (this.isZero()) return 0;
        long r = remainder(1_000_000_007L);
        return Long.hashCode(r);
    }

    // -----------------------------------------------------------------------
    // Internal exact modular arithmetic & term collapse
    // -----------------------------------------------------------------------

    private BigInteger numeratorRemainder(BigInteger modulus, Map<BigInteger, Integer> factorization) {
        if (modulus.equals(BigInteger.ONE)) {
            return BigInteger.ZERO;
        }
        // Precompute CRT decomposition modulus = 2^a * 5^b * oddCoprime for avogadroTower exponents.
        BigInteger mod2 = BigInteger.ONE;
        BigInteger mod5 = BigInteger.ONE;
        BigInteger modCoprime = BigInteger.ONE;
        BigInteger phiCoprime = BigInteger.ONE;
        boolean hasTower = false;
        for (Exponent e : this.numerator.keySet()) {
            if (e.avogadroTower()) {
                hasTower = true;
                break;
            }
        }
        if (hasTower) {
            for (Map.Entry<BigInteger, Integer> entry : factorization.entrySet()) {
                BigInteger prime = entry.getKey();
                int pow = entry.getValue();
                BigInteger pp = prime.pow(pow);
                if (prime.equals(TWO)) {
                    mod2 = pp;
                } else if (prime.equals(FIVE)) {
                    mod5 = pp;
                } else {
                    modCoprime = modCoprime.multiply(pp);
                    phiCoprime = phiCoprime.multiply(pp.divide(prime).multiply(prime.subtract(BigInteger.ONE)));
                }
            }
        }

        BigInteger result = BigInteger.ZERO;
        for (Map.Entry<Exponent, BigInteger> entry : this.numerator.entrySet()) {
            Exponent exp = entry.getKey();
            BigInteger coeffMod = entry.getValue().mod(modulus);
            if (coeffMod.signum() == 0) continue;

            BigInteger powMod;
            if (!exp.avogadroTower()) {
                powMod = TEN.modPow(exp.value(), modulus);
            } else {
                // 10^(N_A^N_A + offset) mod (2^a * 5^b * modCoprime):
                // Since N_A^N_A + offset >> max(a, b), it is 0 mod (2^a * 5^b),
                // and 10^((N_A^N_A + offset) mod phiCoprime) mod modCoprime.
                if (modCoprime.equals(BigInteger.ONE)) {
                    powMod = BigInteger.ZERO;
                } else {
                    BigInteger reducedExp = AVOGADRO.modPow(AVOGADRO, phiCoprime)
                            .add(exp.value())
                            .mod(phiCoprime);
                    BigInteger remCoprime = TEN.modPow(reducedExp, modCoprime);
                    BigInteger mod25 = mod2.multiply(mod5);
                    if (mod25.equals(BigInteger.ONE)) {
                        powMod = remCoprime;
                    } else {
                        // CRT: x ≡ 0 (mod mod25), x ≡ remCoprime (mod modCoprime)
                        BigInteger inv = mod25.modInverse(modCoprime);
                        BigInteger k = remCoprime.multiply(inv).mod(modCoprime);
                        powMod = mod25.multiply(k).mod(modulus);
                    }
                }
            }
            result = result.add(coeffMod.multiply(powMod)).mod(modulus);
        }
        return result;
    }

    private static TreeMap<Exponent, BigInteger> collapsedTerms(Map<Exponent, BigInteger> source) {
        TreeMap<Exponent, BigInteger> sorted = new TreeMap<>(EXPONENT_ORDER);
        sorted.putAll(source);
        sorted.values().removeIf(c -> c.signum() == 0);
        if (sorted.size() < 2) {
            return sorted;
        }
        int maxCoeffDigits = 1;
        for (BigInteger c : sorted.values()) {
            int d = approxDigits(c);
            if (d > maxCoeffDigits) maxCoeffDigits = d;
        }
        int separation = maxCoeffDigits + Integer.toString(sorted.size()).length() + 2;
        BigInteger sepBig = BigInteger.valueOf(separation);

        TreeMap<Exponent, BigInteger> result = new TreeMap<>(EXPONENT_ORDER);
        Map.Entry<Exponent, BigInteger> current = null;

        for (Map.Entry<Exponent, BigInteger> entry : sorted.descendingMap().entrySet()) {
            if (current != null && current.getValue().signum() != 0) {
                Exponent high = current.getKey();
                Exponent low = entry.getKey();
                BigInteger diff = high.avogadroTower() == low.avogadroTower()
                        ? high.value().subtract(low.value())
                        : null;
                if (diff != null && diff.compareTo(sepBig) <= 0) {
                    BigInteger combined = current.getValue().multiply(TEN.pow(diff.intValueExact())).add(entry.getValue());
                    current = Map.entry(low, combined);
                } else {
                    result.put(high, current.getValue());
                    current = Map.entry(low, entry.getValue());
                }
            } else {
                current = Map.entry(entry.getKey(), entry.getValue());
            }
        }
        if (current != null && current.getValue().signum() != 0) {
            result.put(current.getKey(), current.getValue());
        }
        return result;
    }

    private static Map<BigInteger, Integer> multiplyFactors(Map<BigInteger, Integer> existing, BigInteger divisor) {
        TreeMap<BigInteger, Integer> result = new TreeMap<>(existing);
        if (divisor.equals(BigInteger.ONE)) {
            return result;
        }
        Map<BigInteger, Integer> cached = DIVISOR_FACTORS.get(divisor);
        if (cached == null) {
            TreeMap<BigInteger, Integer> computed = new TreeMap<>();
            factor(divisor, prime -> computed.merge(prime, 1, Math::addExact));
            cached = Map.copyOf(computed);
            DIVISOR_FACTORS.put(divisor, cached);
        }
        cached.forEach((prime, pow) -> result.merge(prime, pow, Math::addExact));
        return result;
    }

    private static void factor(BigInteger n, Consumer<BigInteger> out) {
        if (n.compareTo(BigInteger.ONE) <= 0) return;
        while (!n.testBit(0)) {
            out.accept(TWO);
            n = n.shiftRight(1);
        }
        if (n.equals(BigInteger.ONE)) return;
        // Fast trial division for small odd primes common in Minecraft recipes (3, 5, 7, ..., 97)
        int[] smallPrimes = {3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53, 59, 61, 67, 71, 73, 79, 83, 89, 97};
        for (int p : smallPrimes) {
            BigInteger bp = BigInteger.valueOf(p);
            while (n.mod(bp).signum() == 0) {
                out.accept(bp);
                n = n.divide(bp);
            }
            if (n.equals(BigInteger.ONE)) return;
        }
        factorPollard(n, out);
    }

    private static void factorPollard(BigInteger n, Consumer<BigInteger> out) {
        if (n.equals(BigInteger.ONE)) return;
        if (n.isProbablePrime(80)) {
            out.accept(n);
            return;
        }
        for (int attempt = 1; attempt <= 64; attempt++) {
            BigInteger c = BigInteger.valueOf(attempt);
            BigInteger x = TWO;
            BigInteger y = TWO;
            BigInteger d = BigInteger.ONE;
            for (int step = 0; step < 200_000 && d.equals(BigInteger.ONE); step++) {
                x = x.multiply(x).add(c).mod(n);
                y = y.multiply(y).add(c).mod(n);
                y = y.multiply(y).add(c).mod(n);
                d = x.subtract(y).abs().gcd(n);
            }
            if (!d.equals(BigInteger.ONE) && !d.equals(n)) {
                factorPollard(d, out);
                factorPollard(n.divide(d), out);
                return;
            }
        }
        // Fallback: treat unfactored large composite as opaque (should never happen for recipe divisors)
        throw new IllegalArgumentException("Divisor cannot be factored within budget");
    }

    private static int approxDigits(BigInteger value) {
        int bits = value.abs().bitLength();
        if (bits == 0) return 1;
        return (int) Math.ceil(bits * 0.3010299956639812) + 1;
    }

    private static int exactDecimalDigits(BigInteger value) {
        BigInteger abs = value.abs();
        if (abs.bitLength() <= 2048) {
            return abs.toString().length();
        }
        int shift = abs.bitLength() - 60;
        double lead = abs.shiftRight(shift).doubleValue();
        double log10 = Math.log10(lead) + shift * 0.3010299956639812;
        return (int) Math.floor(log10) + 1;
    }

    private static BigDecimal leadingDecimal(BigInteger value, int keepDigits) {
        BigInteger abs = value.abs();
        if (abs.bitLength() <= 2048) {
            String s = abs.toString();
            int len = Math.min(s.length(), keepDigits);
            BigInteger head = new BigInteger(s.substring(0, len));
            return new BigDecimal(head, len - 1);
        }
        int shift = abs.bitLength() - 60;
        double lead = abs.shiftRight(shift).doubleValue();
        double log10 = Math.log10(lead) + shift * 0.3010299956639812;
        double frac = log10 - Math.floor(log10);
        return BigDecimal.valueOf(Math.pow(10.0, frac));
    }
}
