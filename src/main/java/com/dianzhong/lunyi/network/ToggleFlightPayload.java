package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * 客户端 → 服务端：切换轮椅的飞行状态。
 * <p>
 * 按键在客户端识别（支持自定义键），服务端只负责改状态，避免两端判定不一致。
 */
public record ToggleFlightPayload() implements CustomPacketPayload {
    public static final ToggleFlightPayload INSTANCE = new ToggleFlightPayload();

    public static final Type<ToggleFlightPayload> TYPE =
            new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    ae2lunyi.MODID, "toggle_flight"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ToggleFlightPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<ToggleFlightPayload> type() {
        return TYPE;
    }
}
