package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.YaoriSword;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端在曜日轮盘中调整抢夺开关与等级后同步到服务端。 */
public record YaoriConfigPayload(
        boolean offhand,
        boolean lootingEnabled,
        int lootingLevel
) implements CustomPacketPayload {

    public static final Type<YaoriConfigPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "yaori_config"));

    public static final StreamCodec<ByteBuf, YaoriConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public YaoriConfigPayload decode(ByteBuf buf) {
            return new YaoriConfigPayload(
                    buf.readBoolean(),
                    buf.readBoolean(),
                    YaoriSword.clampLootingLevel(buf.readUnsignedByte()));
        }

        @Override
        public void encode(ByteBuf buf, YaoriConfigPayload payload) {
            buf.writeBoolean(payload.offhand());
            buf.writeBoolean(payload.lootingEnabled());
            buf.writeByte(YaoriSword.clampLootingLevel(payload.lootingLevel()));
        }
    };

    public static YaoriConfigPayload of(boolean offhand, YaoriSword.Settings s) {
        return new YaoriConfigPayload(offhand, s.lootingEnabled(), s.lootingLevel());
    }

    public YaoriSword.Settings toSettings() {
        return new YaoriSword.Settings(lootingEnabled, lootingLevel);
    }

    @Override
    public Type<YaoriConfigPayload> type() {
        return TYPE;
    }
}
