package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.SpacePocketStorage;
import com.dianzhong.lunyi.registry.ModItems;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

public record CaptureSpacePayload(boolean offhand, ResourceLocation dimension, BlockPos first, BlockPos second,
                                  String name) implements CustomPacketPayload {
    public static final Type<CaptureSpacePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "capture_named_space"));
    public static final StreamCodec<ByteBuf, CaptureSpacePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, CaptureSpacePayload::offhand, ResourceLocation.STREAM_CODEC, CaptureSpacePayload::dimension,
            BlockPos.STREAM_CODEC, CaptureSpacePayload::first, BlockPos.STREAM_CODEC, CaptureSpacePayload::second,
            ByteBufCodecs.stringUtf8(SpacePocketStorage.MAX_NAME_LENGTH), CaptureSpacePayload::name, CaptureSpacePayload::new);

    void capture(ServerPlayer player) {
        var stack = player.getItemInHand(offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        if (player.isSpectator() || !stack.is(ModItems.GOLDEN_SCEPTER.get()) || GoldenScepterItem.readSettings(stack).isToolMode()
                || GoldenScepterItem.readCreationSettings(stack).activeAuthority() != GoldenScepterItem.CreationAuthority.SPACE) return;
        var region = GoldenScepterItem.readSpaceSettings(stack);
        if (region.hasFullSelection() && dimension.equals(player.level().dimension().location())
                && dimension.equals(region.pos1().dimension().location()) && region.pos1().pos().equals(first)
                && region.pos2().pos().equals(second)) {
            SpacePocketStorage.captureSelectedRegion(player, stack, name);
        }
    }

    @Override
    public Type<CaptureSpacePayload> type() { return TYPE; }
}
