package com.dianzhong.lunyi.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.menu.implementations.PatternAccessTermMenu;
import com.dianzhong.lunyi.compat.ae2.PatternListInventory;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PatternAccessTermMenu.class)
public abstract class PatternAccessMenuMixin {
    @Shadow @Final private Map<PatternContainer, ?> diList;
    @Shadow @Final private Long2ObjectOpenHashMap<?> byId;
    @Shadow protected abstract IGrid getGrid();
    @Shadow protected abstract void sendFullUpdate(IGrid grid);
    @Shadow protected abstract boolean isVisible(PatternContainer container);
    @Unique private final Map<PatternListInventory, Integer> ae2lunyi$sizes = new IdentityHashMap<>();

    @Inject(method = "sendFullUpdate", at = @At("RETURN"))
    private void ae2lunyi$rememberSizes(IGrid grid, CallbackInfo ci) {
        ae2lunyi$sizes.clear();
        for (PatternContainer container : diList.keySet()) {
            if (container.getTerminalPatternInventory() instanceof PatternListInventory inv) {
                ae2lunyi$sizes.put(inv, inv.size());
            }
        }
    }

    @Inject(method = "sendIncrementalUpdate", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$resizeTrackers(CallbackInfo ci) {
        for (var entry : ae2lunyi$sizes.entrySet()) {
            if (entry.getKey().size() != entry.getValue()) {
                sendFullUpdate(getGrid());
                ci.cancel();
                return;
            }
        }
    }

    /**
     * 原版 AE2 在 Shift+点击合成样板时只会匹配图标为分子装配室的容器；
     * 若原版未搬走该合成样板（例如玩家筛选了星渊仪样板仓或网络里没有分子装配室），
     * 则允许在唯一匹配的 {@link PatternListInventory} 分组中直接上传。
     */
    @Inject(method = "quickMovePattern", at = @At("TAIL"))
    private void ae2lunyi$quickMoveCraftingToPatternList(ServerPlayer player, int clickedSlot,
                                                         List<Long> allowedPatternContainers, CallbackInfo ci) {
        var menu = (PatternAccessTermMenu) (Object) this;
        if (clickedSlot < 0 || clickedSlot >= menu.slots.size()) {
            return;
        }
        Slot slot = menu.getSlot(clickedSlot);
        if (!menu.isPlayerSideSlot(slot)) {
            return;
        }
        ItemStack stack = slot.getItem();
        if (stack.getCount() != 1) {
            return;
        }
        IPatternDetails pattern = PatternDetailsHelper.decodePattern(stack, player.level());
        if (!(pattern instanceof IMolecularAssemblerSupportedPattern)) {
            return;
        }

        List<PatternAccessTrackerAccess> targets = new ArrayList<>();
        PatternContainerGroup onlyGroup = null;
        for (Long id : allowedPatternContainers) {
            if (!(byId.get(id.longValue()) instanceof PatternAccessTrackerAccess tracker)) {
                continue;
            }
            if (!isVisible(tracker.ae2lunyi$container())) {
                continue;
            }
            if (!(tracker.ae2lunyi$server() instanceof PatternListInventory)) {
                continue;
            }
            PatternContainerGroup group = tracker.ae2lunyi$group();
            if (onlyGroup == null) {
                onlyGroup = group;
            } else if (!onlyGroup.equals(group)) {
                return;
            }
            targets.add(tracker);
        }

        for (PatternAccessTrackerAccess tracker : targets) {
            InternalInventory inv = tracker.ae2lunyi$server();
            for (int i = 0; i < inv.size(); i++) {
                if (inv.insertItem(i, stack, false).isEmpty()) {
                    slot.set(ItemStack.EMPTY);
                    return;
                }
            }
        }
    }
}
