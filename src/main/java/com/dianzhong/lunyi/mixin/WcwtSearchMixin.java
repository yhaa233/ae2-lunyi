package com.dianzhong.lunyi.mixin;

import appeng.api.stacks.AEKey;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "com.lhy.wcwt.client.WirelessComprehensiveWorkTerminalScreen", remap = false)
public abstract class WcwtSearchMixin {
    @Shadow private String resolvedPatternManagementSearchText;
    @Shadow private String currentPatternManagementSearchText() { throw new AssertionError(); }
    @Shadow private boolean patternStackMatches(ItemStack stack, String term) { throw new AssertionError(); }
    @Unique private final Map<Long, IntSet> ae2lunyi$hits = new HashMap<>();
    @Unique private IntSet ae2lunyi$rowHits;

    @Inject(method = "rebuildPatternManagementRows", at = @At("HEAD"))
    private void ae2lunyi$resetHits(CallbackInfo ci) {
        ae2lunyi$hits.clear();
        ae2lunyi$rowHits = null;
    }

    // wcwt 1.3.8-1.3.9 calls AEKey#getDisplayName directly in patternStackMatches,
    // while wcwt 1.3.12+ caches decoded text inside decodePatternSearchText.
    @Redirect(
            method = { "decodePatternSearchText", "patternStackMatches" },
            at = @At(value = "INVOKE",
                    target = "Lappeng/api/stacks/AEKey;getDisplayName()Lnet/minecraft/network/chat/Component;"),
            require = 1)
    private static Component ae2lunyi$searchNameAndId(AEKey key) {
        return key.getDisplayName().copy().append("\n" + key.getId());
    }

    // The native row builder passes the original provider slot number to every click packet.
    // Filter that list before pagination so sparse results still act on their original slots.
    // Match by descriptor rather than synthetic lambda number ($50 in 1.3.8, $62 in 1.3.9, $63 in 1.3.12, ...).
    @ModifyExpressionValue(
            method = "(ZLappeng/api/implementations/blockentities/PatternContainerGroup;Ljava/util/List;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Iterator;next()Ljava/lang/Object;"))
    private Object ae2lunyi$selectProvider(Object provider) {
        String term = currentPatternManagementSearchText().strip().toLowerCase(Locale.ROOT);
        ae2lunyi$rowHits = null;
        if (!term.isEmpty() && provider instanceof WcwtEntryAccess entry) {
            String resolved = resolvedPatternManagementSearchText.strip().toLowerCase(Locale.ROOT);
            var hits = new IntOpenHashSet();
            for (var slot : entry.ae2lunyi$slots().int2ObjectEntrySet()) {
                if (patternStackMatches(slot.getValue(), term) || (!resolved.isEmpty() && !resolved.equals(term)
                        && patternStackMatches(slot.getValue(), resolved))) hits.add(slot.getIntKey());
            }
            ae2lunyi$hits.put(entry.ae2lunyi$providerId(), hits);
            ae2lunyi$rowHits = hits;
        }
        return provider;
    }

    @Redirect(
            method = "(ZLappeng/api/implementations/blockentities/PatternContainerGroup;Ljava/util/List;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private boolean ae2lunyi$addMatchingSlot(List<Object> list, Object value) {
        if (value instanceof Integer slot && ae2lunyi$rowHits != null && !ae2lunyi$rowHits.contains(slot.intValue())) return false;
        return list.add(value);
    }

    @Inject(method = "shouldHighlightPatternManagementSearchResult", at = @At("RETURN"), cancellable = true)
    private void ae2lunyi$markResult(long providerId, int slot, CallbackInfoReturnable<Boolean> cir) {
        var hits = ae2lunyi$hits.get(providerId);
        if (hits != null) cir.setReturnValue(hits.contains(slot));
    }
}
