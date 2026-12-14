package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：「破坏权能」快捷选区操作。
 * <ul>
 *   <li>{@link #ACTION_SET_POS1}：左键方块设定第一点（屏蔽生存/创造模式的方块破坏）；</li>
 *   <li>{@link #ACTION_EXPAND}：Alt+滚轮（±1）/ Shift+Alt+滚轮（±50）沿玩家面向方向微调选区距离。</li>
 * </ul>
 */
public record ScepterDestructionActionPayload(
        int action,
        boolean offhand,
        BlockPos pos,
        int directionId,
        int delta
) implements CustomPacketPayload {
    public static final int ACTION_SET_POS1 = 0;
    public static final int ACTION_EXPAND = 1;
    public static final int ACTION_SET_POS2 = 2;
    public static final int ACTION_REQUEST_UNDO_INFO = 3;
    public static final int ACTION_ROLLBACK = 4;

    public static final Type<ScepterDestructionActionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_destruction_action"));

    public static final StreamCodec<ByteBuf, ScepterDestructionActionPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterDestructionActionPayload decode(ByteBuf buf) {
            int action = ByteBufCodecs.VAR_INT.decode(buf);
            boolean offhand = buf.readBoolean();
            BlockPos pos = BlockPos.STREAM_CODEC.decode(buf);
            int dirId = ByteBufCodecs.VAR_INT.decode(buf);
            int delta = ByteBufCodecs.VAR_INT.decode(buf);
            return new ScepterDestructionActionPayload(action, offhand, pos, dirId, delta);
        }

        @Override
        public void encode(ByteBuf buf, ScepterDestructionActionPayload p) {
            ByteBufCodecs.VAR_INT.encode(buf, p.action());
            buf.writeBoolean(p.offhand());
            BlockPos.STREAM_CODEC.encode(buf, p.pos());
            ByteBufCodecs.VAR_INT.encode(buf, p.directionId());
            ByteBufCodecs.VAR_INT.encode(buf, p.delta());
        }
    };

    public static ScepterDestructionActionPayload setPos1(boolean offhand, BlockPos pos) {
        return new ScepterDestructionActionPayload(ACTION_SET_POS1, offhand, pos.immutable(), 0, 0);
    }

    public static ScepterDestructionActionPayload setPos2(boolean offhand, BlockPos pos) {
        return new ScepterDestructionActionPayload(ACTION_SET_POS2, offhand, pos.immutable(), 0, 0);
    }

    public static ScepterDestructionActionPayload expand(boolean offhand, Direction facing, int delta) {
        return new ScepterDestructionActionPayload(ACTION_EXPAND, offhand, BlockPos.ZERO, facing.get3DDataValue(), delta);
    }

    public static ScepterDestructionActionPayload requestUndoInfo(boolean offhand) {
        return new ScepterDestructionActionPayload(ACTION_REQUEST_UNDO_INFO, offhand, BlockPos.ZERO, 0, 0);
    }

    public static ScepterDestructionActionPayload rollback(boolean offhand) {
        return new ScepterDestructionActionPayload(ACTION_ROLLBACK, offhand, BlockPos.ZERO, 0, 0);
    }

    public Direction facing() {
        return Direction.from3DDataValue(directionId);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
