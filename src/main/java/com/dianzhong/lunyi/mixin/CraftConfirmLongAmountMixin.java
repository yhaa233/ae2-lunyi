package com.dianzhong.lunyi.mixin;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.dianzhong.lunyi.compat.ae2.FastCraftJob;
import com.dianzhong.lunyi.compat.ae2.LongCraftAmountHelper;
import com.dianzhong.lunyi.compat.ae2.LongCraftConfirmMenu;
import com.dianzhong.lunyi.compat.ae2.LunyiAe2PlannerBridge;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.Future;

/**
 * 绕过 {@link CraftConfirmMenu#planJob} 的 {@code int}（21 亿）参数上限：
 * 保留完整的 {@code long} 数量，并在调用 {@link ICraftingService#beginCraftingCalculation}
 * 时直接传入真实 {@code long} 值。
 */
@Mixin(value = CraftConfirmMenu.class, priority = 2000, remap = false)
public abstract class CraftConfirmLongAmountMixin extends AEBaseMenu implements LongCraftConfirmMenu {

    @Shadow
    private AEKey whatToCraft;

    @Shadow
    private Future<ICraftingPlan> job;

    @Unique
    @GuiSync(31241)
    private boolean ae2lunyi$lunyiPlanner;

    @Shadow
    private ICraftingCPU selectedCpu;

    @Unique
    @GuiSync(31242)
    private boolean ae2lunyi$unlimitedCpu;

    @Inject(method = "onCPUSelectionChanged", at = @At("TAIL"))
    private void ae2lunyi$syncCpuType(CallbackInfo ci) {
        this.ae2lunyi$unlimitedCpu = this.selectedCpu instanceof FastCraftJob;
    }

    @Override
    public boolean ae2lunyi$hasUnlimitedCpu() {
        return this.ae2lunyi$unlimitedCpu;
    }

    @Shadow
    public abstract boolean planJob(AEKey what, int amount, CalculationStrategy strategy);

    @Shadow
    public abstract void clearError();

    @Shadow
    public abstract void goBack();

    @Unique
    private long ae2lunyi$longAmount = -1L;

    @Unique
    private boolean ae2lunyi$inLongPlan;

    protected CraftConfirmLongAmountMixin(MenuType<?> menuType, int id, Inventory playerInventory, Object host) {
        super(menuType, id, playerInventory, host);
    }

    @Override
    public boolean ae2lunyi$planLongJob(AEKey what, long amount, CalculationStrategy strategy) {
        this.ae2lunyi$longAmount = amount;
        this.ae2lunyi$inLongPlan = true;
        try {
            return this.planJob(what, (int) Math.min(Math.max(1L, amount), Integer.MAX_VALUE), strategy);
        } finally {
            this.ae2lunyi$inLongPlan = false;
        }
    }

    @Override
    public long ae2lunyi$getLongAmount() {
        return this.ae2lunyi$longAmount;
    }

    @Override
    public boolean ae2lunyi$usesLunyiPlanner() {
        return this.ae2lunyi$lunyiPlanner;
    }

    // AE2 syncs fields before consuming the job, then clears it while the preview stays open.
    @Inject(method = "broadcastChanges", at = @At("HEAD"))
    private void ae2lunyi$syncPlanner(CallbackInfo ci) {
        if (!this.isClientSide() && this.job != null) {
            this.ae2lunyi$lunyiPlanner = LunyiAe2PlannerBridge.isLunyiJob(this.job);
        }
    }

    @Inject(method = "planJob", at = @At("HEAD"), require = 0, expect = 0)
    private void ae2lunyi$clearLongAmountOnIntPlan(
            AEKey what,
            int amount,
            CalculationStrategy strategy,
            CallbackInfoReturnable<Boolean> cir) {
        if (!this.ae2lunyi$inLongPlan) {
            this.ae2lunyi$longAmount = -1L;
        }
    }

    @WrapOperation(
            method = "planJob",
            at = @At(
                    value = "INVOKE",
                    target = "Lappeng/api/networking/crafting/ICraftingService;beginCraftingCalculation("
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lappeng/api/networking/crafting/ICraftingSimulationRequester;"
                            + "Lappeng/api/stacks/AEKey;"
                            + "J"
                            + "Lappeng/api/networking/crafting/CalculationStrategy;)"
                            + "Ljava/util/concurrent/Future;"
            ),
            require = 0
    )
    private Future<ICraftingPlan> ae2lunyi$useLongAmount(
            ICraftingService service,
            Level level,
            ICraftingSimulationRequester simRequester,
            AEKey what,
            long amount,
            CalculationStrategy strategy,
            Operation<Future<ICraftingPlan>> original) {
        long effective = this.ae2lunyi$longAmount > 0L ? this.ae2lunyi$longAmount : amount;
        return original.call(service, level, simRequester, what, effective, strategy);
    }

    @Inject(method = "replan", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void ae2lunyi$replanLong(CallbackInfo ci) {
        if (!this.isClientSide() && this.whatToCraft != null && this.ae2lunyi$longAmount > Integer.MAX_VALUE) {
            this.clearError();
            if (!this.ae2lunyi$planLongJob(this.whatToCraft, this.ae2lunyi$longAmount, CalculationStrategy.CRAFT_LESS)) {
                this.goBack();
            }
            ci.cancel();
        }
    }

    @Inject(method = "goBack", at = @At("TAIL"), require = 0, expect = 0)
    private void ae2lunyi$restoreLongAmountOnBack(CallbackInfo ci) {
        if (!this.isClientSide()
                && this.ae2lunyi$longAmount > Integer.MAX_VALUE
                && this.getPlayer() instanceof ServerPlayer sp) {
            LongCraftAmountHelper.restoreAe2ltInitialAmount(sp.containerMenu, this.ae2lunyi$longAmount);
        }
    }
}
