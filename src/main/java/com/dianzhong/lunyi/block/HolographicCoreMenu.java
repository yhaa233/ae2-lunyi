package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge;
import com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge;
import com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge;
import com.dianzhong.lunyi.compat.mobs.MobEggLootBridge;
import com.dianzhong.lunyi.compat.neural.HostileNeuralBridge;
import com.dianzhong.lunyi.compat.seeds.GrowableSeedBridge;
import com.dianzhong.lunyi.compat.seeds.MysticalAgricultureBridge;
import com.dianzhong.lunyi.network.AstralBiologyActionPayload;
import com.dianzhong.lunyi.network.AstralBiologySyncPayload;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModMenus;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 全息矩阵核心交互菜单。
 * <p>
 * 支持以下顶部标签页：
 * <ul>
 *   <li>{@link #TAB_OVERVIEW}（星渊仪）：ME 网络遥测、六面连线状态与 3D 旋转地球主视口</li>
 *   <li>{@link #TAB_PATTERNS}（样板）：AE2 风格无限翻页样板仓，带实时搜索与一键校验迁移网络样板</li>
 *   <li>{@link #TAB_BIOLOGY}（生物，仅在安装丰产蜜蜂时加载）：无限容量模拟蜂箱与共享花库</li>
 *   <li>{@link #TAB_RESEARCH}（研究）：安装丰产蜜蜂时提供速度/蜜脾块/产量/自动离心研究，未安装时保持预留页</li>
 * </ul>
 */
public final class HolographicCoreMenu extends AbstractContainerMenu {
    public static final int TAB_OVERVIEW = 0;
    public static final int TAB_PATTERNS = 1;
    public static final int TAB_RESEARCH = 2;
    public static final int TAB_BIOLOGY = 3;

    public static final int SUBTAB_BEES = 0;
    public static final int SUBTAB_SEEDS = 1;
    public static final int SUBTAB_STARGATE = 2;
    public static final int SUBTAB_CATALYSIS = 3;
    public static final int SUBTAB_EXTRACTION = 4;
    public static final int SUBTAB_NEURAL = 5;
    public static final int SUBTAB_MOBS = 6;

    public static final int CORE_SLOT_BEES = 0;
    public static final int CORE_SLOT_SEEDS = 1;
    public static final int CORE_SLOT_CATALYSIS = 2;
    public static final int CORE_SLOT_EXTRACTION = 3;
    public static final int CORE_SLOT_NEURAL = 4;
    public static final int CORE_SLOT_MOBS = 5;

    public static final int BTN_TAB_OVERVIEW = 0;
    public static final int BTN_TAB_PATTERNS = 1;
    public static final int BTN_TAB_RESEARCH = 2;
    public static final int BTN_TAB_BIOLOGY = 3;
    public static final int BTN_PREV_PAGE = 10;
    public static final int BTN_NEXT_PAGE = 11;
    public static final int BTN_FLOWER_PREV = 12;
    public static final int BTN_FLOWER_NEXT = 13;
    public static final int BTN_BIO_BEES = 20;
    public static final int BTN_BIO_SEEDS = 21;
    public static final int BTN_RESEARCH_BEES = 22;
    public static final int BTN_RESEARCH_SEEDS = 23;
    public static final int BTN_RESEARCH_STARGATE = 24;
    public static final int BTN_BIO_CATALYSIS = 25;
    public static final int BTN_BIO_EXTRACTION = 26;
    public static final int BTN_RESEARCH_CRYSTAL = 27;
    public static final int BTN_RESEARCH_EXTRACTION = 28;
    public static final int BTN_BIO_NEURAL = 29;
    public static final int BTN_DISMANTLE = 30;
    public static final int BTN_RESEARCH_NEURAL = 31;
    public static final int BTN_BIO_MOBS = 32;
    public static final int BTN_RESEARCH_MOBS = 33;

    public static final int VAULT_COLS = 9;
    public static final int VAULT_ROWS = 4;
    public static final int PAGE_SIZE = VAULT_COLS * VAULT_ROWS;
    public static final int VAULT_X = 14;
    public static final int VAULT_Y = 46;
    public static final int INV_X = 14;
    public static final int INV_Y = 136;
    public static final int HOTBAR_Y = 194;

    public static final int BEE_INPUT_X = 14;
    public static final int BEE_INPUT_Y = 51;
    public static final int SEED_INPUT_X = 14;
    public static final int SEED_INPUT_Y = 51;
    public static final int CATALYSIS_INPUT_X = 14;
    public static final int CATALYSIS_INPUT_Y = 51;
    public static final int NEURAL_INPUT_X = 14;
    public static final int NEURAL_INPUT_Y = 51;
    public static final int MOB_INPUT_X = 14;
    public static final int MOB_INPUT_Y = 51;
    public static final int FLOWER_COLS = 9;
    public static final int FLOWER_ROWS = 2;
    public static final int FLOWER_PAGE_SIZE = FLOWER_COLS * FLOWER_ROWS;
    public static final int FLOWER_X = 14;
    public static final int FLOWER_Y = 84;
    public static final int EXTRACT_X = 14;
    public static final int EXTRACT_Y = 84;

    private static final int PLAYER_SLOT_START = PAGE_SIZE;
    private static final int PLAYER_SLOT_END = PAGE_SIZE + 36;
    private static final int BEE_INPUT_SLOT_INDEX = PLAYER_SLOT_END;
    private static final int FLOWER_SLOT_START = BEE_INPUT_SLOT_INDEX + 1;
    private static final int FLOWER_SLOT_END = FLOWER_SLOT_START + FLOWER_PAGE_SIZE;
    public static final int SEED_INPUT_SLOT_INDEX = FLOWER_SLOT_END;
    public static final int MYSTERY_X = 35, MYSTERY_Y = 51;
    public static final int BEE_CORE_SLOT = SEED_INPUT_SLOT_INDEX + 1;
    public static final int SEED_CORE_SLOT = BEE_CORE_SLOT + 1;
    public static final int CATALYSIS_INPUT_SLOT_INDEX = SEED_CORE_SLOT + 1;
    public static final int CATALYSIS_CORE_SLOT = CATALYSIS_INPUT_SLOT_INDEX + 1;
    public static final int EXTRACTION_CORE_SLOT = CATALYSIS_CORE_SLOT + 1;
    public static final int EXTRACTION_SLOT_START = EXTRACTION_CORE_SLOT + 1;
    public static final int EXTRACTION_SLOT_END = EXTRACTION_SLOT_START + AstralExtractionData.CATALYST_SLOTS;
    public static final int NEURAL_INPUT_SLOT_INDEX = EXTRACTION_SLOT_END;
    public static final int NEURAL_CORE_SLOT = NEURAL_INPUT_SLOT_INDEX + 1;
    public static final int MOB_INPUT_SLOT_INDEX = NEURAL_CORE_SLOT + 1;
    public static final int MOB_CORE_SLOT = MOB_INPUT_SLOT_INDEX + 1;

    public static final int DATA_STATUS = 0;
    public static final int DATA_SIDE_MASK = 1;
    public static final int DATA_CONNECTIONS = 2;
    public static final int DATA_GRID_NODES = 3;
    public static final int DATA_INTEGRATED = 4;
    public static final int DATA_ENERGY_PERCENT = 5;
    public static final int DATA_CPU_COUNT = 6;
    public static final int DATA_ACTIVE_TAB = 7;
    public static final int DATA_PAGE = 8;
    public static final int DATA_TOTAL_PATTERNS = 9;
    public static final int DATA_FILTERED_PATTERNS = 10;
    public static final int DATA_TOTAL_PAGES = 11;
    public static final int DATA_FLOWER_PAGE = 12;
    public static final int DATA_FLOWER_TOTAL_PAGES = 13;
    public static final int DATA_PB_LOADED = 14;
    public static final int DATA_MA_LOADED = 15;
    public static final int DATA_BIO_SUBTAB = 16;
    public static final int DATA_RESEARCH_SUBTAB = 17;
    public static final int DATA_CRYSTAL_LOADED = 18;
    public static final int DATA_IF_LOADED = 19;
    public static final int DATA_AE2LT_LOADED = 20;
    public static final int DATA_IFEU_LOADED = 21;
    public static final int DATA_HNN_LOADED = 22;
    public static final int DATA_COUNT = 23;

    private final ContainerLevelAccess access;
    private final BlockPos corePos;
    private final BlockPos interactionPos;
    @Nullable
    private final HolographicCoreBlock.Core serverCore;
    @Nullable
    private final AstralProjectorBlock.Projector serverProjector;
    @Nullable
    private final ServerPlayer viewer;
    @Nullable
    private final Level menuLevel;
    private final ContainerData data;
    private final VaultView vaultView;
    private final BeeInputContainer beeInputContainer;
    private final FlowerView flowerView;
    private final SeedInputContainer seedInputContainer;
    private final CatalysisInputContainer catalysisInputContainer;
    private final NeuralInputContainer neuralInputContainer;
    private final MobInputContainer mobInputContainer;
    private String searchQuery = "";
    private int cachedSearchPatternVersion = -1;
    private final List<com.dianzhong.lunyi.client.PinyinSearch.Target> cachedSearchTargets = new ArrayList<>();
    private int lastSyncedPatternVersion = -1;
    private int lastSyncedFlowerRevision = -1;
    private int lastSyncedBeehiveRevision = -1;
    private int lastSyncedSeedVaultRevision = -1;
    private int lastSyncedCatalysisRevision = -1;
    private int lastSyncedExtractionRevision = -1;
    private int lastSyncedNeuralRevision = -1;
    private int lastSyncedMobFarmRevision = -1;
    private int lastBeeYield, lastSeedYield, lastCatalysisYield, lastExtractionYield, lastNeuralYield, lastMobFarmYield;
    private int lastSyncedStargateRevision = -1;
    private AstralBiologySyncPayload biologyState;

    public HolographicCoreMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.readBlockPos(), BlockPos.ZERO, null, createClientData());
    }

    private static ContainerData createClientData() {
        SimpleContainerData d = new SimpleContainerData(DATA_COUNT);
        boolean pb = ProductiveBeesHiveBridge.isLoaded();
        boolean ma = MysticalAgricultureBridge.isLoaded();
        boolean crystal = CrystalCatalysisBridge.isAvailable();
        boolean indf = IndustrialForegoingBridge.isLoaded();
        boolean ae2lt = CrystalCatalysisBridge.isAe2ltLoaded();
        boolean ifeu = IndustrialForegoingBridge.isIfeuLoaded();
        boolean hnn = HostileNeuralBridge.isLoaded();
        d.set(DATA_PB_LOADED, pb ? 1 : 0);
        d.set(DATA_MA_LOADED, ma ? 1 : 0);
        d.set(DATA_CRYSTAL_LOADED, crystal ? 1 : 0);
        d.set(DATA_IF_LOADED, indf ? 1 : 0);
        d.set(DATA_AE2LT_LOADED, ae2lt ? 1 : 0);
        d.set(DATA_IFEU_LOADED, ifeu ? 1 : 0);
        d.set(DATA_HNN_LOADED, hnn ? 1 : 0);
        int defaultBioSub = pb ? SUBTAB_BEES : SUBTAB_SEEDS;
        int defaultResearchSub = pb ? SUBTAB_BEES : SUBTAB_SEEDS;
        d.set(DATA_BIO_SUBTAB, defaultBioSub);
        d.set(DATA_RESEARCH_SUBTAB, defaultResearchSub);
        d.set(DATA_TOTAL_PAGES, 1);
        d.set(DATA_FLOWER_TOTAL_PAGES, 1);
        return d;
    }

    public HolographicCoreMenu(int containerId, Inventory playerInventory, HolographicCoreBlock.Core core) {
        this(containerId, playerInventory, core, core.getBlockPos());
    }

    public HolographicCoreMenu(int containerId, Inventory playerInventory, HolographicCoreBlock.Core core,
                               BlockPos interactionPos) {
        this(containerId, playerInventory, core.getBlockPos(), interactionPos, core,
                new SimpleContainerData(DATA_COUNT));
    }

    HolographicCoreMenu(int containerId, Inventory playerInventory, BlockPos corePos,
                        @Nullable HolographicCoreBlock.Core serverCore, ContainerData data) {
        this(containerId, playerInventory, corePos, corePos, serverCore, data);
    }

    HolographicCoreMenu(int containerId, Inventory playerInventory, BlockPos corePos, BlockPos interactionPos,
                        @Nullable HolographicCoreBlock.Core serverCore, ContainerData data) {
        super(ModMenus.HOLOGRAPHIC_CORE.get(), containerId);
        this.corePos = corePos.immutable();
        this.interactionPos = interactionPos.immutable();
        this.serverCore = serverCore;
        this.serverProjector = serverCore == null ? null : serverCore.findProjector();
        this.viewer = playerInventory != null && playerInventory.player instanceof ServerPlayer sp ? sp : null;
        this.menuLevel = serverCore != null && serverCore.getLevel() != null
                ? serverCore.getLevel()
                : (playerInventory != null && playerInventory.player != null ? playerInventory.player.level() : null);
        this.access = serverCore != null && serverCore.getLevel() != null
                ? ContainerLevelAccess.create(serverCore.getLevel(), this.corePos)
                : ContainerLevelAccess.NULL;
        this.data = data;
        this.vaultView = new VaultView();
        this.beeInputContainer = new BeeInputContainer();
        this.flowerView = new FlowerView();
        this.seedInputContainer = new SeedInputContainer();
        this.catalysisInputContainer = new CatalysisInputContainer();
        this.neuralInputContainer = new NeuralInputContainer();
        this.mobInputContainer = new MobInputContainer();
        this.biologyState = AstralBiologySyncPayload.empty(containerId);

        // 0..35：星渊仪样板仓当前页（9×4）
        for (int row = 0; row < VAULT_ROWS; row++) {
            for (int col = 0; col < VAULT_COLS; col++) {
                this.addSlot(new PatternVaultSlot(this.vaultView, col + row * VAULT_COLS,
                        VAULT_X + col * 18, VAULT_Y + row * 18));
            }
        }
        // 36..62：玩家背包（9×3）
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new TabbedPlayerSlot(playerInventory, col + row * 9 + 9,
                        INV_X + col * 18, INV_Y + row * 18));
            }
        }
        // 63..71：玩家快捷栏（9）
        for (int col = 0; col < 9; col++) {
            this.addSlot(new TabbedPlayerSlot(playerInventory, col, INV_X + col * 18, HOTBAR_Y));
        }
        // 72：蜜蜂投入槽（刷怪蛋 / 装有蜜蜂的蜜蜂笼）
        this.addSlot(new BeeInputSlot(this.beeInputContainer, 0, BEE_INPUT_X, BEE_INPUT_Y));
        // 73..90：共享花库当前页（9×2）
        for (int row = 0; row < FLOWER_ROWS; row++) {
            for (int col = 0; col < FLOWER_COLS; col++) {
                this.addSlot(new FlowerSlot(this.flowerView, col + row * FLOWER_COLS,
                        FLOWER_X + col * 18, FLOWER_Y + row * 18));
            }
        }
        // 91：神秘农业种子投入槽
        this.addSlot(new SeedInputSlot(this.seedInputContainer, 0, SEED_INPUT_X, SEED_INPUT_Y));
        var cores = serverProjector == null ? new SimpleContainer(6) : serverProjector.mysteryCores;
        this.addSlot(new MysterySlot(cores, CORE_SLOT_BEES));
        this.addSlot(new MysterySlot(cores, CORE_SLOT_SEEDS));
        // 94：水晶催化投入槽
        this.addSlot(new CatalysisInputSlot(this.catalysisInputContainer, 0, CATALYSIS_INPUT_X, CATALYSIS_INPUT_Y));
        // 95..96：催化与提取模块的迷核槽
        this.addSlot(new MysterySlot(cores, CORE_SLOT_CATALYSIS));
        this.addSlot(new MysterySlot(cores, CORE_SLOT_EXTRACTION));
        // 97..114：工业先锋提取催化槽（9×2）
        var extractCatalysts = serverProjector == null
                ? new SimpleContainer(AstralExtractionData.CATALYST_SLOTS)
                : serverProjector.getExtraction().catalysts();
        for (int row = 0; row < AstralExtractionData.CATALYST_ROWS; row++) {
            for (int col = 0; col < AstralExtractionData.CATALYST_COLS; col++) {
                this.addSlot(new ExtractionCatalystSlot(extractCatalysts, col + row * AstralExtractionData.CATALYST_COLS,
                        EXTRACT_X + col * 18, EXTRACT_Y + row * 18));
            }
        }
        // 115：敌对神经网络数据模型投入槽
        this.addSlot(new NeuralInputSlot(this.neuralInputContainer, 0, NEURAL_INPUT_X, NEURAL_INPUT_Y));
        // 116：模拟模块迷核槽
        this.addSlot(new MysterySlot(cores, CORE_SLOT_NEURAL));
        // 117：生灵刷怪蛋投入槽
        this.addSlot(new MobInputSlot(this.mobInputContainer, 0, MOB_INPUT_X, MOB_INPUT_Y));
        // 118：生灵模块迷核槽
        this.addSlot(new MysterySlot(cores, CORE_SLOT_MOBS));

        if (this.data.get(DATA_TOTAL_PAGES) <= 0) {
            this.data.set(DATA_TOTAL_PAGES, 1);
        }
        if (this.data.get(DATA_FLOWER_TOTAL_PAGES) <= 0) {
            this.data.set(DATA_FLOWER_TOTAL_PAGES, 1);
        }
        this.syncFromCore();
        this.reloadVaultPage();
        this.reloadFlowerPage();
        this.addDataSlots(this.data);
    }

    private void syncFromCore() {
        if (this.serverCore == null) {
            return;
        }
        Ae2Compat.HolographicCoreNetworkSnapshot snap = this.serverCore.networkSnapshot();
        this.data.set(DATA_STATUS, snap.status());
        this.data.set(DATA_SIDE_MASK, snap.connectedSidesMask());
        this.data.set(DATA_CONNECTIONS, snap.connectionCount());
        this.data.set(DATA_GRID_NODES, snap.gridNodeCount());
        this.data.set(DATA_INTEGRATED, this.serverCore.isIntegrated() ? 1 : 0);
        this.data.set(DATA_ENERGY_PERCENT, snap.energyPercent());
        this.data.set(DATA_CPU_COUNT, snap.cpuCount());
        this.data.set(DATA_PB_LOADED, ProductiveBeesHiveBridge.isLoaded() ? 1 : 0);
        this.data.set(DATA_MA_LOADED, MysticalAgricultureBridge.isLoaded() ? 1 : 0);
        this.data.set(DATA_CRYSTAL_LOADED, CrystalCatalysisBridge.isAvailable() ? 1 : 0);
        this.data.set(DATA_IF_LOADED, IndustrialForegoingBridge.isLoaded() ? 1 : 0);
        this.data.set(DATA_AE2LT_LOADED, CrystalCatalysisBridge.isAe2ltLoaded() ? 1 : 0);
        this.data.set(DATA_IFEU_LOADED, IndustrialForegoingBridge.isIfeuLoaded() ? 1 : 0);
        this.data.set(DATA_HNN_LOADED, HostileNeuralBridge.isLoaded() ? 1 : 0);

        if (this.serverProjector != null) {
            int ver = this.serverProjector.getPatternVersion();
            if (ver != this.lastSyncedPatternVersion) {
                this.lastSyncedPatternVersion = ver;
                this.reloadVaultPage();
            }
            boolean ae2ltLoaded = isAe2ltLoaded();
            int beeYield = serverProjector.beeYield();
            int seedYield = serverProjector.seedYield();
            int catYield = serverProjector.catalysisYield(ae2ltLoaded);
            int extYield = serverProjector.extractionYield();
            int neuralYield = serverProjector.neuralYield();
            int mobYield = serverProjector.mobFarmYield();
            boolean needBioSync = beeYield != lastBeeYield || seedYield != lastSeedYield
                    || catYield != lastCatalysisYield || extYield != lastExtractionYield
                    || neuralYield != lastNeuralYield || mobYield != lastMobFarmYield;
            lastBeeYield = beeYield;
            lastSeedYield = seedYield;
            lastCatalysisYield = catYield;
            lastExtractionYield = extYield;
            lastNeuralYield = neuralYield;
            lastMobFarmYield = mobYield;
            if (isProductiveBeesAvailable()) {
                AstralBeehiveData hive = this.serverProjector.getBeehive();
                if (hive.flowerRevision() != this.lastSyncedFlowerRevision) {
                    this.lastSyncedFlowerRevision = hive.flowerRevision();
                    this.reloadFlowerPage();
                }
                if (hive.revision() != this.lastSyncedBeehiveRevision) {
                    this.lastSyncedBeehiveRevision = hive.revision();
                    needBioSync = true;
                }
            }
            {
                AstralSeedVaultData vault = this.serverProjector.getSeedVault();
                if (vault.revision() != this.lastSyncedSeedVaultRevision) {
                    this.lastSyncedSeedVaultRevision = vault.revision();
                    needBioSync = true;
                }
            }
            if (isCrystalCatalysisAvailable()) {
                AstralCatalysisData cat = this.serverProjector.getCatalysis();
                if (cat.revision() != this.lastSyncedCatalysisRevision) {
                    this.lastSyncedCatalysisRevision = cat.revision();
                    needBioSync = true;
                }
            }
            if (isIndustrialForegoingAvailable()) {
                AstralExtractionData ext = this.serverProjector.getExtraction();
                if (ext.revision() != this.lastSyncedExtractionRevision) {
                    this.lastSyncedExtractionRevision = ext.revision();
                    needBioSync = true;
                }
            }
            if (isHostileNeuralAvailable()) {
                AstralNeuralData neural = this.serverProjector.getNeural();
                if (neural.revision() != this.lastSyncedNeuralRevision) {
                    this.lastSyncedNeuralRevision = neural.revision();
                    needBioSync = true;
                }
            }
            {
                AstralMobFarmData mobFarm = this.serverProjector.getMobFarm();
                if (mobFarm.revision() != this.lastSyncedMobFarmRevision) {
                    this.lastSyncedMobFarmRevision = mobFarm.revision();
                    needBioSync = true;
                }
            }
            if (this.serverCore.getLevel() instanceof ServerLevel serverLevel && serverLevel.getServer() != null) {
                AstralResearchData research = AstralResearchData.get(serverLevel.getServer());
                if (research.revision() != this.lastSyncedStargateRevision) {
                    this.lastSyncedStargateRevision = research.revision();
                    needBioSync = true;
                }
            }
            if (needBioSync) {
                this.sendBiologySyncToViewer();
            }
        }
    }

    @Override
    public void broadcastChanges() {
        this.syncFromCore();
        super.broadcastChanges();
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        this.clearContainer(player, this.beeInputContainer);
        this.clearContainer(player, this.seedInputContainer);
        this.clearContainer(player, this.catalysisInputContainer);
        this.clearContainer(player, this.neuralInputContainer);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        switch (id) {
            case BTN_TAB_OVERVIEW -> {
                this.data.set(DATA_ACTIVE_TAB, TAB_OVERVIEW);
                if (!player.level().isClientSide()) {
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_TAB_PATTERNS -> {
                this.data.set(DATA_ACTIVE_TAB, TAB_PATTERNS);
                if (!player.level().isClientSide()) {
                    this.reloadVaultPage();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_TAB_RESEARCH -> {
                this.data.set(DATA_ACTIVE_TAB, TAB_RESEARCH);
                this.data.set(DATA_RESEARCH_SUBTAB, this.researchSubTab());
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_TAB_BIOLOGY -> {
                if (!isAnyBiologyModAvailable()) {
                    return false;
                }
                this.data.set(DATA_ACTIVE_TAB, TAB_BIOLOGY);
                this.data.set(DATA_BIO_SUBTAB, this.bioSubTab());
                if (!player.level().isClientSide()) {
                    if (isProductiveBeesAvailable()) {
                        this.reloadFlowerPage();
                    }
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_BEES -> {
                if (!isProductiveBeesAvailable()) {
                    return false;
                }
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_BEES);
                if (!player.level().isClientSide()) {
                    this.reloadFlowerPage();
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_SEEDS -> {
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_SEEDS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_CATALYSIS -> {
                if (!isCrystalCatalysisAvailable()) {
                    return false;
                }
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_CATALYSIS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_EXTRACTION -> {
                if (!isIndustrialForegoingAvailable()) {
                    return false;
                }
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_EXTRACTION);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_NEURAL -> {
                if (!isHostileNeuralAvailable()) {
                    return false;
                }
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_NEURAL);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_BIO_MOBS -> {
                this.data.set(DATA_BIO_SUBTAB, SUBTAB_MOBS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_BEES -> {
                if (!isProductiveBeesAvailable()) {
                    return false;
                }
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_BEES);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_SEEDS -> {
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_SEEDS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_CRYSTAL -> {
                if (!isCrystalCatalysisAvailable()) {
                    return false;
                }
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_CATALYSIS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_EXTRACTION -> {
                if (!isIndustrialForegoingAvailable()) {
                    return false;
                }
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_EXTRACTION);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_NEURAL -> {
                if (!isHostileNeuralAvailable()) {
                    return false;
                }
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_NEURAL);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_MOBS -> {
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_MOBS);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_RESEARCH_STARGATE -> {
                this.data.set(DATA_RESEARCH_SUBTAB, SUBTAB_STARGATE);
                if (!player.level().isClientSide()) {
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return true;
            }
            case BTN_PREV_PAGE -> {
                int page = this.page();
                if (page > 0) {
                    this.data.set(DATA_PAGE, page - 1);
                    if (!player.level().isClientSide()) {
                        this.reloadVaultPage();
                        this.broadcastChanges();
                    }
                    return true;
                }
                return false;
            }
            case BTN_NEXT_PAGE -> {
                int page = this.page();
                int totalPages = Math.max(1, this.totalPages());
                if (page + 1 < totalPages) {
                    this.data.set(DATA_PAGE, page + 1);
                    if (!player.level().isClientSide()) {
                        this.reloadVaultPage();
                        this.broadcastChanges();
                    }
                    return true;
                }
                return false;
            }
            case BTN_FLOWER_PREV -> {
                if (!isProductiveBeesAvailable()) {
                    return false;
                }
                int page = this.flowerPage();
                if (page > 0) {
                    this.data.set(DATA_FLOWER_PAGE, page - 1);
                    if (!player.level().isClientSide()) {
                        this.reloadFlowerPage();
                        this.broadcastChanges();
                    }
                    return true;
                }
                return false;
            }
            case BTN_FLOWER_NEXT -> {
                if (!isProductiveBeesAvailable()) {
                    return false;
                }
                int page = this.flowerPage();
                int totalPages = Math.max(1, this.flowerTotalPages());
                if (page + 1 < totalPages) {
                    this.data.set(DATA_FLOWER_PAGE, page + 1);
                    if (!player.level().isClientSide()) {
                        this.reloadFlowerPage();
                        this.broadcastChanges();
                    }
                    return true;
                }
                return false;
            }
            case BTN_DISMANTLE -> {
                if (player.level().isClientSide() || !(player instanceof ServerPlayer sp) || sp.isSpectator()) {
                    return false;
                }
                if (this.serverCore == null || !this.serverCore.isIntegrated() || this.serverProjector == null) {
                    sp.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.dismantle_not_formed")
                            .withStyle(ChatFormatting.RED), true);
                    return false;
                }
                boolean ok = this.serverProjector.dismantleToAe(sp);
                if (ok) {
                    sp.closeContainer();
                }
                return ok;
            }
            default -> {
                return false;
            }
        }
    }

    public void setSearchQuery(String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals(this.searchQuery)) {
            return;
        }
        this.searchQuery = normalized;
        this.data.set(DATA_PAGE, 0);
        this.reloadVaultPage();
        this.broadcastChanges();
    }

    public void migrateNetworkPatterns(Player player) {
        if (player.level().isClientSide()) {
            return;
        }
        if (this.serverCore == null || !this.serverCore.isIntegrated() || this.serverProjector == null) {
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.not_formed")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        Ae2Compat.MigrationResult res = Ae2Compat.migrateAstralPatterns(
                player.level(), this.serverCore, this.serverProjector);
        if (!res.networkConnected()) {
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.no_network")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        this.reloadVaultPage();
        this.broadcastChanges();
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.migrated",
                res.migrated(), res.skippedDuplicate(), res.skippedInvalid())
                .withStyle(res.migrated() > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    public void importInventoryPatterns(Player player) {
        if (player.level().isClientSide()) {
            return;
        }
        if (this.serverCore == null || !this.serverCore.isIntegrated() || this.serverProjector == null) {
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.not_formed")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        List<ItemStack> dest = this.serverProjector.getPatterns();
        Set<String> seen = Ae2Compat.collectPatternSignatures(player.level(), dest);
        int imported = 0;
        int duplicate = 0;
        int invalid = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !Ae2Compat.isEncodedPattern(stack)) {
                continue;
            }
            String fp = Ae2Compat.validateAstralPattern(player.level(), stack);
            if (fp == null) {
                invalid++;
                continue;
            }
            if (!seen.add(fp) || Ae2Compat.containsDuplicatePattern(player.level(), dest, stack, -1)) {
                duplicate += stack.getCount();
                continue;
            }
            dest.add(stack.copyWithCount(1));
            imported++;
            if (stack.getCount() > 1) {
                duplicate += stack.getCount() - 1;
            }
            if (!player.getAbilities().instabuild) {
                stack.shrink(1);
                if (stack.isEmpty()) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
            }
        }
        if (imported > 0) {
            this.serverProjector.patternsChanged();
            this.reloadVaultPage();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.imported", imported, duplicate, invalid)
                .withStyle(imported > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    // ------------------------------------------------------------------
    // 生物（无限蜂箱 / 神秘种子库）& 研究动作处理（按对应可选模组加载状态生效）
    // ------------------------------------------------------------------

    public void handleBiologyAction(Player player, AstralBiologyActionPayload payload) {
        if (player.level().isClientSide()) {
            return;
        }
        if (this.serverCore == null || !this.serverCore.isIntegrated() || this.serverProjector == null) {
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.not_formed")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        switch (payload.action()) {
            case AstralBiologyActionPayload.ACTION_IMPORT_INV_BEES -> {
                if (ProductiveBeesHiveBridge.isLoaded()) {
                    importInventoryBees(player);
                }
            }
            case AstralBiologyActionPayload.ACTION_TOGGLE_AUTO_CENTRIFUGE -> {
                if (ProductiveBeesHiveBridge.isLoaded()) {
                    toggleAutoCentrifuge();
                }
            }
            case AstralBiologyActionPayload.ACTION_WITHDRAW_BEE_CAGE -> {
                if (ProductiveBeesHiveBridge.isLoaded()) {
                    withdrawBeeIntoCage(player, payload.beeKey());
                }
            }
            case AstralBiologyActionPayload.ACTION_REMOVE_BEE -> {
                if (ProductiveBeesHiveBridge.isLoaded()) {
                    removeBeeEntry(payload.beeKey(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_RESEARCH -> {
                if (ProductiveBeesHiveBridge.isLoaded()) {
                    contributeResearch(player, payload.researchId(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_IMPORT_INV_SEEDS -> {
                importInventorySeeds(player);
            }
            case AstralBiologyActionPayload.ACTION_WITHDRAW_SEED -> {
                withdrawSeed(player, payload.beeKey(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_REMOVE_SEED -> {
                removeSeedEntry(payload.beeKey(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_TOGGLE_SEED_SELF_OUTPUT -> {
                toggleSeedSelfOutput(payload.beeKey());
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_SEED_RESEARCH -> {
                contributeSeedResearch(player, payload.researchId(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_STARGATE_RESEARCH -> {
                contributeStargateResearch(player, payload.researchId(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_IMPORT_INV_CRYSTALS -> {
                if (isCrystalCatalysisAvailable()) {
                    importInventoryCrystals(player);
                }
            }
            case AstralBiologyActionPayload.ACTION_WITHDRAW_CRYSTAL -> {
                if (isCrystalCatalysisAvailable()) {
                    withdrawCrystal(player, payload.beeKey(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_REMOVE_CRYSTAL -> {
                if (isCrystalCatalysisAvailable()) {
                    removeCrystalEntry(payload.beeKey(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_TOGGLE_CATALYSIS_OUTPUT -> {
                if (isCrystalCatalysisAvailable()) {
                    toggleCatalysisOutput(payload.beeKey());
                }
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_CRYSTAL_RESEARCH -> {
                if (isCrystalCatalysisAvailable()) {
                    contributeCrystalResearch(player, payload.researchId(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_EXTRACTION_RESEARCH -> {
                if (isIndustrialForegoingAvailable()) {
                    contributeExtractionResearch(player, payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_IMPORT_INV_NEURAL -> {
                if (isHostileNeuralAvailable()) {
                    importInventoryNeural(player);
                }
            }
            case AstralBiologyActionPayload.ACTION_WITHDRAW_NEURAL -> {
                if (isHostileNeuralAvailable()) {
                    withdrawNeural(player, payload.beeKey(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_REMOVE_NEURAL -> {
                if (isHostileNeuralAvailable()) {
                    removeNeuralEntry(payload.beeKey(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_TOGGLE_NEURAL_PREDICTION -> {
                if (isHostileNeuralAvailable()) {
                    toggleNeuralPrediction(payload.beeKey());
                }
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_NEURAL_RESEARCH -> {
                if (isHostileNeuralAvailable()) {
                    contributeNeuralResearch(player, payload.researchId(), payload.shift());
                }
            }
            case AstralBiologyActionPayload.ACTION_IMPORT_INV_MOBS -> {
                importInventoryMobs(player);
            }
            case AstralBiologyActionPayload.ACTION_WITHDRAW_MOB -> {
                withdrawMob(player, payload.beeKey(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_REMOVE_MOB -> {
                removeMobEntry(payload.beeKey(), payload.shift());
            }
            case AstralBiologyActionPayload.ACTION_CONTRIBUTE_MOB_RESEARCH -> {
                contributeMobResearch(player, payload.researchId(), payload.shift());
            }
            default -> {}
        }
    }

    private void importInventoryBees(Player player) {
        if (this.serverProjector == null) {
            return;
        }
        var inv = player.getInventory();
        int importedBees = 0;
        int returnedCages = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !ProductiveBeesHiveBridge.isAcceptableBeeInput(stack)) {
                continue;
            }
            int count = stack.getCount();
            ProductiveBeesHiveBridge.ParsedBee parsed = ProductiveBeesHiveBridge.parseBeeItem(player.level(), stack);
            if (parsed == null) {
                continue;
            }
            this.serverProjector.getBeehive().addBee(
                    parsed.beeType(), parsed.entityTypeId(), parsed.productivityGene(),
                    count, parsed.displayName(), parsed.templateEntityNbt());
            importedBees += count;
            if (!parsed.returnedEmptyCage().isEmpty()) {
                returnEmptyCages(player, parsed.returnedEmptyCage(), count);
                returnedCages += count;
            }
            inv.setItem(i, ItemStack.EMPTY);
        }
        if (importedBees > 0) {
            this.serverProjector.beehiveChanged();
            this.lastSyncedBeehiveRevision = this.serverProjector.getBeehive().revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.bees_imported", importedBees, returnedCages)
                .withStyle(importedBees > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    private void toggleAutoCentrifuge() {
        if (this.serverProjector == null) {
            return;
        }
        AstralBeehiveData hive = this.serverProjector.getBeehive();
        if (!hive.isAutoCentrifugeUnlocked()) {
            return;
        }
        hive.toggleAutoCentrifuge();
        this.serverProjector.beehiveChanged();
        this.lastSyncedBeehiveRevision = hive.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void withdrawBeeIntoCage(Player player, String beeKey) {
        if (this.serverProjector == null || beeKey == null || beeKey.isEmpty()) {
            return;
        }
        AstralBeehiveData hive = this.serverProjector.getBeehive();
        AstralBeehiveData.BeeEntry entry = hive.getBee(beeKey);
        if (entry == null) {
            return;
        }

        // 优先从玩家背包取 1 个空蜜蜂笼，不足再从 ME 网络提取（创造模式兜底）
        int invCageSlot = -1;
        ItemStack emptyCage = ItemStack.EMPTY;
        boolean extractedFromMe = false;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (ProductiveBeesHiveBridge.isEmptyBeeCage(st)) {
                invCageSlot = i;
                emptyCage = st.copyWithCount(1);
                break;
            }
        }
        Object meBridge = resolveOnlineCoreBridge(player.level());
        if (emptyCage.isEmpty() && meBridge != null) {
            for (String cageId : List.of("productivebees:bee_cage", "productivebees:sturdy_bee_cage")) {
                ResourceLocation rl = ResourceLocation.tryParse(cageId);
                if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                    Item cageItem = BuiltInRegistries.ITEM.get(rl);
                    if (cageItem != Items.AIR) {
                        ItemStack probe = new ItemStack(cageItem, 1);
                        if (Ae2Compat.extractItemFromCoreNetwork(meBridge, cageItem, 1L) >= 1L) {
                            emptyCage = probe;
                            extractedFromMe = true;
                            break;
                        }
                    }
                }
            }
        }
        if (emptyCage.isEmpty() && player.getAbilities().instabuild) {
            ResourceLocation rl = ResourceLocation.fromNamespaceAndPath("productivebees", "bee_cage");
            if (BuiltInRegistries.ITEM.containsKey(rl)) {
                Item cageItem = BuiltInRegistries.ITEM.get(rl);
                if (cageItem != Items.AIR) {
                    emptyCage = new ItemStack(cageItem, 1);
                }
            }
        }
        if (emptyCage.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.no_empty_cage")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        ItemStack filled = ProductiveBeesHiveBridge.captureIntoCage(player.level(), entry, emptyCage);
        if (filled.isEmpty()) {
            if (extractedFromMe && meBridge != null) {
                Ae2Compat.insertItemToCoreNetwork(meBridge, emptyCage, 1L);
            }
            return;
        }

        if (invCageSlot >= 0 && !player.getAbilities().instabuild) {
            inv.getItem(invCageSlot).shrink(1);
        }
        hive.removeBee(beeKey, 1L);
        if (!inv.add(filled)) {
            player.drop(filled, false);
        }
        this.serverProjector.beehiveChanged();
        this.lastSyncedBeehiveRevision = hive.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void removeBeeEntry(String beeKey, boolean shift) {
        if (this.serverProjector == null || beeKey == null || beeKey.isEmpty()) {
            return;
        }
        AstralBeehiveData hive = this.serverProjector.getBeehive();
        long removed = hive.removeBee(beeKey, shift ? 0L : 1L);
        if (removed > 0L) {
            this.serverProjector.beehiveChanged();
            this.lastSyncedBeehiveRevision = hive.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void contributeResearch(Player player, int researchId, boolean shift) {
        if (this.serverProjector == null) {
            return;
        }
        AstralBeehiveData hive = this.serverProjector.getBeehive();
        int remaining = hive.researchRemaining(researchId);
        if (remaining <= 0) {
            return;
        }
        String itemIdStr = AstralBeehiveData.researchItemId(researchId);
        ResourceLocation itemRl = ResourceLocation.tryParse(itemIdStr);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = 0;

        // 1. 优先从玩家背包扣除
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && gathered < needed; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(targetItem)) {
                int take = Math.min(needed - gathered, st.getCount());
                st.shrink(take);
                gathered += take;
            }
        }
        // 2. 不足部分自动从已连接的 ME 网络提取
        if (gathered < needed) {
            Object meBridge = resolveOnlineCoreBridge(player.level());
            if (meBridge != null) {
                long extracted = Ae2Compat.extractItemFromCoreNetwork(
                        meBridge, targetItem, needed - gathered);
                gathered += (int) Math.min(needed - gathered, Math.max(0L, extracted));
            }
        }

        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = hive.addResearchProgress(researchId, gathered);
        this.serverProjector.beehiveChanged();
        this.lastSyncedBeehiveRevision = hive.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = hive.researchRemaining(researchId) <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private boolean absorbBeeStack(@Nullable Player player, ItemStack stack) {
        if (this.serverProjector == null || this.serverCore == null || this.serverCore.getLevel() == null
                || stack.isEmpty()) {
            return false;
        }
        Level level = this.serverCore.getLevel();
        ProductiveBeesHiveBridge.ParsedBee parsed = ProductiveBeesHiveBridge.parseBeeItem(level, stack);
        if (parsed == null) {
            return false;
        }
        int count = stack.getCount();
        this.serverProjector.getBeehive().addBee(
                parsed.beeType(), parsed.entityTypeId(), parsed.productivityGene(),
                count, parsed.displayName(), parsed.templateEntityNbt());
        if (!parsed.returnedEmptyCage().isEmpty()) {
            returnEmptyCages(player, parsed.returnedEmptyCage(), count);
        }
        return true;
    }

    private void returnEmptyCages(@Nullable Player player, ItemStack cageTemplate, int count) {
        if (cageTemplate.isEmpty() || count <= 0) {
            return;
        }
        long remaining = count;
        Level level = this.serverCore != null ? this.serverCore.getLevel() : (player != null ? player.level() : null);
        Object meBridge = resolveOnlineCoreBridge(level);
        if (meBridge != null) {
            long inserted = Ae2Compat.insertItemToCoreNetwork(meBridge, cageTemplate, remaining);
            remaining -= Math.max(0L, inserted);
        }
        if (remaining > 0L && player != null) {
            int maxStack = Math.max(1, cageTemplate.getMaxStackSize());
            while (remaining > 0L) {
                int batch = (int) Math.min(remaining, maxStack);
                ItemStack toGive = cageTemplate.copyWithCount(batch);
                if (!player.getInventory().add(toGive)) {
                    player.drop(toGive, false);
                }
                remaining -= batch;
            }
        }
    }

    @Nullable
    private Object resolveOnlineCoreBridge(@Nullable Level level) {
        if (this.serverCore != null && Ae2Compat.isHolographicCoreOnline(this.serverCore.aeNodeBridge())) {
            return this.serverCore.aeNodeBridge();
        }
        if (this.serverProjector != null && level != null) {
            Direction facing = this.serverProjector.getBlockState().getValue(AstralProjectorBlock.FACING);
            HolographicCoreBlock.Core online = this.serverProjector.findOnlineCore(
                    level, this.serverProjector.getBlockPos(), facing);
            if (online != null) {
                return online.aeNodeBridge();
            }
        }
        return null;
    }

    private int absorbSeedStack(ItemStack stack) {
        if (this.serverProjector == null || stack.isEmpty()) {
            return 0;
        }
        ServerLevel serverLevel = this.menuLevel instanceof ServerLevel sl ? sl : null;
        GrowableSeedBridge.ParsedGrowable parsed = GrowableSeedBridge.parseGrowable(serverLevel, stack);
        if (parsed == null) {
            return 0;
        }
        return (int) this.serverProjector.getSeedVault().addSeed(
                parsed.seedItemId(), parsed.primaryItemId(), parsed.displayName(),
                stack.getCount(), parsed.defaultOutputSeed());
    }

    private void importInventorySeeds(Player player) {
        if (this.serverProjector == null) {
            return;
        }
        var inv = player.getInventory();
        int importedSeeds = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !GrowableSeedBridge.isAcceptableSeed(stack)) {
                continue;
            }
            int accepted = absorbSeedStack(stack);
            if (accepted <= 0) {
                continue;
            }
            importedSeeds += accepted;
            if (accepted >= stack.getCount()) {
                inv.setItem(i, ItemStack.EMPTY);
            } else {
                stack.shrink(accepted);
            }
        }
        if (importedSeeds > 0) {
            this.serverProjector.seedVaultChanged();
            this.lastSyncedSeedVaultRevision = this.serverProjector.getSeedVault().revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.seeds_imported", importedSeeds)
                .withStyle(importedSeeds > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    private void withdrawSeed(Player player, String seedItemId, boolean shift) {
        if (this.serverProjector == null || seedItemId == null || seedItemId.isEmpty()) {
            return;
        }
        AstralSeedVaultData vault = this.serverProjector.getSeedVault();
        AstralSeedVaultData.SeedEntry entry = vault.getSeed(seedItemId);
        if (entry == null) {
            return;
        }
        int want = (int) Math.min(shift ? 64L : 1L, entry.count);
        ItemStack out = GrowableSeedBridge.createSeedStack(seedItemId, want);
        if (out.isEmpty()) {
            return;
        }
        vault.removeSeed(seedItemId, out.getCount());
        if (!player.getInventory().add(out)) {
            player.drop(out, false);
        }
        this.serverProjector.seedVaultChanged();
        this.lastSyncedSeedVaultRevision = vault.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void removeSeedEntry(String seedItemId, boolean shift) {
        if (this.serverProjector == null || seedItemId == null || seedItemId.isEmpty()) {
            return;
        }
        AstralSeedVaultData vault = this.serverProjector.getSeedVault();
        long removed = vault.removeSeed(seedItemId, shift ? 0L : 1L);
        if (removed > 0L) {
            this.serverProjector.seedVaultChanged();
            this.lastSyncedSeedVaultRevision = vault.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void toggleSeedSelfOutput(String seedItemId) {
        if (this.serverProjector == null || seedItemId == null || seedItemId.isEmpty()) {
            return;
        }
        AstralSeedVaultData vault = this.serverProjector.getSeedVault();
        AstralSeedVaultData.SeedEntry entry = vault.getSeed(seedItemId);
        if (entry == null) {
            return;
        }
        ServerLevel serverLevel = this.menuLevel instanceof ServerLevel sl ? sl : null;
        GrowableSeedBridge.ResolvedOutputs resolved = GrowableSeedBridge.resolveOutputs(serverLevel, entry);
        if (!resolved.selfToggleable()) {
            return;
        }
        if (vault.toggleOutputSeed(seedItemId)) {
            this.serverProjector.seedVaultChanged();
            this.lastSyncedSeedVaultRevision = vault.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void contributeSeedResearch(Player player, int tier, boolean shift) {
        if (this.serverProjector == null || tier < 0 || tier >= AstralSeedVaultData.TIER_COUNT) {
            return;
        }
        if (!MysticalAgricultureBridge.isFarmlandTierPresent(tier)) {
            return;
        }
        AstralSeedVaultData vault = this.serverProjector.getSeedVault();
        if (!vault.isPrerequisiteMet(tier)) {
            String prevKey = MysticalAgricultureBridge.isLoaded()
                    ? "gui.ae2_lunyi.holographic_core.research.seed.tier." + (tier - 1)
                    : "gui.ae2_lunyi.holographic_core.research.seed.fallback." + (tier - 1);
            Component prevName = Component.translatable(prevKey);
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.seed_research_locked", prevName)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int remaining = vault.researchRemaining(tier);
        if (remaining <= 0) {
            return;
        }
        String itemIdStr = MysticalAgricultureBridge.researchItemId(tier);
        ResourceLocation itemRl = ResourceLocation.tryParse(itemIdStr);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = 0;

        // 1. 优先从玩家背包扣除
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && gathered < needed; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(targetItem)) {
                int take = Math.min(needed - gathered, st.getCount());
                st.shrink(take);
                gathered += take;
            }
        }
        // 2. 不足部分自动从已连接的 ME 网络提取
        if (gathered < needed) {
            Object meBridge = resolveOnlineCoreBridge(player.level());
            if (meBridge != null) {
                long extracted = Ae2Compat.extractItemFromCoreNetwork(
                        meBridge, targetItem, needed - gathered);
                gathered += (int) Math.min(needed - gathered, Math.max(0L, extracted));
            }
        }

        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = vault.addResearchProgress(tier, gathered);
        this.serverProjector.seedVaultChanged();
        this.lastSyncedSeedVaultRevision = vault.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = vault.researchRemaining(tier) <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private void contributeStargateResearch(Player player, int reqIndex, boolean shift) {
        if (this.serverProjector == null || reqIndex < 0 || reqIndex >= AstralResearchData.STARGATE_REQ_COUNT) {
            return;
        }
        if (!(player.level() instanceof ServerLevel serverLevel) || serverLevel.getServer() == null) {
            return;
        }
        AstralResearchData research = AstralResearchData.get(serverLevel.getServer());
        int remaining = research.stargateRemaining(reqIndex);
        if (remaining <= 0) {
            return;
        }
        String itemIdStr = AstralResearchData.stargateItemId(reqIndex);
        ResourceLocation itemRl = ResourceLocation.tryParse(itemIdStr);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = 0;

        // 1. 优先从玩家背包扣除
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && gathered < needed; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(targetItem)) {
                int take = Math.min(needed - gathered, st.getCount());
                st.shrink(take);
                gathered += take;
            }
        }
        // 2. 不足部分自动从已连接的 ME 网络提取
        if (gathered < needed) {
            Object meBridge = resolveOnlineCoreBridge(player.level());
            if (meBridge != null) {
                long extracted = Ae2Compat.extractItemFromCoreNetwork(
                        meBridge, targetItem, needed - gathered);
                gathered += (int) Math.min(needed - gathered, Math.max(0L, extracted));
            }
        }

        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        boolean wasUnlocked = research.isStargateUnlocked();
        int applied = research.addStargateProgress(reqIndex, gathered);
        this.lastSyncedStargateRevision = research.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        if (!wasUnlocked && research.isStargateUnlocked()) {
            AstralResearchData.syncToAll(serverLevel.getServer());
            Ae2Compat.invalidateRecipeValidation();
            this.serverProjector.refreshAePatternProvider();
            for (var projector : AstralProjectorBlock.Projector.activeProjectors()) {
                projector.refreshAePatternProvider();
            }
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.stargate_unlocked")
                    .withStyle(ChatFormatting.GREEN), true);
        } else {
            boolean completed = research.stargateRemaining(reqIndex) <= 0;
            player.displayClientMessage(Component.translatable(
                    completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                    targetItem.getDescription(), applied)
                    .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
        }
    }

    private int absorbCrystalStack(@Nullable Level level, ItemStack stack) {
        if (this.serverProjector == null || stack.isEmpty()) {
            return 0;
        }
        CrystalCatalysisBridge.ParsedCrystalBlock parsed = CrystalCatalysisBridge.parseCrystalBlock(level, stack);
        if (parsed == null) {
            return 0;
        }
        return this.serverProjector.getCatalysis().addCrystal(
                parsed.blockItemId(), parsed.crystalItemId(), parsed.displayName(), stack.getCount());
    }

    private void importInventoryCrystals(Player player) {
        if (this.serverProjector == null) {
            return;
        }
        var inv = player.getInventory();
        int imported = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !CrystalCatalysisBridge.isAcceptableCrystalBlock(player.level(), stack)) {
                continue;
            }
            int accepted = absorbCrystalStack(player.level(), stack);
            if (accepted <= 0) {
                continue;
            }
            imported += accepted;
            if (accepted >= stack.getCount()) {
                inv.setItem(i, ItemStack.EMPTY);
            } else {
                stack.shrink(accepted);
            }
        }
        if (imported > 0) {
            this.serverProjector.catalysisChanged();
            this.lastSyncedCatalysisRevision = this.serverProjector.getCatalysis().revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.crystals_imported", imported)
                .withStyle(imported > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    private void withdrawCrystal(Player player, String blockItemId, boolean shift) {
        if (this.serverProjector == null || blockItemId == null || blockItemId.isEmpty()) {
            return;
        }
        AstralCatalysisData cat = this.serverProjector.getCatalysis();
        AstralCatalysisData.CrystalEntry entry = cat.getCrystal(blockItemId);
        if (entry == null) {
            return;
        }
        int want = Math.min(shift ? 64 : 1, entry.count);
        ItemStack out = CrystalCatalysisBridge.createBlockStack(blockItemId, want);
        if (out.isEmpty()) {
            return;
        }
        cat.removeCrystal(blockItemId, out.getCount());
        if (!player.getInventory().add(out)) {
            player.drop(out, false);
        }
        this.serverProjector.catalysisChanged();
        this.lastSyncedCatalysisRevision = cat.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void removeCrystalEntry(String blockItemId, boolean shift) {
        if (this.serverProjector == null || blockItemId == null || blockItemId.isEmpty()) {
            return;
        }
        AstralCatalysisData cat = this.serverProjector.getCatalysis();
        int removed = cat.removeCrystal(blockItemId, shift ? 0 : 1);
        if (removed > 0) {
            this.serverProjector.catalysisChanged();
            this.lastSyncedCatalysisRevision = cat.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void toggleCatalysisOutput(String blockItemId) {
        if (this.serverProjector == null || blockItemId == null || blockItemId.isEmpty()) {
            return;
        }
        AstralCatalysisData cat = this.serverProjector.getCatalysis();
        if (cat.toggleCondenserOutput(blockItemId)) {
            this.serverProjector.catalysisChanged();
            this.lastSyncedCatalysisRevision = cat.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void contributeCrystalResearch(Player player, int researchId, boolean shift) {
        if (this.serverProjector == null || researchId < 0 || researchId >= AstralCatalysisData.RESEARCH_COUNT) {
            return;
        }
        if (researchId == AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX && !isAe2ltLoaded()) {
            return;
        }
        AstralCatalysisData cat = this.serverProjector.getCatalysis();
        if (!cat.isPrerequisiteMet(researchId)) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.crystal_research_locked")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int remaining = cat.researchRemaining(researchId);
        if (remaining <= 0) {
            return;
        }
        String itemIdStr = AstralCatalysisData.researchItemId(researchId);
        ResourceLocation itemRl = ResourceLocation.tryParse(itemIdStr);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = gatherResearchItems(player, targetItem, needed);
        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = cat.addResearchProgress(researchId, gathered);
        this.serverProjector.catalysisChanged();
        this.lastSyncedCatalysisRevision = cat.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = cat.researchRemaining(researchId) <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private void contributeExtractionResearch(Player player, boolean shift) {
        if (this.serverProjector == null || !isIndustrialForegoingAvailable()) {
            return;
        }
        AstralExtractionData ext = this.serverProjector.getExtraction();
        int remaining = ext.laserDrillRemaining();
        if (remaining <= 0) {
            return;
        }
        ResourceLocation itemRl = ResourceLocation.tryParse(AstralExtractionData.ITEM_LASER_DRILL);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = gatherResearchItems(player, targetItem, needed);
        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = ext.addLaserDrillProgress(gathered);
        this.serverProjector.extractionChanged();
        this.lastSyncedExtractionRevision = ext.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = ext.laserDrillRemaining() <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private int absorbNeuralStack(ItemStack stack) {
        if (this.serverProjector == null || stack.isEmpty()) {
            return 0;
        }
        HostileNeuralBridge.ParsedModel parsed = HostileNeuralBridge.parseModel(stack);
        if (parsed == null) {
            return 0;
        }
        AstralNeuralData neural = this.serverProjector.getNeural();
        int accepted = 0;
        int total = stack.getCount();
        for (int i = 0; i < total; i++) {
            if (!neural.addModel(parsed.modelId(), parsed.displayName(), parsed.data())) {
                break;
            }
            accepted++;
        }
        return accepted;
    }

    private void importInventoryNeural(Player player) {
        if (this.serverProjector == null) {
            return;
        }
        var inv = player.getInventory();
        int imported = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !HostileNeuralBridge.isAcceptableModel(stack)) {
                continue;
            }
            int accepted = absorbNeuralStack(stack);
            if (accepted <= 0) {
                continue;
            }
            imported += accepted;
            if (accepted >= stack.getCount()) {
                inv.setItem(i, ItemStack.EMPTY);
            } else {
                stack.shrink(accepted);
            }
        }
        if (imported > 0) {
            this.serverProjector.neuralChanged();
            this.lastSyncedNeuralRevision = this.serverProjector.getNeural().revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.neural_imported", imported)
                .withStyle(imported > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    private void withdrawNeural(Player player, String modelId, boolean shift) {
        if (this.serverProjector == null || modelId == null || modelId.isEmpty()) {
            return;
        }
        AstralNeuralData neural = this.serverProjector.getNeural();
        List<Integer> removed = neural.removeModels(modelId, shift ? 0 : 1);
        if (removed.isEmpty()) {
            return;
        }
        for (int data : removed) {
            ItemStack out = HostileNeuralBridge.createModelStack(modelId, data);
            if (!out.isEmpty() && !player.getInventory().add(out)) {
                player.drop(out, false);
            }
        }
        this.serverProjector.neuralChanged();
        this.lastSyncedNeuralRevision = neural.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void removeNeuralEntry(String modelId, boolean shift) {
        if (this.serverProjector == null || modelId == null || modelId.isEmpty()) {
            return;
        }
        AstralNeuralData neural = this.serverProjector.getNeural();
        List<Integer> removed = neural.removeModels(modelId, shift ? 0 : 1);
        if (!removed.isEmpty()) {
            this.serverProjector.neuralChanged();
            this.lastSyncedNeuralRevision = neural.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void toggleNeuralPrediction(String modelId) {
        if (this.serverProjector == null || modelId == null || modelId.isEmpty()) {
            return;
        }
        AstralNeuralData neural = this.serverProjector.getNeural();
        if (neural.toggleOutputPrediction(modelId)) {
            this.serverProjector.neuralChanged();
            this.lastSyncedNeuralRevision = neural.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void contributeNeuralResearch(Player player, int tier, boolean shift) {
        if (this.serverProjector == null || !isHostileNeuralAvailable()
                || tier < 0 || tier >= AstralNeuralData.TIER_COUNT) {
            return;
        }
        if (!HostileNeuralBridge.isResearchTierPresent(tier)) {
            return;
        }
        AstralNeuralData neural = this.serverProjector.getNeural();
        if (!neural.isPrerequisiteMet(tier)) {
            Component prevName = Component.translatable(
                    "gui.ae2_lunyi.holographic_core.research.neural.tier." + (tier - 1));
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.neural_research_locked", prevName)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int remaining = neural.researchRemaining(tier);
        if (remaining <= 0) {
            return;
        }
        String itemIdStr = AstralNeuralData.researchItemId(tier);
        ResourceLocation itemRl = ResourceLocation.tryParse(itemIdStr);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = gatherResearchItems(player, targetItem, needed);
        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = neural.addResearchProgress(tier, gathered);
        this.serverProjector.neuralChanged();
        this.lastSyncedNeuralRevision = neural.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = neural.researchRemaining(tier) <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private int absorbMobStack(ItemStack stack) {
        if (this.serverProjector == null || stack.isEmpty()) {
            return 0;
        }
        MobEggLootBridge.ParsedEgg parsed = MobEggLootBridge.parseEgg(stack);
        if (parsed == null) {
            return 0;
        }
        return this.serverProjector.getMobFarm().addMob(
                parsed.eggItemId(), parsed.entityTypeId(), parsed.displayName(), stack.getCount());
    }

    private void importInventoryMobs(Player player) {
        if (this.serverProjector == null) {
            return;
        }
        var inv = player.getInventory();
        int imported = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.isEmpty() || !MobEggLootBridge.isAcceptableEgg(stack)) {
                continue;
            }
            int accepted = absorbMobStack(stack);
            if (accepted <= 0) {
                continue;
            }
            imported += accepted;
            if (accepted >= stack.getCount()) {
                inv.setItem(i, ItemStack.EMPTY);
            } else {
                stack.shrink(accepted);
            }
        }
        if (imported > 0) {
            this.serverProjector.mobFarmChanged();
            this.lastSyncedMobFarmRevision = this.serverProjector.getMobFarm().revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
        player.displayClientMessage(Component.translatable(
                "message.ae2_lunyi.astral.mobs_imported", imported)
                .withStyle(imported > 0 ? ChatFormatting.AQUA : ChatFormatting.YELLOW), true);
    }

    private void withdrawMob(Player player, String eggItemId, boolean shift) {
        if (this.serverProjector == null || eggItemId == null || eggItemId.isEmpty()) {
            return;
        }
        AstralMobFarmData mobFarm = this.serverProjector.getMobFarm();
        AstralMobFarmData.MobEntry entry = mobFarm.getMob(eggItemId);
        if (entry == null) {
            return;
        }
        int want = shift ? Math.min(entry.count, 64) : 1;
        int removed = mobFarm.removeMob(eggItemId, want);
        if (removed <= 0) {
            return;
        }
        int left = removed;
        while (left > 0) {
            ItemStack out = MobEggLootBridge.createEggStack(eggItemId, left);
            if (out.isEmpty()) {
                break;
            }
            left -= out.getCount();
            if (!player.getInventory().add(out)) {
                player.drop(out, false);
            }
        }
        this.serverProjector.mobFarmChanged();
        this.lastSyncedMobFarmRevision = mobFarm.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();
    }

    private void removeMobEntry(String eggItemId, boolean shift) {
        if (this.serverProjector == null || eggItemId == null || eggItemId.isEmpty()) {
            return;
        }
        AstralMobFarmData mobFarm = this.serverProjector.getMobFarm();
        int removed = mobFarm.removeMob(eggItemId, shift ? 0 : 1);
        if (removed > 0) {
            this.serverProjector.mobFarmChanged();
            this.lastSyncedMobFarmRevision = mobFarm.revision();
            this.sendBiologySyncToViewer();
            this.broadcastChanges();
        }
    }

    private void contributeMobResearch(Player player, int tier, boolean shift) {
        if (this.serverProjector == null || tier < 0 || tier >= AstralMobFarmData.TIER_COUNT) {
            return;
        }
        AstralMobFarmData mobFarm = this.serverProjector.getMobFarm();
        if (!mobFarm.isPrerequisiteMet(tier)) {
            Component prevName = Component.translatable(
                    "gui.ae2_lunyi.holographic_core.research.mob.tier." + (tier - 1));
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.mob_research_locked", prevName)
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        int remaining = mobFarm.researchRemaining(tier);
        if (remaining <= 0) {
            return;
        }
        ResourceLocation itemRl = ResourceLocation.tryParse(AstralMobFarmData.researchItemId(tier));
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return;
        }
        Item targetItem = BuiltInRegistries.ITEM.get(itemRl);
        if (targetItem == Items.AIR) {
            return;
        }

        int needed = shift ? remaining : 1;
        int gathered = gatherResearchItems(player, targetItem, needed);
        if (gathered <= 0) {
            player.displayClientMessage(Component.translatable(
                    "message.ae2_lunyi.astral.research_missing_item", targetItem.getDescription())
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int applied = mobFarm.addResearchProgress(tier, gathered);
        this.serverProjector.mobFarmChanged();
        this.lastSyncedMobFarmRevision = mobFarm.revision();
        this.sendBiologySyncToViewer();
        this.broadcastChanges();

        boolean completed = mobFarm.researchRemaining(tier) <= 0;
        player.displayClientMessage(Component.translatable(
                completed ? "message.ae2_lunyi.astral.research_completed" : "message.ae2_lunyi.astral.research_contributed",
                targetItem.getDescription(), applied)
                .withStyle(completed ? ChatFormatting.GREEN : ChatFormatting.AQUA), true);
    }

    private int gatherResearchItems(Player player, Item targetItem, int needed) {
        int gathered = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && gathered < needed; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(targetItem)) {
                int take = Math.min(needed - gathered, st.getCount());
                st.shrink(take);
                gathered += take;
            }
        }
        if (gathered < needed) {
            Object meBridge = resolveOnlineCoreBridge(player.level());
            if (meBridge != null) {
                long extracted = Ae2Compat.extractItemFromCoreNetwork(
                        meBridge, targetItem, needed - gathered);
                gathered += (int) Math.min(needed - gathered, Math.max(0L, extracted));
            }
        }
        return gathered;
    }

    private void sendBiologySyncToViewer() {
        if (this.viewer == null || this.viewer.connection == null
                || this.serverProjector == null || this.serverCore == null || this.serverCore.getLevel() == null) {
            return;
        }
        Level level = this.serverCore.getLevel();

        int beeInterval = AstralBeehiveData.BASE_INTERVAL_TICKS;
        int beeProdMult = 1;
        boolean combBlockUnlocked = false;
        boolean autoCentrifugeUnlocked = false;
        boolean autoCentrifugeEnabled = true;
        int[] beeResearchProgress = new int[AstralBeehiveData.RESEARCH_COUNT];
        long totalBees = 0L;
        List<AstralBiologySyncPayload.BeeRow> beeRows = List.of();
        if (isProductiveBeesAvailable()) {
            AstralBeehiveData hive = this.serverProjector.getBeehive();
            beeInterval = hive.intervalTicks();
            beeProdMult = this.serverProjector.beeYield();
            combBlockUnlocked = hive.isCombBlockUnlocked();
            autoCentrifugeUnlocked = hive.isAutoCentrifugeUnlocked();
            autoCentrifugeEnabled = hive.isAutoCentrifugeEnabledFlag();
            beeResearchProgress = hive.researchProgressSnapshot();
            totalBees = hive.totalBeeCount();
            List<AstralBeehiveData.BeeEntry> entries = hive.bees();
            List<AstralBiologySyncPayload.BeeRow> rows = new ArrayList<>(entries.size());
            for (AstralBeehiveData.BeeEntry entry : entries) {
                boolean matched = this.serverProjector.isBeeFlowerSatisfied(level, entry);
                String hint = ProductiveBeesHiveBridge.describeRequiredFlower(entry);
                rows.add(new AstralBiologySyncPayload.BeeRow(
                        entry.key, entry.beeType, entry.displayName, entry.productivityGene,
                        entry.count, matched, hint));
            }
            beeRows = rows;
        }

        AstralSeedVaultData vault = this.serverProjector.getSeedVault();
        int seedInterval = vault.intervalTicks();
        int seedYieldPct = this.serverProjector.seedYield() * 100;
        int seedHighestTier = vault.highestUnlockedTier();
        int[] seedResearchProgress = vault.researchProgressSnapshot();
        boolean[] seedTierPresent = new boolean[AstralSeedVaultData.TIER_COUNT];
        for (int t = 0; t < AstralSeedVaultData.TIER_COUNT; t++) {
            seedTierPresent[t] = MysticalAgricultureBridge.isFarmlandTierPresent(t);
        }
        long totalSeeds = vault.totalSeedCount();
        List<AstralSeedVaultData.SeedEntry> seedEntries = vault.seeds();
        List<AstralBiologySyncPayload.SeedRow> seedRows = new ArrayList<>(seedEntries.size());
        ServerLevel syncServerLevel = level instanceof ServerLevel sl ? sl : null;
        for (AstralSeedVaultData.SeedEntry entry : seedEntries) {
            GrowableSeedBridge.ResolvedOutputs resolved = GrowableSeedBridge.resolveOutputs(syncServerLevel, entry);
            String summary = resolved.formatOutputSummary(entry.outputSeed);
            seedRows.add(new AstralBiologySyncPayload.SeedRow(
                    entry.seedItemId,
                    entry.essenceItemId,
                    entry.displayName,
                    entry.count,
                    entry.outputSeed,
                    resolved.selfToggleable(),
                    summary));
        }

        int[] stargateProgress = new int[AstralResearchData.STARGATE_REQ_COUNT];
        boolean stargateUnlocked = false;
        if (level instanceof ServerLevel serverLevel && serverLevel.getServer() != null) {
            AstralResearchData research = AstralResearchData.get(serverLevel.getServer());
            stargateProgress = research.stargateProgressSnapshot();
            stargateUnlocked = research.isStargateUnlocked();
        }

        boolean ae2ltLoaded = isAe2ltLoaded();
        int catalysisInterval = AstralCatalysisData.BASE_INTERVAL_TICKS;
        int catalysisYieldMult = 1;
        int[] crystalResearchProgress = new int[AstralCatalysisData.RESEARCH_COUNT];
        long totalCrystalBlocks = 0L;
        List<AstralBiologySyncPayload.CrystalRow> crystalRows = List.of();
        if (isCrystalCatalysisAvailable()) {
            AstralCatalysisData cat = this.serverProjector.getCatalysis();
            catalysisInterval = cat.intervalTicks(ae2ltLoaded);
            catalysisYieldMult = this.serverProjector.catalysisYield(ae2ltLoaded);
            crystalResearchProgress = cat.researchProgressSnapshot();
            totalCrystalBlocks = cat.totalCrystalBlocks();
            List<AstralCatalysisData.CrystalEntry> entries = cat.crystals();
            List<AstralBiologySyncPayload.CrystalRow> rows = new ArrayList<>(entries.size());
            for (AstralCatalysisData.CrystalEntry entry : entries) {
                boolean toggleable = entry.isMatterCondenser()
                        && CrystalCatalysisBridge.isMatterCondenserToggleable();
                rows.add(new AstralBiologySyncPayload.CrystalRow(
                        entry.blockItemId, entry.effectiveOutputId(), entry.displayName, entry.count,
                        toggleable, entry.outputMatterBall));
            }
            crystalRows = rows;
        }

        boolean ifeuLoaded = isIfeuLoaded();
        int extractionInterval = AstralExtractionData.BASE_INTERVAL_TICKS;
        int extractionYieldMult = 1;
        int extractionLaserProgress = 0;
        int extractionActiveMask = 0;
        if (isIndustrialForegoingAvailable()) {
            AstralExtractionData ext = this.serverProjector.getExtraction();
            extractionInterval = ext.intervalTicks();
            extractionYieldMult = this.serverProjector.extractionYield();
            extractionLaserProgress = ext.laserDrillProgress();
            extractionActiveMask = IndustrialForegoingBridge.evaluateActiveMask(ext.catalysts(), ifeuLoaded);
        }

        int neuralInterval = AstralNeuralData.BASE_INTERVAL_TICKS;
        int neuralYieldMult = 1;
        int neuralHighestTier = -1;
        int[] neuralResearchProgress = new int[AstralNeuralData.TIER_COUNT];
        boolean[] neuralTierPresent = new boolean[AstralNeuralData.TIER_COUNT];
        int totalNeuralModels = 0;
        List<AstralBiologySyncPayload.NeuralRow> neuralRows = List.of();
        if (isHostileNeuralAvailable()) {
            AstralNeuralData neural = this.serverProjector.getNeural();
            neuralInterval = neural.intervalTicks();
            neuralYieldMult = this.serverProjector.neuralYield();
            neuralHighestTier = neural.highestUnlockedTier();
            neuralResearchProgress = neural.researchProgressSnapshot();
            for (int t = 0; t < AstralNeuralData.TIER_COUNT; t++) {
                neuralTierPresent[t] = HostileNeuralBridge.isResearchTierPresent(t);
            }
            totalNeuralModels = neural.totalModelCount();
            List<AstralNeuralData.ModelEntry> entries = neural.models();
            List<AstralBiologySyncPayload.NeuralRow> rows = new ArrayList<>(entries.size());
            for (AstralNeuralData.ModelEntry entry : entries) {
                int maxData = entry.maxData();
                HostileNeuralBridge.ModelStatus st = HostileNeuralBridge.describeModelStatus(entry.modelId, maxData);
                String summary = HostileNeuralBridge.formatOutputSummary(entry.modelId, entry.outputPrediction);
                rows.add(new AstralBiologySyncPayload.NeuralRow(
                        entry.modelId,
                        entry.displayName,
                        entry.count(),
                        maxData,
                        st.nextTierData(),
                        st.tierName(),
                        st.tierColor(),
                        st.isMaxTier(),
                        entry.outputPrediction,
                        summary));
            }
            neuralRows = rows;
        }

        AstralMobFarmData mobFarm = this.serverProjector.getMobFarm();
        int mobInterval = mobFarm.intervalTicks();
        int mobYieldMult = this.serverProjector.mobFarmYield();
        int mobHighestTier = mobFarm.highestUnlockedTier();
        int[] mobResearchProgress = mobFarm.researchProgressSnapshot();
        long totalMobEggs = mobFarm.totalEggCount();
        List<AstralMobFarmData.MobEntry> mobEntries = mobFarm.mobs();
        List<AstralBiologySyncPayload.MobRow> mobRows = new ArrayList<>(mobEntries.size());
        for (AstralMobFarmData.MobEntry entry : mobEntries) {
            String summary = MobEggLootBridge.formatOutputSummary(syncServerLevel, entry.entityTypeId);
            mobRows.add(new AstralBiologySyncPayload.MobRow(
                    entry.eggItemId,
                    entry.entityTypeId,
                    entry.displayName,
                    entry.count,
                    summary));
        }

        AstralBiologySyncPayload payload = new AstralBiologySyncPayload(
                this.containerId,
                beeInterval,
                beeProdMult,
                combBlockUnlocked,
                autoCentrifugeUnlocked,
                autoCentrifugeEnabled,
                beeResearchProgress,
                totalBees,
                beeRows,
                seedInterval,
                seedYieldPct,
                seedHighestTier,
                seedResearchProgress,
                seedTierPresent,
                totalSeeds,
                seedRows,
                stargateProgress,
                stargateUnlocked,
                catalysisInterval,
                catalysisYieldMult,
                crystalResearchProgress,
                ae2ltLoaded,
                totalCrystalBlocks,
                crystalRows,
                extractionInterval,
                extractionYieldMult,
                extractionLaserProgress,
                extractionActiveMask,
                ifeuLoaded,
                neuralInterval,
                neuralYieldMult,
                neuralHighestTier,
                neuralResearchProgress,
                neuralTierPresent,
                totalNeuralModels,
                neuralRows,
                mobInterval,
                mobYieldMult,
                mobHighestTier,
                mobResearchProgress,
                totalMobEggs,
                mobRows);
        this.biologyState = payload;
        PacketDistributor.sendToPlayer(this.viewer, payload);
    }

    public void applyBiologySync(AstralBiologySyncPayload payload) {
        if (payload != null) {
            this.biologyState = payload;
        }
    }

    public AstralBiologySyncPayload biologyState() {
        return this.biologyState;
    }

    private void reloadVaultPage() {
        if (this.serverProjector == null || this.serverCore == null || this.serverCore.getLevel() == null) {
            return;
        }
        List<ItemStack> backing = this.serverProjector.getPatterns();
        // 先压实空洞，保证列表紧凑
        backing.removeIf(ItemStack::isEmpty);

        List<Integer> matchedIndices = new ArrayList<>();
        String[] searchTerms = com.dianzhong.lunyi.client.PinyinSearch.splitTerms(this.searchQuery);
        boolean filtering = searchTerms.length > 0;
        var level = this.serverCore.getLevel();
        if (filtering) {
            int version = this.serverProjector.getPatternVersion();
            if (this.cachedSearchPatternVersion != version || this.cachedSearchTargets.size() != backing.size()) {
                this.cachedSearchTargets.clear();
                for (ItemStack stack : backing) {
                    this.cachedSearchTargets.add(
                            com.dianzhong.lunyi.client.PinyinSearch.compile(Ae2Compat.patternSearchText(level, stack)));
                }
                this.cachedSearchPatternVersion = version;
            }
            for (int i = 0; i < backing.size(); i++) {
                if (com.dianzhong.lunyi.client.PinyinSearch.matchesAll(this.cachedSearchTargets.get(i), searchTerms)) {
                    matchedIndices.add(i);
                }
            }
        } else {
            for (int i = 0; i < backing.size(); i++) {
                matchedIndices.add(i);
            }
        }

        // 未搜索时如果刚好填满整页，多给 1 页空白页以便玩家继续放入新样板（无限翻页）
        int totalPages = filtering
                ? Math.max(1, (matchedIndices.size() + PAGE_SIZE - 1) / PAGE_SIZE)
                : Math.max(1, matchedIndices.size() / PAGE_SIZE + 1);
        int page = Math.max(0, Math.min(this.page(), totalPages - 1));

        this.data.set(DATA_PAGE, page);
        this.data.set(DATA_TOTAL_PATTERNS, Math.min(Short.MAX_VALUE, backing.size()));
        this.data.set(DATA_FILTERED_PATTERNS, Math.min(Short.MAX_VALUE, matchedIndices.size()));
        this.data.set(DATA_TOTAL_PAGES, Math.min(Short.MAX_VALUE, totalPages));

        int base = page * PAGE_SIZE;
        this.vaultView.suppressCallbacks = true;
        try {
            for (int slot = 0; slot < PAGE_SIZE; slot++) {
                int listPos = base + slot;
                if (listPos < matchedIndices.size()) {
                    int backingIdx = matchedIndices.get(listPos);
                    this.vaultView.backingIndices[slot] = backingIdx;
                    this.vaultView.setItem(slot, backing.get(backingIdx).copy());
                } else {
                    this.vaultView.backingIndices[slot] = -1;
                    this.vaultView.setItem(slot, ItemStack.EMPTY);
                }
            }
        } finally {
            this.vaultView.suppressCallbacks = false;
        }
    }

    private void reloadFlowerPage() {
        if (this.serverProjector == null || this.serverCore == null || this.serverCore.getLevel() == null) {
            return;
        }
        List<ItemStack> backing = this.serverProjector.getBeehive().flowers();
        backing.removeIf(ItemStack::isEmpty);

        int totalPages = Math.max(1, backing.size() / FLOWER_PAGE_SIZE + 1);
        int page = Math.max(0, Math.min(this.flowerPage(), totalPages - 1));
        this.data.set(DATA_FLOWER_PAGE, page);
        this.data.set(DATA_FLOWER_TOTAL_PAGES, Math.min(Short.MAX_VALUE, totalPages));

        int base = page * FLOWER_PAGE_SIZE;
        this.flowerView.suppressCallbacks = true;
        try {
            for (int slot = 0; slot < FLOWER_PAGE_SIZE; slot++) {
                int backingIdx = base + slot;
                if (backingIdx < backing.size()) {
                    this.flowerView.backingIndices[slot] = backingIdx;
                    this.flowerView.setItem(slot, backing.get(backingIdx).copy());
                } else {
                    this.flowerView.backingIndices[slot] = -1;
                    this.flowerView.setItem(slot, ItemStack.EMPTY);
                }
            }
        } finally {
            this.flowerView.suppressCallbacks = false;
        }
    }

    public BlockPos corePos() {
        return this.corePos;
    }

    public int aeStatus() {
        return this.data.get(DATA_STATUS);
    }

    public int connectedSidesMask() {
        return this.data.get(DATA_SIDE_MASK);
    }

    public boolean isSideConnected(Direction direction) {
        return (connectedSidesMask() & (1 << direction.get3DDataValue())) != 0;
    }

    public int connectionCount() {
        return this.data.get(DATA_CONNECTIONS);
    }

    public int gridNodeCount() {
        return this.data.get(DATA_GRID_NODES);
    }

    public boolean isIntegrated() {
        return this.data.get(DATA_INTEGRATED) != 0;
    }

    public int energyPercent() {
        return this.data.get(DATA_ENERGY_PERCENT);
    }

    public int cpuCount() {
        return this.data.get(DATA_CPU_COUNT);
    }

    public int activeTab() {
        return this.data.get(DATA_ACTIVE_TAB);
    }

    public int page() {
        return Math.max(0, this.data.get(DATA_PAGE));
    }

    public int totalPatterns() {
        return Math.max(0, this.data.get(DATA_TOTAL_PATTERNS));
    }

    public int filteredPatterns() {
        return Math.max(0, this.data.get(DATA_FILTERED_PATTERNS));
    }

    public int totalPages() {
        return Math.max(1, this.data.get(DATA_TOTAL_PAGES));
    }

    public int flowerPage() {
        return Math.max(0, this.data.get(DATA_FLOWER_PAGE));
    }

    public int flowerTotalPages() {
        return Math.max(1, this.data.get(DATA_FLOWER_TOTAL_PAGES));
    }

    public boolean isProductiveBeesAvailable() {
        return this.data.get(DATA_PB_LOADED) != 0;
    }

    public boolean isMysticalAgricultureAvailable() {
        return this.data.get(DATA_MA_LOADED) != 0;
    }

    public boolean isCrystalCatalysisAvailable() {
        return this.data.get(DATA_CRYSTAL_LOADED) != 0;
    }

    public boolean isIndustrialForegoingAvailable() {
        return this.data.get(DATA_IF_LOADED) != 0;
    }

    public boolean isAe2ltLoaded() {
        return this.data.get(DATA_AE2LT_LOADED) != 0;
    }

    public boolean isIfeuLoaded() {
        return this.data.get(DATA_IFEU_LOADED) != 0;
    }

    public boolean isHostileNeuralAvailable() {
        return this.data.get(DATA_HNN_LOADED) != 0;
    }

    public boolean isAnyBiologyModAvailable() {
        return true;
    }

    public int bioSubTab() {
        int raw = this.data.get(DATA_BIO_SUBTAB);
        if (raw == SUBTAB_BEES && isProductiveBeesAvailable()) {
            return SUBTAB_BEES;
        }
        if (raw == SUBTAB_SEEDS) {
            return SUBTAB_SEEDS;
        }
        if (raw == SUBTAB_CATALYSIS && isCrystalCatalysisAvailable()) {
            return SUBTAB_CATALYSIS;
        }
        if (raw == SUBTAB_EXTRACTION && isIndustrialForegoingAvailable()) {
            return SUBTAB_EXTRACTION;
        }
        if (raw == SUBTAB_NEURAL && isHostileNeuralAvailable()) {
            return SUBTAB_NEURAL;
        }
        if (raw == SUBTAB_MOBS) {
            return SUBTAB_MOBS;
        }
        if (isProductiveBeesAvailable()) {
            return SUBTAB_BEES;
        }
        return SUBTAB_SEEDS;
    }

    public int researchSubTab() {
        int raw = this.data.get(DATA_RESEARCH_SUBTAB);
        if (raw == SUBTAB_STARGATE) {
            return SUBTAB_STARGATE;
        }
        if (raw == SUBTAB_BEES && isProductiveBeesAvailable()) {
            return SUBTAB_BEES;
        }
        if (raw == SUBTAB_SEEDS) {
            return SUBTAB_SEEDS;
        }
        if (raw == SUBTAB_CATALYSIS && isCrystalCatalysisAvailable()) {
            return SUBTAB_CATALYSIS;
        }
        if (raw == SUBTAB_EXTRACTION && isIndustrialForegoingAvailable()) {
            return SUBTAB_EXTRACTION;
        }
        if (raw == SUBTAB_NEURAL && isHostileNeuralAvailable()) {
            return SUBTAB_NEURAL;
        }
        if (raw == SUBTAB_MOBS) {
            return SUBTAB_MOBS;
        }
        if (isProductiveBeesAvailable()) {
            return SUBTAB_BEES;
        }
        return SUBTAB_SEEDS;
    }

    public boolean isPatternVaultActive() {
        return activeTab() == TAB_PATTERNS && isIntegrated();
    }

    public boolean isBiologyTabActive() {
        return activeTab() == TAB_BIOLOGY && isIntegrated() && isAnyBiologyModAvailable();
    }

    public boolean isBeeHiveSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_BEES && isProductiveBeesAvailable();
    }

    public boolean isSeedVaultSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_SEEDS;
    }

    public boolean isCatalysisSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_CATALYSIS && isCrystalCatalysisAvailable();
    }

    public boolean isExtractionSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_EXTRACTION && isIndustrialForegoingAvailable();
    }

    public boolean isNeuralSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_NEURAL && isHostileNeuralAvailable();
    }

    public boolean isMobFarmSubTabActive() {
        return isBiologyTabActive() && bioSubTab() == SUBTAB_MOBS;
    }

    public boolean isAnyResearchTabActive() {
        return activeTab() == TAB_RESEARCH && isIntegrated();
    }

    public boolean isBeeResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_BEES && isProductiveBeesAvailable();
    }

    public boolean isSeedResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_SEEDS;
    }

    public boolean isCrystalResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_CATALYSIS && isCrystalCatalysisAvailable();
    }

    public boolean isExtractionResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_EXTRACTION && isIndustrialForegoingAvailable();
    }

    public boolean isNeuralResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_NEURAL && isHostileNeuralAvailable();
    }

    public boolean isMobResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_MOBS;
    }

    public boolean isStargateResearchTabActive() {
        return isAnyResearchTabActive() && researchSubTab() == SUBTAB_STARGATE;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= this.slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();

        if (slot instanceof MysterySlot) {
            if (slot.mayPickup(player) && moveItemStackTo(stack,PLAYER_SLOT_START,PLAYER_SLOT_END,true))
                slot.set(ItemStack.EMPTY);
            return ItemStack.EMPTY;
        }
        if (isBiologyTabActive() && index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END
                && stack.is(ModItems.MYSTERY_CORE.get())) {
            int target = isBeeHiveSubTabActive() ? BEE_CORE_SLOT
                    : (isSeedVaultSubTabActive() ? SEED_CORE_SLOT
                    : (isCatalysisSubTabActive() ? CATALYSIS_CORE_SLOT
                    : (isExtractionSubTabActive() ? EXTRACTION_CORE_SLOT
                    : (isNeuralSubTabActive() ? NEURAL_CORE_SLOT : MOB_CORE_SLOT))));
            if (moveItemStackTo(stack,target,target+1,false)) {
                if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
                else slot.setChanged();
            }
            return ItemStack.EMPTY;
        }

        if (isPatternVaultActive()) {
            if (index < PAGE_SIZE) {
                // 样板仓 → 玩家背包（绝不落入生物/花槽，且防创造复制）
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                if (!player.level().isClientSide()) {
                    slot.set(ItemStack.EMPTY);
                } else {
                    this.vaultView.setItem(index, ItemStack.EMPTY);
                }
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (!Ae2Compat.isEncodedPattern(stack)) {
                    return ItemStack.EMPTY;
                }
                if (!player.level().isClientSide()) {
                    if (this.serverProjector == null || this.serverCore == null) {
                        return ItemStack.EMPTY;
                    }
                    if (Ae2Compat.containsDuplicatePattern(
                            player.level(), this.serverProjector.getPatterns(), stack, -1)) {
                        player.displayClientMessage(Component.translatable("message.ae2_lunyi.pattern_duplicate")
                                .withStyle(ChatFormatting.YELLOW), true);
                        this.broadcastChanges();
                        return ItemStack.EMPTY;
                    }
                    ItemStack single = stack.copyWithCount(1);
                    this.serverProjector.getPatterns().add(single);
                    stack.shrink(1);
                    slot.setChanged();
                    this.serverProjector.patternsChanged();
                    this.lastSyncedPatternVersion = this.serverProjector.getPatternVersion();
                    this.reloadVaultPage();
                    this.broadcastChanges();
                }
            }
            return ItemStack.EMPTY;
        }

        if (isBeeHiveSubTabActive()) {
            if (index >= FLOWER_SLOT_START && index < FLOWER_SLOT_END) {
                // 花库 → 玩家背包
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                if (!player.level().isClientSide()) {
                    slot.set(ItemStack.EMPTY);
                } else {
                    this.flowerView.setItem(index - FLOWER_SLOT_START, ItemStack.EMPTY);
                }
                return ItemStack.EMPTY;
            }
            if (index == BEE_INPUT_SLOT_INDEX) {
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                slot.set(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                // 玩家背包 → 蜜蜂投入 或 花库
                if (ProductiveBeesHiveBridge.isAcceptableBeeInput(stack)) {
                    if (!player.level().isClientSide() && absorbBeeStack(player, stack)) {
                        slot.set(ItemStack.EMPTY);
                        if (this.serverProjector != null) {
                            this.serverProjector.beehiveChanged();
                            this.lastSyncedBeehiveRevision = this.serverProjector.getBeehive().revision();
                            this.sendBiologySyncToViewer();
                        }
                        this.broadcastChanges();
                    }
                    return ItemStack.EMPTY;
                }
                if (!player.level().isClientSide()) {
                    if (this.serverProjector == null) {
                        return ItemStack.EMPTY;
                    }
                    this.serverProjector.getBeehive().flowers().add(stack.copyWithCount(1));
                    stack.shrink(1);
                    slot.setChanged();
                    this.serverProjector.getBeehive().flowersChanged();
                    this.serverProjector.beehiveChanged();
                    this.lastSyncedFlowerRevision = this.serverProjector.getBeehive().flowerRevision();
                    this.lastSyncedBeehiveRevision = this.serverProjector.getBeehive().revision();
                    this.reloadFlowerPage();
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                } else {
                    stack.shrink(1);
                    slot.setChanged();
                }
            }
            return ItemStack.EMPTY;
        }

        if (isSeedVaultSubTabActive()) {
            if (index == SEED_INPUT_SLOT_INDEX) {
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                slot.set(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (GrowableSeedBridge.isAcceptableSeed(stack)) {
                    if (!player.level().isClientSide()) {
                        int accepted = absorbSeedStack(stack);
                        if (accepted > 0) {
                            if (accepted >= stack.getCount()) {
                                slot.set(ItemStack.EMPTY);
                            } else {
                                stack.shrink(accepted);
                                slot.setChanged();
                            }
                            if (this.serverProjector != null) {
                                this.serverProjector.seedVaultChanged();
                                this.lastSyncedSeedVaultRevision = this.serverProjector.getSeedVault().revision();
                                this.sendBiologySyncToViewer();
                            }
                            this.broadcastChanges();
                        }
                    }
                    return ItemStack.EMPTY;
                }
            }
            return ItemStack.EMPTY;
        }

        if (isCatalysisSubTabActive()) {
            if (index == CATALYSIS_INPUT_SLOT_INDEX) {
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                slot.set(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (CrystalCatalysisBridge.isAcceptableCrystalBlock(player.level(), stack)) {
                    if (!player.level().isClientSide()) {
                        int accepted = absorbCrystalStack(player.level(), stack);
                        if (accepted > 0) {
                            if (accepted >= stack.getCount()) {
                                slot.set(ItemStack.EMPTY);
                            } else {
                                stack.shrink(accepted);
                                slot.setChanged();
                            }
                            if (this.serverProjector != null) {
                                this.serverProjector.catalysisChanged();
                                this.lastSyncedCatalysisRevision = this.serverProjector.getCatalysis().revision();
                                this.sendBiologySyncToViewer();
                            }
                            this.broadcastChanges();
                        }
                    }
                    return ItemStack.EMPTY;
                }
            }
            return ItemStack.EMPTY;
        }

        if (isExtractionSubTabActive()) {
            if (index >= EXTRACTION_SLOT_START && index < EXTRACTION_SLOT_END) {
                if (!this.moveItemStackTo(stack, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                if (stack.isEmpty()) {
                    slot.set(ItemStack.EMPTY);
                } else {
                    slot.setChanged();
                }
                if (!player.level().isClientSide() && this.serverProjector != null) {
                    this.serverProjector.extractionChanged();
                    this.lastSyncedExtractionRevision = this.serverProjector.getExtraction().revision();
                    this.sendBiologySyncToViewer();
                    this.broadcastChanges();
                }
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (!stack.is(ModItems.MYSTERY_CORE.get())
                        && this.moveItemStackTo(stack, EXTRACTION_SLOT_START, EXTRACTION_SLOT_END, false)) {
                    if (stack.isEmpty()) {
                        slot.set(ItemStack.EMPTY);
                    } else {
                        slot.setChanged();
                    }
                    if (!player.level().isClientSide() && this.serverProjector != null) {
                        this.serverProjector.extractionChanged();
                        this.lastSyncedExtractionRevision = this.serverProjector.getExtraction().revision();
                        this.sendBiologySyncToViewer();
                        this.broadcastChanges();
                    }
                }
            }
            return ItemStack.EMPTY;
        }

        if (isNeuralSubTabActive()) {
            if (index == NEURAL_INPUT_SLOT_INDEX) {
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                slot.set(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (HostileNeuralBridge.isAcceptableModel(stack)) {
                    if (!player.level().isClientSide()) {
                        int accepted = absorbNeuralStack(stack);
                        if (accepted > 0) {
                            if (accepted >= stack.getCount()) {
                                slot.set(ItemStack.EMPTY);
                            } else {
                                stack.shrink(accepted);
                                slot.setChanged();
                            }
                            if (this.serverProjector != null) {
                                this.serverProjector.neuralChanged();
                                this.lastSyncedNeuralRevision = this.serverProjector.getNeural().revision();
                                this.sendBiologySyncToViewer();
                            }
                            this.broadcastChanges();
                        }
                    }
                    return ItemStack.EMPTY;
                }
            }
            return ItemStack.EMPTY;
        }

        if (isMobFarmSubTabActive()) {
            if (index == MOB_INPUT_SLOT_INDEX) {
                ItemStack moving = stack.copy();
                if (!this.moveItemStackTo(moving, PLAYER_SLOT_START, PLAYER_SLOT_END, true)) {
                    return ItemStack.EMPTY;
                }
                slot.set(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            if (index >= PLAYER_SLOT_START && index < PLAYER_SLOT_END) {
                if (MobEggLootBridge.isAcceptableEgg(stack)) {
                    if (!player.level().isClientSide()) {
                        int accepted = absorbMobStack(stack);
                        if (accepted > 0) {
                            if (accepted >= stack.getCount()) {
                                slot.set(ItemStack.EMPTY);
                            } else {
                                stack.shrink(accepted);
                                slot.setChanged();
                            }
                            if (this.serverProjector != null) {
                                this.serverProjector.mobFarmChanged();
                                this.lastSyncedMobFarmRevision = this.serverProjector.getMobFarm().revision();
                                this.sendBiologySyncToViewer();
                            }
                            this.broadcastChanges();
                        }
                    }
                    return ItemStack.EMPTY;
                }
            }
            return ItemStack.EMPTY;
        }

        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if ((this.serverCore != null && this.serverCore.isRemoved())
                || (serverProjector != null && serverProjector.isRemoved())) {
            return false;
        }
        return this.access.evaluate((level, pos) ->
                level.getBlockState(pos).is(ModBlocks.HOLOGRAPHIC_CORE.get())
                        && player.distanceToSqr(
                                this.interactionPos.getX() + 0.5,
                                this.interactionPos.getY() + 0.5,
                                this.interactionPos.getZ() + 0.5) <= 64.0,
                true);
    }

    private final class VaultView extends SimpleContainer {
        private final int[] backingIndices = new int[PAGE_SIZE];
        private boolean suppressCallbacks;

        VaultView() {
            super(PAGE_SIZE);
            java.util.Arrays.fill(this.backingIndices, -1);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            if (!isPatternVaultActive() || !Ae2Compat.isEncodedPattern(stack)) {
                return false;
            }
            if (serverProjector != null && serverCore != null && serverCore.getLevel() != null
                    && !serverCore.getLevel().isClientSide()) {
                int ignoreIdx = (slot >= 0 && slot < this.backingIndices.length) ? this.backingIndices[slot] : -1;
                if (Ae2Compat.containsDuplicatePattern(
                        serverCore.getLevel(), serverProjector.getPatterns(), stack, ignoreIdx)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            super.setItem(slot, stack);
            if (!this.suppressCallbacks) {
                commitSlotChange(slot, stack);
            }
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack removed = super.removeItem(slot, amount);
            if (!this.suppressCallbacks && !removed.isEmpty()) {
                commitSlotChange(slot, this.getItem(slot));
            }
            return removed;
        }

        private void commitSlotChange(int slot, ItemStack stack) {
            if (serverProjector == null || serverCore == null || serverCore.getLevel() == null
                    || serverCore.getLevel().isClientSide()) {
                return;
            }
            List<ItemStack> backing = serverProjector.getPatterns();
            int idx = this.backingIndices[slot];
            if (idx >= 0 && idx < backing.size()) {
                backing.set(idx, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
            } else if (!stack.isEmpty()) {
                backing.add(stack.copyWithCount(1));
                this.backingIndices[slot] = backing.size() - 1;
            }
            serverProjector.patternsChanged();
            lastSyncedPatternVersion = serverProjector.getPatternVersion();
            reloadVaultPage();
            broadcastChanges();
        }
    }

    private final class BeeInputContainer extends SimpleContainer {
        BeeInputContainer() {
            super(1);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isBeeHiveSubTabActive() && ProductiveBeesHiveBridge.isAcceptableBeeInput(stack);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty() && serverProjector != null && serverCore != null
                    && serverCore.getLevel() != null && !serverCore.getLevel().isClientSide()) {
                if (absorbBeeStack(viewer, stack)) {
                    super.setItem(slot, ItemStack.EMPTY);
                    serverProjector.beehiveChanged();
                    lastSyncedBeehiveRevision = serverProjector.getBeehive().revision();
                    sendBiologySyncToViewer();
                    broadcastChanges();
                    return;
                }
            }
            super.setItem(slot, stack);
        }
    }

    private final class FlowerView extends SimpleContainer {
        private final int[] backingIndices = new int[FLOWER_PAGE_SIZE];
        private boolean suppressCallbacks;

        FlowerView() {
            super(FLOWER_PAGE_SIZE);
            java.util.Arrays.fill(this.backingIndices, -1);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isBeeHiveSubTabActive() && !stack.isEmpty() && !stack.is(ModItems.MYSTERY_CORE.get());
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            super.setItem(slot, stack);
            if (!this.suppressCallbacks) {
                commitSlotChange(slot, stack);
            }
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack removed = super.removeItem(slot, amount);
            if (!this.suppressCallbacks && !removed.isEmpty()) {
                commitSlotChange(slot, this.getItem(slot));
            }
            return removed;
        }

        private void commitSlotChange(int slot, ItemStack stack) {
            if (serverProjector == null || serverCore == null || serverCore.getLevel() == null
                    || serverCore.getLevel().isClientSide()) {
                return;
            }
            List<ItemStack> backing = serverProjector.getBeehive().flowers();
            int idx = this.backingIndices[slot];
            if (idx >= 0 && idx < backing.size()) {
                backing.set(idx, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
            } else if (!stack.isEmpty()) {
                backing.add(stack.copyWithCount(1));
                this.backingIndices[slot] = backing.size() - 1;
            }
            serverProjector.getBeehive().flowersChanged();
            serverProjector.beehiveChanged();
            lastSyncedFlowerRevision = serverProjector.getBeehive().flowerRevision();
            lastSyncedBeehiveRevision = serverProjector.getBeehive().revision();
            reloadFlowerPage();
            sendBiologySyncToViewer();
            broadcastChanges();
        }
    }

    private final class SeedInputContainer extends SimpleContainer {
        SeedInputContainer() {
            super(1);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isSeedVaultSubTabActive() && GrowableSeedBridge.isAcceptableSeed(stack);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty() && serverProjector != null && serverCore != null
                    && serverCore.getLevel() != null && !serverCore.getLevel().isClientSide()) {
                int accepted = absorbSeedStack(stack);
                if (accepted > 0) {
                    ItemStack leftover = accepted >= stack.getCount()
                            ? ItemStack.EMPTY
                            : stack.copyWithCount(stack.getCount() - accepted);
                    super.setItem(slot, leftover);
                    serverProjector.seedVaultChanged();
                    lastSyncedSeedVaultRevision = serverProjector.getSeedVault().revision();
                    sendBiologySyncToViewer();
                    broadcastChanges();
                    return;
                }
            }
            super.setItem(slot, stack);
        }
    }

    private final class PatternVaultSlot extends Slot {
        PatternVaultSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isPatternVaultActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return this.container.canPlaceItem(this.getContainerSlot(), stack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private final class MysterySlot extends Slot {
        MysterySlot(Container cores, int module) {
            super(cores,module,MYSTERY_X,MYSTERY_Y);
        }

        @Override public boolean isActive() {
            if (serverCore != null && (serverProjector == null || serverProjector.isRemoved())) {
                return false;
            }
            return switch (getContainerSlot()) {
                case CORE_SLOT_BEES -> isBeeHiveSubTabActive();
                case CORE_SLOT_SEEDS -> isSeedVaultSubTabActive();
                case CORE_SLOT_CATALYSIS -> isCatalysisSubTabActive();
                case CORE_SLOT_EXTRACTION -> isExtractionSubTabActive();
                case CORE_SLOT_NEURAL -> isNeuralSubTabActive();
                case CORE_SLOT_MOBS -> isMobFarmSubTabActive();
                default -> false;
            };
        }

        @Override public boolean mayPlace(ItemStack stack) {
            return isActive() && stack.is(ModItems.MYSTERY_CORE.get());
        }

        @Override public boolean mayPickup(Player player) { return isActive(); }
        @Override public int getMaxStackSize() { return 1; }
    }

    private final class BeeInputSlot extends Slot {
        BeeInputSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isBeeHiveSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isBeeHiveSubTabActive() && ProductiveBeesHiveBridge.isAcceptableBeeInput(stack);
        }
    }

    private final class FlowerSlot extends Slot {
        FlowerSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isBeeHiveSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isBeeHiveSubTabActive() && !stack.isEmpty() && !stack.is(ModItems.MYSTERY_CORE.get());
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }
    }

    private final class SeedInputSlot extends Slot {
        SeedInputSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isSeedVaultSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isSeedVaultSubTabActive() && GrowableSeedBridge.isAcceptableSeed(stack);
        }
    }

    private final class CatalysisInputContainer extends SimpleContainer {
        CatalysisInputContainer() {
            super(1);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isCatalysisSubTabActive() && CrystalCatalysisBridge.isAcceptableCrystalBlock(menuLevel, stack);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty() && serverProjector != null && serverCore != null
                    && serverCore.getLevel() != null && !serverCore.getLevel().isClientSide()) {
                int accepted = absorbCrystalStack(serverCore.getLevel(), stack);
                if (accepted > 0) {
                    ItemStack leftover = accepted >= stack.getCount()
                            ? ItemStack.EMPTY
                            : stack.copyWithCount(stack.getCount() - accepted);
                    super.setItem(slot, leftover);
                    serverProjector.catalysisChanged();
                    lastSyncedCatalysisRevision = serverProjector.getCatalysis().revision();
                    sendBiologySyncToViewer();
                    broadcastChanges();
                    return;
                }
            }
            super.setItem(slot, stack);
        }
    }

    private final class CatalysisInputSlot extends Slot {
        CatalysisInputSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isCatalysisSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isCatalysisSubTabActive() && CrystalCatalysisBridge.isAcceptableCrystalBlock(menuLevel, stack);
        }
    }

    private final class ExtractionCatalystSlot extends Slot {
        ExtractionCatalystSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isExtractionSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isExtractionSubTabActive() && !stack.isEmpty() && !stack.is(ModItems.MYSTERY_CORE.get());
        }
    }

    private final class NeuralInputContainer extends SimpleContainer {
        NeuralInputContainer() {
            super(1);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isNeuralSubTabActive() && HostileNeuralBridge.isAcceptableModel(stack);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty() && serverProjector != null && serverCore != null
                    && serverCore.getLevel() != null && !serverCore.getLevel().isClientSide()) {
                int accepted = absorbNeuralStack(stack);
                if (accepted > 0) {
                    ItemStack leftover = accepted >= stack.getCount()
                            ? ItemStack.EMPTY
                            : stack.copyWithCount(stack.getCount() - accepted);
                    super.setItem(slot, leftover);
                    serverProjector.neuralChanged();
                    lastSyncedNeuralRevision = serverProjector.getNeural().revision();
                    sendBiologySyncToViewer();
                    broadcastChanges();
                    return;
                }
            }
            super.setItem(slot, stack);
        }
    }

    private final class NeuralInputSlot extends Slot {
        NeuralInputSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isNeuralSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isNeuralSubTabActive() && HostileNeuralBridge.isAcceptableModel(stack);
        }
    }

    private final class MobInputContainer extends SimpleContainer {
        MobInputContainer() {
            super(1);
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return isMobFarmSubTabActive() && MobEggLootBridge.isAcceptableEgg(stack);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            if (!stack.isEmpty() && serverProjector != null && serverCore != null
                    && serverCore.getLevel() != null && !serverCore.getLevel().isClientSide()) {
                int accepted = absorbMobStack(stack);
                if (accepted > 0) {
                    ItemStack leftover = accepted >= stack.getCount()
                            ? ItemStack.EMPTY
                            : stack.copyWithCount(stack.getCount() - accepted);
                    super.setItem(slot, leftover);
                    serverProjector.mobFarmChanged();
                    lastSyncedMobFarmRevision = serverProjector.getMobFarm().revision();
                    sendBiologySyncToViewer();
                    broadcastChanges();
                    return;
                }
            }
            super.setItem(slot, stack);
        }
    }

    private final class MobInputSlot extends Slot {
        MobInputSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isMobFarmSubTabActive();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return isMobFarmSubTabActive() && MobEggLootBridge.isAcceptableEgg(stack);
        }
    }

    private final class TabbedPlayerSlot extends Slot {
        TabbedPlayerSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public boolean isActive() {
            return isPatternVaultActive() || isBiologyTabActive() || isAnyResearchTabActive();
        }
    }
}
