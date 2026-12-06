package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.PlayerProtection;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.brandon3055.draconicevolution.entity.guardian.control.LaserBeamPhase", remap = false)
public abstract class GuardianLaserMixin {
    @Shadow private Player attackTarget;

    @Inject(method = "selectTarget", at = @At("HEAD"))
    private void ae2lunyi$releaseSeatedTarget(CallbackInfoReturnable<Boolean> ci) {
        if (attackTarget != null && PlayerProtection.isProtected(attackTarget)) {
            attackTarget = null;
        }
    }

    @ModifyExpressionValue(method = "selectTarget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;players()Ljava/util/List;"))
    private List<? extends Player> ae2lunyi$excludeRiders(List<? extends Player> candidates) {
        return candidates.stream().filter(player -> !PlayerProtection.isProtected(player)).toList();
    }
}
