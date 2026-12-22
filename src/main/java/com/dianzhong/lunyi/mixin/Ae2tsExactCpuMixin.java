package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import com.dianzhong.lunyi.compat.ae2.Ae2tsExactOrders;
import com.dianzhong.lunyi.compat.ae2.FastCraftJob;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

/** AE2TS sends exact orders straight here, bypassing CraftingService.submitJob. */
@Pseudo
@Mixin(targets = "org.ae2ts.ae2ts.crafting.amount.ExactCpuJob", remap = false)
public abstract class Ae2tsExactCpuMixin {
    @WrapMethod(method = "submit(Lappeng/api/networking/crafting/ICraftingCPU;Lappeng/api/networking/IGrid;"
            + "Lorg/ae2ts/ae2ts/crafting/amount/ExactCraftingPlan;Lappeng/api/networking/security/IActionSource;"
            + "Lappeng/api/networking/crafting/ICraftingRequester;)Lappeng/api/networking/crafting/ICraftingSubmitResult;",
            require = 0)
    private static ICraftingSubmitResult ae2lunyi$submitExact(ICraftingCPU cpu, IGrid grid, @Coerce Object plan,
            IActionSource source, ICraftingRequester requester, Operation<ICraftingSubmitResult> original) {
        if (!(cpu instanceof FastCraftJob)) {
            return original.call(cpu, grid, plan, source, requester);
        }
        return Ae2tsExactOrders.submit(cpu, grid, plan, source, requester,
                child -> original.call(child, grid, plan, source, requester));
    }
}
