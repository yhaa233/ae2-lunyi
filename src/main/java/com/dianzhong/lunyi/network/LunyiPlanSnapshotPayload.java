package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：下发完整合成树、物料明细、增殖循环与可用核心列表快照。 */
public record LunyiPlanSnapshotPayload(CraftTreeSnapshot snapshot) implements CustomPacketPayload {
    public static final Type<LunyiPlanSnapshotPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_snapshot"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunyiPlanSnapshotPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public LunyiPlanSnapshotPayload decode(RegistryFriendlyByteBuf buf) {
                    return new LunyiPlanSnapshotPayload(CraftTreeSnapshot.readFromBuf(buf));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, LunyiPlanSnapshotPayload value) {
                    CraftTreeSnapshot.writeToBuf(buf, value.snapshot());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
