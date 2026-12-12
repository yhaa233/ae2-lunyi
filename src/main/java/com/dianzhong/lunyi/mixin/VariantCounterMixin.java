package com.dianzhong.lunyi.mixin;

import appeng.api.stacks.AEKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "appeng.api.stacks.VariantCounter", remap = false)
public abstract class VariantCounterMixin {
    @Shadow
    public abstract long get(AEKey key);

    @ModifyVariable(method = "add", at = @At("HEAD"), argsOnly = true)
    private long ae2lunyi$clampPositiveSum(long amount, AEKey key) {
        // AE2 terminal snapshots merge all mounted storage, even after one cell has saturated the view.
        long previous = get(key);
        if (amount > 0 && previous > 0) {
            return Math.min(amount, Long.MAX_VALUE - previous);
        }
        return amount;
    }
}
