package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.PlayerProtection;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 末影人对视激怒机制绕过普通攻击目标条件；玩家物品栏或快捷栏存在世界权柄时对视也不会激怒末影人。
 */
@Mixin(EnderMan.class)
public abstract class HostileAggroEndermanMixin {
    @Inject(method = "isLookingAtMe", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$ignoreScepterStare(Player player, CallbackInfoReturnable<Boolean> cir) {
        EnderMan self = (EnderMan) (Object) this;
        if (PlayerProtection.shouldPreventHostileAggro(self, player)) {
            cir.setReturnValue(false);
        }
    }
}
