package com.dianzhong.lunyi.compat.ae2;

import com.dianzhong.lunyi.entity.WheelchairEntity;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;


import java.util.List;
import net.minecraft.world.level.Level;

/**
 * 轮椅被 AE2 当作"合成设备"的那一层。
 * <p>
 * AE2 的 {@code CraftingCpuLogic} 会先自己把材料从 CPU 库存里扣好，再把 {@code KeyCounter[]}
 * 交给 {@code pushPattern}；<b>只有返回 true，CPU 才会把产物记进 {@code waitingFor}</b>，
 * 之后从网络里提取这些产物来完成合成。
 * <p>
 * 所以这里绝对不能再去扣输入（那是重复扣），只负责把产物塞进网络并返回 true。
 */
public final class WheelchairProvider implements ICraftingProvider, IActionHost, appeng.helpers.patternprovider.PatternContainer {
    private final WheelchairEntity wheelchair;
    private final PatternListInventory terminalInventory;
    private IManagedGridNode node;

    public WheelchairProvider(WheelchairEntity wheelchair) {
        this.wheelchair = wheelchair;
        terminalInventory = new PatternListInventory(wheelchair.getPatterns(), () -> {
            if (node != null) ICraftingProvider.requestUpdate(node);
        }, wheelchair::level);
    }

    @Override public IGrid getGrid() {
        IGridNode raw = getActionableNode();
        return raw == null ? null : raw.getGrid();
    }

    @Override public PatternListInventory getTerminalPatternInventory() { return terminalInventory; }

    @Override public appeng.api.implementations.blockentities.PatternContainerGroup getTerminalGroup() {
        return new appeng.api.implementations.blockentities.PatternContainerGroup(
                AEItemKey.of(com.dianzhong.lunyi.registry.ModItems.WHEELCHAIR_SPAWN_EGG.get()),
                wheelchair.getDisplayName(), List.of());
    }

    @Override public int getPatternPriority() { return Integer.MAX_VALUE; }

    void setNode(IManagedGridNode node) {
        this.node = node;
    }

    Level level() { return wheelchair.level(); }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return CoreCraftingProvider.decode(wheelchair.getPatterns(), wheelchair.level());
    }

    /**
     * 材料已经由 CPU 扣好并传进来了，这里只把产物送进网络。
     *
     * @return true 表示接受；CPU 会把产物记进 waitingFor，然后从网络里取走它们
     */
    @Override
    public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
        return CoreCraftingProvider.push(getActionableNode(), wheelchair.level(), details, inputs);
    }

    @Override
    public boolean isBusy() {
        return false;
    }

    @Override
    public IGridNode getActionableNode() {
        return this.node == null ? null : this.node.getNode();
    }
}
