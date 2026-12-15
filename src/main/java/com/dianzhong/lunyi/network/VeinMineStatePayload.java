package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.VeinMining;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端同步连锁挖掘按键状态与最大连锁方块数给服务端。 */
public record VeinMineStatePayload(boolean active, int maxBlocks) implements CustomPacketPayload {
    public static final Type<VeinMineStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "vein_mine_state"));

    public static final StreamCodec<ByteBuf, VeinMineStatePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, VeinMineStatePayload::active,
            ByteBufCodecs.VAR_INT, VeinMineStatePayload::maxBlocks,
            VeinMineStatePayload::new);

    public VeinMineStatePayload {
        maxBlocks = VeinMining.clampMaxBlocks(maxBlocks);
    }

    @Override
    public Type<VeinMineStatePayload> type() {
        return TYPE;
    }
}
