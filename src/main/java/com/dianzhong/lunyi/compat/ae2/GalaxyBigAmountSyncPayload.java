package com.dianzhong.lunyi.compat.ae2;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 银河之心超大数（> Long.MAX_VALUE）增量同步包（服务端 → 客户端终端）。
 * <p>
 * 仅在未安装引力科技（{@code ae2_gvt}）时启用，避免与引力科技的 {@code BigAmountSync} 重复同步。
 */
public record GalaxyBigAmountSyncPayload(
        int containerId,
        boolean fullReset,
        List<Entry> entries
) implements CustomPacketPayload {
    public record Entry(AEKey key, BigInteger amount) {}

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
            byte[] bytes = e.amount().signum() <= 0 ? new byte[0] : e.amount().toByteArray();
            buf.writeByteArray(bytes);
        }
    }

    private static GalaxyBigAmountSyncPayload decode(RegistryFriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        boolean fullReset = buf.readBoolean();
        int count = Math.min(4096, Math.max(0, buf.readVarInt()));
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            AEKey key = AEKey.readKey(buf);
            byte[] bytes = buf.readByteArray(16384);
            if (key != null) {
                BigInteger amt = bytes.length == 0 ? BigInteger.ZERO : new BigInteger(1, bytes);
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
