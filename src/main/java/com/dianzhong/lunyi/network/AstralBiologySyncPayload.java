package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralBeehiveData;
import com.dianzhong.lunyi.block.AstralCatalysisData;
import com.dianzhong.lunyi.block.AstralExtractionData;
import com.dianzhong.lunyi.block.AstralMobFarmData;
import com.dianzhong.lunyi.block.AstralNeuralData;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 星渊仪「生物」（无限蜂箱 / 神秘种子库 / 水晶催化 / 工业提取）与「研究」页的服务端 → 客户端实时同步包。 */
public record AstralBiologySyncPayload(
        int containerId,
        int intervalTicks,
        int prodMultiplier,
        boolean combBlockUnlocked,
        boolean autoCentrifugeUnlocked,
        boolean autoCentrifugeEnabled,
        int[] researchProgress,
        long totalBees,
        List<BeeRow> bees,
        int seedIntervalTicks,
        int seedYieldPercent,
        int seedHighestTier,
        int[] seedResearchProgress,
        boolean[] seedTierPresent,
        long totalSeeds,
        List<SeedRow> seeds,
        int[] stargateResearchProgress,
        boolean stargateUnlocked,
        int catalysisIntervalTicks,
        int catalysisYieldMultiplier,
        int[] crystalResearchProgress,
        boolean ae2ltLoaded,
        long totalCrystalBlocks,
        List<CrystalRow> crystals,
        int extractionIntervalTicks,
        int extractionYieldMultiplier,
        int extractionLaserProgress,
        int extractionActiveMask,
        boolean ifeuLoaded,
        int neuralIntervalTicks,
        int neuralYieldMultiplier,
        int neuralHighestTier,
        int[] neuralResearchProgress,
        boolean[] neuralTierPresent,
        int totalNeuralModels,
        List<NeuralRow> neuralModels,
        int mobIntervalTicks,
        int mobYieldMultiplier,
        int mobHighestTier,
        int[] mobResearchProgress,
        long totalMobEggs,
        List<MobRow> mobs
) implements CustomPacketPayload {

    public record BeeRow(
            String key,
            String beeType,
            String displayName,
            int productivityGene,
            long count,
            boolean flowerMatched,
            String flowerHint
    ) {}

    public record SeedRow(
            String seedItemId,
            String essenceItemId,
            String displayName,
            long count,
            boolean outputSeed,
            boolean selfToggleable,
            String outputSummary
    ) {}

    public record CrystalRow(
            String blockItemId,
            String crystalItemId,
            String displayName,
            int count,
            boolean outputToggleable,
            boolean outputMatterBall
    ) {}

    public record NeuralRow(
            String modelId,
            String displayName,
            int count,
            int maxData,
            int nextTierData,
            String tierName,
            int tierColor,
            boolean isMaxTier,
            boolean outputPrediction,
            String outputSummary
    ) {}

    public record MobRow(
            String eggItemId,
            String entityTypeId,
            String displayName,
            int count,
            String outputSummary
    ) {}

    public static final Type<AstralBiologySyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "astral_biology_sync"));

    public static final StreamCodec<FriendlyByteBuf, AstralBiologySyncPayload> STREAM_CODEC =
            StreamCodec.of(AstralBiologySyncPayload::encode, AstralBiologySyncPayload::decode);

    public static AstralBiologySyncPayload empty(int containerId) {
        return new AstralBiologySyncPayload(
                containerId,
                AstralBeehiveData.BASE_INTERVAL_TICKS,
                1,
                false,
                false,
                true,
                new int[AstralBeehiveData.RESEARCH_COUNT],
                0L,
                List.of(),
                AstralSeedVaultData.BASE_INTERVAL_TICKS,
                100,
                -1,
                new int[AstralSeedVaultData.TIER_COUNT],
                new boolean[AstralSeedVaultData.TIER_COUNT],
                0L,
                List.of(),
                new int[AstralResearchData.STARGATE_REQ_COUNT],
                false,
                AstralCatalysisData.BASE_INTERVAL_TICKS,
                1,
                new int[AstralCatalysisData.RESEARCH_COUNT],
                false,
                0L,
                List.of(),
                AstralExtractionData.BASE_INTERVAL_TICKS,
                1,
                0,
                0,
                false,
                AstralNeuralData.BASE_INTERVAL_TICKS,
                1,
                -1,
                new int[AstralNeuralData.TIER_COUNT],
                new boolean[AstralNeuralData.TIER_COUNT],
                0,
                List.of(),
                AstralMobFarmData.BASE_INTERVAL_TICKS,
                1,
                -1,
                new int[AstralMobFarmData.TIER_COUNT],
                0L,
                List.of());
    }

    private static void encode(FriendlyByteBuf buf, AstralBiologySyncPayload p) {
        buf.writeVarInt(p.containerId);
        buf.writeVarInt(p.intervalTicks);
        buf.writeVarInt(p.prodMultiplier);
        buf.writeBoolean(p.combBlockUnlocked);
        buf.writeBoolean(p.autoCentrifugeUnlocked);
        buf.writeBoolean(p.autoCentrifugeEnabled);
        buf.writeVarInt(AstralBeehiveData.RESEARCH_COUNT);
        for (int i = 0; i < AstralBeehiveData.RESEARCH_COUNT; i++) {
            buf.writeVarInt(i < p.researchProgress.length ? p.researchProgress[i] : 0);
        }
        buf.writeVarLong(p.totalBees);
        int count = Math.min(2048, p.bees.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            BeeRow row = p.bees.get(i);
            buf.writeUtf(row.key(), 160);
            buf.writeUtf(row.beeType(), 128);
            buf.writeUtf(row.displayName(), 128);
            buf.writeVarInt(row.productivityGene());
            buf.writeVarLong(row.count());
            buf.writeBoolean(row.flowerMatched());
            buf.writeUtf(row.flowerHint(), 128);
        }

        buf.writeVarInt(p.seedIntervalTicks);
        buf.writeVarInt(p.seedYieldPercent);
        buf.writeVarInt(p.seedHighestTier);
        buf.writeVarInt(AstralSeedVaultData.TIER_COUNT);
        for (int i = 0; i < AstralSeedVaultData.TIER_COUNT; i++) {
            buf.writeVarInt(i < p.seedResearchProgress.length ? p.seedResearchProgress[i] : 0);
            buf.writeBoolean(i < p.seedTierPresent.length && p.seedTierPresent[i]);
        }
        buf.writeVarLong(p.totalSeeds);
        int seedCount = Math.min(2048, p.seeds.size());
        buf.writeVarInt(seedCount);
        for (int i = 0; i < seedCount; i++) {
            SeedRow row = p.seeds.get(i);
            buf.writeUtf(row.seedItemId(), 160);
            buf.writeUtf(row.essenceItemId(), 160);
            buf.writeUtf(row.displayName(), 128);
            buf.writeVarLong(row.count());
            buf.writeBoolean(row.outputSeed());
            buf.writeBoolean(row.selfToggleable());
            buf.writeUtf(row.outputSummary() == null ? "" : row.outputSummary(), 256);
        }

        buf.writeVarInt(AstralResearchData.STARGATE_REQ_COUNT);
        for (int i = 0; i < AstralResearchData.STARGATE_REQ_COUNT; i++) {
            buf.writeVarInt(i < p.stargateResearchProgress.length ? p.stargateResearchProgress[i] : 0);
        }
        buf.writeBoolean(p.stargateUnlocked);

        buf.writeVarInt(p.catalysisIntervalTicks);
        buf.writeVarInt(p.catalysisYieldMultiplier);
        buf.writeVarInt(AstralCatalysisData.RESEARCH_COUNT);
        for (int i = 0; i < AstralCatalysisData.RESEARCH_COUNT; i++) {
            buf.writeVarInt(i < p.crystalResearchProgress.length ? p.crystalResearchProgress[i] : 0);
        }
        buf.writeBoolean(p.ae2ltLoaded);
        buf.writeVarLong(p.totalCrystalBlocks);
        int crystalCount = Math.min(2048, p.crystals.size());
        buf.writeVarInt(crystalCount);
        for (int i = 0; i < crystalCount; i++) {
            CrystalRow row = p.crystals.get(i);
            buf.writeUtf(row.blockItemId(), 160);
            buf.writeUtf(row.crystalItemId(), 160);
            buf.writeUtf(row.displayName(), 128);
            buf.writeVarInt(row.count());
            buf.writeBoolean(row.outputToggleable());
            buf.writeBoolean(row.outputMatterBall());
        }

        buf.writeVarInt(p.extractionIntervalTicks);
        buf.writeVarInt(p.extractionYieldMultiplier);
        buf.writeVarInt(p.extractionLaserProgress);
        buf.writeVarInt(p.extractionActiveMask);
        buf.writeBoolean(p.ifeuLoaded);

        buf.writeVarInt(p.neuralIntervalTicks);
        buf.writeVarInt(p.neuralYieldMultiplier);
        buf.writeVarInt(p.neuralHighestTier);
        buf.writeVarInt(AstralNeuralData.TIER_COUNT);
        for (int i = 0; i < AstralNeuralData.TIER_COUNT; i++) {
            buf.writeVarInt(i < p.neuralResearchProgress.length ? p.neuralResearchProgress[i] : 0);
            buf.writeBoolean(i < p.neuralTierPresent.length && p.neuralTierPresent[i]);
        }
        buf.writeVarInt(p.totalNeuralModels);
        int neuralCount = Math.min(2048, p.neuralModels.size());
        buf.writeVarInt(neuralCount);
        for (int i = 0; i < neuralCount; i++) {
            NeuralRow row = p.neuralModels.get(i);
            buf.writeUtf(row.modelId(), 160);
            buf.writeUtf(row.displayName(), 128);
            buf.writeVarInt(row.count());
            buf.writeVarInt(row.maxData());
            buf.writeVarInt(row.nextTierData());
            buf.writeUtf(row.tierName() == null ? "" : row.tierName(), 64);
            buf.writeInt(row.tierColor());
            buf.writeBoolean(row.isMaxTier());
            buf.writeBoolean(row.outputPrediction());
            buf.writeUtf(row.outputSummary() == null ? "" : row.outputSummary(), 256);
        }

        buf.writeVarInt(p.mobIntervalTicks);
        buf.writeVarInt(p.mobYieldMultiplier);
        buf.writeVarInt(p.mobHighestTier);
        buf.writeVarInt(AstralMobFarmData.TIER_COUNT);
        for (int i = 0; i < AstralMobFarmData.TIER_COUNT; i++) {
            buf.writeVarInt(i < p.mobResearchProgress.length ? p.mobResearchProgress[i] : 0);
        }
        buf.writeVarLong(p.totalMobEggs);
        int mobCount = Math.min(2048, p.mobs.size());
        buf.writeVarInt(mobCount);
        for (int i = 0; i < mobCount; i++) {
            MobRow row = p.mobs.get(i);
            buf.writeUtf(row.eggItemId(), 160);
            buf.writeUtf(row.entityTypeId(), 160);
            buf.writeUtf(row.displayName(), 128);
            buf.writeVarInt(row.count());
            buf.writeUtf(row.outputSummary() == null ? "" : row.outputSummary(), 256);
        }
    }

    private static AstralBiologySyncPayload decode(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        int intervalTicks = buf.readVarInt();
        int prodMultiplier = buf.readVarInt();
        boolean combBlockUnlocked = buf.readBoolean();
        boolean autoCentrifugeUnlocked = buf.readBoolean();
        boolean autoCentrifugeEnabled = buf.readBoolean();
        int researchLen = Math.min(32, Math.max(0, buf.readVarInt()));
        int[] researchProgress = new int[AstralBeehiveData.RESEARCH_COUNT];
        for (int i = 0; i < researchLen; i++) {
            int val = buf.readVarInt();
            if (i < researchProgress.length) {
                researchProgress[i] = val;
            }
        }
        long totalBees = buf.readVarLong();
        int count = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<BeeRow> bees = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String key = buf.readUtf(160);
            String beeType = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            int gene = buf.readVarInt();
            long beeCount = buf.readVarLong();
            boolean flowerMatched = buf.readBoolean();
            String flowerHint = buf.readUtf(128);
            bees.add(new BeeRow(key, beeType, displayName, gene, beeCount, flowerMatched, flowerHint));
        }

        int seedIntervalTicks = buf.readVarInt();
        int seedYieldPercent = buf.readVarInt();
        int seedHighestTier = buf.readVarInt();
        int seedTierLen = Math.min(32, Math.max(0, buf.readVarInt()));
        int[] seedResearchProgress = new int[AstralSeedVaultData.TIER_COUNT];
        boolean[] seedTierPresent = new boolean[AstralSeedVaultData.TIER_COUNT];
        for (int i = 0; i < seedTierLen; i++) {
            int prog = buf.readVarInt();
            boolean present = buf.readBoolean();
            if (i < AstralSeedVaultData.TIER_COUNT) {
                seedResearchProgress[i] = prog;
                seedTierPresent[i] = present;
            }
        }
        long totalSeeds = buf.readVarLong();
        int seedCount = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<SeedRow> seeds = new ArrayList<>(seedCount);
        for (int i = 0; i < seedCount; i++) {
            String seedItemId = buf.readUtf(160);
            String essenceItemId = buf.readUtf(160);
            String displayName = buf.readUtf(128);
            long cnt = buf.readVarLong();
            boolean outputSeed = buf.readBoolean();
            boolean selfToggleable = buf.readBoolean();
            String outputSummary = buf.readUtf(256);
            seeds.add(new SeedRow(seedItemId, essenceItemId, displayName, cnt,
                    outputSeed, selfToggleable, outputSummary));
        }

        int stargateLen = Math.min(16, Math.max(0, buf.readVarInt()));
        int[] stargateResearchProgress = new int[AstralResearchData.STARGATE_REQ_COUNT];
        for (int i = 0; i < stargateLen; i++) {
            int val = buf.readVarInt();
            if (i < stargateResearchProgress.length) {
                stargateResearchProgress[i] = val;
            }
        }
        boolean stargateUnlocked = buf.readBoolean();

        int catalysisIntervalTicks = buf.readVarInt();
        int catalysisYieldMultiplier = buf.readVarInt();
        int crystalResearchLen = Math.min(16, Math.max(0, buf.readVarInt()));
        int[] crystalResearchProgress = new int[AstralCatalysisData.RESEARCH_COUNT];
        for (int i = 0; i < crystalResearchLen; i++) {
            int val = buf.readVarInt();
            if (i < crystalResearchProgress.length) {
                crystalResearchProgress[i] = val;
            }
        }
        boolean ae2ltLoaded = buf.readBoolean();
        long totalCrystalBlocks = buf.readVarLong();
        int crystalCount = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<CrystalRow> crystals = new ArrayList<>(crystalCount);
        for (int i = 0; i < crystalCount; i++) {
            String blockItemId = buf.readUtf(160);
            String crystalItemId = buf.readUtf(160);
            String displayName = buf.readUtf(128);
            int cnt = buf.readVarInt();
            boolean outputToggleable = buf.readBoolean();
            boolean outputMatterBall = buf.readBoolean();
            crystals.add(new CrystalRow(blockItemId, crystalItemId, displayName, cnt,
                    outputToggleable, outputMatterBall));
        }

        int extractionIntervalTicks = buf.readVarInt();
        int extractionYieldMultiplier = buf.readVarInt();
        int extractionLaserProgress = buf.readVarInt();
        int extractionActiveMask = buf.readVarInt();
        boolean ifeuLoaded = buf.readBoolean();

        int neuralIntervalTicks = buf.readVarInt();
        int neuralYieldMultiplier = buf.readVarInt();
        int neuralHighestTier = buf.readVarInt();
        int neuralTierLen = Math.min(16, Math.max(0, buf.readVarInt()));
        int[] neuralResearchProgress = new int[AstralNeuralData.TIER_COUNT];
        boolean[] neuralTierPresent = new boolean[AstralNeuralData.TIER_COUNT];
        for (int i = 0; i < neuralTierLen; i++) {
            int prog = buf.readVarInt();
            boolean present = buf.readBoolean();
            if (i < AstralNeuralData.TIER_COUNT) {
                neuralResearchProgress[i] = prog;
                neuralTierPresent[i] = present;
            }
        }
        int totalNeuralModels = buf.readVarInt();
        int neuralCount = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<NeuralRow> neuralModels = new ArrayList<>(neuralCount);
        for (int i = 0; i < neuralCount; i++) {
            String modelId = buf.readUtf(160);
            String displayName = buf.readUtf(128);
            int cnt = buf.readVarInt();
            int maxData = buf.readVarInt();
            int nextTierData = buf.readVarInt();
            String tierName = buf.readUtf(64);
            int tierColor = buf.readInt();
            boolean isMaxTier = buf.readBoolean();
            boolean outputPrediction = buf.readBoolean();
            String outputSummary = buf.readUtf(256);
            neuralModels.add(new NeuralRow(modelId, displayName, cnt, maxData, nextTierData,
                    tierName, tierColor, isMaxTier, outputPrediction, outputSummary));
        }

        int mobIntervalTicks = buf.readVarInt();
        int mobYieldMultiplier = buf.readVarInt();
        int mobHighestTier = buf.readVarInt();
        int mobTierLen = Math.min(16, Math.max(0, buf.readVarInt()));
        int[] mobResearchProgress = new int[AstralMobFarmData.TIER_COUNT];
        for (int i = 0; i < mobTierLen; i++) {
            int prog = buf.readVarInt();
            if (i < AstralMobFarmData.TIER_COUNT) {
                mobResearchProgress[i] = prog;
            }
        }
        long totalMobEggs = buf.readVarLong();
        int mobCount = Math.min(2048, Math.max(0, buf.readVarInt()));
        List<MobRow> mobs = new ArrayList<>(mobCount);
        for (int i = 0; i < mobCount; i++) {
            String eggItemId = buf.readUtf(160);
            String entityTypeId = buf.readUtf(160);
            String displayName = buf.readUtf(128);
            int cnt = buf.readVarInt();
            String outputSummary = buf.readUtf(256);
            mobs.add(new MobRow(eggItemId, entityTypeId, displayName, cnt, outputSummary));
        }

        return new AstralBiologySyncPayload(
                containerId, intervalTicks, prodMultiplier,
                combBlockUnlocked, autoCentrifugeUnlocked, autoCentrifugeEnabled,
                researchProgress, totalBees, List.copyOf(bees),
                seedIntervalTicks, seedYieldPercent, seedHighestTier,
                seedResearchProgress, seedTierPresent, totalSeeds, List.copyOf(seeds),
                stargateResearchProgress, stargateUnlocked,
                catalysisIntervalTicks, catalysisYieldMultiplier, crystalResearchProgress,
                ae2ltLoaded, totalCrystalBlocks, List.copyOf(crystals),
                extractionIntervalTicks, extractionYieldMultiplier, extractionLaserProgress,
                extractionActiveMask, ifeuLoaded,
                neuralIntervalTicks, neuralYieldMultiplier, neuralHighestTier,
                neuralResearchProgress, neuralTierPresent, totalNeuralModels, List.copyOf(neuralModels),
                mobIntervalTicks, mobYieldMultiplier, mobHighestTier,
                mobResearchProgress, totalMobEggs, List.copyOf(mobs));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
