package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.PlayerProtection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.warden.Warden;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 监守者通过独立的 {@code canTargetEntity} 累积愤怒值；持有世界权柄时直接豁免。
 */
@Mixin(Warden.class)
public abstract class HostileAggroWardenMixin {
    @Inject(method = "canTargetEntity", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$ignoreScepterCarrier(@Nullable Entity entity, CallbackInfoReturnable<Boolean> cir) {
        Warden self = (Warden) (Object) this;
        if (PlayerProtection.shouldPreventHostileAggro(self, entity)) {
            cir.setReturnValue(false);
        }
    }
}
