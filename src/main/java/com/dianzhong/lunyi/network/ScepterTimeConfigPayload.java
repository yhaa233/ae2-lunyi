package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：同步「世界权柄 · 时间权能」加速倍率、持续时间与清理指令。 */
public record ScepterTimeConfigPayload(
        boolean offhand,
        int accelRate,
        int durationSeconds,
        boolean clearSelection,
        boolean stopAllActive
) implements CustomPacketPayload {
    public static final Type<ScepterTimeConfigPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_time_config"));

    public static final StreamCodec<ByteBuf, ScepterTimeConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterTimeConfigPayload decode(ByteBuf buf) {
            boolean offhand = buf.readBoolean();
            int rate = ByteBufCodecs.VAR_INT.decode(buf);
            int dur = ByteBufCodecs.VAR_INT.decode(buf);
            boolean clearSel = buf.readBoolean();
            boolean stopAll = buf.readBoolean();
            return new ScepterTimeConfigPayload(offhand, rate, dur, clearSel, stopAll);
        }

        @Override
        public void encode(ByteBuf buf, ScepterTimeConfigPayload p) {
            buf.writeBoolean(p.offhand());
            ByteBufCodecs.VAR_INT.encode(buf, p.accelRate());
            ByteBufCodecs.VAR_INT.encode(buf, p.durationSeconds());
            buf.writeBoolean(p.clearSelection());
            buf.writeBoolean(p.stopAllActive());
        }
    };

    public GoldenScepterItem.TimeSettings applyTo(GoldenScepterItem.TimeSettings current) {
        GoldenScepterItem.TimeSettings base = clearSelection ? current.clearSelection() : current;
        return base.withConfig(accelRate, durationSeconds);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
