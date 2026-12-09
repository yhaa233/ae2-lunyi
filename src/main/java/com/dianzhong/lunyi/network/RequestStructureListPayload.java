package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端请求服务端下发当前存档/整合包中所有已注册的结构 ID 列表。
 */
public record RequestStructureListPayload() implements CustomPacketPayload {
    public static final RequestStructureListPayload INSTANCE = new RequestStructureListPayload();

    public static final Type<RequestStructureListPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "request_structure_list"));

    public static final StreamCodec<ByteBuf, RequestStructureListPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
