package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.SelectionTarget;
import com.dianzhong.lunyi.registry.ModItems;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record SelectScepterTargetPayload(boolean offhand, int target) implements CustomPacketPayload {
    public static final Type<SelectScepterTargetPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "select_scepter_target"));
    public static final StreamCodec<ByteBuf, SelectScepterTargetPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, SelectScepterTargetPayload::offhand, ByteBufCodecs.VAR_INT,
            SelectScepterTargetPayload::target, SelectScepterTargetPayload::new);

    void handle(ServerPlayer player) {
        if (player.isSpectator() || target < 0 || target >= SelectionTarget.values().length) return;
        var stack = offhand ? player.getOffhandItem() : player.getMainHandItem();
        if (!stack.is(ModItems.GOLDEN_SCEPTER.get()) || GoldenScepterItem.readSettings(stack).isToolMode()) return;
        var authority = GoldenScepterItem.readCreationSettings(stack).activeAuthority();
        var points = SelectionTarget.points(stack, authority);
        var selected = SelectionTarget.values()[target];
        var dim = player.level().dimension();
        if (selected != SelectionTarget.SECOND && (points.first() == null || !points.first().dimension().equals(dim))) return;
        if (selected != SelectionTarget.FIRST && (points.second() == null || !points.second().dimension().equals(dim))) return;
        selected.save(stack, authority);
        player.inventoryMenu.broadcastChanges();
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.ae2_lunyi.scepter.focus_" + selected.name().toLowerCase(java.util.Locale.ROOT)), true);
    }

    @Override
    public Type<SelectScepterTargetPayload> type() {
        return TYPE;
    }
}
