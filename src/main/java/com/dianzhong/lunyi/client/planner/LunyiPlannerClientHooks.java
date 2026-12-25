package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.network.LunyiOrderResultPayload;
import com.dianzhong.lunyi.network.LunyiPlanSnapshotPayload;
import com.dianzhong.lunyi.network.MaxCraftableReplyPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * 客户端规划器回调分发与跨界面状态桥接。
 */
public final class LunyiPlannerClientHooks {
    private static @Nullable Screen lastTerminalScreen;
    private static String lastRawExpr = "1";

    private LunyiPlannerClientHooks() {}

    public static LunyiAmountScreen createAmountScreen(AEKey targetKey, @Nullable HugeCount initialAmount, @Nullable Screen returnScreen) {
        lastRawExpr = initialAmount != null && initialAmount.signum() > 0
                ? QuantityExprParser.formatFull(initialAmount).replace(",", "")
                : "1";
        lastTerminalScreen = returnScreen;
        return new LunyiAmountScreen(targetKey, lastRawExpr, returnScreen);
    }

    public static void openAmountScreen(AEKey targetKey, @Nullable HugeCount initialAmount, @Nullable Screen returnScreen) {
        Minecraft.getInstance().setScreen(createAmountScreen(targetKey, initialAmount, returnScreen));
    }

    public static void onMaxCraftableReply(MaxCraftableReplyPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof LunyiAmountScreen amountScreen) {
            amountScreen.acceptMetadata(payload);
        }
    }

    public static void onPlanSnapshot(LunyiPlanSnapshotPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        String expr = QuantityExprParser.formatFull(payload.snapshot().requestedAmount()).replace(",", "");
        if (mc.screen instanceof LunyiPlannerScreen plannerScreen) {
            lastRawExpr = expr;
            plannerScreen.acceptSnapshot(payload.snapshot(), expr);
            return;
        }
        Screen returnScreen = lastTerminalScreen;
        if (mc.screen instanceof LunyiAmountScreen amountScreen) {
            returnScreen = amountScreen.getReturnScreen();
            expr = amountScreen.getCurrentExpr();
        } else if (mc.player != null && mc.player.containerMenu instanceof appeng.menu.ISubMenu) {
            returnScreen = null;
            lastTerminalScreen = null;
        }
        lastRawExpr = expr;
        mc.setScreen(new LunyiPlannerScreen(payload.snapshot(), expr, returnScreen));
    }

    public static void onOrderResult(LunyiOrderResultPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof LunyiPlannerScreen plannerScreen) {
            if (payload.closeScreen()) {
                plannerScreen.returnToTerminal();
                notifyPlayer(mc, payload.message(), payload.success());
            } else {
                plannerScreen.showToast(payload.message(), !payload.success());
            }
            return;
        }
        if (mc.screen instanceof LunyiAmountScreen amountScreen) {
            if (payload.closeScreen()) {
                amountScreen.returnToTerminal();
                notifyPlayer(mc, payload.message(), payload.success());
            } else {
                amountScreen.showToast(payload.message(), !payload.success());
            }
            return;
        }
        notifyPlayer(mc, payload.message(), payload.success());
    }

    private static void notifyPlayer(Minecraft mc, String message, boolean success) {
        if (mc.player != null && message != null && !message.isBlank()) {
            mc.player.displayClientMessage(
                    Component.literal(message).withStyle(success ? ChatFormatting.GREEN : ChatFormatting.RED),
                    true);
        }
    }
}
