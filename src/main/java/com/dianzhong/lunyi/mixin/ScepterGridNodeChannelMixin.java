package com.dianzhong.lunyi.mixin;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.me.GridNode;
import com.dianzhong.lunyi.compat.ae2.ScepterAeWirelessLinks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 为「世界权柄」远程无线连接的 AE2 网格节点免除频道需求，从而完全无视 AE2 频道上限，
 * 并在节点销毁时自动清理托管记录。
 */
@Mixin(value = GridNode.class, remap = false)
public abstract class ScepterGridNodeChannelMixin {
    @Inject(method = "hasFlag", at = @At("HEAD"), cancellable = true)
    private void ae2Lunyi$bypassRequireChannel(GridFlags flag, CallbackInfoReturnable<Boolean> cir) {
        if (flag == GridFlags.REQUIRE_CHANNEL && ScepterAeWirelessLinks.isChannelFree((IGridNode) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "meetsChannelRequirements", at = @At("HEAD"), cancellable = true)
    private void ae2Lunyi$alwaysMeetChannel(CallbackInfoReturnable<Boolean> cir) {
        if (ScepterAeWirelessLinks.isChannelFree((IGridNode) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "destroy", at = @At("TAIL"))
    private void ae2Lunyi$onNodeDestroyed(CallbackInfo ci) {
        ScepterAeWirelessLinks.onNodeDestroyed((IGridNode) (Object) this);
    }
}
