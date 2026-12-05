package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：合成规划结果（缺料 / 校验失败明细）。
 * <p>
 * 客户端收到后打开 AE2 风格的规划界面。
 */
public record CraftPlanPayload(String targetId, long requested, List<Entry> entries)
        implements CustomPacketPayload {

    /** 一条明细：物品、需要、现有、原因（原因非空表示这是错误行）。 */
    public record Entry(String itemId, long need, long have, String reason) {
    }

    public static final Type<CraftPlanPayload> TYPE =
            new Type<>(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    ae2lunyi.MODID, "craft_plan"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CraftPlanPayload> STREAM_CODEC =
            StreamCodec.of(CraftPlanPayload::write, CraftPlanPayload::read);

    private static void write(RegistryFriendlyByteBuf buf, CraftPlanPayload payload) {
        buf.writeUtf(payload.targetId());
        buf.writeVarLong(payload.requested());
        buf.writeVarInt(payload.entries().size());
        for (Entry entry : payload.entries()) {
            buf.writeUtf(entry.itemId());
            buf.writeVarLong(entry.need());
            buf.writeVarLong(entry.have());
            buf.writeUtf(entry.reason() == null ? "" : entry.reason());
        }
    }

    private static CraftPlanPayload read(RegistryFriendlyByteBuf buf) {
        String target = buf.readUtf();
        long requested = buf.readVarLong();
        int size = buf.readVarInt();
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(new Entry(buf.readUtf(), buf.readVarLong(), buf.readVarLong(), buf.readUtf()));
        }
        return new CraftPlanPayload(target, requested, entries);
    }

    @Override
    public Type<CraftPlanPayload> type() {
        return TYPE;
    }
}
