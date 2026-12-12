package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A page of the creation blueprint, with offsets relative to the bottom corner.
 * An empty page is a failed request if final, or a short throttle if non-final.
 */
public record ScepterPreviewPayload(int requestId, boolean last, List<GhostBlock> blocks)
        implements CustomPacketPayload {
    // Wire limit only. A structure may span any number of pages.
    public static final int PAGE_SIZE = 16384;
    public static final Type<ScepterPreviewPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_preview"));

    public static final StreamCodec<ByteBuf, ScepterPreviewPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ScepterPreviewPayload::requestId,
            ByteBufCodecs.BOOL, ScepterPreviewPayload::last,
            GhostBlock.STREAM_CODEC.apply(ByteBufCodecs.list(PAGE_SIZE)), ScepterPreviewPayload::blocks,
            ScepterPreviewPayload::new);

    public record GhostBlock(BlockPos offset, BlockState state) {
        private static final StreamCodec<ByteBuf, GhostBlock> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, GhostBlock::offset,
                ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY), GhostBlock::state,
                GhostBlock::new);
    }

    public record RemovedSpaceSnapshot(String id) implements CustomPacketPayload {
        public static final Type<RemovedSpaceSnapshot> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "removed_space_snapshot"));
        public static final StreamCodec<ByteBuf, RemovedSpaceSnapshot> STREAM_CODEC =
                ByteBufCodecs.STRING_UTF8.map(RemovedSpaceSnapshot::new, RemovedSpaceSnapshot::id);

        @Override
        public Type<RemovedSpaceSnapshot> type() {
            return TYPE;
        }
    }

    @Override
    public Type<ScepterPreviewPayload> type() {
        return TYPE;
    }
}
