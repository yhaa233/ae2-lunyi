package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** 客户端 → 服务端：「时间权能」选点、沿摄像机方向滚轮微调、Shift+右键单目标加速、Shift+左键取消加速。 */
public record ScepterTimeActionPayload(
        int action,
        boolean offhand,
        boolean hasPos,
        BlockPos pos,
        boolean hasEntity,
        UUID entityUuid,
        int directionId,
        int delta
) implements CustomPacketPayload {
    public static final int ACTION_SET_POS1 = 0;
    public static final int ACTION_SET_POS2 = 1;
    public static final int ACTION_EXPAND = 2;
    public static final int ACTION_SHIFT_RIGHT_CLICK = 3;
    public static final int ACTION_SHIFT_LEFT_CLICK = 4;
    public static final int ACTION_CANCEL_ALL = 5;

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    public static final Type<ScepterTimeActionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_time_action"));

    public static final StreamCodec<ByteBuf, ScepterTimeActionPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterTimeActionPayload decode(ByteBuf buf) {
            int action = ByteBufCodecs.VAR_INT.decode(buf);
            boolean offhand = buf.readBoolean();
            boolean hasPos = buf.readBoolean();
            BlockPos pos = hasPos ? BlockPos.STREAM_CODEC.decode(buf) : BlockPos.ZERO;
            boolean hasEntity = buf.readBoolean();
            UUID uuid = hasEntity ? UUIDUtil.STREAM_CODEC.decode(buf) : ZERO_UUID;
            int dirId = ByteBufCodecs.VAR_INT.decode(buf);
            int delta = ByteBufCodecs.VAR_INT.decode(buf);
            return new ScepterTimeActionPayload(action, offhand, hasPos, pos, hasEntity, uuid, dirId, delta);
        }

        @Override
        public void encode(ByteBuf buf, ScepterTimeActionPayload p) {
            ByteBufCodecs.VAR_INT.encode(buf, p.action());
            buf.writeBoolean(p.offhand());
            buf.writeBoolean(p.hasPos());
            if (p.hasPos()) {
                BlockPos.STREAM_CODEC.encode(buf, p.pos());
            }
            buf.writeBoolean(p.hasEntity());
            if (p.hasEntity()) {
                UUIDUtil.STREAM_CODEC.encode(buf, p.entityUuid());
            }
            ByteBufCodecs.VAR_INT.encode(buf, p.directionId());
            ByteBufCodecs.VAR_INT.encode(buf, p.delta());
        }
    };

    public static ScepterTimeActionPayload setPos1(boolean offhand, BlockPos pos) {
        return new ScepterTimeActionPayload(ACTION_SET_POS1, offhand, true, pos.immutable(), false, ZERO_UUID, 0, 0);
    }

    public static ScepterTimeActionPayload setPos2(boolean offhand, BlockPos pos) {
        return new ScepterTimeActionPayload(ACTION_SET_POS2, offhand, true, pos.immutable(), false, ZERO_UUID, 0, 0);
    }

    public static ScepterTimeActionPayload expand(boolean offhand, Direction facing, int delta) {
        return new ScepterTimeActionPayload(ACTION_EXPAND, offhand, false, BlockPos.ZERO, false, ZERO_UUID,
                facing.get3DDataValue(), delta);
    }

    public static ScepterTimeActionPayload shiftRightClick(boolean offhand,
                                                           @Nullable UUID entityUuid,
                                                           @Nullable BlockPos blockPos) {
        return new ScepterTimeActionPayload(ACTION_SHIFT_RIGHT_CLICK, offhand,
                blockPos != null, blockPos != null ? blockPos.immutable() : BlockPos.ZERO,
                entityUuid != null, entityUuid != null ? entityUuid : ZERO_UUID, 0, 0);
    }

    public static ScepterTimeActionPayload shiftLeftClick(boolean offhand,
                                                          @Nullable UUID entityUuid,
                                                          @Nullable BlockPos blockPos) {
        return new ScepterTimeActionPayload(ACTION_SHIFT_LEFT_CLICK, offhand,
                blockPos != null, blockPos != null ? blockPos.immutable() : BlockPos.ZERO,
                entityUuid != null, entityUuid != null ? entityUuid : ZERO_UUID, 0, 0);
    }

    public static ScepterTimeActionPayload cancelAll(boolean offhand) {
        return new ScepterTimeActionPayload(ACTION_CANCEL_ALL, offhand, false, BlockPos.ZERO, false, ZERO_UUID, 0, 0);
    }

    public Direction facing() {
        return Direction.from3DDataValue(directionId);
    }

    @Nullable
    public BlockPos posOrNull() {
        return hasPos ? pos : null;
    }

    @Nullable
    public UUID entityUuidOrNull() {
        return hasEntity ? entityUuid : null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
