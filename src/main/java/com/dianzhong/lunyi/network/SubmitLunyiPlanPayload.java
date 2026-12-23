package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：按 planId 与所选执行核心正式提交合成订单。 */
public record SubmitLunyiPlanPayload(long planId, String selectedCpuId) implements CustomPacketPayload {
    public static final Type<SubmitLunyiPlanPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_submit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SubmitLunyiPlanPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public SubmitLunyiPlanPayload decode(RegistryFriendlyByteBuf buf) {
                    return new SubmitLunyiPlanPayload(buf.readVarLong(), buf.readUtf(64));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, SubmitLunyiPlanPayload value) {
                    buf.writeVarLong(value.planId());
                    buf.writeUtf(value.selectedCpuId() == null ? "auto" : value.selectedCpuId(), 64);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
