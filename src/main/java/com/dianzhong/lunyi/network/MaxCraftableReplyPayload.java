package com.dianzhong.lunyi.network;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端 → 客户端：回传目标物品库存、单次产出、样板校验与最大可造量估算（无上限 HugeCount）。 */
public record MaxCraftableReplyPayload(
        AEKey targetKey,
        HugeCount currentStock,
        HugeCount maxCraftable,
        boolean unlimitedCraftable,
        long yieldPerCraft,
        String hostLabel,
        String providerLabel,
        boolean infiniteStock,
        String validationCode,
        String validationNote
) implements CustomPacketPayload {
    public static final Type<MaxCraftableReplyPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "planner_max_reply"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MaxCraftableReplyPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public MaxCraftableReplyPayload decode(RegistryFriendlyByteBuf buf) {
                    return new MaxCraftableReplyPayload(
                            AEKey.readKey(buf),
                            CraftTreeSnapshot.readHugeNonNull(buf),
                            CraftTreeSnapshot.readHugeNonNull(buf),
                            buf.readBoolean(),
                            buf.readVarLong(),
                            buf.readUtf(128),
                            buf.readUtf(128),
                            buf.readBoolean(),
                            buf.readUtf(32),
                            buf.readUtf(256)
                    );
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, MaxCraftableReplyPayload value) {
                    AEKey.writeKey(buf, value.targetKey());
                    CraftTreeSnapshot.writeHuge(buf, value.currentStock());
                    CraftTreeSnapshot.writeHuge(buf, value.maxCraftable());
                    buf.writeBoolean(value.unlimitedCraftable());
                    buf.writeVarLong(value.yieldPerCraft());
                    buf.writeUtf(value.hostLabel() == null ? "" : value.hostLabel(), 128);
                    buf.writeUtf(value.providerLabel() == null ? "" : value.providerLabel(), 128);
                    buf.writeBoolean(value.infiniteStock());
                    buf.writeUtf(value.validationCode() == null ? "OK" : value.validationCode(), 32);
                    buf.writeUtf(value.validationNote() == null ? "" : value.validationNote(), 256);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
