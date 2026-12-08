package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.MuchuPickaxe;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端在暮初轮盘中调整功能/附魔后同步到服务端。 */
public record MuchuConfigPayload(
        boolean offhand,
        boolean silkTouch,
        boolean fortuneEnabled,
        int fortuneLevel,
        boolean efficiencyEnabled,
        int efficiencyLevel,
        boolean autoSmelt,
        boolean omniTool,
        boolean axeEnabled,
        boolean shovelEnabled,
        boolean hoeEnabled,
        boolean shearsEnabled
) implements CustomPacketPayload {

    public static final Type<MuchuConfigPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "muchu_config"));

    public static final StreamCodec<ByteBuf, MuchuConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MuchuConfigPayload decode(ByteBuf buf) {
            return new MuchuConfigPayload(
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    MuchuPickaxe.clampLevel(buf.readUnsignedByte()),
                    buf.readBoolean(),
                    MuchuPickaxe.clampLevel(buf.readUnsignedByte()),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readBoolean());
        }

        @Override
        public void encode(ByteBuf buf, MuchuConfigPayload payload) {
            buf.writeBoolean(payload.offhand());
            buf.writeBoolean(payload.silkTouch());
            buf.writeBoolean(payload.fortuneEnabled());
            buf.writeByte(MuchuPickaxe.clampLevel(payload.fortuneLevel()));
            buf.writeBoolean(payload.efficiencyEnabled());
            buf.writeByte(MuchuPickaxe.clampLevel(payload.efficiencyLevel()));
            buf.writeBoolean(payload.autoSmelt());
            buf.writeBoolean(payload.omniTool());
            buf.writeBoolean(payload.axeEnabled());
            buf.writeBoolean(payload.shovelEnabled());
            buf.writeBoolean(payload.hoeEnabled());
            buf.writeBoolean(payload.shearsEnabled());
        }
    };

    public static MuchuConfigPayload of(boolean offhand, MuchuPickaxe.Settings s) {
        return new MuchuConfigPayload(offhand, s.silkTouch(), s.fortuneEnabled(), s.fortuneLevel(),
                s.efficiencyEnabled(), s.efficiencyLevel(), s.autoSmelt(),
                s.omniTool(), s.axeEnabled(), s.shovelEnabled(), s.hoeEnabled(), s.shearsEnabled());
    }

    public MuchuPickaxe.Settings toSettings() {
        return new MuchuPickaxe.Settings(silkTouch, fortuneEnabled, fortuneLevel,
                efficiencyEnabled, efficiencyLevel, autoSmelt,
                omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
    }

    @Override
    public Type<MuchuConfigPayload> type() {
        return TYPE;
    }
}
