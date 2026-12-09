package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.SpacePocketStorage.SpaceSnapshotMeta;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：同步当前世界特殊空间中保存的全部裁取选区摘要列表。 */
public record ScepterSpaceListPayload(List<SpaceSnapshotMeta> snapshots) implements CustomPacketPayload {
    public static final Type<ScepterSpaceListPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_space_list"));

    public static final StreamCodec<ByteBuf, ScepterSpaceListPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterSpaceListPayload decode(ByteBuf buf) {
            int size = ByteBufCodecs.VAR_INT.decode(buf);
            List<SpaceSnapshotMeta> list = new ArrayList<>(Math.min(size, 4096));
            for (int i = 0; i < size; i++) {
                String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                String name = ByteBufCodecs.STRING_UTF8.decode(buf);
                int sx = ByteBufCodecs.VAR_INT.decode(buf);
                int sy = ByteBufCodecs.VAR_INT.decode(buf);
                int sz = ByteBufCodecs.VAR_INT.decode(buf);
                int blocks = ByteBufCodecs.VAR_INT.decode(buf);
                int entities = ByteBufCodecs.VAR_INT.decode(buf);
                String dim = ByteBufCodecs.STRING_UTF8.decode(buf);
                long capturedAt = ByteBufCodecs.VAR_LONG.decode(buf);
                list.add(new SpaceSnapshotMeta(id, name, sx, sy, sz, blocks, entities, dim, capturedAt));
            }
            return new ScepterSpaceListPayload(List.copyOf(list));
        }

        @Override
        public void encode(ByteBuf buf, ScepterSpaceListPayload payload) {
            List<SpaceSnapshotMeta> list = payload.snapshots();
            ByteBufCodecs.VAR_INT.encode(buf, list.size());
            for (SpaceSnapshotMeta m : list) {
                ByteBufCodecs.STRING_UTF8.encode(buf, m.id());
                ByteBufCodecs.STRING_UTF8.encode(buf, m.name());
                ByteBufCodecs.VAR_INT.encode(buf, m.sizeX());
                ByteBufCodecs.VAR_INT.encode(buf, m.sizeY());
                ByteBufCodecs.VAR_INT.encode(buf, m.sizeZ());
                ByteBufCodecs.VAR_INT.encode(buf, m.blockCount());
                ByteBufCodecs.VAR_INT.encode(buf, m.entityCount());
                ByteBufCodecs.STRING_UTF8.encode(buf, m.sourceDimension());
                ByteBufCodecs.VAR_LONG.encode(buf, m.capturedAtEpochMs());
            }
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
