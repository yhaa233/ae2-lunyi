package com.dianzhong.lunyi.network;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/** 客户端 → 服务端：发起无上限符号合成规划请求并生成合成树快照。 */
public record RequestLunyiPlanPayload(
        AEKey targetKey,
        HugeCount requestedAmount,
        boolean restockMode,
        boolean craftLessOnMissing,
        String reserveMode,
        long reserveFixed,
        int reservePercent,
        Map<String, Long> globalReserves,
        String enginePref,
        boolean autoStartIfReady
) implements CustomPacketPayload {
    public static final Type<RequestLunyiPlanPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_request_plan"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RequestLunyiPlanPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public RequestLunyiPlanPayload decode(RegistryFriendlyByteBuf buf) {
                    AEKey key = AEKey.readKey(buf);
                    HugeCount amount = CraftTreeSnapshot.readHugeNonNull(buf);
                    boolean restock = buf.readBoolean();
                    boolean craftLess = buf.readBoolean();
                    String mode = buf.readUtf(32);
                    long fixed = buf.readVarLong();
                    int pct = buf.readVarInt();
                    int count = Math.min(buf.readVarInt(), 256);
                    Map<String, Long> map = new LinkedHashMap<>(count);
                    for (int i = 0; i < count; i++) {
                        map.put(buf.readUtf(128), buf.readVarLong());
                    }
                    String engine = buf.readUtf(32);
                    boolean autoStart = buf.readBoolean();
                    return new RequestLunyiPlanPayload(
                            key, amount, restock, craftLess, mode, fixed, pct, Map.copyOf(map), engine, autoStart);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, RequestLunyiPlanPayload value) {
                    AEKey.writeKey(buf, value.targetKey());
                    CraftTreeSnapshot.writeHuge(buf, value.requestedAmount());
                    buf.writeBoolean(value.restockMode());
                    buf.writeBoolean(value.craftLessOnMissing());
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
                    buf.writeUtf(value.enginePref() == null ? "auto" : value.enginePref(), 32);
                    buf.writeBoolean(value.autoStartIfReady());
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
