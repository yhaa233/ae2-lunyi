package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端在开启精准采集且按住 Alt 挖掘时，请求服务端强制挖掘目标方块并保留其 NBT 掉落。 */
public record MuchuForceMinePayload(BlockPos pos) implements CustomPacketPayload {
    public static final Type<MuchuForceMinePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "muchu_force_mine"));

    public static final StreamCodec<ByteBuf, MuchuForceMinePayload> STREAM_CODEC =
            BlockPos.STREAM_CODEC.map(MuchuForceMinePayload::new, MuchuForceMinePayload::pos);

    @Override
    public Type<MuchuForceMinePayload> type() {
        return TYPE;
    }
}
