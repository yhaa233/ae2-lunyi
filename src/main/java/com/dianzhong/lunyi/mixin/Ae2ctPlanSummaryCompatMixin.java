package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.menu.me.crafting.CraftingPlanSummary;
import com.dianzhong.lunyi.compat.ae2.Ae2ctPlanSummaryCompat;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 兜底修复 ae2ct 在序列化 {@link CraftingPlanSummary} 时因 {@code jobs == null} 触发空指针踢人的问题
 * （典型触发条件：安装 ae2lt 时下单超过 {@code Integer.MAX_VALUE} 走 {@code BigCraftingPlan} 路径）。
 * <p>
 * 使用 {@code priority = 2000} 确保在 ae2lt（默认 1000 的 HEAD 提前返回）与 ae2ct（默认 1000 的 TAIL）之后执行。
 */
@Mixin(value = CraftingPlanSummary.class, priority = 2000, remap = false)
public abstract class Ae2ctPlanSummaryCompatMixin {

    @Inject(method = "fromJob", at = @At("RETURN"), require = 0, expect = 0)
    private static void ae2lunyi$ensureAe2ctJobsOnFromJob(
            IGrid grid,
            IActionSource actionSource,
            ICraftingPlan job,
            CallbackInfoReturnable<CraftingPlanSummary> cir) {
        CraftingPlanSummary summary = cir.getReturnValue();
        if (summary != null) {
            Ae2ctPlanSummaryCompat.ensureJobsPopulated(summary, job);
        }
    }

    @Inject(method = "write", at = @At("HEAD"), require = 0, expect = 0)
    private void ae2lunyi$ensureAe2ctJobsBeforeWrite(RegistryFriendlyByteBuf buffer, CallbackInfo ci) {
        Ae2ctPlanSummaryCompat.ensureJobsPopulated((CraftingPlanSummary) (Object) this, null);
    }
}
