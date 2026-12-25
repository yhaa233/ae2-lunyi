package com.dianzhong.lunyi.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.storage.ISubMenuHost;
import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import appeng.menu.me.crafting.CraftAmountMenu;
import com.dianzhong.lunyi.compat.ae2.LunyiCraftAmountMenu;
import com.dianzhong.lunyi.compat.ae2.LunyiPlannerSessionManager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在服务端打开 {@link CraftAmountMenu} 时检测当前 ME 网络是否包含轮椅合成核心或星渊仪，
 * 并通过 {@link GuiSync} 同步给客户端，避免在普通 AE2 网络中强行弹出轮椅规划器。
 */
@Mixin(value = CraftAmountMenu.class, priority = 10000, remap = false)
public abstract class CraftAmountPlannerTakeoverMixin extends AEBaseMenu implements LunyiCraftAmountMenu {

    @Unique
    @GuiSync(31243)
    private int ae2lunyi$plannerTakeoverState = TAKEOVER_PENDING;

    @Unique
    @GuiSync(31244)
    private boolean ae2lunyi$directAutoCraft = false;

    protected CraftAmountPlannerTakeoverMixin(MenuType<?> menuType, int id, Inventory playerInventory, Object host) {
        super(menuType, id, playerInventory, host);
    }

    @Inject(method = "<init>", at = @At("TAIL"), require = 0, expect = 0)
    private void ae2lunyi$initPlannerTakeoverState(int id, Inventory ip, ISubMenuHost host, CallbackInfo ci) {
        if (this.isServerSide()) {
            this.ae2lunyi$directAutoCraft = LunyiPlannerSessionManager.isOpeningDirectAutoCraft();
            if (!this.ae2lunyi$directAutoCraft && ip != null && ip.player != null) {
                LunyiPlannerSessionManager.clearAutoCraftQueue(ip.player.getUUID());
            }
        }
        ae2lunyi$refreshPlannerTakeoverState();
    }

    @Inject(method = "setWhatToCraft", at = @At("HEAD"), require = 0, expect = 0)
    private void ae2lunyi$refreshPlannerTakeoverStateOnTarget(AEKey whatToCraft, int initialAmount, CallbackInfo ci) {
        ae2lunyi$refreshPlannerTakeoverState();
    }

    @Unique
    private void ae2lunyi$refreshPlannerTakeoverState() {
        if (this.isServerSide()) {
            this.ae2lunyi$plannerTakeoverState = LunyiPlannerSessionManager.hasPlannerTakeoverHost(this)
                    ? TAKEOVER_ALLOWED
                    : TAKEOVER_DENIED;
        }
    }

    @Override
    public int ae2lunyi$plannerTakeoverState() {
        return this.ae2lunyi$plannerTakeoverState;
    }

    @Override
    public boolean ae2lunyi$isDirectAutoCraft() {
        return this.ae2lunyi$directAutoCraft;
    }

    @Override
    public void ae2lunyi$setDirectAutoCraft(boolean direct) {
        this.ae2lunyi$directAutoCraft = direct;
    }
}
