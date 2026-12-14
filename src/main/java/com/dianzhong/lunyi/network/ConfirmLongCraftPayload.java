package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 纯 AE2 环境下（未安装 ae2lt）超过 {@link Integer#MAX_VALUE} 下单时的客户端→服务端确认包。
 */
public record ConfirmLongCraftPayload(
        int containerId,
        long amount,
        boolean craftMissingAmount,
        boolean autoStart
) implements CustomPacketPayload {

    public static final Type<ConfirmLongCraftPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "confirm_long_craft"));

    public static final StreamCodec<ByteBuf, ConfirmLongCraftPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ConfirmLongCraftPayload::containerId,
            ByteBufCodecs.VAR_LONG, ConfirmLongCraftPayload::amount,
            ByteBufCodecs.BOOL, ConfirmLongCraftPayload::craftMissingAmount,
            ByteBufCodecs.BOOL, ConfirmLongCraftPayload::autoStart,
            ConfirmLongCraftPayload::new
    );

    @Override
    public Type<ConfirmLongCraftPayload> type() {
        return TYPE;
    }
}
