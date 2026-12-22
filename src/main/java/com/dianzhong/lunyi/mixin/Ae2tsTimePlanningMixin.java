package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.Ae2tsExactOrders;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Map;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * 将 AE2TS 超大数规划入口 {@code TimePlanning#submitExact} 优先接入 Lunyi 自己的无上限规划器
 * （{@code CraftPlanner2#planHuge}）：支持虚质相O 全种类无限供应（含物品/流体/化学品）、
 * 银河之心无上限符号存量与自递归/多步循环，外部机器配方则平滑回退给 AE2TS 原规划器。
 */
@Pseudo
@Mixin(targets = "org.ae2ts.ae2ts.crafting.amount.TimePlanning", remap = false)
public abstract class Ae2tsTimePlanningMixin {
    @WrapMethod(method = "submitExact(Lappeng/api/networking/IGrid;Lappeng/api/networking/security/IActionSource;"
            + "Lnet/minecraft/world/level/Level;Lappeng/api/stacks/AEKey;"
            + "Lorg/ae2ts/ae2ts/crafting/amount/ExactCount;ZLjava/util/Map;)Ljava/util/concurrent/Future;",
            require = 0)
    private static Future<?> ae2lunyi$planExactWithLunyi(
            IGrid grid,
            IActionSource source,
            Level level,
            AEKey key,
            @Coerce Object amount,
            boolean timePlanning,
            Map<?, ?> branches,
            Operation<Future<?>> original) {
        Future<Object> fast = Ae2tsExactOrders.tryPlanWithLunyi(grid, source, level, key, amount, branches);
        return fast != null ? fast : original.call(grid, source, level, key, amount, timePlanning, branches);
    }
}
