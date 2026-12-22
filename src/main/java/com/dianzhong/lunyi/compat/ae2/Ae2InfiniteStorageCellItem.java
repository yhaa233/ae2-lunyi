package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.FuzzyMode;
import appeng.api.ids.AEComponents;
import appeng.api.storage.cells.ICellWorkbenchItem;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.UpgradeInventories;
import appeng.items.contents.CellConfig;
import appeng.util.ConfigInventory;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import net.minecraft.world.item.ItemStack;

/**
 * AE2 存在时使用的银河之心物品实现：支持元件工作台分区过滤、模糊卡与反相卡。
 * 当未安装 AE2 时，{@link Ae2Compat#createInfiniteStorageCellItem()} 会回退为无 AE2 依赖的父类。
 */
public final class Ae2InfiniteStorageCellItem extends InfiniteStorageCellItem implements ICellWorkbenchItem {
    @Override
    public IUpgradeInventory getUpgrades(ItemStack stack) {
        return UpgradeInventories.forItem(stack, 2);
    }

    @Override
    public ConfigInventory getConfigInventory(ItemStack stack) {
        return CellConfig.create(stack);
    }

    @Override
    public FuzzyMode getFuzzyMode(ItemStack stack) {
        return stack.getOrDefault(AEComponents.STORAGE_CELL_FUZZY_MODE, FuzzyMode.IGNORE_ALL);
    }

    @Override
    public void setFuzzyMode(ItemStack stack, FuzzyMode mode) {
        stack.set(AEComponents.STORAGE_CELL_FUZZY_MODE, mode);
    }
}
