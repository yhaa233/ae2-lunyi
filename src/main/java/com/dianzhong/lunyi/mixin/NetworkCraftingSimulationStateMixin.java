package com.dianzhong.lunyi.mixin;

import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.NetworkCraftingSimulationState;
import com.dianzhong.lunyi.compat.ae2.MeInfiniteCellBridge;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 适配 AE2 原生合成模拟快照：
 * ExtendedAE ME无限元件、AE2 创造元件、AE2LT 无限元件等在 {@code getAvailableStacks()} 中仅上报
 * {@code Integer.MAX_VALUE}（约 21.4 亿），但实际 {@code extract} 支持任意 {@code long} 提取量。
 * 在服务端主线程构建模拟库存时将其展开至真实可提取上限（{@code Long.MAX_VALUE}），避免超过 21 亿的
 * 下单在原版 AE2 模拟阶段误报缺料。
 */
@Mixin(value = NetworkCraftingSimulationState.class, remap = false)
public abstract class NetworkCraftingSimulationStateMixin {

    @Shadow
    @Final
    private KeyCounter list;

    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void ae2lunyi$expandInfiniteCells(IStorageService storage, IActionSource src, CallbackInfo ci) {
        if (storage != null && this.list != null) {
            MeInfiniteCellBridge.expandInfiniteEntries(storage.getInventory(), src, this.list);
        }
    }
}
