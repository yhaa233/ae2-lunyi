package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record YaoriSlashPayload(int casterId) implements CustomPacketPayload {
    public static final Type<YaoriSlashPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "yaori_slash"));
    public static final StreamCodec<RegistryFriendlyByteBuf, YaoriSlashPayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, YaoriSlashPayload::casterId, YaoriSlashPayload::new);
    @Override public Type<YaoriSlashPayload> type() { return TYPE; }
}
