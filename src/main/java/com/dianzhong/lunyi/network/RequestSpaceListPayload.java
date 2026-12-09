package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：请求当前世界特殊空间中已收纳的全部选区样本列表。 */
public final class RequestSpaceListPayload implements CustomPacketPayload {
    public static final RequestSpaceListPayload INSTANCE = new RequestSpaceListPayload();

    public static final Type<RequestSpaceListPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "request_space_list"));

    public static final StreamCodec<ByteBuf, RequestSpaceListPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    private RequestSpaceListPayload() {}

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
