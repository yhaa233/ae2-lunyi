package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 空间样本只按选中 ID 请求，创造结构还需要准星所在的生成区块。 */
public record RequestScepterPreviewPayload(int requestId, boolean offhand, String selectionId,
                                          Optional<BlockPos> target) implements CustomPacketPayload {
    public static final Type<RequestScepterPreviewPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "request_scepter_preview"));

    public static final StreamCodec<ByteBuf, RequestScepterPreviewPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, RequestScepterPreviewPayload::requestId,
            ByteBufCodecs.BOOL, RequestScepterPreviewPayload::offhand,
            ByteBufCodecs.STRING_UTF8, RequestScepterPreviewPayload::selectionId,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), RequestScepterPreviewPayload::target,
            RequestScepterPreviewPayload::new);

    @Override
    public Type<RequestScepterPreviewPayload> type() {
        return TYPE;
    }
}
