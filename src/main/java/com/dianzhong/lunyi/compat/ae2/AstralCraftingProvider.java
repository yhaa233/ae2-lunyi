package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.KeyCounter;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪多方块样板提供者。
 * <p>
 * 只有当星渊仪成型、且当前全息矩阵核心担任该星渊仪的主广播核心时才向 AE2 暴露样板列表，
 * 避免 8 个核心重复登记同一批样板；推送执行不限速，所有产物直返 AE2。
 */
public final class AstralCraftingProvider implements ICraftingProvider, IActionHost {
    private final HolographicCoreAeNode host;

    AstralCraftingProvider(HolographicCoreAeNode host) {
        this.host = host;
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        if (!this.host.isIntegrated()) {
            return List.of();
        }
        AstralProjectorBlock.Projector projector = this.host.owner().findProjector();
        if (projector == null || !projector.isPrimaryCore(this.host.owner().getBlockPos())) {
            return List.of();
        }
        return CoreCraftingProvider.decode(projector.getPatterns(), this.host.owner().getLevel());
    }

    @Override
    public int getPatternPriority() {
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
        if (!this.host.isIntegrated()) {
            return false;
        }
        return CoreCraftingProvider.push(getActionableNode(), this.host.owner().getLevel(), details, inputs);
    }

    @Override
    public boolean isBusy() {
        return false;
    }

    @Nullable
    @Override
    public IGridNode getActionableNode() {
        return this.host.getActionableNode();
    }
}
