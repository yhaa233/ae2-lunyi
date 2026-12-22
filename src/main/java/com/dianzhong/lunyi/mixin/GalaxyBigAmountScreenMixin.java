package com.dianzhong.lunyi.mixin;

import java.math.BigInteger;
import java.text.NumberFormat;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.core.localization.ButtonToolTips;
import appeng.core.localization.Tooltips;
import appeng.menu.me.common.MEStorageMenu;
import com.dianzhong.lunyi.compat.ae2.GalaxyBigAmountClientCache;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 在未安装引力科技（{@code ae2_gvt}）时，让 AE2 终端槽位与 Tooltip 精准显示银河之心超过
 * {@code Long.MAX_VALUE} 的真实大数，而不是固定饱和在 {@code 9.2E}。
 */
@Mixin(value = MEStorageScreen.class, remap = false)
public abstract class GalaxyBigAmountScreenMixin {
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigInteger EXACT_TOOLTIP_CAP = BigInteger.TEN.pow(36);

    @Redirect(
            method = "renderSlot",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/api/stacks/AEKey;formatAmount(JLappeng/api/stacks/AmountFormat;)Ljava/lang/String;"
            ),
            require = 0
    )
    private String ae2lunyi$formatBigSlotAmount(AEKey key, long amount, AmountFormat format) {
        if (amount == Long.MAX_VALUE) {
            int containerId = ((AEBaseScreen<?>) (Object) this).getMenu().containerId;
            BigInteger exact = GalaxyBigAmountClientCache.get(containerId, key);
            if (exact != null && exact.compareTo(MAX_LONG) > 0) {
                return InfiniteStorageCellItem.formatStored(exact);
            }
        }
        return key.formatAmount(amount, format);
    }

    @Redirect(
            method = "renderGridInventoryEntryTooltip",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/core/localization/Tooltips;getAmountTooltip(Lappeng/core/localization/ButtonToolTips;Lappeng/api/stacks/AEKey;J)Lnet/minecraft/network/chat/Component;"
            ),
            require = 0
    )
    private Component ae2lunyi$formatBigTooltipAmount(ButtonToolTips label, AEKey key, long amount) {
        if (amount == Long.MAX_VALUE) {
            int containerId = ((AEBaseScreen<?>) (Object) this).getMenu().containerId;
            BigInteger exact = GalaxyBigAmountClientCache.get(containerId, key);
            if (exact != null && exact.compareTo(MAX_LONG) > 0) {
                String formatted = exact.compareTo(EXACT_TOOLTIP_CAP) <= 0
                        ? NumberFormat.getNumberInstance().format(exact)
                        : InfiniteStorageCellItem.formatStored(exact) + " (" + exact.toString().length() + " digits)";
                return label.text(formatted);
            }
        }
        return Tooltips.getAmountTooltip(label, key, amount);
    }
}
