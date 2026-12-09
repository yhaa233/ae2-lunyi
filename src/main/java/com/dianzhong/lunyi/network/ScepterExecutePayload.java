package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** 客户端 → 服务端：按下「执行功能」按键，触发当前世界权柄创世模式激活的权能。 */
public record ScepterExecutePayload(
        boolean offhand,
        boolean hasTargetPos,
        BlockPos targetPos,
        boolean sneaking
) implements CustomPacketPayload {
    public static final Type<ScepterExecutePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_execute"));

    public static final StreamCodec<ByteBuf, ScepterExecutePayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterExecutePayload decode(ByteBuf buf) {
            boolean offhand = buf.readBoolean();
            boolean hasTarget = buf.readBoolean();
            BlockPos pos = hasTarget ? BlockPos.STREAM_CODEC.decode(buf) : BlockPos.ZERO;
            boolean sneaking = buf.readBoolean();
            return new ScepterExecutePayload(offhand, hasTarget, pos, sneaking);
        }

        @Override
        public void encode(ByteBuf buf, ScepterExecutePayload p) {
            buf.writeBoolean(p.offhand());
            buf.writeBoolean(p.hasTargetPos());
            if (p.hasTargetPos()) {
                BlockPos.STREAM_CODEC.encode(buf, p.targetPos());
            }
            buf.writeBoolean(p.sneaking());
        }
    };

    public static ScepterExecutePayload of(boolean offhand, @Nullable BlockPos targetPos, boolean sneaking) {
        return new ScepterExecutePayload(offhand, targetPos != null,
                targetPos != null ? targetPos.immutable() : BlockPos.ZERO, sneaking);
    }

    @Nullable
    public BlockPos targetPosOrNull() {
        return hasTargetPos ? targetPos : null;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
