package com.dianzhong.lunyi.mixin;

import appeng.api.crafting.PatternDetailsHelper;
import com.dianzhong.lunyi.compat.ae2.PatternSearchText;
import appeng.client.gui.me.patternaccess.PatternAccessTermScreen;
import java.util.Map;
import java.util.Set;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PatternAccessTermScreen.class)
public abstract class PatternSearchMixin {
    @Shadow @Final private Map<String, Set<Object>> cachedSearches;
    @Shadow private void refreshList() { throw new AssertionError(); }

    @Shadow @Final private appeng.client.gui.widgets.AETextField searchField;
    @Shadow private boolean itemStackMatchesSearchTerm(ItemStack stack, String term) { throw new AssertionError(); }

    @Inject(method = "drawFG", at = @At("TAIL"))
    private void ae2lunyi$highlightSlots(net.minecraft.client.gui.GuiGraphics graphics, int x, int y,
                                         int mouseX, int mouseY, CallbackInfo ci) {
        String term = searchField.getValue().trim().toLowerCase(java.util.Locale.ROOT);
        if (term.isEmpty()) return;
        var screen = (PatternAccessTermScreen<?>) (Object) this;
        for (var slot : screen.getMenu().slots) {
            if (slot instanceof appeng.client.gui.me.patternaccess.PatternSlot
                    && itemStackMatchesSearchTerm(slot.getItem(), term)) {
                graphics.renderOutline(slot.x - 1, slot.y - 1, 18, 18, 0xffffcc39);
            }
        }
    }

    @Inject(method = "postIncrementalUpdate", at = @At("TAIL"))
    private void ae2lunyi$refreshSearch(long id, Int2ObjectMap<ItemStack> changes, CallbackInfo ci) {
        if (!changes.isEmpty()) {
            cachedSearches.clear();
            refreshList();
        }
    }

    @Inject(method = "getPatternSearchText", at = @At("RETURN"), cancellable = true)
    private void ae2lunyi$searchMaterials(ItemStack stack, CallbackInfoReturnable<String> cir) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var pattern = PatternDetailsHelper.decodePattern(stack, level);
        if (pattern == null) return;
        cir.setReturnValue(PatternSearchText.withMaterials(cir.getReturnValue(), pattern));
    }
}
