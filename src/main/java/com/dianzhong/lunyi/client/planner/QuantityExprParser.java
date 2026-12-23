package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * 无上限符号数量与算式解析器（直连轮椅 {@link HugeCount} 引擎）：
 * <ul>
 *   <li>支持任意大小的正整数、科学计数法（如 {@code 1e12}、{@code 2.5e100}、{@code 1e100000}、{@code 1e100000000}）与幂运算（如 {@code 10^1000}）；</li>
 *   <li>支持常用单位简写（K/M/B/G/T/P/E/Z/Y/R/Q，含小数如 {@code 1.5M}）；</li>
 *   <li>支持安全四则运算（+ - * / 与括号）以及 {@code =} 补齐至目标数量前缀；</li>
 *   <li>显示格式化在数量达到 {@code 10^12} 时自动切换为清晰的科学计数法，绝不截断、不溢出。</li>
 * </ul>
 */
public final class QuantityExprParser {
    private static final BigInteger TEN = BigInteger.TEN;
    private static final BigInteger THOUSAND = BigInteger.valueOf(1000L);
    private static final BigInteger TEN_THOUSAND = BigInteger.valueOf(10_000L);
    private static final BigInteger TRILLION = BigInteger.valueOf(1_000_000_000_000L);
    private static final BigInteger MILLION = BigInteger.valueOf(1_000_000L);
    private static final BigInteger BILLION = BigInteger.valueOf(1_000_000_000L);
    private static final MathContext SCI_MC = new MathContext(4, RoundingMode.HALF_UP);
    private static final int MAX_DECIMAL_SCALE = 18;
    private static final int MAX_EXACT_MUL_DIGITS = 4096;

    private QuantityExprParser() {}

    public record ParseResult(boolean ok, @Nullable HugeCount value, boolean restockMode, @Nullable String errorMessage) {
        public static ParseResult success(HugeCount value, boolean restockMode) {
            return new ParseResult(true, value, restockMode, null);
        }

        public static ParseResult failure(boolean restockMode, String errorMessage) {
            return new ParseResult(false, null, restockMode, errorMessage);
        }
    }

    public static ParseResult parse(@Nullable String rawInput) {
        if (rawInput == null) {
            return ParseResult.failure(false, "请输入大于 0 的数量");
        }
        String str = rawInput.trim().replace(",", "").replace("_", "");
        boolean restock = false;
        if (str.startsWith("=")) {
            restock = true;
            str = str.substring(1).trim();
        }
        if (str.isEmpty()) {
            return ParseResult.failure(restock, "请输入大于 0 的数量");
        }

        // 纯整数快速通道：支持任意位数，超长纯数字也可无损转为 HugeCount
        if (isPureDigits(str)) {
            HugeCount val = parsePureDigits(str);
            if (val.signum() <= 0) {
                return ParseResult.failure(restock, "数量必须大于 0");
            }
            return ParseResult.success(val, restock);
        }

        try {
            Parser parser = new Parser(str);
            ExprValue result = parser.parseExpression();
            parser.skipSpaces();
            if (!parser.isEnd()) {
                return ParseResult.failure(restock, "式子中有无法识别的内容，支持数字、科学计数、加减乘除、幂和 K/M/G/T 单位");
            }
            HugeCount intVal = result.toFloorHugeCount();
            if (intVal.signum() <= 0) {
                return ParseResult.failure(restock, "计算结果必须大于 0");
            }
            return ParseResult.success(intVal, restock);
        } catch (ParseException e) {
            return ParseResult.failure(restock, e.getMessage());
        } catch (ArithmeticException | IllegalArgumentException e) {
            return ParseResult.failure(restock, "算式格式或运算超限，请检查输入");
        }
    }

    public static HugeCount computeNetAmount(
            @Nullable HugeCount requested,
            boolean restockMode,
            @Nullable HugeCount currentStock
    ) {
        if (requested == null || requested.signum() <= 0) {
            return HugeCount.ZERO;
        }
        if (!restockMode) {
            return requested;
        }
        if (currentStock == null) {
            return HugeCount.ZERO; // 无限供应，无需补齐
        }
        if (currentStock.signum() <= 0) {
            return requested;
        }
        return currentStock.compareTo(requested) >= 0 ? HugeCount.ZERO : requested.subtract(currentStock);
    }

    /**
     * 紧凑显示：
     * <ul>
     *   <li>{@code < 10,000}：完整数字（如 {@code 1,024}）；</li>
     *   <li>{@code 10^4 ~ < 10^12}：简写单位 K / M / G（如 {@code 12.5K}、{@code 1.5M}、{@code 250G}）；</li>
     *   <li>{@code >= 10^12}：自动切换为清晰的科学计数法（如 {@code 1e12}、{@code 1.25e15}、{@code 1e100000}）。</li>
     * </ul>
     */
    public static String formatCompact(@Nullable HugeCount value) {
        if (value == null) {
            return "∞";
        }
        if (value.isZero()) {
            return "0";
        }
        int sig = value.signum();
        if (sig < 0) {
            return "-" + formatCompact(value.negate());
        }
        BigInteger small = value.toBigIntegerOrNull(13);
        if (small != null && small.compareTo(TRILLION) < 0) {
            if (small.compareTo(TEN_THOUSAND) < 0) {
                return formatCommas(small);
            }
            if (small.compareTo(MILLION) < 0) {
                return formatScaledUnit(small, THOUSAND, "K");
            }
            if (small.compareTo(BILLION) < 0) {
                return formatScaledUnit(small, MILLION, "M");
            }
            return formatScaledUnit(small, BILLION, "G");
        }
        return formatScientific(value);
    }

    /**
     * 完整可读显示：
     * <ul>
     *   <li>{@code < 10^12}（12 位以内）：千分位完整整数（如 {@code 12,345,678}）；</li>
     *   <li>{@code >= 10^12}：自动切换为科学计数法（如 {@code 1.5e12}、{@code 1e100}、{@code 2.5e100000}），避免一长串 0 影响阅读。</li>
     * </ul>
     */
    public static String formatFull(@Nullable HugeCount value) {
        if (value == null) {
            return "无限供应";
        }
        if (value.isZero()) {
            return "0";
        }
        int sig = value.signum();
        if (sig < 0) {
            return "-" + formatFull(value.negate());
        }
        BigInteger small = value.toBigIntegerOrNull(13);
        if (small != null && small.compareTo(TRILLION) < 0) {
            return formatCommas(small);
        }
        return formatScientific(value);
    }

    /** 将任意大数格式化为标准科学计数法（例如 {@code 1e12}、{@code 1.25e18}、{@code 8e100000}）。 */
    public static String formatScientific(@Nullable HugeCount value) {
        if (value == null) return "∞";
        if (value.isZero()) return "0";
        if (value.signum() < 0) return "-" + formatScientific(value.negate());
        BigInteger small = value.toBigIntegerOrNull(36);
        if (small != null) {
            BigDecimal rounded = new BigDecimal(small).round(SCI_MC);
            int exp = rounded.precision() - 1 - rounded.scale();
            BigDecimal mantissa = rounded.movePointLeft(exp).stripTrailingZeros();
            return mantissa.toPlainString() + "e" + exp;
        }
        // HugeCount.formatShort() 对于 >= 10^33 始终输出 O(1) 标准科学计数（如 1e100000）
        return value.formatShort();
    }

    /** 兼容 BigInteger 调用（测试与外部工具）。 */
    public static String formatCompact(@Nullable BigInteger value) {
        return value == null ? "∞" : formatCompact(HugeCount.of(value));
    }

    public static String formatFull(@Nullable BigInteger value) {
        return value == null ? "无限供应" : formatFull(HugeCount.of(value));
    }

    public static String formatBytes(@Nullable HugeCount bytes) {
        if (bytes == null || bytes.signum() <= 0) {
            return "0 B";
        }
        BigInteger small = bytes.toBigIntegerOrNull(16);
        if (small == null || small.compareTo(TRILLION) >= 0) {
            return formatScientific(bytes) + " B";
        }
        BigInteger kb = BigInteger.valueOf(1024L);
        BigInteger mb = kb.multiply(kb);
        BigInteger gb = mb.multiply(kb);
        if (small.compareTo(gb) >= 0) return formatScaledUnit(small, gb, " GB");
        if (small.compareTo(mb) >= 0) return formatScaledUnit(small, mb, " MB");
        if (small.compareTo(kb) >= 0) return formatScaledUnit(small, kb, " KB");
        return formatCommas(small) + " B";
    }

    public static String formatStacks(@Nullable HugeCount amount, boolean isFluid) {
        if (amount == null || amount.signum() <= 0) {
            return isFluid ? "0 mB" : "0 个";
        }
        BigInteger small = amount.toBigIntegerOrNull(13);
        if (small == null || small.compareTo(TRILLION) >= 0) {
            HugeCount groups = amount.divideFloor(isFluid ? 1000L : 64L);
            return "约 " + formatScientific(groups) + (isFluid ? " 桶" : " 组");
        }
        if (isFluid) {
            BigInteger[] dr = small.divideAndRemainder(THOUSAND);
            if (dr[0].signum() == 0) return dr[1] + " mB";
            return dr[1].signum() == 0
                    ? formatCompact(HugeCount.of(dr[0])) + " 桶"
                    : formatCompact(HugeCount.of(dr[0])) + " 桶 + " + dr[1] + " mB";
        }
        BigInteger[] dr = small.divideAndRemainder(BigInteger.valueOf(64L));
        if (dr[0].signum() == 0) return dr[1] + " 个";
        return dr[1].signum() == 0
                ? formatCompact(HugeCount.of(dr[0])) + " 组"
                : formatCompact(HugeCount.of(dr[0])) + " 组 + " + dr[1] + " 个";
    }

    private static String formatScaledUnit(BigInteger val, BigInteger unit, String suffix) {
        BigInteger[] dr = val.divideAndRemainder(unit);
        BigInteger frac = dr[1].multiply(BigInteger.valueOf(100L)).divide(unit);
        if (frac.signum() == 0) {
            return formatCommas(dr[0]) + suffix;
        }
        String f = String.format(Locale.ROOT, "%02d", frac.intValue());
        if (f.endsWith("0")) f = f.substring(0, 1);
        return formatCommas(dr[0]) + "." + f + suffix;
    }

    private static String formatCommas(BigInteger value) {
        String digits = value.toString();
        boolean neg = digits.startsWith("-");
        String raw = neg ? digits.substring(1) : digits;
        int len = raw.length();
        if (len <= 3) return digits;
        StringBuilder sb = new StringBuilder(len + len / 3 + 1);
        if (neg) sb.append('-');
        int first = len % 3;
        if (first == 0) first = 3;
        sb.append(raw, 0, first);
        for (int i = first; i < len; i += 3) {
            sb.append(',').append(raw, i, i + 3);
        }
        return sb.toString();
    }

    private static boolean isPureDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static HugeCount parsePureDigits(String digits) {
        // 去掉前导 0，并将尾部连续的 0 折叠进 10^k 指数项，避免无意义的大内存展开
        int start = 0;
        while (start < digits.length() - 1 && digits.charAt(start) == '0') start++;
        int end = digits.length();
        while (end > start + 1 && digits.charAt(end - 1) == '0') end--;
        int trailingZeros = digits.length() - end;
        BigInteger coeff = new BigInteger(digits.substring(start, end));
        if (coeff.signum() == 0) return HugeCount.ZERO;
        if (trailingZeros == 0) return HugeCount.of(coeff);
        return HugeCount.ofTerm(coeff, HugeCount.Exponent.ordinary(trailingZeros));
    }

    // -----------------------------------------------------------------------
    // 无上限符号表达式值（HugeCount + 小数位缩放 + 单项超大幂快速路径）
    // -----------------------------------------------------------------------

    private static final class ExprValue {
        /** 分子：实际值 = numerator / 10^scale。 */
        final HugeCount numerator;
        /** 非负小数位数（<= MAX_DECIMAL_SCALE）。 */
        final int scale;
        /** 若为单项 c * 10^e，则记录以便支持 1e10000 * 1e20000 之类的超大数相乘。 */
        final @Nullable BigInteger monoCoeff;
        final @Nullable BigInteger monoExp;

        private ExprValue(HugeCount numerator, int scale, @Nullable BigInteger monoCoeff, @Nullable BigInteger monoExp) {
            this.numerator = numerator;
            this.scale = scale;
            this.monoCoeff = monoCoeff;
            this.monoExp = monoExp;
        }

        static ExprValue ofHuge(HugeCount h) {
            return new ExprValue(h, 0, null, null);
        }

        static ExprValue ofDecimalTerm(BigInteger digits, BigInteger exp10) {
            if (digits.signum() == 0) {
                return new ExprValue(HugeCount.ZERO, 0, BigInteger.ZERO, BigInteger.ZERO);
            }
            if (exp10.signum() >= 0) {
                HugeCount h = exp10.signum() == 0
                        ? HugeCount.of(digits)
                        : HugeCount.ofTerm(digits, HugeCount.Exponent.ordinary(exp10));
                return new ExprValue(h, 0, digits, exp10);
            }
            // exp10 < 0：保留小数位以便后续乘以大单位或系数（如 1.5M、0.5*64）
            int negScale = exp10.negate().compareTo(BigInteger.valueOf(MAX_DECIMAL_SCALE)) > 0
                    ? MAX_DECIMAL_SCALE
                    : exp10.negate().intValueExact();
            BigInteger drop = exp10.negate().subtract(BigInteger.valueOf(negScale));
            BigInteger adjusted = digits;
            if (drop.signum() > 0) {
                if (drop.compareTo(BigInteger.valueOf(4096)) > 0) {
                    return new ExprValue(HugeCount.ZERO, 0, BigInteger.ZERO, BigInteger.ZERO);
                }
                adjusted = digits.divide(TEN.pow(drop.intValueExact()));
            }
            return new ExprValue(HugeCount.of(adjusted), negScale, digits, exp10);
        }

        ExprValue negate() {
            return new ExprValue(numerator.negate(), scale,
                    monoCoeff != null ? monoCoeff.negate() : null, monoExp);
        }

        ExprValue add(ExprValue other) {
            int s = Math.max(this.scale, other.scale);
            HugeCount a = scaleUp(this.numerator, s - this.scale);
            HugeCount b = scaleUp(other.numerator, s - other.scale);
            return new ExprValue(a.add(b), s, null, null);
        }

        ExprValue subtract(ExprValue other) {
            int s = Math.max(this.scale, other.scale);
            HugeCount a = scaleUp(this.numerator, s - this.scale);
            HugeCount b = scaleUp(other.numerator, s - other.scale);
            return new ExprValue(a.subtract(b), s, null, null);
        }

        ExprValue multiply(ExprValue other) {
            if (this.numerator.isZero() || other.numerator.isZero()) {
                return new ExprValue(HugeCount.ZERO, 0, BigInteger.ZERO, BigInteger.ZERO);
            }
            // 快速通道：两个单项（如 2.5e10000 * 4e20000）直接系数相乘、指数相加
            if (this.monoCoeff != null && this.monoExp != null && other.monoCoeff != null && other.monoExp != null) {
                return ofDecimalTerm(this.monoCoeff.multiply(other.monoCoeff), this.monoExp.add(other.monoExp));
            }
            BigInteger bBig = other.numerator.toBigIntegerOrNull(MAX_EXACT_MUL_DIGITS);
            if (bBig != null) {
                return trimScale(this.numerator.multiply(bBig), this.scale + other.scale);
            }
            BigInteger aBig = this.numerator.toBigIntegerOrNull(MAX_EXACT_MUL_DIGITS);
            if (aBig != null) {
                return trimScale(other.numerator.multiply(aBig), this.scale + other.scale);
            }
            throw new ParseException("两个超长多项式不能直接相乘，请改用科学计数法（例如 1e10000 * 1e20000）");
        }

        ExprValue divide(ExprValue other) {
            if (other.numerator.isZero()) {
                throw new ParseException("算式里不能除以 0");
            }
            // 提升精度 6 位小数以保留中间分数结果（如 1/2 * 100 = 50）
            int extra = Math.min(6, Math.max(0, MAX_DECIMAL_SCALE - this.scale));
            HugeCount shifted = scaleUp(this.numerator, extra + other.scale);
            BigInteger divisor = other.numerator.toBigIntegerOrNull(MAX_EXACT_MUL_DIGITS);
            if (divisor != null) {
                return trimScale(shifted.divideFloor(divisor), this.scale + extra);
            }
            // 若除数为单项 c * 10^e 且被除数也是单项，直接指数相减
            if (this.monoCoeff != null && this.monoExp != null && other.monoCoeff != null && other.monoExp != null) {
                BigInteger scaledCoeff = this.monoCoeff.multiply(TEN.pow(6));
                BigInteger q = scaledCoeff.divide(other.monoCoeff);
                return ofDecimalTerm(q, this.monoExp.subtract(other.monoExp).subtract(BigInteger.valueOf(6)));
            }
            throw new ParseException("除数过大且不是标准科学计数，请简化除数");
        }

        ExprValue pow(ExprValue expVal) {
            HugeCount expHuge = expVal.toFloorHugeCount();
            if (expHuge.signum() < 0) {
                throw new ParseException("幂运算的指数不能为负数");
            }
            if (expHuge.isZero()) {
                return ofHuge(HugeCount.ONE);
            }
            // 特例优化：10 ^ N 直接构造 HugeCount.powerOfTen(N)，支持任意大小的指数！
            if (this.scale == 0 && this.numerator.equals(HugeCount.of(10L))) {
                BigInteger expBig = expHuge.toBigIntegerOrNull(100_000);
                if (expBig == null) {
                    throw new ParseException("幂指数过于庞大，无法直接展开");
                }
                return ofDecimalTerm(BigInteger.ONE, expBig);
            }
            // 单项 (c * 10^e)^k
            BigInteger kBig = expHuge.toBigIntegerOrNull(9);
            if (kBig == null) {
                throw new ParseException("非 10 底数的幂指数太大了，建议使用 10^N 或科学计数法 1eN");
            }
            int k = kBig.intValueExact();
            if (this.monoCoeff != null && this.monoExp != null && this.monoCoeff.equals(BigInteger.ONE)) {
                return ofDecimalTerm(BigInteger.ONE, this.monoExp.multiply(kBig));
            }
            BigInteger baseInt = this.toFloorHugeCount().toBigIntegerOrNull(256);
            if (baseInt == null || k > 4096) {
                throw new ParseException("幂运算底数或指数过大，建议改用 10^N 或科学计数法 1eN");
            }
            return ofHuge(HugeCount.of(baseInt.pow(k)));
        }

        HugeCount toFloorHugeCount() {
            if (scale <= 0) return numerator;
            return numerator.divideFloor(TEN.pow(scale));
        }

        private static HugeCount scaleUp(HugeCount value, int pow10) {
            if (pow10 <= 0 || value.isZero()) return value;
            return value.multiply(TEN.pow(pow10));
        }

        private static ExprValue trimScale(HugeCount num, int scale) {
            if (scale > MAX_DECIMAL_SCALE) {
                int drop = scale - MAX_DECIMAL_SCALE;
                return new ExprValue(num.divideFloor(TEN.pow(drop)), MAX_DECIMAL_SCALE, null, null);
            }
            return new ExprValue(num, Math.max(0, scale), null, null);
        }
    }

    private static final class ParseException extends RuntimeException {
        ParseException(String msg) {
            super(msg);
        }
    }

    private static final class Parser {
        private final String input;
        private int pos;
        private int depth;

        Parser(String input) {
            this.input = input;
        }

        boolean isEnd() {
            return pos >= input.length();
        }

        void skipSpaces() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        ExprValue parseExpression() {
            ExprValue left = parseTerm();
            while (true) {
                skipSpaces();
                if (isEnd()) break;
                char op = input.charAt(pos);
                if (op == '+') {
                    pos++;
                    left = left.add(parseTerm());
                } else if (op == '-' || op == '−') {
                    pos++;
                    left = left.subtract(parseTerm());
                } else {
                    break;
                }
            }
            return left;
        }

        private ExprValue parseTerm() {
            ExprValue left = parseUnary();
            while (true) {
                skipSpaces();
                if (isEnd()) break;
                char op = input.charAt(pos);
                if (op == '*' || op == '×' || op == 'x' || op == 'X') {
                    pos++;
                    left = left.multiply(parseUnary());
                } else if (op == '/' || op == '÷') {
                    pos++;
                    left = left.divide(parseUnary());
                } else {
                    break;
                }
            }
            return left;
        }

        private ExprValue parseUnary() {
            skipSpaces();
            if (isEnd()) {
                throw new ParseException("算式不完整，请补全数字");
            }
            char c = input.charAt(pos);
            if (c == '+') {
                pos++;
                return parseUnary();
            }
            if (c == '-' || c == '−') {
                pos++;
                return parseUnary().negate();
            }
            return parsePower();
        }

        private ExprValue parsePower() {
            ExprValue base = parsePrimary();
            skipSpaces();
            if (!isEnd() && input.charAt(pos) == '^') {
                pos++;
                ExprValue exponent = parseUnary();
                return base.pow(exponent);
            }
            return base;
        }

        private ExprValue parsePrimary() {
            skipSpaces();
            if (isEnd()) {
                throw new ParseException("算式不完整，请补全数字");
            }
            char c = input.charAt(pos);
            if (c == '(') {
                if (++depth > 32) {
                    throw new ParseException("括号嵌套层数太多了");
                }
                pos++;
                ExprValue val = parseExpression();
                skipSpaces();
                if (isEnd() || input.charAt(pos) != ')') {
                    throw new ParseException("括号没有成对闭合，请检查输入");
                }
                pos++;
                depth--;
                return val;
            }
            return parseNumberWithSuffix();
        }

        private ExprValue parseNumberWithSuffix() {
            skipSpaces();
            int start = pos;
            int intStart = pos;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            String intPart = input.substring(intStart, pos);
            String fracPart = "";
            if (pos < input.length() && input.charAt(pos) == '.') {
                pos++;
                int fracStart = pos;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
                fracPart = input.substring(fracStart, pos);
            }
            if (intPart.isEmpty() && fracPart.isEmpty()) {
                throw new ParseException("无法识别「" + input.charAt(start) + "」，请输入数字或合法算式");
            }

            String combinedDigits = intPart + fracPart;
            BigInteger exp10 = BigInteger.valueOf(-fracPart.length());

            // 科学计数法（如 1e12 / 2.5e100000 / 8e100000000），指数无上限！
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                int saved = pos;
                pos++;
                int expSign = 1;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                    expSign = input.charAt(pos) == '-' ? -1 : 1;
                    pos++;
                }
                int expStart = pos;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                }
                if (pos > expStart) {
                    BigInteger parsedExp = new BigInteger(input.substring(expStart, pos));
                    if (expSign < 0) parsedExp = parsedExp.negate();
                    exp10 = exp10.add(parsedExp);
                } else {
                    pos = saved;
                }
            }

            skipSpaces();
            if (pos < input.length()) {
                int power = unitPower(input.charAt(pos));
                if (power > 0) {
                    pos++;
                    exp10 = exp10.add(BigInteger.valueOf(power));
                }
            }

            // 归一化尾随 0，避免 BigInteger 携带大量无意义的 0
            int dStart = 0;
            while (dStart < combinedDigits.length() - 1 && combinedDigits.charAt(dStart) == '0') dStart++;
            int dEnd = combinedDigits.length();
            while (dEnd > dStart + 1 && combinedDigits.charAt(dEnd - 1) == '0') dEnd--;
            int trimmedZeros = combinedDigits.length() - dEnd;
            BigInteger digitsBig = new BigInteger(combinedDigits.substring(dStart, dEnd));
            exp10 = exp10.add(BigInteger.valueOf(trimmedZeros));

            return ExprValue.ofDecimalTerm(digitsBig, exp10);
        }

        private static int unitPower(char c) {
            return switch (Character.toLowerCase(c)) {
                case 'k' -> 3;
                case 'm' -> 6;
                case 'b', 'g' -> 9;
                case 't' -> 12;
                case 'p' -> 15;
                case 'e' -> 18;
                case 'z' -> 21;
                case 'y' -> 24;
                case 'r' -> 27;
                case 'q' -> 30;
                default -> 0;
            };
        }
    }
}
