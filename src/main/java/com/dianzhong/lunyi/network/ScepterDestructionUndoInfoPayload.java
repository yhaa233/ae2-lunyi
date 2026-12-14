package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：同步玩家「破坏权能」最近一次可回溯挖掘记录摘要。
 */
public record ScepterDestructionUndoInfoPayload(
        boolean hasRecord,
        String dimension,
        int spanX,
        int spanY,
        int spanZ,
        long minedBlocks,
        long deliveredItems,
        int uniqueItemTypes,
        long timestampEpochMs
) implements CustomPacketPayload {
    public static final ScepterDestructionUndoInfoPayload EMPTY =
            new ScepterDestructionUndoInfoPayload(false, "", 0, 0, 0, 0L, 0L, 0, 0L);

    private static volatile ScepterDestructionUndoInfoPayload clientLatest = EMPTY;

    public static final Type<ScepterDestructionUndoInfoPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_destruction_undo_info"));

    public static final StreamCodec<ByteBuf, ScepterDestructionUndoInfoPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterDestructionUndoInfoPayload decode(ByteBuf buf) {
            boolean has = buf.readBoolean();
            if (!has) {
                return EMPTY;
            }
            String dim = ByteBufCodecs.STRING_UTF8.decode(buf);
            int sx = ByteBufCodecs.VAR_INT.decode(buf);
            int sy = ByteBufCodecs.VAR_INT.decode(buf);
            int sz = ByteBufCodecs.VAR_INT.decode(buf);
            long blocks = ByteBufCodecs.VAR_LONG.decode(buf);
            long items = ByteBufCodecs.VAR_LONG.decode(buf);
            int types = ByteBufCodecs.VAR_INT.decode(buf);
            long ts = ByteBufCodecs.VAR_LONG.decode(buf);
            return new ScepterDestructionUndoInfoPayload(true, dim, sx, sy, sz, blocks, items, types, ts);
        }

        @Override
        public void encode(ByteBuf buf, ScepterDestructionUndoInfoPayload p) {
            buf.writeBoolean(p.hasRecord());
            if (!p.hasRecord()) {
                return;
            }
            ByteBufCodecs.STRING_UTF8.encode(buf, p.dimension() == null ? "" : p.dimension());
            ByteBufCodecs.VAR_INT.encode(buf, p.spanX());
            ByteBufCodecs.VAR_INT.encode(buf, p.spanY());
            ByteBufCodecs.VAR_INT.encode(buf, p.spanZ());
            ByteBufCodecs.VAR_LONG.encode(buf, p.minedBlocks());
            ByteBufCodecs.VAR_LONG.encode(buf, p.deliveredItems());
            ByteBufCodecs.VAR_INT.encode(buf, p.uniqueItemTypes());
            ByteBufCodecs.VAR_LONG.encode(buf, p.timestampEpochMs());
        }
    };

    public static ScepterDestructionUndoInfoPayload clientLatest() {
        return clientLatest;
    }

    public static void acceptClient(ScepterDestructionUndoInfoPayload payload) {
        clientLatest = payload == null ? EMPTY : payload;
    }

    public static void clearClient() {
        clientLatest = EMPTY;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
