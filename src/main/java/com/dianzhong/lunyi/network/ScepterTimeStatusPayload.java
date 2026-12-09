package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：实时同步当前维度正在运行的时间权能加速列表（选区 / 单方块 / 单生物 / 日月天体）及倍率与剩余时间。 */
public record ScepterTimeStatusPayload(
        List<RegionInfo> regions,
        List<BlockInfo> blocks,
        List<EntityInfo> entities,
        int skyRate,
        int skyRemainingTicks
) implements CustomPacketPayload {
    public record RegionInfo(BlockPos min, BlockPos max, int rate, int remainingTicks) {}
    public record BlockInfo(BlockPos pos, String label, int rate, int remainingTicks) {}
    public record EntityInfo(int entityId, String label, int rate, int remainingTicks) {}

    public static final ScepterTimeStatusPayload EMPTY =
            new ScepterTimeStatusPayload(List.of(), List.of(), List.of(), 0, 0);

    public static final Type<ScepterTimeStatusPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_time_status"));

    public static final StreamCodec<ByteBuf, ScepterTimeStatusPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterTimeStatusPayload decode(ByteBuf buf) {
            int rCount = ByteBufCodecs.VAR_INT.decode(buf);
            List<RegionInfo> regions = new ArrayList<>(Math.min(rCount, 128));
            for (int i = 0; i < rCount; i++) {
                BlockPos min = BlockPos.STREAM_CODEC.decode(buf);
                BlockPos max = BlockPos.STREAM_CODEC.decode(buf);
                int rate = ByteBufCodecs.VAR_INT.decode(buf);
                int rem = ByteBufCodecs.VAR_INT.decode(buf);
                regions.add(new RegionInfo(min, max, rate, rem));
            }

            int bCount = ByteBufCodecs.VAR_INT.decode(buf);
            List<BlockInfo> blocks = new ArrayList<>(Math.min(bCount, 256));
            for (int i = 0; i < bCount; i++) {
                BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
                String label = ByteBufCodecs.STRING_UTF8.decode(buf);
                int rate = ByteBufCodecs.VAR_INT.decode(buf);
                int rem = ByteBufCodecs.VAR_INT.decode(buf);
                blocks.add(new BlockInfo(pos, label, rate, rem));
            }

            int eCount = ByteBufCodecs.VAR_INT.decode(buf);
            List<EntityInfo> entities = new ArrayList<>(Math.min(eCount, 256));
            for (int i = 0; i < eCount; i++) {
                int entityId = ByteBufCodecs.VAR_INT.decode(buf);
                String label = ByteBufCodecs.STRING_UTF8.decode(buf);
                int rate = ByteBufCodecs.VAR_INT.decode(buf);
                int rem = ByteBufCodecs.VAR_INT.decode(buf);
                entities.add(new EntityInfo(entityId, label, rate, rem));
            }

            int skyRate = ByteBufCodecs.VAR_INT.decode(buf);
            int skyRem = ByteBufCodecs.VAR_INT.decode(buf);
            return new ScepterTimeStatusPayload(List.copyOf(regions), List.copyOf(blocks), List.copyOf(entities),
                    skyRate, skyRem);
        }

        @Override
        public void encode(ByteBuf buf, ScepterTimeStatusPayload p) {
            ByteBufCodecs.VAR_INT.encode(buf, p.regions().size());
            for (RegionInfo r : p.regions()) {
                BlockPos.STREAM_CODEC.encode(buf, r.min());
                BlockPos.STREAM_CODEC.encode(buf, r.max());
                ByteBufCodecs.VAR_INT.encode(buf, r.rate());
                ByteBufCodecs.VAR_INT.encode(buf, r.remainingTicks());
            }

            ByteBufCodecs.VAR_INT.encode(buf, p.blocks().size());
            for (BlockInfo b : p.blocks()) {
                BlockPos.STREAM_CODEC.encode(buf, b.pos());
                ByteBufCodecs.STRING_UTF8.encode(buf, b.label() == null ? "" : b.label());
                ByteBufCodecs.VAR_INT.encode(buf, b.rate());
                ByteBufCodecs.VAR_INT.encode(buf, b.remainingTicks());
            }

            ByteBufCodecs.VAR_INT.encode(buf, p.entities().size());
            for (EntityInfo e : p.entities()) {
                ByteBufCodecs.VAR_INT.encode(buf, e.entityId());
                ByteBufCodecs.STRING_UTF8.encode(buf, e.label() == null ? "" : e.label());
                ByteBufCodecs.VAR_INT.encode(buf, e.rate());
                ByteBufCodecs.VAR_INT.encode(buf, e.remainingTicks());
            }

            ByteBufCodecs.VAR_INT.encode(buf, p.skyRate());
            ByteBufCodecs.VAR_INT.encode(buf, p.skyRemainingTicks());
        }
    };

    public boolean isEmpty() {
        return regions.isEmpty() && blocks.isEmpty() && entities.isEmpty() && skyRate <= 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
