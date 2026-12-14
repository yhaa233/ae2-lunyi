package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.MenuOpener;
import appeng.menu.locator.MenuHostLocator;
import appeng.menu.me.crafting.CraftAmountMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.math.BigInteger;

/**
 * 服务端处理超过 {@link Integer#MAX_VALUE}（2,147,483,647）的 AE2 下单确认请求。
 * <p>
 * AE2 底层 {@code ICraftingService#beginCraftingCalculation}、{@code CraftingPlan}、
 * {@code CraftingPlanSummary} 以及轮椅/星渊仪 CPU 全部使用 {@code long}，只有数量界面、
 * {@code ConfirmAutoCraftPacket}、{@code CraftAmountMenu#confirm} 和 {@code CraftConfirmMenu#planJob}
 * 卡在 {@code int}；安装 ae2lt 时超过 21 亿还会被劫持进只能使用天枢超算的 {@code BigCraftingPlan} 路径。
 * <p>
 * 这里将 {@code 1 ~ Long.MAX_VALUE} 的订单直接路由回原版 {@code long} 合成规划路径，
 * 使轮椅核心、星渊仪、原版及各类扩展 CPU 都能正常选中并下单；超过 {@link Long#MAX_VALUE}
 * 时仍交由 ae2lt 处理。
 */
public final class LongCraftAmountHelper {

    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);
    private static final String AE2LT_BIG_AMOUNT_MENU = "com.moakiee.ae2lt.crafting.big.BigAmountMenu";

    private static volatile boolean ae2ltInitResolved;
    private static volatile @Nullable Class<?> ae2ltBigAmountMenuClass;
    private static volatile @Nullable Method ae2ltSetInitialAmountMethod;

    private LongCraftAmountHelper() {}

    public static boolean canUseNativeLong(@Nullable BigInteger amount) {
        return amount != null && amount.signum() > 0 && amount.compareTo(MAX_LONG) <= 0;
    }

    public static long computeTargetAmount(long requestedAmount, boolean craftMissingAmount, long existingStock) {
        if (requestedAmount <= 0L) {
            return 0L;
        }
        if (!craftMissingAmount) {
            return requestedAmount;
        }
        long stock = Math.max(0L, existingStock);
        return stock >= requestedAmount ? 0L : requestedAmount - stock;
    }

    public static void handleServerConfirm(
            ServerPlayer player,
            int containerId,
            long requestedAmount,
            boolean craftMissingAmount,
            boolean autoStart) {
        if (player == null || requestedAmount <= 0L) {
            return;
        }
        if (!(player.containerMenu instanceof CraftAmountMenu menu)
                || menu.containerId != containerId
                || !menu.stillValid(player)) {
            return;
        }
        GenericStack whatStack = menu.getWhatToCraft();
        if (whatStack == null || whatStack.what() == null) {
            return;
        }
        AEKey what = whatStack.what();

        long existing = 0L;
        if (craftMissingAmount) {
            IGrid grid = resolveGrid(menu);
            if (grid != null) {
                existing = grid.getStorageService().getCachedInventory().get(what);
            }
        }

        long targetAmount = computeTargetAmount(requestedAmount, craftMissingAmount, existing);
        MenuHostLocator locator = menu.getLocator();
        if (locator == null) {
            return;
        }
        if (targetAmount <= 0L) {
            menu.getHost().returnToMainMenu(player, menu);
            return;
        }

        if (MenuOpener.open(CraftConfirmMenu.TYPE, player, locator)
                && player.containerMenu instanceof CraftConfirmMenu confirmMenu) {
            confirmMenu.setAutoStart(autoStart);
            if (confirmMenu instanceof LongCraftConfirmMenu longMenu) {
                longMenu.ae2lunyi$planLongJob(what, targetAmount, CalculationStrategy.REPORT_MISSING_ITEMS);
            } else {
                confirmMenu.planJob(
                        what,
                        (int) Math.min(targetAmount, Integer.MAX_VALUE),
                        CalculationStrategy.REPORT_MISSING_ITEMS
                );
            }
            confirmMenu.broadcastChanges();
        }
    }

    public static void restoreAe2ltInitialAmount(@Nullable Object containerMenu, long longAmount) {
        if (containerMenu == null || longAmount <= Integer.MAX_VALUE) {
            return;
        }
        resolveAe2ltBigAmountMenu();
        Class<?> iface = ae2ltBigAmountMenuClass;
        Method setter = ae2ltSetInitialAmountMethod;
        if (iface == null || setter == null || !iface.isInstance(containerMenu)) {
            return;
        }
        try {
            setter.invoke(containerMenu, BigInteger.valueOf(longAmount));
        } catch (Throwable ignored) {
            // Optional UI convenience only
        }
    }

    private static @Nullable IGrid resolveGrid(CraftAmountMenu menu) {
        if (!(menu.getHost() instanceof IActionHost actionHost)) {
            return null;
        }
        IGridNode node = actionHost.getActionableNode();
        return node != null && node.isActive() ? node.getGrid() : null;
    }

    private static void resolveAe2ltBigAmountMenu() {
        if (ae2ltInitResolved) {
            return;
        }
        synchronized (LongCraftAmountHelper.class) {
            if (ae2ltInitResolved) {
                return;
            }
            try {
                Class<?> iface = Class.forName(AE2LT_BIG_AMOUNT_MENU, false, LongCraftAmountHelper.class.getClassLoader());
                Method setter = iface.getMethod("ae2lt$initialAmount", BigInteger.class);
                ae2ltBigAmountMenuClass = iface;
                ae2ltSetInitialAmountMethod = setter;
            } catch (Throwable ignored) {
                ae2ltBigAmountMenuClass = null;
                ae2ltSetInitialAmountMethod = null;
            } finally {
                ae2ltInitResolved = true;
            }
        }
    }
}
