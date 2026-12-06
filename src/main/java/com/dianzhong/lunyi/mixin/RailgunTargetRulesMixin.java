package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.PlayerProtection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.moakiee.ae2lt.logic.railgun.RailgunTargetRules", remap = false)
public abstract class RailgunTargetRulesMixin {
    @Inject(method = "canAffect", at = @At("HEAD"), cancellable = true)
    private static void ae2lunyi$excludeWheelchair(Entity shooter, Entity target, boolean allowPlayers,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (PlayerProtection.isWheelchairOrRider(target)) {
            cir.setReturnValue(false);
        }
    }
}
