package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：反馈合成提交结果并驱动客户端提示条。 */
public record LunyiOrderResultPayload(boolean success, boolean closeScreen, String message)
        implements CustomPacketPayload {
    public static final Type<LunyiOrderResultPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_order_result"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunyiOrderResultPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public LunyiOrderResultPayload decode(RegistryFriendlyByteBuf buf) {
                    return new LunyiOrderResultPayload(buf.readBoolean(), buf.readBoolean(), buf.readUtf(256));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, LunyiOrderResultPayload value) {
                    buf.writeBoolean(value.success());
                    buf.writeBoolean(value.closeScreen());
                    buf.writeUtf(value.message() == null ? "" : value.message(), 256);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
