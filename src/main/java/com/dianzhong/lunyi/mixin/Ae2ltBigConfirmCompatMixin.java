package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.compat.ae2.Ae2ltBigConfirmAccess;
import com.dianzhong.lunyi.compat.ae2.LongCraftAmountHelper;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.math.BigInteger;

/**
 * 拦截 ae2lt 的 {@code ConfirmBigAmountPacket}：
 * 当下单数量在 {@code 1 ~ Long.MAX_VALUE}（约 922 亿亿）范围内时，直接走 AE2 原生 {@code long}
 * 合成规划路径（而不是强制进入仅支持天枢超算的 {@code BigCraftingPlan}），从而让轮椅合成核心、
 * 星渊仪以及所有常规/扩展 AE2 CPU 都能突破 21 亿下单限制；超过 {@link Long#MAX_VALUE} 时仍交回 ae2lt。
 */
@Pseudo
@Mixin(targets = "com.moakiee.ae2lt.network.tianshu.ConfirmBigAmountPacket", remap = false)
public abstract class Ae2ltBigConfirmCompatMixin implements Ae2ltBigConfirmAccess {

    @Shadow
    public abstract int containerId();

    @Shadow
    public abstract BigInteger amount();

    @Shadow
    public abstract boolean missing();

    @Shadow
    public abstract boolean autoStart();

    @Override
    public int ae2lunyi$containerId() {
        return this.containerId();
    }

    @Override
    public BigInteger ae2lunyi$amount() {
        return this.amount();
    }

    @Override
    public boolean ae2lunyi$missing() {
        return this.missing();
    }

    @Override
    public boolean ae2lunyi$autoStart() {
        return this.autoStart();
    }

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private static void ae2lunyi$routeLongOrdersToNativeAe2(
            @Coerce Object packet,
            IPayloadContext context,
            CallbackInfo ci) {
        if (!(packet instanceof Ae2ltBigConfirmAccess access)) {
            return;
        }
        BigInteger amount = access.ae2lunyi$amount();
        if (!LongCraftAmountHelper.canUseNativeLong(amount)) {
            return;
        }
        int containerId = access.ae2lunyi$containerId();
        long longAmount = amount.longValueExact();
        boolean missing = access.ae2lunyi$missing();
        boolean autoStart = access.ae2lunyi$autoStart();
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                LongCraftAmountHelper.handleServerConfirm(player, containerId, longAmount, missing, autoStart);
            }
        });
        ci.cancel();
    }
}
