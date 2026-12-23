package com.dianzhong.lunyi.network;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/** 客户端 → 服务端：查询目标物品当前库存、样板校验与最大可造量。 */
public record QueryMaxCraftablePayload(
        AEKey targetKey,
        String reserveMode,
        long reserveFixed,
        int reservePercent,
        Map<String, Long> globalReserves
) implements CustomPacketPayload {
    public static final Type<QueryMaxCraftablePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_query_max"));

    public static final StreamCodec<RegistryFriendlyByteBuf, QueryMaxCraftablePayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public QueryMaxCraftablePayload decode(RegistryFriendlyByteBuf buf) {
                    AEKey key = AEKey.readKey(buf);
                    String mode = buf.readUtf(32);
                    long fixed = buf.readVarLong();
                    int pct = buf.readVarInt();
                    int count = Math.min(buf.readVarInt(), 256);
                    Map<String, Long> map = new LinkedHashMap<>(count);
                    for (int i = 0; i < count; i++) {
                        map.put(buf.readUtf(128), buf.readVarLong());
                    }
                    return new QueryMaxCraftablePayload(key, mode, fixed, pct, Map.copyOf(map));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, QueryMaxCraftablePayload value) {
                    AEKey.writeKey(buf, value.targetKey());
                    buf.writeUtf(value.reserveMode() == null ? "none" : value.reserveMode(), 32);
                    buf.writeVarLong(value.reserveFixed());
                    buf.writeVarInt(value.reservePercent());
                    Map<String, Long> map = value.globalReserves() == null ? Map.of() : value.globalReserves();
                    int limit = Math.min(map.size(), 256);
                    buf.writeVarInt(limit);
                    int n = 0;
                    for (var e : map.entrySet()) {
                        if (n++ >= limit) break;
                        buf.writeUtf(e.getKey(), 128);
                        buf.writeVarLong(Math.max(0L, e.getValue()));
                    }
                }
            };

    public StockReservePolicy toPolicy() {
        return StockReservePolicy.of(
                StockReservePolicy.Mode.fromId(reserveMode),
                reserveFixed,
                reservePercent,
                globalReserves
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
