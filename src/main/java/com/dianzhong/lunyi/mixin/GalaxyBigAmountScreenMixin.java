package com.dianzhong.lunyi.mixin;

import java.math.BigInteger;
import java.text.NumberFormat;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.Tooltips;
import com.dianzhong.lunyi.compat.ae2.GalaxyBigAmountClientCache;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 让 AE2 终端槽位与 Tooltip 精准显示银河之心超过 {@code Long.MAX_VALUE} 与无上限 {@link HugeCount}
 * 的真实数量（如 {@code 1e100000}、{@code 1e100000000}），而不是固定饱和在 {@code 9.2E}。
 */
@Mixin(value = MEStorageScreen.class, priority = 1200, remap = false)
public abstract class GalaxyBigAmountScreenMixin {
    private static final HugeCount MAX_LONG = HugeCount.LONG_MAX;
    private static final BigInteger EXACT_TOOLTIP_CAP = BigInteger.TEN.pow(36);

    @WrapOperation(
            method = "renderSlot",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/api/stacks/AEKey;formatAmount(JLappeng/api/stacks/AmountFormat;)Ljava/lang/String;"
            ),
            require = 0
    )
    private String ae2lunyi$formatBigSlotAmount(AEKey key, long amount, AmountFormat format,
                                                Operation<String> original) {
        if (amount == Long.MAX_VALUE) {
            int containerId = ((AEBaseScreen<?>) (Object) this).getMenu().containerId;
            HugeCount exact = GalaxyBigAmountClientCache.get(containerId, key);
            if (exact != null && exact.compareTo(MAX_LONG) > 0) {
                return exact.formatShort();
            }
        }
        return original.call(key, amount, format);
    }

    @WrapOperation(
            method = "renderGridInventoryEntryTooltip",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/core/localization/Tooltips;getAmountTooltip(Lappeng/core/localization/ButtonToolTips;Lappeng/api/stacks/AEKey;J)Lnet/minecraft/network/chat/Component;"
            ),
            require = 0
    )
    private Component ae2lunyi$formatBigTooltipAmount(ButtonToolTips label, AEKey key, long amount,
                                                      Operation<Component> original) {
        if (amount == Long.MAX_VALUE) {
            int containerId = ((AEBaseScreen<?>) (Object) this).getMenu().containerId;
            HugeCount exact = GalaxyBigAmountClientCache.get(containerId, key);
            if (exact != null && exact.compareTo(MAX_LONG) > 0) {
                BigInteger small = exact.toBigIntegerOrNull(37);
                String formatted;
                if (small != null && small.compareTo(EXACT_TOOLTIP_CAP) <= 0) {
                    formatted = NumberFormat.getNumberInstance().format(small);
                } else {
                    formatted = exact.formatShort();
                }
                return label.text(formatted);
            }
        }
        return original.call(label, key, amount);
    }
}
