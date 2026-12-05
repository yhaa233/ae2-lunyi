package com.dianzhong.lunyi.mixin;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.core.network.clientbound.CraftingStatusPacket;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusEntry;
import com.dianzhong.lunyi.compat.ae2.WheelchairCpu;
import java.util.List;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CraftingCPUMenu.class)
public abstract class SplitCpuMenuMixin extends AEBaseMenu {
    @Unique private WheelchairCpu ae2lunyi$selected;
    @Unique private long ae2lunyi$lastProgress;

    protected SplitCpuMenuMixin(MenuType<?> type, int id, Inventory inventory, Object host) {
        super(type, id, inventory, host);
    }

    @Inject(method = "setCPU", at = @At("HEAD"))
    private void ae2lunyi$selectJob(ICraftingCPU cpu, CallbackInfo ci) {
        if (ae2lunyi$selected != null && cpu == null && isServerSide()) {
            sendPacketToClient(new CraftingStatusPacket(containerId, CraftingStatus.EMPTY));
        }
        ae2lunyi$selected = cpu instanceof WheelchairCpu split ? split : null;
        ae2lunyi$lastProgress = -1;
    }

    @Inject(method = "broadcastChanges", at = @At("HEAD"))
    private void ae2lunyi$showDelivery(CallbackInfo ci) {
        if (ae2lunyi$selected == null || !isServerSide()) return;
        var job = ae2lunyi$selected.getJobStatus();
        if (job == null) {
            if (ae2lunyi$lastProgress >= 0) {
                sendPacketToClient(new CraftingStatusPacket(containerId, CraftingStatus.EMPTY));
                ae2lunyi$lastProgress = -1;
            }
            return;
        }
        if (job.progress() == ae2lunyi$lastProgress) return;
        ae2lunyi$lastProgress = job.progress();
        long remaining = job.totalItems() - job.progress();
        var item = new CraftingStatusEntry(1, job.crafting().what(), 0, remaining, 0);
        var status = new CraftingStatus(true, job.elapsedTimeNanos(), remaining, job.totalItems(), List.of(item), false);
        sendPacketToClient(new CraftingStatusPacket(containerId, status));
    }

    @Inject(method = "cancelCrafting", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$cancelJob(CallbackInfo ci) {
        if (ae2lunyi$selected != null && isServerSide()) {
            ae2lunyi$selected.cancelJob();
            ci.cancel();
        }
    }
}
