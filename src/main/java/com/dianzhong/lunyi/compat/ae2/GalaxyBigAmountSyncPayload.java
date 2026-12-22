package com.dianzhong.lunyi.compat.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 银河之心超大数（> Long.MAX_VALUE / 无上限 {@link HugeCount}）增量同步包（服务端 → 客户端终端）。
 * <p>
 * 采用紧凑符号编码（{@link HugeCount#encode()}），即便是 {@code 1e100000}、{@code 1e100000000} 或
 * {@code 10^((6.02e23)^(6.02e23))} 也仅占用数十字节，永不触发网络字节数组上限。
 */
public record GalaxyBigAmountSyncPayload(
        int containerId,
        boolean fullReset,
        List<Entry> entries
) implements CustomPacketPayload {
    public record Entry(AEKey key, HugeCount amount) {}

    public static final Type<GalaxyBigAmountSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "galaxy_big_amount_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, GalaxyBigAmountSyncPayload> STREAM_CODEC =
            StreamCodec.of(GalaxyBigAmountSyncPayload::encode, GalaxyBigAmountSyncPayload::decode);

    private static void encode(RegistryFriendlyByteBuf buf, GalaxyBigAmountSyncPayload payload) {
        buf.writeVarInt(payload.containerId);
        buf.writeBoolean(payload.fullReset);
        int count = Math.min(4096, payload.entries.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Entry e = payload.entries.get(i);
            AEKey.writeKey(buf, e.key());
            String encoded = e.amount() == null || e.amount().signum() <= 0 ? "" : e.amount().encode();
            buf.writeUtf(encoded, 65536);
        }
    }

    private static GalaxyBigAmountSyncPayload decode(RegistryFriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        boolean fullReset = buf.readBoolean();
        int count = Math.min(4096, Math.max(0, buf.readVarInt()));
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            AEKey key = AEKey.readKey(buf);
            String encoded = buf.readUtf(65536);
            if (key != null) {
                HugeCount amt = HugeCount.ZERO;
                if (!encoded.isEmpty()) {
                    try {
                        amt = HugeCount.decode(encoded);
                    } catch (IllegalArgumentException ignored) {
                        amt = HugeCount.ZERO;
                    }
                }
                entries.add(new Entry(key, amt));
            }
        }
        return new GalaxyBigAmountSyncPayload(containerId, fullReset, List.copyOf(entries));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
