package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;

public record PlaceProjectionPayload(int requestId, boolean offhand, BlockPos clicked, Direction face, Rotation rotation)
        implements CustomPacketPayload {
    public static final Type<PlaceProjectionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "place_projection"));
    public static final StreamCodec<ByteBuf, PlaceProjectionPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PlaceProjectionPayload::requestId,
            ByteBufCodecs.BOOL, PlaceProjectionPayload::offhand,
            BlockPos.STREAM_CODEC, PlaceProjectionPayload::clicked,
            ByteBufCodecs.idMapper(Direction::from3DDataValue, Direction::get3DDataValue), PlaceProjectionPayload::face,
            ByteBufCodecs.idMapper(i -> Rotation.values()[i & 3], Rotation::ordinal), PlaceProjectionPayload::rotation,
            PlaceProjectionPayload::new);

    @Override
    public Type<PlaceProjectionPayload> type() {
        return TYPE;
    }
}
