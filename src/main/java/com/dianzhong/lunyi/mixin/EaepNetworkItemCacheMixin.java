package com.dianzhong.lunyi.mixin;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.AeKeyComponentIdentity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

/**
 * 兼容修复 ExtendedAE Plus 的 JEI 网络库存/样板叠加层（{@code NetworkItemCache}）：
 * <p>
 * 原实现在精确匹配未命中后会按 {@code AEKey.getPrimaryKey()}（仅 Item ID，无视所有 DataComponents）回退，
 * 导致编码任意一种奇点样板后，JEI 中所有共享 {@code avaritia:singularity} / {@code extendedcrafting:singularity}
 * 注册名的奇点全部错误显示 {@code +}（已有样板）甚至错误库存数量。
 */
@Pseudo
@Mixin(targets = "com.extendedae_plus.client.jei.NetworkItemCache", remap = false)
public abstract class EaepNetworkItemCacheMixin {

    @SuppressWarnings("unchecked")
    @WrapOperation(
            method = "find",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;",
                    ordinal = 1
            ),
            require = 0
    )
    private Object ae2lunyi$preventCrossComponentFallback(
            Map<Object, Object> map,
            Object primaryKey,
            Operation<Object> original,
            @Local(argsOnly = true) AEKey queryKey
    ) {
        if (AeKeyComponentIdentity.hasIdentityComponents(queryKey)) {
            return null;
        }
        Object rawGroup = original.call(map, primaryKey);
        if (rawGroup instanceof Map<?, ?> group) {
            return AeKeyComponentIdentity.filterFuzzyFallbackGroup(queryKey, (Map<AEKey, Object>) group);
        }
        return rawGroup;
    }
}
