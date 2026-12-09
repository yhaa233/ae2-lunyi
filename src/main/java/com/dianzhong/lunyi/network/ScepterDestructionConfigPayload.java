package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 → 服务端：同步「世界权柄 · 破坏权能」挖掘配置（精准/时运/熔炼/回传目标/清除选区）。 */
public record ScepterDestructionConfigPayload(
        boolean offhand,
        boolean silkTouch,
        boolean fortuneEnabled,
        int fortuneLevel,
        boolean autoSmelt,
        int outputModeId,
        boolean clearSelection
) implements CustomPacketPayload {
    public static final Type<ScepterDestructionConfigPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_destruction_config"));

    public static final StreamCodec<ByteBuf, ScepterDestructionConfigPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ScepterDestructionConfigPayload decode(ByteBuf buf) {
            boolean offhand = buf.readBoolean();
            boolean silk = buf.readBoolean();
            boolean fortuneOn = buf.readBoolean();
            int fortuneLvl = ByteBufCodecs.VAR_INT.decode(buf);
            boolean smelt = buf.readBoolean();
            int outputId = ByteBufCodecs.VAR_INT.decode(buf);
            boolean clearSel = buf.readBoolean();
            return new ScepterDestructionConfigPayload(offhand, silk, fortuneOn, fortuneLvl, smelt, outputId, clearSel);
        }

        @Override
        public void encode(ByteBuf buf, ScepterDestructionConfigPayload p) {
            buf.writeBoolean(p.offhand());
            buf.writeBoolean(p.silkTouch());
            buf.writeBoolean(p.fortuneEnabled());
            ByteBufCodecs.VAR_INT.encode(buf, p.fortuneLevel());
            buf.writeBoolean(p.autoSmelt());
            ByteBufCodecs.VAR_INT.encode(buf, p.outputModeId());
            buf.writeBoolean(p.clearSelection());
        }
    };

    public static ScepterDestructionConfigPayload of(boolean offhand,
                                                     GoldenScepterItem.DestructionSettings ds,
                                                     boolean clearSelection) {
        return new ScepterDestructionConfigPayload(
                offhand,
                ds.silkTouch(),
                ds.fortuneEnabled(),
                ds.fortuneLevel(),
                ds.autoSmelt(),
                ds.outputMode().id,
                clearSelection);
    }

    public GoldenScepterItem.DestructionSettings applyTo(GoldenScepterItem.DestructionSettings current) {
        GoldenScepterItem.DestructionSettings base = clearSelection ? current.clearSelection() : current;
        return new GoldenScepterItem.DestructionSettings(
                silkTouch,
                fortuneEnabled,
                fortuneLevel,
                autoSmelt,
                GoldenScepterItem.DestructionOutput.byId(outputModeId),
                base.pos1(),
                base.pos2(),
                base.boundContainer());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
