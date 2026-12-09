package com.dianzhong.lunyi.mixin;

import appeng.blockentity.crafting.CraftingBlockEntity;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CraftingCPUCluster.class)
public class WheelchairClusterMixin implements com.dianzhong.lunyi.compat.ae2.SplitCraftingJobs.Cluster {
    @Shadow private long storage;
    @Shadow private int accelerator;
    @Shadow private appeng.me.helpers.MachineSource machineSrc;
    @Shadow private net.minecraft.network.chat.Component myName;
    @Unique private boolean ae2lunyi$job;
    @Unique private boolean ae2lunyi$containsCore;

    @Override public void ae2lunyi$bind(WheelchairCpuBlockEntity core, long bytes, net.minecraft.network.chat.Component name) {
        machineSrc = new appeng.me.helpers.MachineSource(core);
        storage = bytes;
        accelerator = Config.getWheelchairCpuThreadsInt();
        myName = name;
        ae2lunyi$job = true;
    }

    @Override public boolean ae2lunyi$isJob() { return ae2lunyi$job; }

    @Inject(method = "canBeAutoSelectedFor", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$excludeJob(appeng.api.networking.security.IActionSource source,
            CallbackInfoReturnable<Boolean> cir) {
        if (ae2lunyi$job) cir.setReturnValue(false);
    }

    @Inject(method = "addBlockEntity", at = @At("RETURN"))
    private void ae2lunyi$capStorage(CraftingBlockEntity block, CallbackInfo ci) {
        if (block instanceof WheelchairCpuBlockEntity) ae2lunyi$containsCore = true;
        // A wheelchair core alone already supplies the maximum representable capacity.
        if (ae2lunyi$containsCore) storage = Long.MAX_VALUE;
    }

    @Inject(method = "getCoProcessors", at = @At("RETURN"), cancellable = true)
    private void ae2lunyi$applyConfiguredThreads(CallbackInfoReturnable<Integer> cir) {
        if (ae2lunyi$job) {
            cir.setReturnValue(Config.getWheelchairCpuThreadsInt());
        } else if (ae2lunyi$containsCore) {
            cir.setReturnValue(Math.max(cir.getReturnValue(), Config.getWheelchairCpuThreadsInt()));
        }
    }
}
