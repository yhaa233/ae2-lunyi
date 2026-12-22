package com.dianzhong.lunyi;

import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 世界级持久化记录：确保每位玩家首次加入该世界时获赠一只作者玩偶（yhaa233），且不重复发放。
 */
public final class AuthorDollGiftData extends SavedData {
    public static final String DATA_NAME = "ae2_lunyi_author_doll_gifts";
    private static final String TAG_PLAYERS = "GiftedPlayers";

    private static final Factory<AuthorDollGiftData> FACTORY =
            new Factory<>(AuthorDollGiftData::new, AuthorDollGiftData::load);

    private final Set<UUID> giftedPlayers = new HashSet<>();

    public static AuthorDollGiftData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    /** 若该玩家尚未在本世界领取过玩偶，则记录并立即发放。 */
    public static void giftIfFirstJoin(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        AuthorDollGiftData data = get(server);
        if (!data.markIfFirstJoin(player.getUUID())) {
            return;
        }
        ItemStack doll = new ItemStack(ModBlocks.YHAA233_DOLL_ITEM.get());
        if (!player.getInventory().add(doll)) {
            player.drop(doll, false);
        }
        player.sendSystemMessage(Component.translatable("message.ae2_lunyi.yhaa233_doll.gift"));
    }

    /** 记录玩家已领取；若是首次加入返回 {@code true}。 */
    public boolean markIfFirstJoin(UUID playerId) {
        if (this.giftedPlayers.add(playerId)) {
            setDirty();
            return true;
        }
        return false;
    }

    public boolean hasReceived(UUID playerId) {
        return this.giftedPlayers.contains(playerId);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (UUID uuid : this.giftedPlayers) {
            list.add(StringTag.valueOf(uuid.toString()));
        }
        tag.put(TAG_PLAYERS, list);
        return tag;
    }

    public static AuthorDollGiftData load(CompoundTag tag, HolderLookup.Provider registries) {
        AuthorDollGiftData data = new AuthorDollGiftData();
        ListTag list = tag.getList(TAG_PLAYERS, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            try {
                data.giftedPlayers.add(UUID.fromString(list.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 跳过损坏条目
            }
        }
        return data;
    }
}
