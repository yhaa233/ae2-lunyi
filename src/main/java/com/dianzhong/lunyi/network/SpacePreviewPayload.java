package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Arrays;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** A contiguous slice of the snapshot in X, Z, Y order. Only block states go over the wire. */
public record SpacePreviewPayload(int requestId, int sizeX, int sizeY, int sizeZ, int start, BlockState[] states)
        implements CustomPacketPayload {
    // Even alternating states with five-byte IDs fit below the clientbound packet limit.
    public static final int SLICE_SIZE = 65536;
    public static final Type<SpacePreviewPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "space_preview_slice"));
    private static final StreamCodec<ByteBuf, BlockState> STATE = ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY);

    public static final StreamCodec<ByteBuf, SpacePreviewPayload> CODEC = new StreamCodec<>() {
        @Override
        public SpacePreviewPayload decode(ByteBuf buf) {
            int request = VarInt.read(buf);
            int sx = VarInt.read(buf);
            int sy = VarInt.read(buf);
            int sz = VarInt.read(buf);
            int offset = VarInt.read(buf);
            if (sx < 1 || sx > GoldenScepterItem.MAX_SPACE_SPAN_XZ
                    || sy < 1 || sy > GoldenScepterItem.MAX_SPACE_SPAN_Y
                    || sz < 1 || sz > GoldenScepterItem.MAX_SPACE_SPAN_XZ
                    || offset < 0 || offset >= sx * sy * sz || offset % SLICE_SIZE != 0) {
                throw new DecoderException("Invalid space preview dimensions or offset");
            }
            var states = new BlockState[Math.min(SLICE_SIZE, sx * sy * sz - offset)];
            for (int i = 0; i < states.length;) {
                int run = VarInt.read(buf);
                if (run < 1 || run > states.length - i) throw new DecoderException("Invalid space preview run");
                Arrays.fill(states, i, i + run, STATE.decode(buf));
                i += run;
            }
            return new SpacePreviewPayload(request, sx, sy, sz, offset, states);
        }

        @Override
        public void encode(ByteBuf buf, SpacePreviewPayload slice) {
            VarInt.write(buf, slice.requestId);
            VarInt.write(buf, slice.sizeX);
            VarInt.write(buf, slice.sizeY);
            VarInt.write(buf, slice.sizeZ);
            VarInt.write(buf, slice.start);
            for (int i = 0; i < slice.states.length;) {
                int end = i + 1;
                while (end < slice.states.length && slice.states[end] == slice.states[i]) end++;
                VarInt.write(buf, end - i);
                STATE.encode(buf, slice.states[i]);
                i = end;
            }
        }
    };

    @Override
    public Type<SpacePreviewPayload> type() {
        return TYPE;
    }
}
