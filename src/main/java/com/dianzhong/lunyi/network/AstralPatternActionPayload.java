package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 星渊仪样板仓客户端 → 服务端操作包（搜索过滤 / 一键迁移网络样板 / 导入背包样板）。 */
public record AstralPatternActionPayload(int action, String query) implements CustomPacketPayload {
    public static final int ACTION_SET_SEARCH = 0;
    public static final int ACTION_MIGRATE_NETWORK = 1;
    public static final int ACTION_IMPORT_INVENTORY = 2;

    public static final Type<AstralPatternActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_pattern_action"));

    public static final StreamCodec<FriendlyByteBuf, AstralPatternActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, AstralPatternActionPayload::action,
                    ByteBufCodecs.stringUtf8(128), AstralPatternActionPayload::query,
                    AstralPatternActionPayload::new);

    public static AstralPatternActionPayload setSearch(String query) {
        return new AstralPatternActionPayload(ACTION_SET_SEARCH, query == null ? "" : query);
    }

    public static AstralPatternActionPayload migrateNetwork() {
        return new AstralPatternActionPayload(ACTION_MIGRATE_NETWORK, "");
    }

    public static AstralPatternActionPayload importInventory() {
        return new AstralPatternActionPayload(ACTION_IMPORT_INVENTORY, "");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
