package com.dianzhong.lunyi.compat.ae2;

import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternContainer;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪样板仓在 AE2「样板管理终端」中的单一容器宿主。
 * <p>
 * 每座已成型的星渊仪由 {@link AstralGlobeAeBridge} 维护一个无频道虚拟节点并挂载本类，
 * 使样板管理终端（包括原版 AE2 及兼容终端）只显示一份星渊仪样板仓，支持直接查看、上传与取出样板；
 * 解体、拆除或区块卸载时随桥接节点一并销毁。
 */
public final class AstralPatternContainer implements PatternContainer, IActionHost {
    private final AstralProjectorBlock.Projector projector;
    private final PatternListInventory terminalInventory;
    @Nullable
    private IManagedGridNode node;

    AstralPatternContainer(AstralProjectorBlock.Projector projector) {
        this.projector = projector;
        this.terminalInventory = new PatternListInventory(
                projector.getPatterns(), projector::patternsChanged, projector::getLevel);
    }

    AstralProjectorBlock.Projector projector() {
        return this.projector;
    }

    boolean isSameProjector(AstralProjectorBlock.Projector other) {
        return this.projector == other;
    }

    void setNode(@Nullable IManagedGridNode node) {
        this.node = node;
    }

    @Nullable
    @Override
    public IGridNode getActionableNode() {
        return this.node == null ? null : this.node.getNode();
    }

    @Nullable
    @Override
    public IGrid getGrid() {
        IGridNode raw = getActionableNode();
        return raw == null ? null : raw.getGrid();
    }

    @Override
    public boolean isVisibleInTerminal() {
        return !this.projector.isRemoved()
                && this.projector.getBlockState().hasProperty(AstralProjectorBlock.ACTIVE)
                && this.projector.getBlockState().getValue(AstralProjectorBlock.ACTIVE);
    }

    @Override
    public PatternListInventory getTerminalPatternInventory() {
        return this.terminalInventory;
    }

    @Override
    public PatternContainerGroup getTerminalGroup() {
        return new PatternContainerGroup(
                AEItemKey.of(ModBlocks.ASTRAL_PROJECTOR_ITEM.get()),
                Component.translatable("gui.ae2_lunyi.astral.pattern_vault"),
                List.of());
    }
}
