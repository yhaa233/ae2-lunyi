package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端在「世界权柄」模式轮盘或工具轮盘调整设置后同步给服务端写入物品数据。
 */
public record ScepterConfigPayload(
        boolean offhand,
        int modeId,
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
        boolean shearsEnabled,
        boolean lootingEnabled,
        int lootingLevel,
        int miningDropTargetId,
        int lootDropTargetId,
        boolean aeAutoConnect,
        boolean killFriendlyMobs,
        boolean beheading,
        boolean capturing
) implements CustomPacketPayload {

    public static final Type<ScepterConfigPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_config"));

    public static final StreamCodec<ByteBuf, ScepterConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterConfigPayload decode(ByteBuf buf) {
            boolean offhand = buf.readBoolean();
            int modeId = buf.readByte();
            int flags = buf.readShort();
            int fortuneLevel = buf.readUnsignedByte();
            int efficiencyLevel = buf.readUnsignedByte();
            int lootingLevel = buf.readUnsignedByte();
            int miningDropId = buf.readUnsignedByte();
            int lootDropId = buf.readUnsignedByte();
            return new ScepterConfigPayload(
                    offhand,
                    modeId,
                    (flags & 1) != 0,
                    (flags & 2) != 0,
                    GoldenScepterItem.clampLevel(fortuneLevel),
                    (flags & 4) != 0,
                    GoldenScepterItem.clampLevel(efficiencyLevel),
                    (flags & 8) != 0,
                    (flags & 16) != 0,
                    (flags & 32) != 0,
                    (flags & 64) != 0,
                    (flags & 128) != 0,
                    (flags & 256) != 0,
                    (flags & 512) != 0,
                    GoldenScepterItem.clampLevel(lootingLevel),
                    miningDropId,
                    lootDropId,
                    (flags & 1024) != 0,
                    (flags & 2048) != 0,
                    (flags & 4096) != 0,
                    (flags & 8192) != 0);
        }

        @Override
        public void encode(ByteBuf buf, ScepterConfigPayload value) {
            buf.writeBoolean(value.offhand);
            buf.writeByte(value.modeId);
            int flags = (value.silkTouch ? 1 : 0)
                    | (value.fortuneEnabled ? 2 : 0)
                    | (value.efficiencyEnabled ? 4 : 0)
                    | (value.autoSmelt ? 8 : 0)
                    | (value.omniTool ? 16 : 0)
                    | (value.axeEnabled ? 32 : 0)
                    | (value.shovelEnabled ? 64 : 0)
                    | (value.hoeEnabled ? 128 : 0)
                    | (value.shearsEnabled ? 256 : 0)
                    | (value.lootingEnabled ? 512 : 0)
                    | (value.aeAutoConnect ? 1024 : 0)
                    | (value.killFriendlyMobs ? 2048 : 0)
                    | (value.beheading ? 4096 : 0)
                    | (value.capturing ? 8192 : 0);
            buf.writeShort(flags);
            buf.writeByte(GoldenScepterItem.clampLevel(value.fortuneLevel));
            buf.writeByte(GoldenScepterItem.clampLevel(value.efficiencyLevel));
            buf.writeByte(GoldenScepterItem.clampLevel(value.lootingLevel));
            buf.writeByte(value.miningDropTargetId);
            buf.writeByte(value.lootDropTargetId);
        }
    };

    public static ScepterConfigPayload of(boolean offhand, GoldenScepterItem.Settings settings) {
        return new ScepterConfigPayload(
                offhand,
                settings.mode().id,
                settings.silkTouch(),
                settings.fortuneEnabled(),
                settings.fortuneLevel(),
                settings.efficiencyEnabled(),
                settings.efficiencyLevel(),
                settings.autoSmelt(),
                settings.omniTool(),
                settings.axeEnabled(),
                settings.shovelEnabled(),
                settings.hoeEnabled(),
                settings.shearsEnabled(),
                settings.lootingEnabled(),
                settings.lootingLevel(),
                settings.miningDropTarget().id,
                settings.lootDropTarget().id,
                settings.aeAutoConnect(),
                settings.killFriendlyMobs(),
                settings.beheading(),
                settings.capturing());
    }

    public GoldenScepterItem.Settings toSettings() {
        return new GoldenScepterItem.Settings(
                GoldenScepterItem.Mode.byId(modeId),
                silkTouch,
                fortuneEnabled,
                fortuneLevel,
                efficiencyEnabled,
                efficiencyLevel,
                autoSmelt,
                omniTool,
                axeEnabled,
                shovelEnabled,
                hoeEnabled,
                shearsEnabled,
                lootingEnabled,
                lootingLevel,
                GoldenScepterItem.DropTarget.byId(miningDropTargetId),
                GoldenScepterItem.DropTarget.byId(lootDropTargetId),
                aeAutoConnect,
                killFriendlyMobs,
                beheading,
                capturing);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
