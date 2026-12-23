package com.dianzhong.lunyi.mixin;

import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.storage.AEKeyFilter;
import com.dianzhong.lunyi.compat.ae2.AeKeyComponentIdentity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 兼容修复 ExtendedAE Plus 的 {@code CraftableKeyResolver}：
 * 禁止将带身份组件（如不同奇点、药水、附魔书）的 JEI 下单请求模糊替换成另一种不同组件的样板。
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.util.crafting.CraftableKeyResolver", remap = false)
public abstract class EaepCraftableKeyResolverMixin {

    @WrapOperation(
            method = "resolve",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/api/networking/crafting/ICraftingService;getFuzzyCraftable(Lappeng/api/stacks/AEKey;Lappeng/api/storage/AEKeyFilter;)Lappeng/api/stacks/AEKey;"
            ),
            require = 0
    )
    private static AEKey ae2lunyi$guardComponentFuzzyCraftable(
            ICraftingService service,
            AEKey key,
            AEKeyFilter filter,
            Operation<AEKey> original
    ) {
        if (AeKeyComponentIdentity.hasIdentityComponents(key)) {
            return null;
        }
        AEKeyFilter safeFilter = candidate -> !AeKeyComponentIdentity.hasIdentityComponents(candidate)
                && (filter == null || filter.matches(candidate));
        return original.call(service, key, safeFilter);
    }
}
