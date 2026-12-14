package com.dianzhong.lunyi.mixin;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.crafting.CraftAmountScreen;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.menu.me.crafting.CraftAmountMenu;
import com.dianzhong.lunyi.network.ConfirmLongCraftPayload;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 未安装 ae2lt 时的纯 AE2 兜底：将 {@link CraftAmountScreen} 的输入上限从 {@code Integer.MAX_VALUE}
 * 提升到 {@link Long#MAX_VALUE}，超过 21 亿时通过 {@link ConfirmLongCraftPayload} 发送到服务端。
 */
@Mixin(value = CraftAmountScreen.class, remap = false)
public abstract class CraftAmountLongScreenMixin extends AEBaseScreen<CraftAmountMenu> {

    @Shadow
    @Final
    private Button next;

    @Shadow
    @Final
    private NumberEntryWidget amountToCraft;

    protected CraftAmountLongScreenMixin(CraftAmountMenu menu, Inventory playerInventory, Component title, ScreenStyle style) {
        super(menu, playerInventory, title, style);
    }

    @Inject(method = "<init>", at = @At("TAIL"), require = 0, expect = 0)
    private void ae2lunyi$unlockLongMaxValue(
            CraftAmountMenu menu,
            Inventory playerInventory,
            Component title,
            ScreenStyle style,
            CallbackInfo ci) {
        this.amountToCraft.setMaxValue(Long.MAX_VALUE);
    }

    @Inject(method = "updateBeforeRender", at = @At("TAIL"), require = 0, expect = 0)
    private void ae2lunyi$enableNextForLongValues(CallbackInfo ci) {
        this.next.active = this.amountToCraft.getLongValue().orElse(0L) > 0L;
    }

    @Inject(method = "confirm", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void ae2lunyi$confirmLongValue(CallbackInfo ci) {
        long amount = this.amountToCraft.getLongValue().orElse(0L);
        if (amount > Integer.MAX_VALUE) {
            PacketDistributor.sendToServer(new ConfirmLongCraftPayload(
                    this.menu.containerId,
                    amount,
                    this.amountToCraft.startsWithEquals(),
                    hasShiftDown()
            ));
            ci.cancel();
        }
    }
}
