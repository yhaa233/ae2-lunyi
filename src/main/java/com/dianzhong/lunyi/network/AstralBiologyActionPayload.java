package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 星渊仪「生物」（无限蜂箱 / 神秘种子库 / 水晶催化 / 工业提取）与「研究」页的客户端 → 服务端操作包。 */
public record AstralBiologyActionPayload(
        int action,
        int researchId,
        String beeKey,
        boolean shift
) implements CustomPacketPayload {
    public static final int ACTION_IMPORT_INV_BEES = 1;
    public static final int ACTION_TOGGLE_AUTO_CENTRIFUGE = 2;
    public static final int ACTION_WITHDRAW_BEE_CAGE = 3;
    public static final int ACTION_REMOVE_BEE = 4;
    public static final int ACTION_CONTRIBUTE_RESEARCH = 5;
    public static final int ACTION_IMPORT_INV_SEEDS = 6;
    public static final int ACTION_WITHDRAW_SEED = 7;
    public static final int ACTION_REMOVE_SEED = 8;
    public static final int ACTION_CONTRIBUTE_SEED_RESEARCH = 9;
    public static final int ACTION_CONTRIBUTE_STARGATE_RESEARCH = 10;
    public static final int ACTION_IMPORT_INV_CRYSTALS = 11;
    public static final int ACTION_WITHDRAW_CRYSTAL = 12;
    public static final int ACTION_REMOVE_CRYSTAL = 13;
    public static final int ACTION_CONTRIBUTE_CRYSTAL_RESEARCH = 14;
    public static final int ACTION_CONTRIBUTE_EXTRACTION_RESEARCH = 15;

    public static final Type<AstralBiologyActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_biology_action"));

    public static final StreamCodec<FriendlyByteBuf, AstralBiologyActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, AstralBiologyActionPayload::action,
                    ByteBufCodecs.VAR_INT, AstralBiologyActionPayload::researchId,
                    ByteBufCodecs.stringUtf8(160), AstralBiologyActionPayload::beeKey,
                    ByteBufCodecs.BOOL, AstralBiologyActionPayload::shift,
                    AstralBiologyActionPayload::new);

    public static AstralBiologyActionPayload importInventoryBees() {
        return new AstralBiologyActionPayload(ACTION_IMPORT_INV_BEES, 0, "", false);
    }

    public static AstralBiologyActionPayload toggleAutoCentrifuge() {
        return new AstralBiologyActionPayload(ACTION_TOGGLE_AUTO_CENTRIFUGE, 0, "", false);
    }

    public static AstralBiologyActionPayload withdrawBeeCage(String beeKey) {
        return new AstralBiologyActionPayload(ACTION_WITHDRAW_BEE_CAGE, 0, beeKey == null ? "" : beeKey, false);
    }

    public static AstralBiologyActionPayload removeBee(String beeKey, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_REMOVE_BEE, 0, beeKey == null ? "" : beeKey, shift);
    }

    public static AstralBiologyActionPayload contributeResearch(int researchId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_RESEARCH, researchId, "", shift);
    }

    public static AstralBiologyActionPayload importInventorySeeds() {
        return new AstralBiologyActionPayload(ACTION_IMPORT_INV_SEEDS, 0, "", false);
    }

    public static AstralBiologyActionPayload withdrawSeed(String seedItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_WITHDRAW_SEED, 0, seedItemId == null ? "" : seedItemId, shift);
    }

    public static AstralBiologyActionPayload removeSeed(String seedItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_REMOVE_SEED, 0, seedItemId == null ? "" : seedItemId, shift);
    }

    public static AstralBiologyActionPayload contributeSeedResearch(int tier, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_SEED_RESEARCH, tier, "", shift);
    }

    public static AstralBiologyActionPayload contributeStargateResearch(int reqIndex, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_STARGATE_RESEARCH, reqIndex, "", shift);
    }

    public static AstralBiologyActionPayload importInventoryCrystals() {
        return new AstralBiologyActionPayload(ACTION_IMPORT_INV_CRYSTALS, 0, "", false);
    }

    public static AstralBiologyActionPayload withdrawCrystal(String blockItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_WITHDRAW_CRYSTAL, 0, blockItemId == null ? "" : blockItemId, shift);
    }

    public static AstralBiologyActionPayload removeCrystal(String blockItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_REMOVE_CRYSTAL, 0, blockItemId == null ? "" : blockItemId, shift);
    }

    public static AstralBiologyActionPayload contributeCrystalResearch(int researchId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_CRYSTAL_RESEARCH, researchId, "", shift);
    }

    public static AstralBiologyActionPayload contributeExtractionResearch(boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_EXTRACTION_RESEARCH, 0, "", shift);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
