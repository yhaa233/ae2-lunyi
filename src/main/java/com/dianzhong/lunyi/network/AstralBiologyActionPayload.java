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
    public static final int ACTION_TOGGLE_SEED_SELF_OUTPUT = 16;
    public static final int ACTION_IMPORT_INV_NEURAL = 17;
    public static final int ACTION_WITHDRAW_NEURAL = 18;
    public static final int ACTION_REMOVE_NEURAL = 19;
    public static final int ACTION_TOGGLE_NEURAL_PREDICTION = 20;
    public static final int ACTION_CONTRIBUTE_NEURAL_RESEARCH = 21;
    public static final int ACTION_IMPORT_INV_MOBS = 22;
    public static final int ACTION_WITHDRAW_MOB = 23;
    public static final int ACTION_REMOVE_MOB = 24;
    public static final int ACTION_CONTRIBUTE_MOB_RESEARCH = 25;
    public static final int ACTION_TOGGLE_CATALYSIS_OUTPUT = 26;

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

    public static AstralBiologyActionPayload toggleCatalysisOutput(String blockItemId) {
        return new AstralBiologyActionPayload(ACTION_TOGGLE_CATALYSIS_OUTPUT, 0,
                blockItemId == null ? "" : blockItemId, false);
    }

    public static AstralBiologyActionPayload contributeCrystalResearch(int researchId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_CRYSTAL_RESEARCH, researchId, "", shift);
    }

    public static AstralBiologyActionPayload contributeExtractionResearch(boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_EXTRACTION_RESEARCH, 0, "", shift);
    }

    public static AstralBiologyActionPayload toggleSeedSelfOutput(String seedItemId) {
        return new AstralBiologyActionPayload(ACTION_TOGGLE_SEED_SELF_OUTPUT, 0,
                seedItemId == null ? "" : seedItemId, false);
    }

    public static AstralBiologyActionPayload importInventoryNeural() {
        return new AstralBiologyActionPayload(ACTION_IMPORT_INV_NEURAL, 0, "", false);
    }

    public static AstralBiologyActionPayload withdrawNeural(String modelId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_WITHDRAW_NEURAL, 0,
                modelId == null ? "" : modelId, shift);
    }

    public static AstralBiologyActionPayload removeNeural(String modelId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_REMOVE_NEURAL, 0,
                modelId == null ? "" : modelId, shift);
    }

    public static AstralBiologyActionPayload toggleNeuralPrediction(String modelId) {
        return new AstralBiologyActionPayload(ACTION_TOGGLE_NEURAL_PREDICTION, 0,
                modelId == null ? "" : modelId, false);
    }

    public static AstralBiologyActionPayload contributeNeuralResearch(int tier, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_NEURAL_RESEARCH, tier, "", shift);
    }

    public static AstralBiologyActionPayload importInventoryMobs() {
        return new AstralBiologyActionPayload(ACTION_IMPORT_INV_MOBS, 0, "", false);
    }

    public static AstralBiologyActionPayload withdrawMob(String eggItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_WITHDRAW_MOB, 0,
                eggItemId == null ? "" : eggItemId, shift);
    }

    public static AstralBiologyActionPayload removeMob(String eggItemId, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_REMOVE_MOB, 0,
                eggItemId == null ? "" : eggItemId, shift);
    }

    public static AstralBiologyActionPayload contributeMobResearch(int tier, boolean shift) {
        return new AstralBiologyActionPayload(ACTION_CONTRIBUTE_MOB_RESEARCH, tier, "", shift);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
