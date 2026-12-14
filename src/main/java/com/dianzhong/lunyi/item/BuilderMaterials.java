package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;

/** One reservation per server-side placement, including repairs and legacy conversions. */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class BuilderMaterials {
    public interface Stock {
        int take(Item item, int count, boolean simulate);
        int putBack(Item item, int count);
    }

    private final Stock stock;
    private final Map<Item,Integer> taken = new LinkedHashMap<>();
    private static final Map<BlockSnapshot,BuilderMaterials> PENDING =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private BlockSnapshot first;
    private BlockEvent.EntityPlaceEvent placement;

    BuilderMaterials(Stock stock) { this.stock = stock; }

    static Map<Item,Integer> count(List<GhostBlock> changes) {
        var bill = new LinkedHashMap<Item,Integer>();
        for (var cell : changes) {
            if (cell.state().isAir()) continue;
            var item = cell.state().getBlock().asItem();
            if (item == Items.AIR) throw new IllegalStateException("No item for "+cell.state());
            bill.merge(item,1,Integer::sum);
        }
        return bill;
    }

    boolean reserve(ServerPlayer player, List<GhostBlock> changes) {
        try {
            var bill = count(changes);
            for (boolean simulate : new boolean[]{true,false}) {
                for (var entry : bill.entrySet()) {
                    var item = entry.getKey();
                    int need = entry.getValue();
                    int got = stock.take(item,need,simulate);
                    if (!simulate && got > 0) taken.put(item,got);
                    if (got == need) continue;
                    refund(player);
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.short",
                            item.getDescription(),need-got,need,got),true);
                    return false;
                }
            }
            return true;
        } catch (RuntimeException | LinkageError ex) {
            ae2lunyi.LOGGER.error("Failed to reserve builder materials",ex);
            refund(player);
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.offline"),true);
            return false;
        }
    }

    void refund(ServerPlayer player) {
        for (var entry : taken.entrySet()) {
            var item = entry.getKey();
            int rest = entry.getValue();
            try {
                rest -= stock.putBack(item,rest);
            } catch (RuntimeException | LinkageError ex) {
                ae2lunyi.LOGGER.warn("Cannot return builder materials to ME storage",ex);
            }
            // Storage may have filled or disconnected since extraction. Vanilla drops inventory overflow.
            while (rest > 0) {
                var stack = new ItemStack(item);
                int amount = Math.min(rest,stack.getMaxStackSize());
                stack.setCount(amount);
                player.getInventory().placeItemBackInInventory(stack);
                rest -= amount;
            }
        }
        taken.clear();
    }

    // NeoForge posts the place event after Item.useOn returns. Match its actual snapshot by identity,
    // not a block that a player might have broken before the queued task runs.
    void watch(BlockSnapshot snapshot) {
        first = snapshot;
        PENDING.put(snapshot,this);
    }

    @SubscribeEvent(receiveCanceled = true)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) return;
        var reservation = PENDING.remove(event.getBlockSnapshot());
        if (reservation != null) reservation.placement = event;
    }

    boolean finish(ServerPlayer player) {
        if (first != null) PENDING.remove(first);
        if (placement != null && placement.isCanceled()) {
            refund(player);
            return false;
        }
        taken.clear();
        return true;
    }
}
