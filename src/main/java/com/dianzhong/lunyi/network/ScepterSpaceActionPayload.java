package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：「空间权能」选点、滚轮微调、选中样本、Shift+右键放出、清除选区与删除样本。 */
public record ScepterSpaceActionPayload(
        int action,
        boolean offhand,
        BlockPos pos,
        int faceId,
        int directionId,
        int delta,
        String snapshotId
) implements CustomPacketPayload {
    public static final int ACTION_SET_POS1 = 0;
    public static final int ACTION_SET_POS2 = 1;
    public static final int ACTION_EXPAND = 2;
    public static final int ACTION_SELECT_SNAPSHOT = 3;
    public static final int ACTION_RELEASE_AT = 4;
    public static final int ACTION_CLEAR_SELECTION = 5;
    public static final int ACTION_DELETE_SNAPSHOT = 6;

    public static final Type<ScepterSpaceActionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_space_action"));

    public static final StreamCodec<ByteBuf, ScepterSpaceActionPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterSpaceActionPayload decode(ByteBuf buf) {
            int action = ByteBufCodecs.VAR_INT.decode(buf);
            boolean offhand = buf.readBoolean();
            BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
            int faceId = ByteBufCodecs.VAR_INT.decode(buf);
            int dirId = ByteBufCodecs.VAR_INT.decode(buf);
            int delta = ByteBufCodecs.VAR_INT.decode(buf);
            String snap = ByteBufCodecs.STRING_UTF8.decode(buf);
            return new ScepterSpaceActionPayload(action, offhand, pos, faceId, dirId, delta, snap);
        }

        @Override
        public void encode(ByteBuf buf, ScepterSpaceActionPayload p) {
            ByteBufCodecs.VAR_INT.encode(buf, p.action());
            buf.writeBoolean(p.offhand());
            BlockPos.STREAM_CODEC.encode(buf, p.pos());
            ByteBufCodecs.VAR_INT.encode(buf, p.faceId());
            ByteBufCodecs.VAR_INT.encode(buf, p.directionId());
            ByteBufCodecs.VAR_INT.encode(buf, p.delta());
            ByteBufCodecs.STRING_UTF8.encode(buf, p.snapshotId() == null ? "" : p.snapshotId());
        }
    };

    public static ScepterSpaceActionPayload setPos1(boolean offhand, BlockPos pos) {
        return new ScepterSpaceActionPayload(ACTION_SET_POS1, offhand, pos.immutable(), 0, 0, 0, "");
    }

    public static ScepterSpaceActionPayload setPos2(boolean offhand, BlockPos pos) {
        return new ScepterSpaceActionPayload(ACTION_SET_POS2, offhand, pos.immutable(), 0, 0, 0, "");
    }

    public static ScepterSpaceActionPayload expand(boolean offhand, Direction facing, int delta) {
        return new ScepterSpaceActionPayload(ACTION_EXPAND, offhand, BlockPos.ZERO, 0, facing.get3DDataValue(), delta, "");
    }

    public static ScepterSpaceActionPayload selectSnapshot(boolean offhand, String snapshotId) {
        return new ScepterSpaceActionPayload(ACTION_SELECT_SNAPSHOT, offhand, BlockPos.ZERO, 0, 0, 0,
                snapshotId == null ? "" : snapshotId);
    }

    public static ScepterSpaceActionPayload releaseAt(boolean offhand, BlockPos clickedPos, Direction face) {
        return new ScepterSpaceActionPayload(ACTION_RELEASE_AT, offhand, clickedPos.immutable(),
                face.get3DDataValue(), 0, 0, "");
    }

    public static ScepterSpaceActionPayload clearSelection(boolean offhand) {
        return new ScepterSpaceActionPayload(ACTION_CLEAR_SELECTION, offhand, BlockPos.ZERO, 0, 0, 0, "");
    }

    public static ScepterSpaceActionPayload deleteSnapshot(boolean offhand, String snapshotId) {
        return new ScepterSpaceActionPayload(ACTION_DELETE_SNAPSHOT, offhand, BlockPos.ZERO, 0, 0, 0,
                snapshotId == null ? "" : snapshotId);
    }

    public Direction face() {
        return Direction.from3DDataValue(faceId);
    }

    public Direction facing() {
        return Direction.from3DDataValue(directionId);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
