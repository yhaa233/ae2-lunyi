package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.network.AstralResearchSyncPayload;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪全局研究解锁数据（世界级持久化）。
 * <p>
 * 负责记录需要影响世界内合成配方解锁的研究项目，例如「星门跃迁」：
 * <ul>
 *   <li>投入 1 个星霓穹仪主核（{@code ae2_lunyi:prism_core}）；</li>
 *   <li>投入 10 个空间碎片（{@code ae2_lunyi:space_fragment}）；</li>
 *   <li>两项全部完成后解锁「星霓穹仪一键搭建器」（{@code ae2_lunyi:prism_builder}）的制作。</li>
 * </ul>
 */
public final class AstralResearchData extends SavedData {
    public static final String DATA_NAME = "ae2_lunyi_astral_research";

    /** 研究标识：星门跃迁（解锁星霓穹仪一键搭建器制作）。 */
    public static final String RESEARCH_STARGATE_WARP = "stargate_warp";
    public static final ResourceLocation PRISM_BUILDER_ID =
            ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "prism_builder");

    public static final int STARGATE_REQ_PRISM_CORE = 0;
    public static final int STARGATE_REQ_SPACE_FRAGMENT = 1;
    public static final int STARGATE_REQ_COUNT = 2;

    public static final String ITEM_PRISM_CORE = "ae2_lunyi:prism_core";
    public static final String ITEM_SPACE_FRAGMENT = "ae2_lunyi:space_fragment";

    public static final int REQ_PRISM_CORE = 1;
    public static final int REQ_SPACE_FRAGMENT = 10;

    private static final Factory<AstralResearchData> FACTORY =
            new Factory<>(AstralResearchData::new, AstralResearchData::load);

    /** 客户端同步缓存（单机/联机时由服务端通过 {@link AstralResearchSyncPayload} 更新）。 */
    private static volatile boolean clientStargateUnlocked;

    private final int[] stargateProgress = new int[STARGATE_REQ_COUNT];
    private int revision;

    public static AstralResearchData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static String stargateItemId(int reqIndex) {
        return switch (reqIndex) {
            case STARGATE_REQ_PRISM_CORE -> ITEM_PRISM_CORE;
            case STARGATE_REQ_SPACE_FRAGMENT -> ITEM_SPACE_FRAGMENT;
            default -> "";
        };
    }

    public static int stargateMax(int reqIndex) {
        return switch (reqIndex) {
            case STARGATE_REQ_PRISM_CORE -> REQ_PRISM_CORE;
            case STARGATE_REQ_SPACE_FRAGMENT -> REQ_SPACE_FRAGMENT;
            default -> 0;
        };
    }

    /** 检查指定研究在当前世界是否已解锁（支持服务端与客户端）。 */
    public static boolean isResearchUnlocked(@Nullable Level level, String researchId) {
        if (!RESEARCH_STARGATE_WARP.equals(researchId)) {
            return false;
        }
        if (level instanceof ServerLevel serverLevel && serverLevel.getServer() != null) {
            return get(serverLevel.getServer()).isStargateUnlocked();
        }
        if (level != null && level.isClientSide()) {
            return clientStargateUnlocked;
        }
        return false;
    }

    /** 返回产出该物品所需的研究 ID；若无研究门控返回 {@code null}。 */
    @Nullable
    public static String requiredResearchForItem(@Nullable ResourceLocation itemId) {
        if (PRISM_BUILDER_ID.equals(itemId)) {
            return RESEARCH_STARGATE_WARP;
        }
        return null;
    }

    /** 判断某物品在当前世界是否因前置研究未完成而被锁定禁止制作或 AE2 下单。 */
    public static boolean isItemResearchLocked(@Nullable Level level, @Nullable ResourceLocation itemId) {
        String req = requiredResearchForItem(itemId);
        return req != null && !isResearchUnlocked(level, req);
    }

    /** 判断物品 ID 字符串在当前客户端/世界是否受未解锁研究门控。 */
    public static boolean isItemResearchLockedClient(@Nullable String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return false;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        String req = requiredResearchForItem(rl);
        return RESEARCH_STARGATE_WARP.equals(req) && !clientStargateUnlocked;
    }

    public static boolean isClientStargateUnlocked() {
        return clientStargateUnlocked;
    }

    public static void setClientStargateUnlocked(boolean unlocked) {
        clientStargateUnlocked = unlocked;
    }

    public static void clearClientState() {
        clientStargateUnlocked = false;
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null || player.getServer() == null) {
            return;
        }
        AstralResearchData data = get(player.getServer());
        PacketDistributor.sendToPlayer(player, new AstralResearchSyncPayload(data.isStargateUnlocked()));
    }

    public static void syncToAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        AstralResearchData data = get(server);
        PacketDistributor.sendToAllPlayers(new AstralResearchSyncPayload(data.isStargateUnlocked()));
    }

    public int stargateProgress(int reqIndex) {
        if (reqIndex < 0 || reqIndex >= STARGATE_REQ_COUNT) {
            return 0;
        }
        return this.stargateProgress[reqIndex];
    }

    public int[] stargateProgressSnapshot() {
        return this.stargateProgress.clone();
    }

    public int stargateRemaining(int reqIndex) {
        return Math.max(0, stargateMax(reqIndex) - stargateProgress(reqIndex));
    }

    /** 向星门跃迁研究的指定材料条目投入数量，返回实际消耗数量。 */
    public int addStargateProgress(int reqIndex, int amount) {
        if (reqIndex < 0 || reqIndex >= STARGATE_REQ_COUNT || amount <= 0) {
            return 0;
        }
        int remaining = stargateRemaining(reqIndex);
        if (remaining <= 0) {
            return 0;
        }
        int used = Math.min(remaining, amount);
        this.stargateProgress[reqIndex] += used;
        this.revision++;
        setDirty();
        return used;
    }

    public boolean isStargateUnlocked() {
        return this.stargateProgress[STARGATE_REQ_PRISM_CORE] >= REQ_PRISM_CORE
                && this.stargateProgress[STARGATE_REQ_SPACE_FRAGMENT] >= REQ_SPACE_FRAGMENT;
    }

    public int revision() {
        return this.revision;
    }

    public static AstralResearchData load(CompoundTag tag, HolderLookup.Provider registries) {
        AstralResearchData data = new AstralResearchData();
        int[] saved = tag.getIntArray("stargateProgress");
        for (int i = 0; i < Math.min(STARGATE_REQ_COUNT, saved.length); i++) {
            data.stargateProgress[i] = Math.max(0, Math.min(stargateMax(i), saved[i]));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putIntArray("stargateProgress", this.stargateProgress);
        return tag;
    }
}
