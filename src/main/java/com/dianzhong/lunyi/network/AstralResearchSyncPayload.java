package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：同步星渊仪全局研究解锁状态（用于合成配方前端提示与校验）。 */
public record AstralResearchSyncPayload(boolean stargateUnlocked) implements CustomPacketPayload {
    public static final Type<AstralResearchSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_research_sync"));

    public static final StreamCodec<FriendlyByteBuf, AstralResearchSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, AstralResearchSyncPayload::stargateUnlocked,
                    AstralResearchSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
