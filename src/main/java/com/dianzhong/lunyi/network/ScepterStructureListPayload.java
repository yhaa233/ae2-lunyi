package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端下发当前世界已注册的全部结构 ID 列表（供「世界权柄 · 创造权能」界面搜索选择）。
 */
public record ScepterStructureListPayload(List<String> structureIds) implements CustomPacketPayload {
    public static final Type<ScepterStructureListPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_structure_list"));

    public static final StreamCodec<ByteBuf, ScepterStructureListPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterStructureListPayload decode(ByteBuf buf) {
            int size = Math.max(0, Math.min(ByteBufCodecs.VAR_INT.decode(buf), 65536));
            List<String> list = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                list.add(ByteBufCodecs.STRING_UTF8.decode(buf));
            }
            return new ScepterStructureListPayload(List.copyOf(list));
        }

        @Override
        public void encode(ByteBuf buf, ScepterStructureListPayload value) {
            List<String> list = value.structureIds();
            ByteBufCodecs.VAR_INT.encode(buf, list.size());
            for (String id : list) {
                ByteBufCodecs.STRING_UTF8.encode(buf, id);
            }
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
