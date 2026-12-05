package com.dianzhong.lunyi.mixin;

import appeng.api.networking.IGrid;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.menu.implementations.PatternAccessTermMenu;
import com.dianzhong.lunyi.compat.ae2.PatternListInventory;
import java.util.IdentityHashMap;
import java.util.Map;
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
    @Shadow protected abstract IGrid getGrid();
    @Shadow protected abstract void sendFullUpdate(IGrid grid);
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
}
