package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.stacks.AEKey;

/**
 * 扩展 {@link appeng.menu.me.crafting.CraftConfirmMenu}，允许直接以 {@code long} 数量
 * （最高 {@link Long#MAX_VALUE}）发起原版 AE2 合成计算，绕过界面与发包的 {@code int} 21 亿上限。
 */
public interface LongCraftConfirmMenu {
    boolean ae2lunyi$planLongJob(AEKey what, long amount, CalculationStrategy strategy);

    long ae2lunyi$getLongAmount();

    boolean ae2lunyi$usesLunyiPlanner();

    boolean ae2lunyi$hasUnlimitedCpu();
}
