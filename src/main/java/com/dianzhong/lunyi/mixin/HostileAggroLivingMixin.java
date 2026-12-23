package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.PlayerProtection;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家物品栏或快捷栏中存在「世界权柄」时，所有敌对生物在索敌阶段即判定不可攻击该玩家
 * （覆盖 NearestAttackableTargetGoal、HurtByTargetGoal、TargetingConditions 与各类 Brain 传感器）。
 */
@Mixin(LivingEntity.class)
public abstract class HostileAggroLivingMixin {
    @Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$preventHostileAggro(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (PlayerProtection.shouldPreventHostileAggro(self, target)) {
            cir.setReturnValue(false);
        }
    }
}
