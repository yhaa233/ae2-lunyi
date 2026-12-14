package com.dianzhong.lunyi.mixin;

import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.inventories.InternalInventory;
import appeng.helpers.patternprovider.PatternContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.menu.implementations.PatternAccessTermMenu$ContainerTracker")
public interface PatternAccessTrackerAccess {
    @Accessor("container") PatternContainer ae2lunyi$container();
    @Accessor("group") PatternContainerGroup ae2lunyi$group();
    @Accessor("server") InternalInventory ae2lunyi$server();
}
