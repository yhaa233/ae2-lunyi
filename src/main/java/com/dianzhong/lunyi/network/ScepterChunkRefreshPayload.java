package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：通知客户端重建已挖掘区块及其四周 1 圈相邻区段的渲染网格（修复 Sodium / Iris / 原版区块边界剔除与残留面片）。
 */
public record ScepterChunkRefreshPayload(
        int minCx,
        int maxCx,
        int minCz,
        int maxCz,
        int minSecY,
        int maxSecY
) implements CustomPacketPayload {
    public static final Type<ScepterChunkRefreshPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_chunk_refresh"));

    public static final StreamCodec<ByteBuf, ScepterChunkRefreshPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterChunkRefreshPayload decode(ByteBuf buf) {
            int minCx = ByteBufCodecs.VAR_INT.decode(buf);
            int maxCx = ByteBufCodecs.VAR_INT.decode(buf);
            int minCz = ByteBufCodecs.VAR_INT.decode(buf);
            int maxCz = ByteBufCodecs.VAR_INT.decode(buf);
            int minSecY = ByteBufCodecs.VAR_INT.decode(buf);
            int maxSecY = ByteBufCodecs.VAR_INT.decode(buf);
            return new ScepterChunkRefreshPayload(minCx, maxCx, minCz, maxCz, minSecY, maxSecY);
        }

        @Override
        public void encode(ByteBuf buf, ScepterChunkRefreshPayload p) {
            ByteBufCodecs.VAR_INT.encode(buf, p.minCx());
            ByteBufCodecs.VAR_INT.encode(buf, p.maxCx());
            ByteBufCodecs.VAR_INT.encode(buf, p.minCz());
            ByteBufCodecs.VAR_INT.encode(buf, p.maxCz());
            ByteBufCodecs.VAR_INT.encode(buf, p.minSecY());
            ByteBufCodecs.VAR_INT.encode(buf, p.maxSecY());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
