package com.dianzhong.lunyi.mixin;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.crafting.CraftConfirmScreen;
import appeng.core.localization.GuiText;
import com.dianzhong.lunyi.compat.ae2.LongCraftConfirmMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** AE2, AE2TS and AE2LT all set the same translated status on the confirmation screen. */
@Mixin(value = AEBaseScreen.class, remap = false)
public abstract class CraftCpuStatusMixin {
    @ModifyArg(method = "setTextContent", at = @At(value = "INVOKE",
            target = "Lappeng/client/gui/TextOverride;setContent(Lnet/minecraft/network/chat/Component;)V"))
    private Component ae2lunyi$showUnlimitedCpu(Component text) {
        if ((Object) this instanceof CraftConfirmScreen screen && text != null
                && text.getContents() instanceof TranslatableContents status
                && GuiText.ConfirmCraftCpuStatus.getTranslationKey().equals(status.getKey())
                && screen.getMenu() instanceof LongCraftConfirmMenu menu && menu.ae2lunyi$hasUnlimitedCpu()) {
            return Component.translatable("gui.ae2_lunyi.cpu.unlimited");
        }
        return text;
    }
}
