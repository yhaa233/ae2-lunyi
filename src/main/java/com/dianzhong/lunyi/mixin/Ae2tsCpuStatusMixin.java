package com.dianzhong.lunyi.mixin;

import appeng.client.gui.me.crafting.CraftConfirmScreen;
import com.dianzhong.lunyi.compat.ae2.LongCraftConfirmMenu;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** The chronology layout hides AE2's cpu_status and has a 46 px label beside its CPU selector. */
@Pseudo
@Mixin(targets = "org.ae2ts.ae2ts.crafting.amount.ChronologyView", remap = false)
public abstract class Ae2tsCpuStatusMixin {
    @WrapOperation(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lorg/ae2ts/ae2ts/crafting/amount/TimePlanningSkin;label("
                    + "Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/network/chat/Component;IIIFI)V"))
    private void ae2lunyi$cpuLabel(GuiGraphics graphics, Component text, int x, int y, int color,
            float scale, int width, Operation<Void> original, @Local(argsOnly = true) CraftConfirmScreen screen) {
        if (text.getContents() instanceof TranslatableContents label
                && "gui.ae2ts.chronology.cpu".equals(label.getKey())
                && screen.getMenu() instanceof LongCraftConfirmMenu menu && menu.ae2lunyi$hasUnlimitedCpu()) {
            original.call(graphics, Component.translatable("gui.ae2_lunyi.cpu.storage"), x, y - 5, color, scale, width);
            original.call(graphics, Component.translatable("gui.ae2_lunyi.cpu.parallel"), x, y + 5, color, scale, width);
        } else {
            original.call(graphics, text, x, y, color, scale, width);
        }
    }
}
