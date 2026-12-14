package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;

/**
 * 访问 ae2lt {@code ConfirmBigAmountPacket} 字段的鸭子接口（无需编译期依赖 ae2lt）。
 */
public interface Ae2ltBigConfirmAccess {
    int ae2lunyi$containerId();

    BigInteger ae2lunyi$amount();

    boolean ae2lunyi$missing();

    boolean ae2lunyi$autoStart();
}
