package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.AstralBeehiveData;
import com.dianzhong.lunyi.block.AstralCatalysisData;
import com.dianzhong.lunyi.block.AstralExtractionData;
import com.dianzhong.lunyi.block.AstralMobFarmData;
import com.dianzhong.lunyi.block.AstralNeuralData;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import com.dianzhong.lunyi.block.HolographicCoreMenu;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat.HolographicCoreNetworkSnapshot;
import com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge;
import com.dianzhong.lunyi.compat.neural.HostileNeuralBridge;
import com.dianzhong.lunyi.network.AstralBiologyActionPayload;
import com.dianzhong.lunyi.network.AstralBiologySyncPayload;
import com.dianzhong.lunyi.network.AstralPatternActionPayload;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.platform.Lighting;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 全息矩阵核心主界面。
 * <p>
 * 顶部提供「星渊仪 / 样板 / 生物（仅安装丰产蜜蜂时显示）/ 研究」多页切换。
 */
public final class HolographicCoreScreen extends AbstractContainerScreen<HolographicCoreMenu> {
    private static final int PANEL_W = 340;
    private static final int PANEL_H = 228;

    private static final int COL_BG = 0xEE0D131B;
    private static final int COL_HEADER = 0xF5141E2A;
    private static final int COL_CARD = 0xD9111923;
    private static final int COL_VIEWPORT = 0xE60A1017;
    private static final int COL_BORDER_DARK = 0xFF1A2532;
    private static final int COL_SUB_BORDER = 0xFF283A4B;
    private static final int COL_GRID_LINE = 0x2467C8DC;

    // AE2 平板凹槽色系（融合全息深蓝金属质感）
    private static final int COL_AE2_WELL = 0xFF192431;
    private static final int COL_AE2_SLOT = 0xFF202D3C;
    private static final int COL_AE2_SLOT_DARK = 0xFF0E1620;
    private static final int COL_AE2_SLOT_LIGHT = 0xFF394E65;

    private static final int COL_CYAN = 0xFF67D8E8;
    private static final int COL_CYAN_BRIGHT = 0xFFC8F4FF;
    private static final int COL_GOLD = 0xFFDFC396;
    private static final int COL_BIO = 0xFF6DE6A8;
    private static final int COL_SEED = 0xFF8BE86D;
    private static final int COL_CRYSTAL = 0xFF6CE6FF;
    private static final int COL_EXTRACT = 0xFFFF8EC6;
    private static final int COL_NEURAL = 0xFFFFB85C;
    private static final int COL_MOB = 0xFFFF7A7A;
    private static final int COL_RESEARCH = 0xFFB09BFF;
    private static final int COL_STARGATE = 0xFFD99BF6;
    private static final int COL_WARN = 0xFFFF8A7A;
    private static final int COL_TEXT_TITLE = 0xFFEBF9FF;
    private static final int COL_TEXT_MAIN = 0xFFDCE8F0;
    private static final int COL_TEXT_MUTED = 0xFF7F95A8;

    private static final int COL_BTN_OFF = 0xDD172330;
    private static final int COL_BTN_HOVER = 0xEB22384C;
    private static final int COL_BTN_ACTIVE = 0xEE183F4C;

    private static final int BEE_VISIBLE_ROWS = 6;
    private static final int BEE_ROW_STEP = 25;
    private static final int BEE_ROW_H = 23;
    static final int BIO_SCROLLBAR_X_OFFSET = 327;
    static final int BIO_SCROLLBAR_Y_OFFSET = 53;
    static final int BIO_SCROLLBAR_H = BEE_VISIBLE_ROWS * BEE_ROW_STEP - 2;
    static final int BIO_SCROLLBAR_HIT_X_OFFSET = 325;
    static final int BIO_SCROLLBAR_HIT_W = 6;
    static final int BIO_SCROLLBAR_MIN_THUMB_H = 14;
    private static final int RESEARCH_ROW_STEP = 20;
    private static final int SEED_RESEARCH_ROW_STEP = 26;
    private static final int SEED_RESEARCH_ROW_H = 24;
    private static final int NEURAL_RESEARCH_ROW_STEP = 28;
    private static final int NEURAL_RESEARCH_ROW_H = 26;
    private static final int STARGATE_ROW_STEP = 28;
    private static final int STARGATE_ROW_H = 25;

    private record ResearchSubTab(int subTabId, int buttonId, int x, int y, int w, int h,
                                  Component label, int color) {}

    private static final String[] STARGATE_RECIPE_SLOTS = {
            "minecraft:purple_stained_glass", "ae2_lunyi:prism_abyss", "minecraft:purple_stained_glass",
            "ae2_lunyi:prism_rose", "ae2_lunyi:prism_core", "ae2_lunyi:prism_opal",
            "minecraft:purple_stained_glass", "ae2_lunyi:prism_star", "minecraft:purple_stained_glass"
    };

    private static final Direction[] FACE_ORDER = {
            Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private final ItemStack coreIcon = new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
    private final ItemStack prismBuilderIcon = new ItemStack(ModItems.PRISM_BUILDER.get());
    private final ItemStack[] researchIcons = new ItemStack[AstralBeehiveData.RESEARCH_COUNT];
    private final ItemStack[] farmlandIcons = new ItemStack[AstralSeedVaultData.TIER_COUNT];
    private final ItemStack[] fallbackFarmlandIcons = new ItemStack[AstralSeedVaultData.TIER_COUNT];
    private final ItemStack[] neuralResearchIcons = new ItemStack[AstralNeuralData.TIER_COUNT];
    private final ItemStack[] mobResearchIcons = new ItemStack[AstralMobFarmData.TIER_COUNT];
    private final ItemStack[] stargateIcons = new ItemStack[AstralResearchData.STARGATE_REQ_COUNT];
    private final ItemStack[] crystalResearchIcons = new ItemStack[AstralCatalysisData.RESEARCH_COUNT];
    private ItemStack laserDrillIcon = ItemStack.EMPTY;
    private final ItemStack[] stargateRecipeIcons = new ItemStack[9];
    private final Map<String, ItemStack> itemIconCache = new HashMap<>();
    private final Map<String, ItemStack> neuralModelIconCache = new HashMap<>();
    private EditBox searchBox;
    private String lastSentSearch = "";
    private int beeScrollOffset = 0;
    private int seedScrollOffset = 0;
    private int crystalScrollOffset = 0;
    private int neuralScrollOffset = 0;
    private int mobScrollOffset = 0;
    private int draggingScrollSubTab = -1;
    private double scrollDragGrabOffset = 0.0;
    private long dismantleConfirmUntilMs = 0L;

    // 动态计算的顶部页签矩形，供渲染与点击复用
    private int tabOverviewX, tabOverviewW;
    private int tabPatternsX, tabPatternsW;
    private int tabBiologyX, tabBiologyW;
    private int tabResearchX, tabResearchW;

    public HolographicCoreScreen(HolographicCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = PANEL_W;
        this.imageHeight = PANEL_H;
        initResearchIcons();
    }

    private void initResearchIcons() {
        for (int i = 0; i < AstralBeehiveData.RESEARCH_COUNT; i++) {
            this.researchIcons[i] = lookupItemStack(AstralBeehiveData.researchItemId(i));
        }
        for (int i = 0; i < AstralSeedVaultData.TIER_COUNT; i++) {
            this.farmlandIcons[i] = lookupItemStack(AstralSeedVaultData.farmlandItemId(i, true));
            this.fallbackFarmlandIcons[i] = lookupItemStack(AstralSeedVaultData.farmlandItemId(i, false));
        }
        for (int i = 0; i < AstralNeuralData.TIER_COUNT; i++) {
            this.neuralResearchIcons[i] = lookupItemStack(AstralNeuralData.researchItemId(i));
        }
        for (int i = 0; i < AstralMobFarmData.TIER_COUNT; i++) {
            this.mobResearchIcons[i] = lookupItemStack(AstralMobFarmData.researchItemId(i));
        }
        for (int i = 0; i < AstralResearchData.STARGATE_REQ_COUNT; i++) {
            this.stargateIcons[i] = lookupItemStack(AstralResearchData.stargateItemId(i));
        }
        for (int i = 0; i < AstralCatalysisData.RESEARCH_COUNT; i++) {
            this.crystalResearchIcons[i] = lookupItemStack(AstralCatalysisData.researchItemId(i));
        }
        this.laserDrillIcon = lookupItemStack(AstralExtractionData.ITEM_LASER_DRILL);
        for (int i = 0; i < STARGATE_RECIPE_SLOTS.length; i++) {
            this.stargateRecipeIcons[i] = lookupItemStack(STARGATE_RECIPE_SLOTS[i]);
        }
    }

    private ItemStack seedResearchIcon(int tier) {
        int idx = Math.max(0, Math.min(AstralSeedVaultData.TIER_COUNT - 1, tier));
        return this.menu.isMysticalAgricultureAvailable() ? this.farmlandIcons[idx] : this.fallbackFarmlandIcons[idx];
    }

    private ItemStack lookupNeuralModelIcon(String modelId) {
        if (modelId == null || modelId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return this.neuralModelIconCache.computeIfAbsent(modelId, id -> HostileNeuralBridge.createModelStack(id, 0));
    }

    private ItemStack lookupItemStack(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return this.itemIconCache.computeIfAbsent(itemId, key -> {
            ResourceLocation rl = ResourceLocation.tryParse(key);
            if (rl != null && BuiltInRegistries.ITEM.containsKey(rl)) {
                Item item = BuiltInRegistries.ITEM.get(rl);
                if (item != Items.AIR) {
                    return new ItemStack(item);
                }
            }
            return ItemStack.EMPTY;
        });
    }

    @Override
    protected void init() {
        super.init();
        int searchX = this.leftPos + 190;
        int searchY = this.topPos + 54;
        this.searchBox = new EditBox(this.font, searchX, searchY, 134, 15,
                Component.translatable("gui.ae2_lunyi.holographic_core.search_hint"));
        this.searchBox.setMaxLength(80);
        this.searchBox.setBordered(true);
        this.searchBox.setTextColor(COL_TEXT_TITLE);
        this.searchBox.setTextColorUneditable(COL_TEXT_MUTED);
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.holographic_core.search_hint"));
        this.searchBox.setValue(this.lastSentSearch);
        this.searchBox.setResponder(this::onSearchChanged);
        this.addRenderableWidget(this.searchBox);
        updateSearchVisibility();
    }

    private void onSearchChanged(String value) {
        String safe = value == null ? "" : value;
        if (!safe.equals(this.lastSentSearch)) {
            this.lastSentSearch = safe;
            PacketDistributor.sendToServer(AstralPatternActionPayload.setSearch(safe));
        }
    }

    private void updateSearchVisibility() {
        if (this.searchBox == null) {
            return;
        }
        boolean show = this.menu.isPatternVaultActive();
        this.searchBox.setVisible(show);
        this.searchBox.setEditable(show);
        if (!show && this.searchBox.isFocused()) {
            this.searchBox.setFocused(false);
        }
    }

    private boolean hasActiveInventoryLayout() {
        return this.menu.isPatternVaultActive()
                || this.menu.isBiologyTabActive()
                || this.menu.isAnyResearchTabActive();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateSearchVisibility();
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // 全自定义界面，不绘制原版标题和背包标签
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateSearchVisibility();
        super.render(graphics, mouseX, mouseY, partialTick);
        renderCustomTooltips(graphics, mouseX, mouseY);
        this.renderTooltip(graphics, mouseX, mouseY);
    }

    private void renderCustomTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.menu.activeTab() == HolographicCoreMenu.TAB_OVERVIEW && this.menu.isIntegrated()) {
            int footerY = this.topPos + PANEL_H - 28;
            int closeW = 52;
            int dismantleW = 74;
            int closeX = this.leftPos + PANEL_W - closeW - 10;
            int dismantleX = closeX - 5 - dismantleW;
            int btnY = footerY + 5;
            if (hit(mouseX, mouseY, dismantleX, btnY, dismantleW, 18)) {
                boolean online = this.menu.aeStatus() == HolographicCoreNetworkSnapshot.STATUS_ONLINE;
                List<Component> tip = online
                        ? List.of(
                                Component.translatable("gui.ae2_lunyi.holographic_core.dismantle_tip_1").withStyle(ChatFormatting.GOLD),
                                Component.translatable("gui.ae2_lunyi.holographic_core.dismantle_tip_2").withStyle(ChatFormatting.GRAY))
                        : List.of(
                                Component.translatable("gui.ae2_lunyi.holographic_core.dismantle_no_ae").withStyle(ChatFormatting.RED));
                graphics.renderTooltip(this.font, tip, Optional.empty(), mouseX, mouseY);
            }
            return;
        }
        if (this.menu.isPatternVaultActive()) {
            int rx = this.leftPos + 190;
            int ry = this.topPos + 74;
            if (hit(mouseX, mouseY, rx, ry, 134, 18)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.migrate_tooltip"),
                        mouseX, mouseY);
            }
            return;
        }
        if (this.menu.isBiologyTabActive() && hit(mouseX,mouseY,
                leftPos + HolographicCoreMenu.MYSTERY_X - 1,topPos + HolographicCoreMenu.MYSTERY_Y - 1,18,18)) {
            if (this.hoveredSlot == null || !this.hoveredSlot.hasItem()) {
                graphics.renderTooltip(this.font,Component.translatable("gui.ae2_lunyi.holographic_core.bio.mystery")
                        .withStyle(ChatFormatting.LIGHT_PURPLE),mouseX,mouseY);
            }
            return;
        }
        if (this.menu.isBeeHiveSubTabActive()) {
            renderBiologyTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isSeedVaultSubTabActive()) {
            renderSeedVaultTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isCatalysisSubTabActive()) {
            renderCatalysisTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isExtractionSubTabActive()) {
            renderExtractionTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isNeuralSubTabActive()) {
            renderNeuralTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isMobFarmSubTabActive()) {
            renderMobFarmTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isBeeResearchTabActive()) {
            renderBeeResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isSeedResearchTabActive()) {
            renderSeedResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isCrystalResearchTabActive()) {
            renderCrystalResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isExtractionResearchTabActive()) {
            renderExtractionResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isNeuralResearchTabActive()) {
            renderNeuralResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isMobResearchTabActive()) {
            renderMobResearchTooltips(graphics, mouseX, mouseY);
            return;
        }
        if (this.menu.isStargateResearchTabActive()) {
            renderStargateResearchTooltips(graphics, mouseX, mouseY);
        }
    }

    private void renderBiologyTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.draggingScrollSubTab != -1) {
            return;
        }
        int px = this.leftPos;
        int py = this.topPos;
        if (hit(mouseX, mouseY, px + HolographicCoreMenu.BEE_INPUT_X - 1, py + HolographicCoreMenu.BEE_INPUT_Y - 1, 18, 18)
                && this.menu.getSlot(72).getItem().isEmpty()) {
            graphics.renderTooltip(this.font, List.of(
                    Component.translatable("gui.ae2_lunyi.holographic_core.bio.input_tip_1").withStyle(ChatFormatting.AQUA),
                    Component.translatable("gui.ae2_lunyi.holographic_core.bio.input_tip_2").withStyle(ChatFormatting.GRAY)),
                    Optional.empty(), mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();
        if (hit(mouseX, mouseY, px + 101, py + 51, 75, 16)) {
            if (!bio.autoCentrifugeUnlocked()) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.bio.centrifuge_locked_tip"),
                        mouseX, mouseY);
            } else {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.bio.centrifuge_toggle_tip"),
                        mouseX, mouseY);
            }
            return;
        }

        List<AstralBiologySyncPayload.BeeRow> bees = bio.bees();
        clampBeeScroll(bees.size());
        int listX = px + 190;
        int listW = 136;
        for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
            int idx = this.beeScrollOffset + i;
            if (idx >= bees.size()) {
                break;
            }
            int ry = py + 53 + i * BEE_ROW_STEP;
            if (!hit(mouseX, mouseY, listX, ry, listW, BEE_ROW_H)) {
                continue;
            }
            if (hit(mouseX, mouseY, listX + listW - 33, ry + 11, 15, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.bio.withdraw_tip"),
                        mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 16, ry + 11, 14, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.bio.remove_tip"),
                        mouseX, mouseY);
                return;
            }
            AstralBiologySyncPayload.BeeRow row = bees.get(idx);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(row.displayName()).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.tip_gene",
                    geneLabel(row.productivityGene())).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.tip_count",
                    row.count()).withStyle(ChatFormatting.WHITE));
            if (row.flowerMatched()) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.tip_flower_ok")
                        .withStyle(ChatFormatting.GREEN));
            } else {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.tip_flower_missing",
                        row.flowerHint()).withStyle(ChatFormatting.RED));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderSeedVaultTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.draggingScrollSubTab != -1) {
            return;
        }
        int px = this.leftPos;
        int py = this.topPos;
        if (hit(mouseX, mouseY, px + HolographicCoreMenu.SEED_INPUT_X - 1, py + HolographicCoreMenu.SEED_INPUT_Y - 1, 18, 18)
                && this.menu.getSlot(HolographicCoreMenu.SEED_INPUT_SLOT_INDEX).getItem().isEmpty()) {
            graphics.renderTooltip(this.font, List.of(
                    Component.translatable("gui.ae2_lunyi.holographic_core.seed.input_tip_1").withStyle(ChatFormatting.GREEN),
                    Component.translatable("gui.ae2_lunyi.holographic_core.seed.input_tip_2").withStyle(ChatFormatting.GRAY)),
                    Optional.empty(), mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();
        List<AstralBiologySyncPayload.SeedRow> seeds = bio.seeds();
        clampSeedScroll(seeds.size());
        int listX = px + 190;
        int listW = 136;
        int mult = Math.max(1, bio.seedYieldPercent() / 100);
        for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
            int idx = this.seedScrollOffset + i;
            if (idx >= seeds.size()) {
                break;
            }
            int ry = py + 53 + i * BEE_ROW_STEP;
            if (!hit(mouseX, mouseY, listX, ry, listW, BEE_ROW_H)) {
                continue;
            }
            AstralBiologySyncPayload.SeedRow row = seeds.get(idx);
            if (hit(mouseX, mouseY, listX + listW - 60, ry + 11, 25, 11)) {
                String tipKey = !row.selfToggleable()
                        ? "gui.ae2_lunyi.holographic_core.seed.self_locked_tip"
                        : (row.outputSeed()
                                ? "gui.ae2_lunyi.holographic_core.seed.self_toggle_tip_on"
                                : "gui.ae2_lunyi.holographic_core.seed.self_toggle_tip_off");
                graphics.renderTooltip(this.font, Component.translatable(tipKey), mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 33, ry + 11, 15, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.withdraw_tip"),
                        mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 16, ry + 11, 14, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.remove_tip"),
                        mouseX, mouseY);
                return;
            }
            ItemStack essenceStack = lookupItemStack(row.essenceItemId());
            Component outputDesc = row.outputSummary() != null && !row.outputSummary().isEmpty()
                    ? Component.literal(row.outputSummary())
                    : (!essenceStack.isEmpty()
                            ? essenceStack.getHoverName()
                            : Component.literal(row.essenceItemId()));
            long perCycle = AstralSeedVaultData.saturatingMul(row.count(), mult);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(row.displayName()).withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.seed.tip_count",
                    row.count(), AstralSeedVaultData.MAX_STACK_PER_TYPE).withStyle(ChatFormatting.WHITE));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.seed.tip_essence",
                    outputDesc).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.seed.tip_rate",
                    formatCompactCount(perCycle), bio.seedIntervalTicks()).withStyle(ChatFormatting.GOLD));
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderCatalysisTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.draggingScrollSubTab != -1) {
            return;
        }
        int px = this.leftPos;
        int py = this.topPos;
        if (hit(mouseX, mouseY, px + HolographicCoreMenu.CATALYSIS_INPUT_X - 1,
                py + HolographicCoreMenu.CATALYSIS_INPUT_Y - 1, 18, 18)
                && this.menu.getSlot(HolographicCoreMenu.CATALYSIS_INPUT_SLOT_INDEX).getItem().isEmpty()) {
            graphics.renderTooltip(this.font, List.of(
                    Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.input_tip_1").withStyle(ChatFormatting.AQUA),
                    Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.input_tip_2").withStyle(ChatFormatting.GRAY)),
                    Optional.empty(), mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();
        List<AstralBiologySyncPayload.CrystalRow> crystals = bio.crystals();
        clampCrystalScroll(crystals.size());
        int listX = px + 190;
        int listW = 136;
        int mult = Math.max(1, bio.catalysisYieldMultiplier());
        for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
            int idx = this.crystalScrollOffset + i;
            if (idx >= crystals.size()) {
                break;
            }
            int ry = py + 53 + i * BEE_ROW_STEP;
            if (!hit(mouseX, mouseY, listX, ry, listW, BEE_ROW_H)) {
                continue;
            }
            AstralBiologySyncPayload.CrystalRow row = crystals.get(idx);
            if (row.outputToggleable() && hit(mouseX, mouseY, listX + listW - 66, ry + 11, 31, 11)) {
                String tipKey = row.outputMatterBall()
                        ? "gui.ae2_lunyi.holographic_core.catalysis.toggle_tip_matter_ball"
                        : "gui.ae2_lunyi.holographic_core.catalysis.toggle_tip_singularity";
                graphics.renderTooltip(this.font, Component.translatable(tipKey), mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 33, ry + 11, 15, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.withdraw_tip"),
                        mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 16, ry + 11, 14, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.remove_tip"),
                        mouseX, mouseY);
                return;
            }
            ItemStack crystalStack = lookupItemStack(row.crystalItemId());
            Component crystalName = !crystalStack.isEmpty()
                    ? crystalStack.getHoverName()
                    : Component.literal(row.crystalItemId());
            long perCycle = AstralSeedVaultData.saturatingMul(row.count(), mult);
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(row.displayName()).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.tip_count",
                    row.count(), AstralCatalysisData.MAX_STACK_PER_TYPE).withStyle(ChatFormatting.WHITE));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.tip_output",
                    crystalName).withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.tip_rate",
                    formatCompactCount(perCycle), bio.catalysisIntervalTicks()).withStyle(ChatFormatting.GOLD));
            if (row.outputToggleable()) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.tip_toggle_hint")
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderExtractionTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        boolean ifeu = bio.ifeuLoaded() || this.menu.isIfeuLoaded();
        var specs = IndustrialForegoingBridge.availableSpecs(ifeu);
        int listX = px + 190;
        int listW = 136;
        int mult = Math.max(1, bio.extractionYieldMultiplier());
        for (int i = 0; i < specs.size(); i++) {
            var spec = specs.get(i);
            int ry = py + 53 + i * 28;
            if (!hit(mouseX, mouseY, listX, ry, listW, 26)) {
                continue;
            }
            boolean active = (bio.extractionActiveMask() & (1 << spec.index())) != 0;
            long perCycle = AstralSeedVaultData.saturatingMul(spec.baseAmount(), mult);
            List<Component> lines = new ArrayList<>();
            lines.add(extractionRecipeName(spec.index()).copy().withStyle(ChatFormatting.LIGHT_PURPLE));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.extraction.tip_req_" + spec.index())
                    .withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.extraction.tip_rate",
                    formatCompactCount(perCycle), bio.extractionIntervalTicks()).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable(active
                    ? "gui.ae2_lunyi.holographic_core.extraction.tip_active"
                    : "gui.ae2_lunyi.holographic_core.extraction.tip_inactive")
                    .withStyle(active ? ChatFormatting.GREEN : ChatFormatting.RED));
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderNeuralTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        if (hit(mouseX, mouseY, px + HolographicCoreMenu.NEURAL_INPUT_X - 1,
                py + HolographicCoreMenu.NEURAL_INPUT_Y - 1, 18, 18)
                && this.menu.getSlot(HolographicCoreMenu.NEURAL_INPUT_SLOT_INDEX).getItem().isEmpty()) {
            graphics.renderTooltip(this.font, List.of(
                    Component.translatable("gui.ae2_lunyi.holographic_core.neural.input_tip_1").withStyle(ChatFormatting.GOLD),
                    Component.translatable("gui.ae2_lunyi.holographic_core.neural.input_tip_2").withStyle(ChatFormatting.GRAY)),
                    Optional.empty(), mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();
        List<AstralBiologySyncPayload.NeuralRow> models = bio.neuralModels();
        clampNeuralScroll(models.size());
        int listX = px + 190;
        int listW = 136;
        int mult = Math.max(1, bio.neuralYieldMultiplier());
        for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
            int idx = this.neuralScrollOffset + i;
            if (idx >= models.size()) {
                break;
            }
            int ry = py + 53 + i * BEE_ROW_STEP;
            if (!hit(mouseX, mouseY, listX, ry, listW, BEE_ROW_H)) {
                continue;
            }
            AstralBiologySyncPayload.NeuralRow row = models.get(idx);
            if (hit(mouseX, mouseY, listX + listW - 60, ry + 11, 25, 11)) {
                String tipKey = row.outputPrediction()
                        ? "gui.ae2_lunyi.holographic_core.neural.pred_toggle_tip_on"
                        : "gui.ae2_lunyi.holographic_core.neural.pred_toggle_tip_off";
                graphics.renderTooltip(this.font, Component.translatable(tipKey), mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 33, ry + 11, 15, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.neural.withdraw_tip"),
                        mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 16, ry + 11, 14, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.neural.remove_tip"),
                        mouseX, mouseY);
                return;
            }
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(row.displayName()).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.neural.tip_count",
                    row.count(), AstralNeuralData.MAX_MODELS_PER_TYPE).withStyle(ChatFormatting.WHITE));
            String tierLabel = row.tierName() != null && !row.tierName().isEmpty() ? row.tierName() : "—";
            Component tierLine = row.isMaxTier()
                    ? Component.translatable("gui.ae2_lunyi.holographic_core.neural.tip_tier_max", tierLabel)
                    : Component.translatable("gui.ae2_lunyi.holographic_core.neural.tip_tier_prog",
                            tierLabel, row.maxData(), row.nextTierData());
            lines.add(tierLine.copy().withColor(row.tierColor()));
            if (row.outputSummary() != null && !row.outputSummary().isEmpty()) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.neural.tip_outputs",
                        row.outputSummary()).withStyle(ChatFormatting.AQUA));
            }
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.neural.tip_rate",
                    formatMultiplier(mult), bio.neuralIntervalTicks()).withStyle(ChatFormatting.YELLOW));
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderNeuralResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.neuralResearchProgress();
        boolean[] present = bio.neuralTierPresent();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralNeuralData.TIER_COUNT; i++) {
            int ry = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, NEURAL_RESEARCH_ROW_H)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralNeuralData.researchMax(i);
            boolean isPresent = i < present.length && present[i];
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= AstralNeuralData.researchMax(i - 1));
            Component itemName = !this.neuralResearchIcons[i].isEmpty()
                    ? this.neuralResearchIcons[i].getHoverName()
                    : neuralTierName(i);
            List<Component> lines = new ArrayList<>();
            lines.add(neuralTierName(i).copy().withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.YELLOW));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.effect",
                    AstralNeuralData.tierYieldMultiplier(i),
                    AstralNeuralData.tierIntervalTicks(i)).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (!isPresent) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.missing_item")
                        .withStyle(ChatFormatting.RED));
            } else if (!prereqMet) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.locked_tip",
                        neuralTierName(i - 1), AstralNeuralData.researchMax(i - 1)).withStyle(ChatFormatting.RED));
            } else if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderMobFarmTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        if (hit(mouseX, mouseY, px + HolographicCoreMenu.MOB_INPUT_X - 1,
                py + HolographicCoreMenu.MOB_INPUT_Y - 1, 18, 18)
                && this.menu.getSlot(HolographicCoreMenu.MOB_INPUT_SLOT_INDEX).getItem().isEmpty()) {
            graphics.renderTooltip(this.font, List.of(
                    Component.translatable("gui.ae2_lunyi.holographic_core.mob.input_tip_1").withStyle(ChatFormatting.RED),
                    Component.translatable("gui.ae2_lunyi.holographic_core.mob.input_tip_2").withStyle(ChatFormatting.GRAY)),
                    Optional.empty(), mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();
        List<AstralBiologySyncPayload.MobRow> mobs = bio.mobs();
        clampMobScroll(mobs.size());
        int listX = px + 190;
        int listW = 136;
        int mult = Math.max(1, bio.mobYieldMultiplier());
        for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
            int idx = this.mobScrollOffset + i;
            if (idx >= mobs.size()) {
                break;
            }
            int ry = py + 53 + i * BEE_ROW_STEP;
            if (!hit(mouseX, mouseY, listX, ry, listW, BEE_ROW_H)) {
                continue;
            }
            AstralBiologySyncPayload.MobRow row = mobs.get(idx);
            if (hit(mouseX, mouseY, listX + listW - 33, ry + 11, 15, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.mob.withdraw_tip"),
                        mouseX, mouseY);
                return;
            }
            if (hit(mouseX, mouseY, listX + listW - 16, ry + 11, 14, 11)) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.mob.remove_tip"),
                        mouseX, mouseY);
                return;
            }
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal(row.displayName()).withStyle(ChatFormatting.RED));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.mob.tip_count",
                    row.count(), AstralMobFarmData.MAX_STACK_PER_TYPE).withStyle(ChatFormatting.WHITE));
            if (row.outputSummary() != null && !row.outputSummary().isEmpty()) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.mob.tip_outputs",
                        row.outputSummary()).withStyle(ChatFormatting.AQUA));
            } else {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.mob.tip_no_outputs")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.mob.tip_rate",
                    formatMultiplier(mult), bio.mobIntervalTicks()).withStyle(ChatFormatting.YELLOW));
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderMobResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.mobResearchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralMobFarmData.TIER_COUNT; i++) {
            int ry = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, NEURAL_RESEARCH_ROW_H)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralMobFarmData.researchMax(i);
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= AstralMobFarmData.researchMax(i - 1));
            Component itemName = !this.mobResearchIcons[i].isEmpty()
                    ? this.mobResearchIcons[i].getHoverName()
                    : mobTierName(i);
            List<Component> lines = new ArrayList<>();
            lines.add(mobTierName(i).copy().withStyle(ChatFormatting.RED));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.YELLOW));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.effect",
                    AstralMobFarmData.tierYieldMultiplier(i),
                    AstralMobFarmData.tierIntervalTicks(i)).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (!prereqMet) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.locked_tip",
                        mobTierName(i - 1), AstralMobFarmData.researchMax(i - 1)).withStyle(ChatFormatting.RED));
            } else if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderCrystalResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.crystalResearchProgress();
        boolean ae2lt = bio.ae2ltLoaded() || this.menu.isAe2ltLoaded();
        int count = ae2lt ? AstralCatalysisData.RESEARCH_COUNT : 1;
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < count; i++) {
            int ry = py + 55 + i * STARGATE_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, STARGATE_ROW_H)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralCatalysisData.researchMax(i);
            boolean prereqMet = i == 0 || (prog.length > 0 && prog[0] >= AstralCatalysisData.MAX_ACCELERATOR);
            Component itemName = !this.crystalResearchIcons[i].isEmpty()
                    ? this.crystalResearchIcons[i].getHoverName()
                    : crystalResearchName(i);
            List<Component> lines = new ArrayList<>();
            lines.add(crystalResearchName(i).copy().withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.effect." + i)
                    .withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (!prereqMet) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.locked_tip")
                        .withStyle(ChatFormatting.RED));
            } else if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderExtractionResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int rowX = px + 189;
        int rowY = py + 55;
        int rowW = 138;
        if (!hit(mouseX, mouseY, rowX, rowY, rowW, STARGATE_ROW_H)) {
            return;
        }
        int cur = bio.extractionLaserProgress();
        int max = AstralExtractionData.MAX_LASER_DRILLS;
        Component itemName = !this.laserDrillIcon.isEmpty()
                ? this.laserDrillIcon.getHoverName()
                : Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.req_item");
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.list_title")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                .withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.effect")
                .withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
        if (cur < max) {
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                    .withStyle(ChatFormatting.GRAY));
        }
        graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
    }

    private void renderSeedResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.seedResearchProgress();
        boolean[] present = bio.seedTierPresent();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralSeedVaultData.TIER_COUNT; i++) {
            int ry = py + 54 + i * SEED_RESEARCH_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, SEED_RESEARCH_ROW_H)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralSeedVaultData.REQ_PER_TIER;
            boolean isPresent = i < present.length && present[i];
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= max);
            ItemStack tierIcon = seedResearchIcon(i);
            Component itemName = !tierIcon.isEmpty()
                    ? tierIcon.getHoverName()
                    : seedTierName(i);
            List<Component> lines = new ArrayList<>();
            lines.add(seedTierName(i).copy().withStyle(ChatFormatting.GREEN));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.effect",
                    AstralSeedVaultData.tierYieldPercent(i),
                    AstralSeedVaultData.tierYieldMultiplier(i),
                    AstralSeedVaultData.tierIntervalTicks(i)).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (!isPresent) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.missing_mod")
                        .withStyle(ChatFormatting.RED));
            } else if (!prereqMet) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.locked_tip",
                        seedTierName(i - 1)).withStyle(ChatFormatting.RED));
            } else if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderBeeResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.researchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralBeehiveData.RESEARCH_COUNT; i++) {
            int ry = py + 53 + i * RESEARCH_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, 19)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralBeehiveData.researchMax(i);
            Component itemName = !this.researchIcons[i].isEmpty()
                    ? this.researchIcons[i].getHoverName()
                    : Component.literal(AstralBeehiveData.researchItemId(i));
            List<Component> lines = new ArrayList<>();
            lines.add(researchName(i).copy().withStyle(ChatFormatting.LIGHT_PURPLE));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.GOLD));
            lines.add(researchEffect(i).copy().withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }
    }

    private void renderStargateResearchTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        AstralBiologySyncPayload bio = this.menu.biologyState();
        int[] prog = bio.stargateResearchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralResearchData.STARGATE_REQ_COUNT; i++) {
            int ry = py + 55 + i * STARGATE_ROW_STEP;
            if (!hit(mouseX, mouseY, rowX, ry, rowW, STARGATE_ROW_H)) {
                continue;
            }
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralResearchData.stargateMax(i);
            Component itemName = !this.stargateIcons[i].isEmpty()
                    ? this.stargateIcons[i].getHoverName()
                    : stargateReqName(i);
            List<Component> lines = new ArrayList<>();
            lines.add(stargateReqName(i).copy().withStyle(ChatFormatting.LIGHT_PURPLE));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.need_item", itemName)
                    .withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.effect")
                    .withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.progress", cur, max)
                    .withStyle(cur >= max ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (cur < max) {
                lines.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.click_tip")
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderTooltip(this.font, lines, Optional.empty(), mouseX, mouseY);
            return;
        }

        // 悬停预览合成表中的材料或产物时显示完整物品提示
        int boxX = px + 189;
        int boxY = py + 114;
        int gridX = boxX + 16;
        int gridY = boxY + 18;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int sx = gridX + col * 18;
                int sy = gridY + row * 18;
                if (hit(mouseX, mouseY, sx, sy, 18, 18)) {
                    ItemStack stack = this.stargateRecipeIcons[row * 3 + col];
                    if (!stack.isEmpty()) {
                        graphics.renderTooltip(this.font, stack, mouseX, mouseY);
                    }
                    return;
                }
            }
        }
        int outX = boxX + 100;
        int outY = gridY + 18;
        if (hit(mouseX, mouseY, outX, outY, 18, 18) && !this.prismBuilderIcon.isEmpty()) {
            graphics.renderTooltip(this.font, this.prismBuilderIcon, mouseX, mouseY);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int px = this.leftPos;
        int py = this.topPos;
        int status = this.menu.aeStatus();
        int accent = statusAccentColor(status);

        graphics.fill(px - 2, py - 2, px + PANEL_W + 2, py + PANEL_H + 2, COL_BORDER_DARK);
        drawOutline(graphics, px - 1, py - 1, PANEL_W + 2, PANEL_H + 2, accent);
        graphics.fill(px, py, px + PANEL_W, py + PANEL_H, COL_BG);

        renderHeader(graphics, px, py, status, accent, mouseX, mouseY);

        int tab = this.menu.activeTab();
        if (tab == HolographicCoreMenu.TAB_PATTERNS) {
            renderPatternsTab(graphics, px, py, status, accent, mouseX, mouseY);
        } else if (tab == HolographicCoreMenu.TAB_BIOLOGY && this.menu.isAnyBiologyModAvailable()) {
            renderBiologyTab(graphics, px, py, accent, mouseX, mouseY);
        } else if (tab == HolographicCoreMenu.TAB_RESEARCH) {
            renderResearchTab(graphics, px, py, accent, mouseX, mouseY);
        } else {
            renderTelemetryCard(graphics, px + 10, py + 36, 138, 156, status, accent);
            renderMatrixViewport(graphics, px + 156, py + 36, 174, 156, status, accent, partialTick);
            renderFooter(graphics, px, py, mouseX, mouseY, accent);
        }
    }

    private void renderHeader(GuiGraphics graphics, int px, int py, int status, int accent, int mouseX, int mouseY) {
        int headerH = 28;
        graphics.fill(px, py, px + PANEL_W, py + headerH, COL_HEADER);
        graphics.fill(px, py + headerH, px + PANEL_W, py + headerH + 1, COL_SUB_BORDER);
        graphics.fill(px + 10, py + headerH, px + 110, py + headerH + 1, accent);

        graphics.renderItem(this.coreIcon, px + 8, py + 6);
        String rawTitle = this.title.getString();
        boolean hasBio = this.menu.isAnyBiologyModAvailable();
        int maxTitleW = hasBio ? 70 : 96;
        String shownTitle = this.font.width(rawTitle) > maxTitleW
                ? this.font.plainSubstrByWidth(rawTitle, maxTitleW - 6) + ".."
                : rawTitle;
        graphics.drawString(this.font, shownTitle, px + 28, py + 10, COL_TEXT_TITLE, false);

        // 顶部页签：星渊仪 | 样板 | (生物：丰产蜜蜂或神秘农业任一加载时) | 研究
        int tabX = px + 32 + this.font.width(shownTitle);
        int tabY = py + 6;
        int tabH = 16;
        int activeTab = this.menu.activeTab();
        int pad = hasBio ? 8 : 10;

        Component overviewLabel = Component.translatable("gui.ae2_lunyi.holographic_core.tab.overview");
        Component patternsLabel = Component.translatable("gui.ae2_lunyi.holographic_core.tab.patterns");
        Component biologyLabel = Component.translatable("gui.ae2_lunyi.holographic_core.tab.biology");
        Component researchLabel = Component.translatable("gui.ae2_lunyi.holographic_core.tab.research");

        this.tabOverviewX = tabX;
        this.tabOverviewW = this.font.width(overviewLabel) + pad;
        drawTabButton(graphics, this.tabOverviewX, tabY, this.tabOverviewW, tabH, overviewLabel,
                activeTab == HolographicCoreMenu.TAB_OVERVIEW, COL_GOLD, mouseX, mouseY);

        this.tabPatternsX = this.tabOverviewX + this.tabOverviewW + 3;
        this.tabPatternsW = this.font.width(patternsLabel) + pad;
        drawTabButton(graphics, this.tabPatternsX, tabY, this.tabPatternsW, tabH, patternsLabel,
                activeTab == HolographicCoreMenu.TAB_PATTERNS, COL_CYAN, mouseX, mouseY);

        int nextX = this.tabPatternsX + this.tabPatternsW + 3;
        if (hasBio) {
            this.tabBiologyX = nextX;
            this.tabBiologyW = this.font.width(biologyLabel) + pad;
            drawTabButton(graphics, this.tabBiologyX, tabY, this.tabBiologyW, tabH, biologyLabel,
                    activeTab == HolographicCoreMenu.TAB_BIOLOGY, COL_BIO, mouseX, mouseY);
            nextX = this.tabBiologyX + this.tabBiologyW + 3;
        } else {
            this.tabBiologyX = -1000;
            this.tabBiologyW = 0;
        }

        this.tabResearchX = nextX;
        this.tabResearchW = this.font.width(researchLabel) + pad;
        drawTabButton(graphics, this.tabResearchX, tabY, this.tabResearchW, tabH, researchLabel,
                activeTab == HolographicCoreMenu.TAB_RESEARCH, COL_RESEARCH, mouseX, mouseY);

        // 右侧 AE2 状态胶囊
        Component statusText = statusLabel(status);
        int pillW = this.font.width(statusText) + 18;
        int pillX = px + PANEL_W - pillW - 8;
        int pillY = py + 7;
        graphics.fill(pillX, pillY, pillX + pillW, pillY + 15, statusFillColor(status));
        drawOutline(graphics, pillX, pillY, pillW, 15, accent);
        graphics.fill(pillX + 5, pillY + 5, pillX + 9, pillY + 9, accent);
        graphics.drawString(this.font, statusText, pillX + 13, pillY + 4, statusTextColor(status), false);
    }

    private void drawTabButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                               boolean active, int activeBorder, int mouseX, int mouseY) {
        boolean hover = hit(mouseX, mouseY, x, y, w, h);
        int fill = active ? 0x6630424F : (hover ? COL_BTN_HOVER : 0x55131C26);
        int border = active ? activeBorder : (hover ? COL_CYAN : COL_SUB_BORDER);
        int textColor = active ? activeBorder : (hover ? COL_TEXT_TITLE : COL_TEXT_MUTED);
        graphics.fill(x, y, x + w, y + h, fill);
        drawOutline(graphics, x, y, w, h, border);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + 4, textColor);
    }

    private void renderLockedCard(GuiGraphics graphics, int px, int py, int accent, int mouseX, int mouseY) {
        int cx = px + 14;
        int cy = py + 42;
        int cw = PANEL_W - 28;
        int ch = 148;
        graphics.fill(cx, cy, cx + cw, cy + ch, COL_CARD);
        drawOutline(graphics, cx, cy, cw, ch, 0xFFE06C75);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.patterns_locked_title"),
                cx + cw / 2, cy + 54, 0xFFFFA8B0);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.patterns_locked_hint"),
                cx + cw / 2, cy + 72, COL_TEXT_MUTED);
        renderFooter(graphics, px, py, mouseX, mouseY, accent);
    }

    // ------------------------------------------------------------------
    // 标签页 1：样板仓（AE2 风格 9×4 + 玩家背包 + 搜索 + 一键迁移）
    // ------------------------------------------------------------------

    private void renderPatternsTab(GuiGraphics graphics, int px, int py, int status, int accent,
                                   int mouseX, int mouseY) {
        if (!this.menu.isIntegrated()) {
            renderLockedCard(graphics, px, py, accent, mouseX, mouseY);
            return;
        }

        int leftCardX = px + 8;
        int leftCardY = py + 34;
        int leftCardW = 174;
        int leftCardH = 186;
        graphics.fill(leftCardX, leftCardY, leftCardX + leftCardW, leftCardY + leftCardH, COL_AE2_WELL);
        drawOutline(graphics, leftCardX, leftCardY, leftCardW, leftCardH, COL_SUB_BORDER);

        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.vault_title"),
                leftCardX + 6, leftCardY + 3, COL_CYAN, false);
        String pageShort = (this.menu.page() + 1) + "/" + this.menu.totalPages();
        graphics.drawString(this.font, pageShort,
                leftCardX + leftCardW - 6 - this.font.width(pageShort), leftCardY + 3, COL_GOLD, false);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);

        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.vault_controls"),
                rx + 6, ry + 4, COL_CYAN, false);

        int btnX = px + 190;
        int btnW = 134;
        boolean online = status == HolographicCoreNetworkSnapshot.STATUS_ONLINE
                || status == HolographicCoreNetworkSnapshot.STATUS_NO_POWER
                || status == HolographicCoreNetworkSnapshot.STATUS_BOOTING;

        drawActionButton(graphics, btnX, py + 74, btnW, 18,
                Component.translatable("gui.ae2_lunyi.holographic_core.btn_migrate"),
                online ? COL_CYAN : COL_SUB_BORDER, online, mouseX, mouseY);

        drawActionButton(graphics, btnX, py + 96, btnW, 17,
                Component.translatable("gui.ae2_lunyi.holographic_core.btn_import_inv"),
                COL_GOLD, true, mouseX, mouseY);

        int pageY = py + 118;
        boolean canPrev = this.menu.page() > 0;
        boolean canNext = this.menu.page() + 1 < this.menu.totalPages();
        drawActionButton(graphics, btnX, pageY, 26, 16, Component.literal("<"),
                COL_CYAN, canPrev, mouseX, mouseY);
        drawActionButton(graphics, btnX + btnW - 26, pageY, 26, 16, Component.literal(">"),
                COL_CYAN, canNext, mouseX, mouseY);
        Component pageLabel = Component.translatable("gui.ae2_lunyi.holographic_core.page_label",
                this.menu.page() + 1, this.menu.totalPages());
        graphics.drawCenteredString(this.font, pageLabel, btnX + btnW / 2, pageY + 4, COL_TEXT_MAIN);

        int infoY = py + 141;
        graphics.fill(rx + 6, infoY - 3, rx + rw - 6, infoY - 2, COL_SUB_BORDER);
        drawMetricRow(graphics, btnX, infoY, btnW,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_total"),
                Component.literal(String.valueOf(this.menu.totalPatterns())), COL_CYAN_BRIGHT);
        drawMetricRow(graphics, btnX, infoY + 13, btnW,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_matched"),
                Component.literal(String.valueOf(this.menu.filteredPatterns())), COL_GOLD);
        drawMetricRow(graphics, btnX, infoY + 26, btnW,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_cpu"),
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_unlimited"), 0xFF98FFE8);
        drawMetricRow(graphics, btnX, infoY + 39, btnW,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_parallel"),
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_unlimited"), 0xFF98FFE8);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_multiblock_tag"),
                btnX + btnW / 2, infoY + 56, COL_TEXT_MUTED);
    }

    // ------------------------------------------------------------------
    // 标签页 3：生物（子模块切换：无限容量模拟蜂箱 | 神秘农业种子库）
    // ------------------------------------------------------------------

    private void renderBiologyTab(GuiGraphics graphics, int px, int py, int accent, int mouseX, int mouseY) {
        if (!this.menu.isIntegrated()) {
            renderLockedCard(graphics, px, py, accent, mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();

        // 左侧卡骨架
        int leftCardX = px + 8;
        int leftCardY = py + 34;
        int leftCardW = 174;
        int leftCardH = 186;
        graphics.fill(leftCardX, leftCardY, leftCardX + leftCardW, leftCardY + leftCardH, COL_AE2_WELL);
        drawOutline(graphics, leftCardX, leftCardY, leftCardW, leftCardH, COL_SUB_BORDER);

        // 顶部子模块切换条：[蜂箱] | [种子] | [催化] | [提取]
        int activeBioSub = this.menu.bioSubTab();
        for (ResearchSubTab sub : computeBioTabs(px + 11, py + 36, 168, 12)) {
            drawPillTab(graphics, sub.x(), sub.y(), sub.w(), sub.h(), sub.label(),
                    activeBioSub == sub.subTabId(), sub.color(), mouseX, mouseY);
        }

        if (this.menu.isSeedVaultSubTabActive()) {
            renderSeedVaultContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        } else if (this.menu.isCatalysisSubTabActive()) {
            renderCatalysisContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        } else if (this.menu.isExtractionSubTabActive()) {
            renderExtractionContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        } else if (this.menu.isNeuralSubTabActive()) {
            renderNeuralContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        } else if (this.menu.isMobFarmSubTabActive()) {
            renderMobFarmContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        } else {
            renderBeeHiveContent(graphics, px, py, leftCardX, leftCardW, bio, mouseX, mouseY);
        }
        int x = px + HolographicCoreMenu.MYSTERY_X, y = py + HolographicCoreMenu.MYSTERY_Y;
        int coreSlotIdx = this.menu.isBeeHiveSubTabActive() ? HolographicCoreMenu.BEE_CORE_SLOT
                : (this.menu.isSeedVaultSubTabActive() ? HolographicCoreMenu.SEED_CORE_SLOT
                : (this.menu.isCatalysisSubTabActive() ? HolographicCoreMenu.CATALYSIS_CORE_SLOT
                : (this.menu.isExtractionSubTabActive() ? HolographicCoreMenu.EXTRACTION_CORE_SLOT
                : (this.menu.isNeuralSubTabActive() ? HolographicCoreMenu.NEURAL_CORE_SLOT
                : HolographicCoreMenu.MOB_CORE_SLOT))));
        boolean installed = this.menu.getSlot(coreSlotIdx).hasItem();
        drawOutline(graphics,x-1,y-1,18,18,installed ? COL_GOLD : 0xffc493ff);
        if (!installed) {
            for (int i=-5;i<=5;i++) {
                int half = Math.max(0,3 - Math.abs(i)*2);
                graphics.fill(x+8-half,y+8+i,x+9+half,y+9+i,0xff946eaf);
            }
        }
    }

    private List<ResearchSubTab> computeBioTabs(int x, int y, int totalW, int h) {
        List<int[]> specs = new ArrayList<>(5);
        List<Component> labels = new ArrayList<>(5);
        if (this.menu.isProductiveBeesAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_BEES, HolographicCoreMenu.BTN_BIO_BEES, COL_BIO});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.bees"));
        }
        specs.add(new int[]{HolographicCoreMenu.SUBTAB_SEEDS, HolographicCoreMenu.BTN_BIO_SEEDS, COL_SEED});
        labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.seeds"));
        if (this.menu.isCrystalCatalysisAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_CATALYSIS, HolographicCoreMenu.BTN_BIO_CATALYSIS, COL_CRYSTAL});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.catalysis"));
        }
        if (this.menu.isIndustrialForegoingAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_EXTRACTION, HolographicCoreMenu.BTN_BIO_EXTRACTION, COL_EXTRACT});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.extraction"));
        }
        if (this.menu.isHostileNeuralAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_NEURAL, HolographicCoreMenu.BTN_BIO_NEURAL, COL_NEURAL});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.neural"));
        }
        specs.add(new int[]{HolographicCoreMenu.SUBTAB_MOBS, HolographicCoreMenu.BTN_BIO_MOBS, COL_MOB});
        labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.bio.subtab.mobs"));
        return layoutPillTabs(specs, labels, x, y, totalW, h);
    }

    private List<ResearchSubTab> layoutPillTabs(List<int[]> specs, List<Component> labels,
                                                int x, int y, int totalW, int h) {
        int count = specs.size();
        if (count == 0) {
            return List.of();
        }
        int gap = count >= 7 ? 1 : (count >= 3 ? 2 : 3);
        int avail = totalW - gap * (count - 1);
        int baseW = avail / count;
        int extra = avail - baseW * count;
        List<ResearchSubTab> tabs = new ArrayList<>(count);
        int curX = x;
        for (int i = 0; i < count; i++) {
            int w = baseW + (i >= count - extra ? 1 : 0);
            int[] sp = specs.get(i);
            tabs.add(new ResearchSubTab(sp[0], sp[1], curX, y, w, h, labels.get(i), sp[2]));
            curX += w + gap;
        }
        return tabs;
    }

    private void drawPillTab(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                             boolean active, int accent, int mouseX, int mouseY) {
        boolean hover = hit(mouseX, mouseY, x, y, w, h);
        int fill = active ? 0x66213A44 : (hover ? COL_BTN_HOVER : 0x55101822);
        int border = active ? accent : (hover ? COL_CYAN : COL_SUB_BORDER);
        int textCol = active ? accent : (hover ? COL_TEXT_TITLE : COL_TEXT_MUTED);
        graphics.fill(x, y, x + w, y + h, fill);
        drawOutline(graphics, x, y, w, h, border);
        String raw = label.getString();
        String shown = this.font.width(raw) > w - 4
                ? this.font.plainSubstrByWidth(raw, Math.max(8, w - 8)) + ".."
                : raw;
        graphics.drawCenteredString(this.font, shown, x + w / 2, y + (h - 8) / 2, textCol);
    }

    private List<ResearchSubTab> computeResearchTabs(int x, int y, int totalW, int h) {
        List<int[]> specs = new ArrayList<>(6);
        List<Component> labels = new ArrayList<>(6);
        if (this.menu.isProductiveBeesAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_BEES, HolographicCoreMenu.BTN_RESEARCH_BEES, COL_RESEARCH});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.bees"));
        }
        specs.add(new int[]{HolographicCoreMenu.SUBTAB_SEEDS, HolographicCoreMenu.BTN_RESEARCH_SEEDS, COL_SEED});
        labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.seeds"));
        if (this.menu.isCrystalCatalysisAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_CATALYSIS, HolographicCoreMenu.BTN_RESEARCH_CRYSTAL, COL_CRYSTAL});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.crystal"));
        }
        if (this.menu.isIndustrialForegoingAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_EXTRACTION, HolographicCoreMenu.BTN_RESEARCH_EXTRACTION, COL_EXTRACT});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.extraction"));
        }
        if (this.menu.isHostileNeuralAvailable()) {
            specs.add(new int[]{HolographicCoreMenu.SUBTAB_NEURAL, HolographicCoreMenu.BTN_RESEARCH_NEURAL, COL_NEURAL});
            labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.neural"));
        }
        specs.add(new int[]{HolographicCoreMenu.SUBTAB_MOBS, HolographicCoreMenu.BTN_RESEARCH_MOBS, COL_MOB});
        labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.mobs"));
        specs.add(new int[]{HolographicCoreMenu.SUBTAB_STARGATE, HolographicCoreMenu.BTN_RESEARCH_STARGATE, COL_STARGATE});
        labels.add(Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.stargate"));
        return layoutPillTabs(specs, labels, x, y, totalW, h);
    }

    private void renderBeeHiveContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                      AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        // 按钮：一键存入背包蜜蜂 & 自动离心开关
        drawActionButton(graphics, px + 55, py + 51, 43, 16,
                Component.translatable("gui.ae2_lunyi.holographic_core.bio.btn_import"),
                COL_BIO, true, mouseX, mouseY);

        Component centLabel = !bio.autoCentrifugeUnlocked()
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.centrifuge_locked")
                : Component.translatable(bio.autoCentrifugeEnabled()
                        ? "gui.ae2_lunyi.holographic_core.bio.centrifuge_on"
                        : "gui.ae2_lunyi.holographic_core.bio.centrifuge_off");
        int centColor = !bio.autoCentrifugeUnlocked() ? COL_SUB_BORDER
                : (bio.autoCentrifugeEnabled() ? COL_BIO : COL_WARN);
        drawActionButton(graphics, px + 101, py + 51, 75, 16, centLabel,
                centColor, bio.autoCentrifugeUnlocked(), mouseX, mouseY);

        // 共享花库标题与翻页
        graphics.fill(leftCardX + 5, py + 69, leftCardX + leftCardW - 5, py + 70, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.bio.flowers_title"),
                leftCardX + 6, py + 72, COL_CYAN, false);

        boolean canFlowerPrev = this.menu.flowerPage() > 0;
        boolean canFlowerNext = this.menu.flowerPage() + 1 < this.menu.flowerTotalPages();
        drawActionButton(graphics, px + 122, py + 71, 13, 11, Component.literal("<"),
                COL_CYAN, canFlowerPrev, mouseX, mouseY);
        String flowerPageStr = (this.menu.flowerPage() + 1) + "/" + this.menu.flowerTotalPages();
        graphics.drawCenteredString(this.font, flowerPageStr, px + 150, py + 72, COL_GOLD);
        drawActionButton(graphics, px + 163, py + 71, 13, 11, Component.literal(">"),
                COL_CYAN, canFlowerNext, mouseX, mouseY);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);
        // 蜜蜂投入槽加一圈生态绿提示框
        drawOutline(graphics, px + HolographicCoreMenu.BEE_INPUT_X - 1,
                py + HolographicCoreMenu.BEE_INPUT_Y - 1, 18, 18, COL_BIO);

        // 右侧卡：无限蜂箱蜜蜂清单
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.bio.hive_title"),
                rx + 6, ry + 4, COL_BIO, false);
        String rateTag = formatCompactCount(bio.totalBees()) + " · " + bio.intervalTicks() + "t · " + bio.prodMultiplier() + "×";
        if (this.font.width(rateTag) + this.font.width(Component.translatable("gui.ae2_lunyi.holographic_core.bio.hive_title")) > rw-15)
            rateTag = bio.intervalTicks() + "t · " + bio.prodMultiplier() + "×";
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        List<AstralBiologySyncPayload.BeeRow> bees = bio.bees();
        clampBeeScroll(bees.size());
        if (bees.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.bio.empty_title"),
                    rx + rw / 2, py + 108, COL_TEXT_MUTED);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.bio.empty_hint"),
                    rx + rw / 2, py + 122, 0xFF566B7D);
        } else {
            int listX = px + 190;
            int listW = 136;
            for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                int idx = this.beeScrollOffset + i;
                if (idx >= bees.size()) {
                    break;
                }
                AstralBiologySyncPayload.BeeRow row = bees.get(idx);
                int rowY = py + 53 + i * BEE_ROW_STEP;
                boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, BEE_ROW_H);
                int borderCol = row.flowerMatched()
                        ? (hoverRow ? COL_BIO : 0xFF285046)
                        : (hoverRow ? COL_WARN : 0xFF5A2C30);
                graphics.fill(listX, rowY, listX + listW, rowY + BEE_ROW_H, hoverRow ? 0xCC1A2836 : 0xAA121B26);
                drawOutline(graphics, listX, rowY, listW, BEE_ROW_H, borderCol);

                String countText = "×" + formatCompactCount(row.count());
                int countW = this.font.width(countText);
                int maxNameW = listW - countW - 8;
                String name = this.font.width(row.displayName()) > maxNameW
                        ? this.font.plainSubstrByWidth(row.displayName(), Math.max(12, maxNameW - 6)) + ".."
                        : row.displayName();
                graphics.drawString(this.font, name, listX + 3, rowY + 2, COL_TEXT_TITLE, false);
                graphics.drawString(this.font, countText, listX + listW - 3 - countW, rowY + 2, COL_GOLD, false);

                Component stateText = row.flowerMatched()
                        ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.status_ok")
                        : Component.translatable("gui.ae2_lunyi.holographic_core.bio.status_no_flower");
                int stateColor = row.flowerMatched() ? COL_BIO : COL_WARN;
                graphics.drawString(this.font, stateText, listX + 3, rowY + 13, stateColor, false);
                Component geneShort = geneShortLabel(row.productivityGene());
                int geneX = listX + 5 + this.font.width(stateText);
                if (geneX + this.font.width(geneShort) < listX + listW - 36) {
                    graphics.drawString(this.font, geneShort, geneX, rowY + 13, COL_TEXT_MUTED, false);
                }

                // [笼] 取出按钮 & [×] 移除按钮
                drawActionButton(graphics, listX + listW - 33, rowY + 11, 15, 11,
                        Component.translatable("gui.ae2_lunyi.holographic_core.bio.btn_cage"),
                        COL_BIO, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 16, rowY + 11, 14, 11,
                        Component.literal("×"),
                        COL_WARN, true, mouseX, mouseY);
            }

            // 滚动条指示（支持左键点击与拖拽上下滚动）
            renderBioScrollbar(graphics, px, py, HolographicCoreMenu.SUBTAB_BEES,
                    bees.size(), this.beeScrollOffset, COL_BIO, mouseX, mouseY);
        }

        // 右下角底部提示
        Component bottomHint = bees.size() > BEE_VISIBLE_ROWS
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.scroll_range",
                        this.beeScrollOffset + 1,
                        Math.min(bees.size(), this.beeScrollOffset + BEE_VISIBLE_ROWS),
                        bees.size())
                : Component.translatable("gui.ae2_lunyi.holographic_core.bio.footer_tip");
        graphics.drawCenteredString(this.font, bottomHint, rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    private void renderSeedVaultContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                        AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        // 按钮：一键存入背包种子 + 在库总数徽章
        drawActionButton(graphics, px + 55, py + 51, 43, 16,
                Component.translatable("gui.ae2_lunyi.holographic_core.seed.btn_import"),
                COL_SEED, true, mouseX, mouseY);

        int badgeX = px + 103;
        int badgeY = py + 51;
        int badgeW = 73;
        int badgeH = 16;
        graphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH, 0x6612241E);
        drawOutline(graphics, badgeX, badgeY, badgeW, badgeH, 0xFF2C5A3C);
        Component totalLabel = Component.translatable("gui.ae2_lunyi.holographic_core.seed.total_seeds",
                formatCompactCount(bio.totalSeeds()));
        graphics.drawCenteredString(this.font, totalLabel, badgeX + badgeW / 2, badgeY + 4, COL_GOLD);

        // 中段：种子库实时参数概览
        graphics.fill(leftCardX + 5, py + 70, leftCardX + leftCardW - 5, py + 71, COL_SUB_BORDER);
        int sw = leftCardW - 14;
        int sx = leftCardX + 7;
        int mult = Math.max(1, bio.seedYieldPercent() / 100);
        int unlockedCount = bio.seedHighestTier() + 1;
        drawMetricRow(graphics, sx, py + 75, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                Component.literal(bio.seedIntervalTicks() + " tick"),
                bio.seedIntervalTicks() <= 1 ? COL_SEED : COL_CYAN_BRIGHT);
        drawMetricRow(graphics, sx, py + 87, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                seedYieldLabel(mult),
                mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
        Component tierLabel = bio.seedHighestTier() >= 0
                ? seedTierName(bio.seedHighestTier())
                : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
        drawMetricRow(graphics, sx, py + 99, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.seed.stat_farmland"),
                Component.literal(unlockedCount + "/6 · ").append(tierLabel),
                bio.seedHighestTier() >= 0 ? COL_SEED : COL_TEXT_MUTED);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.seed.no_crux_hint"),
                leftCardX + leftCardW / 2, py + 112, COL_TEXT_MUTED);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);
        // 种子投入槽加一圈翡翠绿提示框
        drawOutline(graphics, px + HolographicCoreMenu.SEED_INPUT_X - 1,
                py + HolographicCoreMenu.SEED_INPUT_Y - 1, 18, 18, COL_SEED);

        // 右侧卡：无限种子库清单
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.seed.vault_title"),
                rx + 6, ry + 4, COL_SEED, false);
        String rateTag = bio.seedIntervalTicks() + "t · " + mult + "×";
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        List<AstralBiologySyncPayload.SeedRow> seeds = bio.seeds();
        clampSeedScroll(seeds.size());
        if (seeds.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.seed.empty_title"),
                    rx + rw / 2, py + 108, COL_TEXT_MUTED);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.seed.empty_hint"),
                    rx + rw / 2, py + 122, 0xFF566B7D);
        } else {
            int listX = px + 190;
            int listW = 136;
            for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                int idx = this.seedScrollOffset + i;
                if (idx >= seeds.size()) {
                    break;
                }
                AstralBiologySyncPayload.SeedRow row = seeds.get(idx);
                int rowY = py + 53 + i * BEE_ROW_STEP;
                boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, BEE_ROW_H);
                int borderCol = hoverRow ? COL_SEED : 0xFF28503C;
                graphics.fill(listX, rowY, listX + listW, rowY + BEE_ROW_H, hoverRow ? 0xCC1A2836 : 0xAA121B26);
                drawOutline(graphics, listX, rowY, listW, BEE_ROW_H, borderCol);

                ItemStack seedIcon = lookupItemStack(row.seedItemId());
                if (!seedIcon.isEmpty()) {
                    graphics.renderItem(seedIcon, listX + 2, rowY + 3);
                }

                String countText = row.count() + "/" + AstralSeedVaultData.MAX_STACK_PER_TYPE;
                int countW = this.font.width(countText);
                int maxNameW = listW - countW - 25;
                String name = this.font.width(row.displayName()) > maxNameW
                        ? this.font.plainSubstrByWidth(row.displayName(), Math.max(12, maxNameW - 6)) + ".."
                        : row.displayName();
                graphics.drawString(this.font, name, listX + 20, rowY + 2, COL_TEXT_TITLE, false);
                graphics.drawString(this.font, countText, listX + listW - 3 - countW, rowY + 2, COL_GOLD, false);

                ItemStack essenceStack = lookupItemStack(row.essenceItemId());
                String fallbackEss = !essenceStack.isEmpty() ? essenceStack.getHoverName().getString() : row.essenceItemId();
                String outputStr = row.outputSummary() != null && !row.outputSummary().isEmpty()
                        ? row.outputSummary()
                        : fallbackEss;
                int maxEssW = listW - 85;
                String shownEss = this.font.width(outputStr) > maxEssW
                        ? this.font.plainSubstrByWidth(outputStr, Math.max(12, maxEssW - 6)) + ".."
                        : outputStr;
                graphics.drawString(this.font, shownEss, listX + 20, rowY + 13, COL_BIO, false);

                // [种:开/种:关] 种子自产开关 & [取] 取出种子 & [×] 移除按钮
                Component selfLabel = Component.translatable(
                        (!row.selfToggleable() || row.outputSeed())
                                ? "gui.ae2_lunyi.holographic_core.seed.btn_self_on"
                                : "gui.ae2_lunyi.holographic_core.seed.btn_self_off");
                int selfAccent = !row.selfToggleable()
                        ? 0xFF55606E
                        : (row.outputSeed() ? COL_SEED : COL_TEXT_MUTED);
                drawActionButton(graphics, listX + listW - 60, rowY + 11, 25, 11,
                        selfLabel, selfAccent, row.selfToggleable(), mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 33, rowY + 11, 15, 11,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.btn_take"),
                        COL_SEED, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 16, rowY + 11, 14, 11,
                        Component.literal("×"),
                        COL_WARN, true, mouseX, mouseY);
            }

            // 滚动条指示（支持左键点击与拖拽上下滚动）
            renderBioScrollbar(graphics, px, py, HolographicCoreMenu.SUBTAB_SEEDS,
                    seeds.size(), this.seedScrollOffset, COL_SEED, mouseX, mouseY);
        }

        Component bottomHint = seeds.size() > BEE_VISIBLE_ROWS
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.scroll_range",
                        this.seedScrollOffset + 1,
                        Math.min(seeds.size(), this.seedScrollOffset + BEE_VISIBLE_ROWS),
                        seeds.size())
                : Component.translatable("gui.ae2_lunyi.holographic_core.seed.footer_tip");
        graphics.drawCenteredString(this.font, bottomHint, rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    private void renderCatalysisContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                        AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        drawActionButton(graphics, px + 55, py + 51, 43, 16,
                Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.btn_import"),
                COL_CRYSTAL, true, mouseX, mouseY);

        int badgeX = px + 103;
        int badgeY = py + 51;
        int badgeW = 73;
        int badgeH = 16;
        graphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH, 0x66102430);
        drawOutline(graphics, badgeX, badgeY, badgeW, badgeH, 0xFF285C6E);
        Component totalLabel = Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.total_blocks",
                formatCompactCount(bio.totalCrystalBlocks()));
        graphics.drawCenteredString(this.font, totalLabel, badgeX + badgeW / 2, badgeY + 4, COL_GOLD);

        graphics.fill(leftCardX + 5, py + 70, leftCardX + leftCardW - 5, py + 71, COL_SUB_BORDER);
        int sw = leftCardW - 14;
        int sx = leftCardX + 7;
        int mult = Math.max(1, bio.catalysisYieldMultiplier());
        drawMetricRow(graphics, sx, py + 75, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                Component.literal(bio.catalysisIntervalTicks() + " tick"),
                bio.catalysisIntervalTicks() <= 1 ? COL_CRYSTAL : COL_CYAN_BRIGHT);
        drawMetricRow(graphics, sx, py + 87, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                Component.literal(formatMultiplier(mult)),
                mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
        drawMetricRow(graphics, sx, py + 99, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.stat_cap"),
                Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.cap_value",
                        AstralCatalysisData.MAX_STACK_PER_TYPE),
                COL_CRYSTAL);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);
        drawOutline(graphics, px + HolographicCoreMenu.CATALYSIS_INPUT_X - 1,
                py + HolographicCoreMenu.CATALYSIS_INPUT_Y - 1, 18, 18, COL_CRYSTAL);

        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.vault_title"),
                rx + 6, ry + 4, COL_CRYSTAL, false);
        String rateTag = bio.catalysisIntervalTicks() + "t · " + formatMultiplier(mult);
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        List<AstralBiologySyncPayload.CrystalRow> crystals = bio.crystals();
        clampCrystalScroll(crystals.size());
        if (crystals.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.empty_title"),
                    rx + rw / 2, py + 108, COL_TEXT_MUTED);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.empty_hint"),
                    rx + rw / 2, py + 122, 0xFF566B7D);
        } else {
            int listX = px + 190;
            int listW = 136;
            for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                int idx = this.crystalScrollOffset + i;
                if (idx >= crystals.size()) {
                    break;
                }
                AstralBiologySyncPayload.CrystalRow row = crystals.get(idx);
                int rowY = py + 53 + i * BEE_ROW_STEP;
                boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, BEE_ROW_H);
                int borderCol = hoverRow ? COL_CRYSTAL : 0xFF285266;
                graphics.fill(listX, rowY, listX + listW, rowY + BEE_ROW_H, hoverRow ? 0xCC1A2836 : 0xAA121B26);
                drawOutline(graphics, listX, rowY, listW, BEE_ROW_H, borderCol);

                ItemStack blockIcon = lookupItemStack(row.blockItemId());
                if (!blockIcon.isEmpty()) {
                    graphics.renderItem(blockIcon, listX + 2, rowY + 3);
                }

                String countText = row.count() + "/" + AstralCatalysisData.MAX_STACK_PER_TYPE;
                int countW = this.font.width(countText);
                int maxNameW = listW - countW - 25;
                String name = this.font.width(row.displayName()) > maxNameW
                        ? this.font.plainSubstrByWidth(row.displayName(), Math.max(12, maxNameW - 6)) + ".."
                        : row.displayName();
                graphics.drawString(this.font, name, listX + 20, rowY + 2, COL_TEXT_TITLE, false);
                graphics.drawString(this.font, countText, listX + listW - 3 - countW, rowY + 2, COL_GOLD, false);

                ItemStack crystalStack = lookupItemStack(row.crystalItemId());
                String outStr = !crystalStack.isEmpty() ? crystalStack.getHoverName().getString() : row.crystalItemId();
                int maxOutW = row.outputToggleable() ? listW - 91 : listW - 58;
                String shownOut = this.font.width(outStr) > maxOutW
                        ? this.font.plainSubstrByWidth(outStr, Math.max(12, maxOutW - 6)) + ".."
                        : outStr;
                graphics.drawString(this.font, shownOut, listX + 20, rowY + 13,
                        row.outputToggleable() && !row.outputMatterBall() ? COL_STARGATE : COL_CRYSTAL, false);

                if (row.outputToggleable()) {
                    Component modeLabel = Component.translatable(row.outputMatterBall()
                            ? "gui.ae2_lunyi.holographic_core.catalysis.btn_matter_ball"
                            : "gui.ae2_lunyi.holographic_core.catalysis.btn_singularity");
                    int modeAccent = row.outputMatterBall() ? COL_CRYSTAL : COL_STARGATE;
                    drawActionButton(graphics, listX + listW - 66, rowY + 11, 31, 11,
                            modeLabel, modeAccent, true, mouseX, mouseY);
                }
                drawActionButton(graphics, listX + listW - 33, rowY + 11, 15, 11,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.btn_take"),
                        COL_CRYSTAL, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 16, rowY + 11, 14, 11,
                        Component.literal("×"),
                        COL_WARN, true, mouseX, mouseY);
            }

            renderBioScrollbar(graphics, px, py, HolographicCoreMenu.SUBTAB_CATALYSIS,
                    crystals.size(), this.crystalScrollOffset, COL_CRYSTAL, mouseX, mouseY);
        }

        Component bottomHint = crystals.size() > BEE_VISIBLE_ROWS
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.scroll_range",
                        this.crystalScrollOffset + 1,
                        Math.min(crystals.size(), this.crystalScrollOffset + BEE_VISIBLE_ROWS),
                        crystals.size())
                : Component.translatable("gui.ae2_lunyi.holographic_core.catalysis.footer_tip");
        graphics.drawCenteredString(this.font, bottomHint, rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    private void renderExtractionContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                         AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        boolean ifeu = bio.ifeuLoaded() || this.menu.isIfeuLoaded();
        var specs = IndustrialForegoingBridge.availableSpecs(ifeu);
        int activeCount = Integer.bitCount(bio.extractionActiveMask());
        int mult = Math.max(1, bio.extractionYieldMultiplier());

        // 左侧顶部信息胶囊（留出 35,51 给迷核槽）
        if (!this.laserDrillIcon.isEmpty()) {
            graphics.renderItem(this.laserDrillIcon, px + 14, py + 51);
        }
        int badgeX = px + 56;
        int badgeY = py + 51;
        int badgeW = 120;
        int badgeH = 16;
        graphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH, 0x66261428);
        drawOutline(graphics, badgeX, badgeY, badgeW, badgeH, 0xFF6B3468);
        Component summary = Component.translatable("gui.ae2_lunyi.holographic_core.extraction.active_badge",
                activeCount, specs.size(), bio.extractionIntervalTicks());
        graphics.drawCenteredString(this.font, summary, badgeX + badgeW / 2, badgeY + 4, COL_EXTRACT);

        graphics.fill(leftCardX + 5, py + 69, leftCardX + leftCardW - 5, py + 70, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.extraction.chamber_title"),
                leftCardX + 6, py + 72, COL_EXTRACT, false);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);

        // 右侧卡：流体提取线路状态
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.extraction.panel_title"),
                rx + 6, ry + 4, COL_EXTRACT, false);
        String rateTag = bio.extractionIntervalTicks() + "t · " + formatMultiplier(mult);
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        int listX = px + 190;
        int listW = 136;
        for (int i = 0; i < specs.size(); i++) {
            var spec = specs.get(i);
            int rowY = py + 53 + i * 28;
            boolean active = (bio.extractionActiveMask() & (1 << spec.index())) != 0;
            boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, 26);
            int borderCol = active
                    ? (hoverRow ? spec.accentColor() : 0xFF285648)
                    : (hoverRow ? COL_WARN : 0xFF3A2533);
            graphics.fill(listX, rowY, listX + listW, rowY + 26, hoverRow ? 0xCC1A2836 : 0xAA121B26);
            drawOutline(graphics, listX, rowY, listW, 26, borderCol);

            // 流体色条标识
            graphics.fill(listX + 2, rowY + 3, listX + 5, rowY + 23, spec.accentColor());

            graphics.drawString(this.font, extractionRecipeName(spec.index()),
                    listX + 9, rowY + 3, active ? spec.accentColor() : COL_TEXT_MAIN, false);

            long perCycle = AstralSeedVaultData.saturatingMul(spec.baseAmount(), mult);
            String amountStr = formatCompactCount(perCycle) + " mB";
            graphics.drawString(this.font, amountStr,
                    listX + listW - 3 - this.font.width(amountStr), rowY + 3, COL_GOLD, false);

            Component stateText = Component.translatable(active
                    ? "gui.ae2_lunyi.holographic_core.extraction.status_ok"
                    : "gui.ae2_lunyi.holographic_core.extraction.status_missing");
            graphics.drawString(this.font, stateText, listX + 9, rowY + 14, active ? COL_BIO : COL_WARN, false);

            Component reqShort = Component.translatable("gui.ae2_lunyi.holographic_core.extraction.req_short_" + spec.index());
            int reqX = listX + listW - 3 - this.font.width(reqShort);
            if (reqX > listX + 52) {
                graphics.drawString(this.font, reqShort, reqX, rowY + 14, COL_TEXT_MUTED, false);
            }
        }

        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.extraction.footer_tip"),
                rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    private void renderNeuralContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                     AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        drawActionButton(graphics, px + 55, py + 51, 43, 16,
                Component.translatable("gui.ae2_lunyi.holographic_core.neural.btn_import"),
                COL_NEURAL, true, mouseX, mouseY);

        int badgeX = px + 103;
        int badgeY = py + 51;
        int badgeW = 73;
        int badgeH = 16;
        graphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH, 0x66281F10);
        drawOutline(graphics, badgeX, badgeY, badgeW, badgeH, 0xFF6B5028);
        Component totalLabel = Component.translatable("gui.ae2_lunyi.holographic_core.neural.total_models",
                bio.totalNeuralModels());
        graphics.drawCenteredString(this.font, totalLabel, badgeX + badgeW / 2, badgeY + 4, COL_GOLD);

        graphics.fill(leftCardX + 5, py + 70, leftCardX + leftCardW - 5, py + 71, COL_SUB_BORDER);
        int sw = leftCardW - 14;
        int sx = leftCardX + 7;
        int mult = Math.max(1, bio.neuralYieldMultiplier());
        int unlockedCount = bio.neuralHighestTier() + 1;
        drawMetricRow(graphics, sx, py + 75, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                Component.literal(bio.neuralIntervalTicks() + " tick"),
                bio.neuralIntervalTicks() <= 1 ? COL_NEURAL : COL_CYAN_BRIGHT);
        drawMetricRow(graphics, sx, py + 87, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                Component.literal(formatMultiplier(mult)),
                mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
        Component tierLabel = bio.neuralHighestTier() >= 0
                ? neuralTierName(bio.neuralHighestTier())
                : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
        drawMetricRow(graphics, sx, py + 99, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.neural.stat_research"),
                Component.literal(unlockedCount + "/4 · ").append(tierLabel),
                bio.neuralHighestTier() >= 0 ? COL_NEURAL : COL_TEXT_MUTED);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.neural.no_matrix_hint"),
                leftCardX + leftCardW / 2, py + 112, COL_TEXT_MUTED);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);
        drawOutline(graphics, px + HolographicCoreMenu.NEURAL_INPUT_X - 1,
                py + HolographicCoreMenu.NEURAL_INPUT_Y - 1, 18, 18, COL_NEURAL);

        // 右侧卡：数据模型清单
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.neural.vault_title"),
                rx + 6, ry + 4, COL_NEURAL, false);
        String rateTag = bio.neuralIntervalTicks() + "t · " + formatMultiplier(mult);
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        List<AstralBiologySyncPayload.NeuralRow> models = bio.neuralModels();
        clampNeuralScroll(models.size());
        if (models.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.neural.empty_title"),
                    rx + rw / 2, py + 108, COL_TEXT_MUTED);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.neural.empty_hint"),
                    rx + rw / 2, py + 122, 0xFF566B7D);
        } else {
            int listX = px + 190;
            int listW = 136;
            for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                int idx = this.neuralScrollOffset + i;
                if (idx >= models.size()) {
                    break;
                }
                AstralBiologySyncPayload.NeuralRow row = models.get(idx);
                int rowY = py + 53 + i * BEE_ROW_STEP;
                boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, BEE_ROW_H);
                int borderCol = hoverRow ? COL_NEURAL : 0xFF5A4526;
                graphics.fill(listX, rowY, listX + listW, rowY + BEE_ROW_H, hoverRow ? 0xCC1A2836 : 0xAA121B26);
                drawOutline(graphics, listX, rowY, listW, BEE_ROW_H, borderCol);

                ItemStack modelIcon = lookupNeuralModelIcon(row.modelId());
                if (!modelIcon.isEmpty()) {
                    graphics.renderItem(modelIcon, listX + 2, rowY + 3);
                }

                String countText = row.count() + "/" + AstralNeuralData.MAX_MODELS_PER_TYPE;
                int countW = this.font.width(countText);
                int maxNameW = listW - countW - 25;
                String name = this.font.width(row.displayName()) > maxNameW
                        ? this.font.plainSubstrByWidth(row.displayName(), Math.max(12, maxNameW - 6)) + ".."
                        : row.displayName();
                graphics.drawString(this.font, name, listX + 20, rowY + 2, COL_TEXT_TITLE, false);
                graphics.drawString(this.font, countText, listX + listW - 3 - countW, rowY + 2, COL_GOLD, false);

                String tierStr = row.tierName() != null && !row.tierName().isEmpty() ? row.tierName() : "—";
                int maxTierW = listW - 85;
                String shownTier = this.font.width(tierStr) > maxTierW
                        ? this.font.plainSubstrByWidth(tierStr, Math.max(12, maxTierW - 6)) + ".."
                        : tierStr;
                graphics.drawString(this.font, shownTier, listX + 20, rowY + 13, row.tierColor(), false);

                // [预:开/预:关] 预测产物开关 & [取] 取出模型 & [×] 移除按钮
                Component predLabel = Component.translatable(row.outputPrediction()
                        ? "gui.ae2_lunyi.holographic_core.neural.btn_pred_on"
                        : "gui.ae2_lunyi.holographic_core.neural.btn_pred_off");
                int predAccent = row.outputPrediction() ? COL_NEURAL : COL_TEXT_MUTED;
                drawActionButton(graphics, listX + listW - 60, rowY + 11, 25, 11,
                        predLabel, predAccent, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 33, rowY + 11, 15, 11,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.btn_take"),
                        COL_NEURAL, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 16, rowY + 11, 14, 11,
                        Component.literal("×"),
                        COL_WARN, true, mouseX, mouseY);
            }

            if (models.size() > BEE_VISIBLE_ROWS) {
                int barX = px + 327;
                int barY = py + 53;
                int barH = BEE_VISIBLE_ROWS * BEE_ROW_STEP - 2;
                graphics.fill(barX, barY, barX + 2, barY + barH, 0xFF1A2532);
                int thumbH = Math.max(14, barH * BEE_VISIBLE_ROWS / models.size());
                int maxScroll = Math.max(1, models.size() - BEE_VISIBLE_ROWS);
                int thumbY = barY + (barH - thumbH) * this.neuralScrollOffset / maxScroll;
                graphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, COL_NEURAL);
            }
        }

        Component bottomHint = models.size() > BEE_VISIBLE_ROWS
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.scroll_range",
                        this.neuralScrollOffset + 1,
                        Math.min(models.size(), this.neuralScrollOffset + BEE_VISIBLE_ROWS),
                        models.size())
                : Component.translatable("gui.ae2_lunyi.holographic_core.neural.footer_tip");
        graphics.drawCenteredString(this.font, bottomHint, rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    private void renderMobFarmContent(GuiGraphics graphics, int px, int py, int leftCardX, int leftCardW,
                                      AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        drawActionButton(graphics, px + 55, py + 51, 43, 16,
                Component.translatable("gui.ae2_lunyi.holographic_core.mob.btn_import"),
                COL_MOB, true, mouseX, mouseY);

        int badgeX = px + 103;
        int badgeY = py + 51;
        int badgeW = 73;
        int badgeH = 16;
        graphics.fill(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH, 0x662B1418);
        drawOutline(graphics, badgeX, badgeY, badgeW, badgeH, 0xFF6B3038);
        Component totalLabel = Component.translatable("gui.ae2_lunyi.holographic_core.mob.total_eggs",
                formatCompactCount(bio.totalMobEggs()));
        graphics.drawCenteredString(this.font, totalLabel, badgeX + badgeW / 2, badgeY + 4, COL_GOLD);

        graphics.fill(leftCardX + 5, py + 70, leftCardX + leftCardW - 5, py + 71, COL_SUB_BORDER);
        int sw = leftCardW - 14;
        int sx = leftCardX + 7;
        int mult = Math.max(1, bio.mobYieldMultiplier());
        int unlockedCount = bio.mobHighestTier() + 1;
        drawMetricRow(graphics, sx, py + 75, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                Component.literal(bio.mobIntervalTicks() + " tick"),
                bio.mobIntervalTicks() <= 1 ? COL_MOB : COL_CYAN_BRIGHT);
        drawMetricRow(graphics, sx, py + 87, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                Component.literal(formatMultiplier(mult)),
                mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
        Component tierLabel = bio.mobHighestTier() >= 0
                ? mobTierName(bio.mobHighestTier())
                : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
        drawMetricRow(graphics, sx, py + 99, sw,
                Component.translatable("gui.ae2_lunyi.holographic_core.mob.stat_research"),
                Component.literal(unlockedCount + "/4 · ").append(tierLabel),
                bio.mobHighestTier() >= 0 ? COL_MOB : COL_TEXT_MUTED);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.mob.all_drops_hint"),
                leftCardX + leftCardW / 2, py + 112, COL_TEXT_MUTED);

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);
        drawOutline(graphics, px + HolographicCoreMenu.MOB_INPUT_X - 1,
                py + HolographicCoreMenu.MOB_INPUT_Y - 1, 18, 18, COL_MOB);

        // 右侧卡：生灵刷怪蛋清单
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.mob.vault_title"),
                rx + 6, ry + 4, COL_MOB, false);
        String rateTag = bio.mobIntervalTicks() + "t · " + formatMultiplier(mult);
        graphics.drawString(this.font, rateTag,
                rx + rw - 5 - this.font.width(rateTag), ry + 4, COL_CYAN_BRIGHT, false);

        List<AstralBiologySyncPayload.MobRow> mobs = bio.mobs();
        clampMobScroll(mobs.size());
        if (mobs.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.mob.empty_title"),
                    rx + rw / 2, py + 108, COL_TEXT_MUTED);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.mob.empty_hint"),
                    rx + rw / 2, py + 122, 0xFF566B7D);
        } else {
            int listX = px + 190;
            int listW = 136;
            for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                int idx = this.mobScrollOffset + i;
                if (idx >= mobs.size()) {
                    break;
                }
                AstralBiologySyncPayload.MobRow row = mobs.get(idx);
                int rowY = py + 53 + i * BEE_ROW_STEP;
                boolean hoverRow = hit(mouseX, mouseY, listX, rowY, listW, BEE_ROW_H);
                int borderCol = hoverRow ? COL_MOB : 0xFF5A2A32;
                graphics.fill(listX, rowY, listX + listW, rowY + BEE_ROW_H, hoverRow ? 0xCC1A2836 : 0xAA121B26);
                drawOutline(graphics, listX, rowY, listW, BEE_ROW_H, borderCol);

                ItemStack eggIcon = lookupItemStack(row.eggItemId());
                if (!eggIcon.isEmpty()) {
                    graphics.renderItem(eggIcon, listX + 2, rowY + 3);
                }

                String countText = row.count() + "/" + AstralMobFarmData.MAX_STACK_PER_TYPE;
                int countW = this.font.width(countText);
                int maxNameW = listW - countW - 25;
                String name = this.font.width(row.displayName()) > maxNameW
                        ? this.font.plainSubstrByWidth(row.displayName(), Math.max(12, maxNameW - 6)) + ".."
                        : row.displayName();
                graphics.drawString(this.font, name, listX + 20, rowY + 2, COL_TEXT_TITLE, false);
                graphics.drawString(this.font, countText, listX + listW - 3 - countW, rowY + 2, COL_GOLD, false);

                String summary = row.outputSummary() != null && !row.outputSummary().isEmpty()
                        ? row.outputSummary()
                        : Component.translatable("gui.ae2_lunyi.holographic_core.mob.no_drops_short").getString();
                int maxSumW = listW - 58;
                String shownSum = this.font.width(summary) > maxSumW
                        ? this.font.plainSubstrByWidth(summary, Math.max(12, maxSumW - 6)) + ".."
                        : summary;
                graphics.drawString(this.font, shownSum, listX + 20, rowY + 13,
                        row.outputSummary() != null && !row.outputSummary().isEmpty() ? COL_CYAN : COL_TEXT_MUTED, false);

                drawActionButton(graphics, listX + listW - 33, rowY + 11, 15, 11,
                        Component.translatable("gui.ae2_lunyi.holographic_core.seed.btn_take"),
                        COL_MOB, true, mouseX, mouseY);
                drawActionButton(graphics, listX + listW - 16, rowY + 11, 14, 11,
                        Component.literal("×"),
                        COL_WARN, true, mouseX, mouseY);
            }

            if (mobs.size() > BEE_VISIBLE_ROWS) {
                int barX = px + 327;
                int barY = py + 53;
                int barH = BEE_VISIBLE_ROWS * BEE_ROW_STEP - 2;
                graphics.fill(barX, barY, barX + 2, barY + barH, 0xFF1A2532);
                int thumbH = Math.max(14, barH * BEE_VISIBLE_ROWS / mobs.size());
                int maxScroll = Math.max(1, mobs.size() - BEE_VISIBLE_ROWS);
                int thumbY = barY + (barH - thumbH) * this.mobScrollOffset / maxScroll;
                graphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, COL_MOB);
            }
        }

        Component bottomHint = mobs.size() > BEE_VISIBLE_ROWS
                ? Component.translatable("gui.ae2_lunyi.holographic_core.bio.scroll_range",
                        this.mobScrollOffset + 1,
                        Math.min(mobs.size(), this.mobScrollOffset + BEE_VISIBLE_ROWS),
                        mobs.size())
                : Component.translatable("gui.ae2_lunyi.holographic_core.mob.footer_tip");
        graphics.drawCenteredString(this.font, bottomHint, rx + rw / 2, py + 207, COL_TEXT_MUTED);
    }

    // ------------------------------------------------------------------
    // 标签页 2：研究（星门跃迁 + 可选的「蜜蜂研究」与「种子研究」模块）
    // ------------------------------------------------------------------

    private void renderResearchTab(GuiGraphics graphics, int px, int py, int accent, int mouseX, int mouseY) {
        if (!this.menu.isIntegrated()) {
            renderLockedCard(graphics, px, py, accent, mouseX, mouseY);
            return;
        }
        AstralBiologySyncPayload bio = this.menu.biologyState();

        // 左侧卡：研究模块选择器 + 当前模块属性总览 + 玩家背包
        int leftCardX = px + 8;
        int leftCardY = py + 34;
        int leftCardW = 174;
        int leftCardH = 186;
        graphics.fill(leftCardX, leftCardY, leftCardX + leftCardW, leftCardY + leftCardH, COL_AE2_WELL);
        drawOutline(graphics, leftCardX, leftCardY, leftCardW, leftCardH, COL_SUB_BORDER);

        int activeResearchSub = this.menu.researchSubTab();
        for (ResearchSubTab sub : computeResearchTabs(px + 11, py + 36, 168, 13)) {
            drawPillTab(graphics, sub.x(), sub.y(), sub.w(), sub.h(), sub.label(),
                    activeResearchSub == sub.subTabId(), sub.color(), mouseX, mouseY);
        }
        graphics.fill(leftCardX + 5, py + 51, leftCardX + leftCardW - 5, py + 52, COL_SUB_BORDER);

        int sy = py + 55;
        int sw = leftCardW - 12;
        if (this.menu.isStargateResearchTabActive()) {
            int[] sgProg = bio.stargateResearchProgress();
            int coreCur = sgProg.length > 0 ? sgProg[0] : 0;
            int fragCur = sgProg.length > 1 ? sgProg[1] : 0;
            boolean unlocked = bio.stargateUnlocked();
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.stat_project"),
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.tab.stargate"),
                    COL_STARGATE);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.stat_state"),
                    Component.translatable(unlocked
                            ? "gui.ae2_lunyi.holographic_core.research.stargate.unlocked"
                            : "gui.ae2_lunyi.holographic_core.research.stargate.locked"),
                    unlocked ? COL_BIO : COL_GOLD);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    stargateReqName(AstralResearchData.STARGATE_REQ_PRISM_CORE),
                    Component.literal(coreCur + " / " + AstralResearchData.REQ_PRISM_CORE),
                    coreCur >= AstralResearchData.REQ_PRISM_CORE ? COL_BIO : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    stargateReqName(AstralResearchData.STARGATE_REQ_SPACE_FRAGMENT),
                    Component.literal(fragCur + " / " + AstralResearchData.REQ_SPACE_FRAGMENT),
                    fragCur >= AstralResearchData.REQ_SPACE_FRAGMENT ? COL_BIO : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.stat_reward"),
                    Component.translatable("item.ae2_lunyi.prism_builder"),
                    unlocked ? COL_BIO : COL_GOLD);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.me_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else if (this.menu.isCrystalResearchTabActive()) {
            int[] cProg = bio.crystalResearchProgress();
            int accelCur = cProg.length > 0 ? cProg[0] : 0;
            int matrixCur = cProg.length > 1 ? cProg[1] : 0;
            boolean ae2lt = bio.ae2ltLoaded() || this.menu.isAe2ltLoaded();
            int mult = Math.max(1, bio.catalysisYieldMultiplier());
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.catalysisIntervalTicks() + " tick"),
                    bio.catalysisIntervalTicks() <= 1 ? COL_CRYSTAL : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    Component.literal(formatMultiplier(mult)),
                    mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    crystalResearchName(AstralCatalysisData.RESEARCH_ACCELERATOR),
                    Component.literal(accelCur + " / " + AstralCatalysisData.MAX_ACCELERATOR),
                    accelCur >= AstralCatalysisData.MAX_ACCELERATOR ? COL_BIO : COL_CYAN_BRIGHT);
            if (ae2lt) {
                drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                        crystalResearchName(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX),
                        Component.literal(matrixCur + " / " + AstralCatalysisData.MAX_COLLAPSE_MATRIX),
                        matrixCur >= AstralCatalysisData.MAX_COLLAPSE_MATRIX ? COL_BIO : COL_CRYSTAL);
            } else {
                drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.stat_ae2lt"),
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.unavail"),
                        COL_TEXT_MUTED);
            }
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.stat_blocks"),
                    Component.literal(formatCompactCount(bio.totalCrystalBlocks())), COL_CYAN_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.me_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else if (this.menu.isExtractionResearchTabActive()) {
            int cur = bio.extractionLaserProgress();
            int tiers = Math.min(AstralExtractionData.MAX_TIERS, cur / AstralExtractionData.REQ_PER_TIER);
            int mult = Math.max(1, bio.extractionYieldMultiplier());
            boolean ifeu = bio.ifeuLoaded() || this.menu.isIfeuLoaded();
            int totalLines = ifeu ? IndustrialForegoingBridge.TOTAL_RECIPE_COUNT : IndustrialForegoingBridge.BASE_RECIPE_COUNT;
            int activeLines = Integer.bitCount(bio.extractionActiveMask());
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.extractionIntervalTicks() + " tick"),
                    bio.extractionIntervalTicks() <= 1 ? COL_EXTRACT : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    Component.literal(formatMultiplier(mult)),
                    mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.stat_drills"),
                    Component.literal(cur + " / " + AstralExtractionData.MAX_LASER_DRILLS),
                    cur >= AstralExtractionData.MAX_LASER_DRILLS ? COL_BIO : COL_EXTRACT);
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.stat_tier"),
                    Component.literal(tiers + " / " + AstralExtractionData.MAX_TIERS),
                    tiers >= AstralExtractionData.MAX_TIERS ? COL_BIO : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.stat_lines"),
                    Component.literal(activeLines + " / " + totalLines), COL_EXTRACT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.me_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else if (this.menu.isNeuralResearchTabActive()) {
            int mult = Math.max(1, bio.neuralYieldMultiplier());
            int unlocked = bio.neuralHighestTier() + 1;
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.neuralIntervalTicks() + " tick"),
                    bio.neuralIntervalTicks() <= 1 ? COL_NEURAL : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    Component.literal(formatMultiplier(mult)),
                    mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.stat_progress"),
                    Component.literal(unlocked + " / 4"),
                    unlocked >= 4 ? COL_NEURAL : COL_CYAN_BRIGHT);
            Component tierName = bio.neuralHighestTier() >= 0
                    ? neuralTierName(bio.neuralHighestTier())
                    : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.stat_tier"),
                    tierName, bio.neuralHighestTier() >= 0 ? COL_NEURAL : COL_TEXT_MUTED);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.stat_models"),
                    Component.literal(String.valueOf(bio.totalNeuralModels())), COL_CYAN_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else if (this.menu.isMobResearchTabActive()) {
            int mult = Math.max(1, bio.mobYieldMultiplier());
            int unlocked = bio.mobHighestTier() + 1;
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.mobIntervalTicks() + " tick"),
                    bio.mobIntervalTicks() <= 1 ? COL_MOB : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    Component.literal(formatMultiplier(mult)),
                    mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.stat_progress"),
                    Component.literal(unlocked + " / 4"),
                    unlocked >= 4 ? COL_MOB : COL_CYAN_BRIGHT);
            Component tierName = bio.mobHighestTier() >= 0
                    ? mobTierName(bio.mobHighestTier())
                    : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.stat_tier"),
                    tierName, bio.mobHighestTier() >= 0 ? COL_MOB : COL_TEXT_MUTED);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.stat_eggs"),
                    Component.literal(formatCompactCount(bio.totalMobEggs())), COL_CYAN_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else if (this.menu.isSeedResearchTabActive()) {
            int mult = Math.max(1, bio.seedYieldPercent() / 100);
            int unlocked = bio.seedHighestTier() + 1;
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.seedIntervalTicks() + " tick"),
                    bio.seedIntervalTicks() <= 1 ? COL_SEED : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    seedYieldLabel(mult),
                    mult > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.stat_progress"),
                    Component.literal(unlocked + " / 6"),
                    unlocked >= 6 ? COL_SEED : COL_CYAN_BRIGHT);
            Component tierName = bio.seedHighestTier() >= 0
                    ? seedTierName(bio.seedHighestTier())
                    : Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.tier_none");
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.stat_tier"),
                    tierName, bio.seedHighestTier() >= 0 ? COL_SEED : COL_TEXT_MUTED);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.stat_seeds"),
                    Component.literal(formatCompactCount(bio.totalSeeds())), COL_CYAN_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        } else {
            drawMetricRow(graphics, leftCardX + 6, sy, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_interval"),
                    Component.literal(bio.intervalTicks() + " tick"),
                    bio.intervalTicks() <= 1 ? COL_BIO : COL_CYAN_BRIGHT);
            drawMetricRow(graphics, leftCardX + 6, sy + 11, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_comb"),
                    Component.translatable(bio.combBlockUnlocked()
                            ? "gui.ae2_lunyi.holographic_core.research.comb_block"
                            : "gui.ae2_lunyi.holographic_core.research.comb_single"),
                    bio.combBlockUnlocked() ? COL_GOLD : COL_TEXT_MUTED);
            drawMetricRow(graphics, leftCardX + 6, sy + 22, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_prod"),
                    Component.literal(bio.prodMultiplier() + "×"),
                    bio.prodMultiplier() > 1 ? COL_GOLD : COL_TEXT_MAIN);
            drawMetricRow(graphics, leftCardX + 6, sy + 33, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_centrifuge"),
                    Component.translatable(bio.autoCentrifugeUnlocked()
                            ? (bio.autoCentrifugeEnabled()
                                    ? "gui.ae2_lunyi.holographic_core.bio.centrifuge_on"
                                    : "gui.ae2_lunyi.holographic_core.bio.centrifuge_off")
                            : "gui.ae2_lunyi.holographic_core.bio.centrifuge_locked"),
                    bio.autoCentrifugeUnlocked() ? COL_BIO : COL_TEXT_MUTED);
            drawMetricRow(graphics, leftCardX + 6, sy + 44, sw,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.stat_bees"),
                    Component.literal(formatCompactCount(bio.totalBees())), COL_CYAN_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.me_hint"),
                    leftCardX + leftCardW / 2, py + 113, COL_TEXT_MUTED);
        }

        graphics.drawString(this.font, Component.translatable("container.inventory"),
                leftCardX + 6, py + HolographicCoreMenu.INV_Y - 10, COL_TEXT_MUTED, false);

        drawActiveSlots(graphics, px, py);

        // 右侧卡：对应模块的研究清单
        int rx = px + 186;
        int ry = py + 34;
        int rw = 144;
        int rh = 186;
        graphics.fill(rx, ry, rx + rw, ry + rh, COL_CARD);
        drawOutline(graphics, rx, ry, rw, rh, COL_SUB_BORDER);

        graphics.fill(rx + 1, ry + 1, rx + rw - 1, ry + 16, 0x80182433);
        graphics.fill(rx + 1, ry + 16, rx + rw - 1, ry + 17, COL_SUB_BORDER);

        if (this.menu.isStargateResearchTabActive()) {
            renderStargateResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else if (this.menu.isCrystalResearchTabActive()) {
            renderCrystalResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else if (this.menu.isExtractionResearchTabActive()) {
            renderExtractionResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else if (this.menu.isNeuralResearchTabActive()) {
            renderNeuralResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else if (this.menu.isMobResearchTabActive()) {
            renderMobResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else if (this.menu.isSeedResearchTabActive()) {
            renderSeedResearchList(graphics, px, py, rx, ry, rw, bio, mouseX, mouseY);
        } else {
            renderBeeResearchList(graphics, px, py, rx, ry, bio, mouseX, mouseY);
        }
    }

    private void renderCrystalResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                           AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.list_title"),
                rx + 6, ry + 4, COL_CRYSTAL, false);
        boolean ae2lt = bio.ae2ltLoaded() || this.menu.isAe2ltLoaded();
        Component badge = Component.translatable(ae2lt
                ? "gui.ae2_lunyi.holographic_core.research.crystal.badge_ae2lt"
                : "gui.ae2_lunyi.holographic_core.research.crystal.badge_base");
        graphics.drawString(this.font, badge,
                rx + rw - 5 - this.font.width(badge), ry + 4, ae2lt ? COL_CRYSTAL : COL_TEXT_MUTED, false);

        int[] prog = bio.crystalResearchProgress();
        int count = ae2lt ? AstralCatalysisData.RESEARCH_COUNT : 1;
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < count; i++) {
            int rowY = py + 55 + i * STARGATE_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralCatalysisData.researchMax(i);
            boolean done = cur >= max;
            boolean prereqMet = i == 0 || (prog.length > 0 && prog[0] >= AstralCatalysisData.MAX_ACCELERATOR);
            boolean canSubmit = !done && prereqMet;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, STARGATE_ROW_H);

            int bg = done ? 0x6613342C : (!prereqMet ? 0x8810161E : (hover ? 0xCC1A2736 : 0xAA121B26));
            int border = done ? 0xFF39A87D : (canSubmit && hover ? COL_CRYSTAL : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + STARGATE_ROW_H, bg);
            drawOutline(graphics, rowX, rowY, rowW, STARGATE_ROW_H, border);

            if (!this.crystalResearchIcons[i].isEmpty()) {
                graphics.renderItem(this.crystalResearchIcons[i], rowX + 2, rowY + 4);
            }

            graphics.drawString(this.font, crystalResearchName(i), rowX + 20, rowY + 3,
                    done ? COL_BIO : (canSubmit ? COL_TEXT_TITLE : COL_TEXT_MUTED), false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 3,
                    done ? COL_BIO : (canSubmit ? COL_GOLD : COL_TEXT_MUTED), false);

            int barX = rowX + 20;
            int barY = rowY + 17;
            int barW = 83;
            graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF0B1118);
            if (cur > 0 && max > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 3, done ? COL_BIO : COL_CRYSTAL);
            }

            int bx = rowX + 106;
            int by = rowY + 4;
            int bw = 30;
            int bh = 17;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_BIO);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 5, COL_BIO);
            } else if (!prereqMet) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66161C24);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.locked"),
                        bx + bw / 2, by + 5, 0xFF6A7888);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_CRYSTAL, true, mouseX, mouseY);
            }
        }

        // 下半区：规则说明卡
        int boxX = px + 189;
        int boxY = py + 116;
        int boxW = 138;
        int boxH = 98;
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0x88101822);
        drawOutline(graphics, boxX, boxY, boxW, boxH, COL_SUB_BORDER);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.note_title"),
                boxX + boxW / 2, boxY + 6, COL_CRYSTAL);
        graphics.drawWordWrap(this.font,
                Component.translatable(ae2lt
                        ? "gui.ae2_lunyi.holographic_core.research.crystal.note_ae2lt"
                        : "gui.ae2_lunyi.holographic_core.research.crystal.note_base"),
                boxX + 6, boxY + 20, boxW - 12, COL_TEXT_MAIN);
    }

    private void renderExtractionResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                              AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.list_title"),
                rx + 6, ry + 4, COL_EXTRACT, false);
        int cur = bio.extractionLaserProgress();
        int max = AstralExtractionData.MAX_LASER_DRILLS;
        boolean done = cur >= max;
        int rowX = px + 189;
        int rowY = py + 55;
        int rowW = 138;
        boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, STARGATE_ROW_H);

        int bg = done ? 0x6613342C : (hover ? 0xCC1A2736 : 0xAA121B26);
        int border = done ? 0xFF39A87D : (hover ? COL_EXTRACT : 0xFF233242);
        graphics.fill(rowX, rowY, rowX + rowW, rowY + STARGATE_ROW_H, bg);
        drawOutline(graphics, rowX, rowY, rowW, STARGATE_ROW_H, border);

        if (!this.laserDrillIcon.isEmpty()) {
            graphics.renderItem(this.laserDrillIcon, rowX + 2, rowY + 4);
        }
        graphics.drawString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.req_item"),
                rowX + 20, rowY + 3, done ? COL_BIO : COL_TEXT_TITLE, false);

        String ratio = cur + "/" + max;
        graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 3,
                done ? COL_BIO : COL_GOLD, false);

        int barX = rowX + 20;
        int barY = rowY + 17;
        int barW = 83;
        graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF0B1118);
        if (cur > 0) {
            int fill = Math.max(1, Math.min(barW, barW * cur / max));
            graphics.fill(barX, barY, barX + fill, barY + 3, done ? COL_BIO : COL_EXTRACT);
        }

        int bx = rowX + 106;
        int by = rowY + 4;
        int bw = 30;
        int bh = 17;
        if (done) {
            graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
            drawOutline(graphics, bx, by, bw, bh, COL_BIO);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                    bx + bw / 2, by + 5, COL_BIO);
        } else {
            drawActionButton(graphics, bx, by, bw, bh,
                    Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                    COL_EXTRACT, true, mouseX, mouseY);
        }

        // 下半区：支持提取的配方一览
        int boxX = px + 189;
        int boxY = py + 88;
        int boxW = 138;
        int boxH = 126;
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0x88101822);
        drawOutline(graphics, boxX, boxY, boxW, boxH, COL_SUB_BORDER);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.extraction.guide_title"),
                boxX + boxW / 2, boxY + 5, COL_EXTRACT);
        boolean ifeu = bio.ifeuLoaded() || this.menu.isIfeuLoaded();
        var specs = IndustrialForegoingBridge.availableSpecs(ifeu);
        int lineY = boxY + 18;
        for (var spec : specs) {
            graphics.drawString(this.font, extractionRecipeName(spec.index()),
                    boxX + 6, lineY, spec.accentColor(), false);
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.holographic_core.extraction.req_short_" + spec.index()),
                    boxX + 6, lineY + 10, COL_TEXT_MUTED, false);
            lineY += 21;
        }
    }

    private void renderBeeResearchList(GuiGraphics graphics, int px, int py, int rx, int ry,
                                       AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.list_title"),
                rx + 6, ry + 4, 0xFFD8CCFF, false);

        int[] prog = bio.researchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralBeehiveData.RESEARCH_COUNT; i++) {
            int rowY = py + 53 + i * RESEARCH_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralBeehiveData.researchMax(i);
            boolean done = cur >= max;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, 19);

            int bg = done ? 0x6613342C : (hover ? 0xCC1A2736 : 0xAA121B26);
            int border = done ? 0xFF39A87D : (hover ? COL_RESEARCH : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + 19, bg);
            drawOutline(graphics, rowX, rowY, rowW, 19, border);

            if (!this.researchIcons[i].isEmpty()) {
                graphics.renderItem(this.researchIcons[i], rowX + 1, rowY + 1);
            }

            graphics.drawString(this.font, researchName(i), rowX + 19, rowY + 2,
                    done ? COL_BIO : COL_TEXT_TITLE, false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 2,
                    done ? COL_BIO : COL_GOLD, false);

            // 细进度条
            int barX = rowX + 19;
            int barY = rowY + 13;
            int barW = 84;
            graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF0B1118);
            if (cur > 0 && max > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 3, done ? COL_BIO : COL_RESEARCH);
            }

            // 右侧投入按钮 / 已完成徽章
            int bx = rowX + 106;
            int by = rowY + 2;
            int bw = 30;
            int bh = 15;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_BIO);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 4, COL_BIO);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_RESEARCH, true, mouseX, mouseY);
            }
        }
    }

    private void renderSeedResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                        AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.list_title"),
                rx + 6, ry + 4, COL_SEED, false);
        Component orderBadge = Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_badge");
        graphics.drawString(this.font, orderBadge,
                rx + rw - 5 - this.font.width(orderBadge), ry + 4, COL_TEXT_MUTED, false);

        int[] prog = bio.seedResearchProgress();
        boolean[] present = bio.seedTierPresent();
        int rowX = px + 189;
        int rowW = 138;
        int max = AstralSeedVaultData.REQ_PER_TIER;
        for (int i = 0; i < AstralSeedVaultData.TIER_COUNT; i++) {
            int rowY = py + 54 + i * SEED_RESEARCH_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            boolean done = cur >= max;
            boolean isPresent = i < present.length && present[i];
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= max);
            boolean canSubmit = !done && isPresent && prereqMet;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, SEED_RESEARCH_ROW_H);

            int bg = done ? 0x6613342C : (!prereqMet || !isPresent ? 0x8810161E : (hover ? 0xCC1A2736 : 0xAA121B26));
            int border = done ? 0xFF39A87D : (canSubmit && hover ? COL_SEED : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + SEED_RESEARCH_ROW_H, bg);
            drawOutline(graphics, rowX, rowY, rowW, SEED_RESEARCH_ROW_H, border);

            ItemStack tierIcon = seedResearchIcon(i);
            if (!tierIcon.isEmpty()) {
                graphics.renderItem(tierIcon, rowX + 2, rowY + 4);
            }

            graphics.drawString(this.font, seedTierName(i), rowX + 20, rowY + 2,
                    done ? COL_SEED : (canSubmit ? COL_TEXT_TITLE : COL_TEXT_MUTED), false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 2,
                    done ? COL_SEED : (canSubmit ? COL_GOLD : COL_TEXT_MUTED), false);

            String effectTag = AstralSeedVaultData.tierYieldPercent(i) + "% · "
                    + AstralSeedVaultData.tierIntervalTicks(i) + "t";
            graphics.drawString(this.font, effectTag, rowX + 20, rowY + 11,
                    done ? COL_BIO : (canSubmit ? COL_CYAN : 0xFF566778), false);

            // 细进度条
            int barX = rowX + 20;
            int barY = rowY + 20;
            int barW = 83;
            graphics.fill(barX, barY, barX + barW, barY + 2, 0xFF0B1118);
            if (cur > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 2, done ? COL_SEED : COL_RESEARCH);
            }

            // 右侧按钮 / 状态徽章
            int bx = rowX + 106;
            int by = rowY + 4;
            int bw = 30;
            int bh = 16;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_SEED);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 4, COL_SEED);
            } else if (!isPresent) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66141A22);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.unavail"),
                        bx + bw / 2, by + 4, 0xFF5A6878);
            } else if (!prereqMet) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66161C24);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.locked"),
                        bx + bw / 2, by + 4, 0xFF6A7888);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_SEED, true, mouseX, mouseY);
            }
        }
    }

    private void renderNeuralResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                          AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.list_title"),
                rx + 6, ry + 4, COL_NEURAL, false);
        Component orderBadge = Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_badge");
        graphics.drawString(this.font, orderBadge,
                rx + rw - 5 - this.font.width(orderBadge), ry + 4, COL_TEXT_MUTED, false);

        int[] prog = bio.neuralResearchProgress();
        boolean[] present = bio.neuralTierPresent();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralNeuralData.TIER_COUNT; i++) {
            int rowY = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralNeuralData.researchMax(i);
            boolean done = cur >= max;
            boolean isPresent = i < present.length && present[i];
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= AstralNeuralData.researchMax(i - 1));
            boolean canSubmit = !done && isPresent && prereqMet;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, NEURAL_RESEARCH_ROW_H);

            int bg = done ? 0x6613342C : (!prereqMet || !isPresent ? 0x8810161E : (hover ? 0xCC1A2736 : 0xAA121B26));
            int border = done ? 0xFF39A87D : (canSubmit && hover ? COL_NEURAL : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + NEURAL_RESEARCH_ROW_H, bg);
            drawOutline(graphics, rowX, rowY, rowW, NEURAL_RESEARCH_ROW_H, border);

            if (!this.neuralResearchIcons[i].isEmpty()) {
                graphics.renderItem(this.neuralResearchIcons[i], rowX + 2, rowY + 5);
            }

            graphics.drawString(this.font, neuralTierName(i), rowX + 20, rowY + 2,
                    done ? COL_NEURAL : (canSubmit ? COL_TEXT_TITLE : COL_TEXT_MUTED), false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 2,
                    done ? COL_NEURAL : (canSubmit ? COL_GOLD : COL_TEXT_MUTED), false);

            String effectTag = AstralNeuralData.tierYieldMultiplier(i) + "× · "
                    + AstralNeuralData.tierIntervalTicks(i) + "t";
            graphics.drawString(this.font, effectTag, rowX + 20, rowY + 12,
                    done ? COL_BIO : (canSubmit ? COL_CYAN : 0xFF566778), false);

            int barX = rowX + 20;
            int barY = rowY + 22;
            int barW = 83;
            graphics.fill(barX, barY, barX + barW, barY + 2, 0xFF0B1118);
            if (cur > 0 && max > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 2, done ? COL_NEURAL : COL_RESEARCH);
            }

            int bx = rowX + 106;
            int by = rowY + 5;
            int bw = 30;
            int bh = 16;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_NEURAL);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 4, COL_NEURAL);
            } else if (!isPresent) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66141A22);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.unavail"),
                        bx + bw / 2, by + 4, 0xFF5A6878);
            } else if (!prereqMet) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66161C24);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.locked"),
                        bx + bw / 2, by + 4, 0xFF6A7888);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_NEURAL, true, mouseX, mouseY);
            }
        }

        int boxX = px + 189;
        int boxY = py + 168;
        int boxW = 138;
        int boxH = 47;
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0x88101822);
        drawOutline(graphics, boxX, boxY, boxW, boxH, COL_SUB_BORDER);
        graphics.drawWordWrap(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.note"),
                boxX + 6, boxY + 5, boxW - 12, COL_TEXT_MUTED);
    }

    private void renderMobResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                       AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.list_title"),
                rx + 6, ry + 4, COL_MOB, false);
        Component orderBadge = Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.order_badge");
        graphics.drawString(this.font, orderBadge,
                rx + rw - 5 - this.font.width(orderBadge), ry + 4, COL_TEXT_MUTED, false);

        int[] prog = bio.mobResearchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralMobFarmData.TIER_COUNT; i++) {
            int rowY = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralMobFarmData.researchMax(i);
            boolean done = cur >= max;
            boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= AstralMobFarmData.researchMax(i - 1));
            boolean canSubmit = !done && prereqMet;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, NEURAL_RESEARCH_ROW_H);

            int bg = done ? 0x6613342C : (!prereqMet ? 0x8810161E : (hover ? 0xCC1A2736 : 0xAA121B26));
            int border = done ? 0xFF39A87D : (canSubmit && hover ? COL_MOB : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + NEURAL_RESEARCH_ROW_H, bg);
            drawOutline(graphics, rowX, rowY, rowW, NEURAL_RESEARCH_ROW_H, border);

            if (!this.mobResearchIcons[i].isEmpty()) {
                graphics.renderItem(this.mobResearchIcons[i], rowX + 2, rowY + 5);
            }

            graphics.drawString(this.font, mobTierName(i), rowX + 20, rowY + 2,
                    done ? COL_MOB : (canSubmit ? COL_TEXT_TITLE : COL_TEXT_MUTED), false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 2,
                    done ? COL_MOB : (canSubmit ? COL_GOLD : COL_TEXT_MUTED), false);

            String effectTag = AstralMobFarmData.tierYieldMultiplier(i) + "× · "
                    + AstralMobFarmData.tierIntervalTicks(i) + "t";
            graphics.drawString(this.font, effectTag, rowX + 20, rowY + 12,
                    done ? COL_BIO : (canSubmit ? COL_CYAN : 0xFF566778), false);

            int barX = rowX + 20;
            int barY = rowY + 22;
            int barW = 83;
            graphics.fill(barX, barY, barX + barW, barY + 2, 0xFF0B1118);
            if (cur > 0 && max > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 2, done ? COL_MOB : COL_RESEARCH);
            }

            int bx = rowX + 106;
            int by = rowY + 5;
            int bw = 30;
            int bh = 16;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_MOB);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 4, COL_MOB);
            } else if (!prereqMet) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66161C24);
                drawOutline(graphics, bx, by, bw, bh, COL_BORDER_DARK);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.seed.locked"),
                        bx + bw / 2, by + 4, 0xFF6A7888);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_MOB, true, mouseX, mouseY);
            }
        }

        int boxX = px + 189;
        int boxY = py + 168;
        int boxW = 138;
        int boxH = 47;
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0x88101822);
        drawOutline(graphics, boxX, boxY, boxW, boxH, COL_SUB_BORDER);
        graphics.drawWordWrap(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.note"),
                boxX + 6, boxY + 5, boxW - 12, COL_TEXT_MUTED);
    }

    private void renderStargateResearchList(GuiGraphics graphics, int px, int py, int rx, int ry, int rw,
                                            AstralBiologySyncPayload bio, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.list_title"),
                rx + 6, ry + 4, COL_STARGATE, false);
        boolean unlocked = bio.stargateUnlocked();
        Component badge = Component.translatable(unlocked
                ? "gui.ae2_lunyi.holographic_core.research.stargate.unlocked"
                : "gui.ae2_lunyi.holographic_core.research.stargate.badge");
        graphics.drawString(this.font, badge,
                rx + rw - 5 - this.font.width(badge), ry + 4, unlocked ? COL_BIO : COL_TEXT_MUTED, false);

        int[] prog = bio.stargateResearchProgress();
        int rowX = px + 189;
        int rowW = 138;
        for (int i = 0; i < AstralResearchData.STARGATE_REQ_COUNT; i++) {
            int rowY = py + 55 + i * STARGATE_ROW_STEP;
            int cur = i < prog.length ? prog[i] : 0;
            int max = AstralResearchData.stargateMax(i);
            boolean done = cur >= max;
            boolean hover = hit(mouseX, mouseY, rowX, rowY, rowW, STARGATE_ROW_H);

            int bg = done ? 0x6613342C : (hover ? 0xCC1A2736 : 0xAA121B26);
            int border = done ? 0xFF39A87D : (hover ? COL_STARGATE : 0xFF233242);
            graphics.fill(rowX, rowY, rowX + rowW, rowY + STARGATE_ROW_H, bg);
            drawOutline(graphics, rowX, rowY, rowW, STARGATE_ROW_H, border);

            if (!this.stargateIcons[i].isEmpty()) {
                graphics.renderItem(this.stargateIcons[i], rowX + 2, rowY + 4);
            }

            graphics.drawString(this.font, stargateReqName(i), rowX + 20, rowY + 3,
                    done ? COL_BIO : COL_TEXT_TITLE, false);

            String ratio = cur + "/" + max;
            graphics.drawString(this.font, ratio, rowX + 104 - this.font.width(ratio), rowY + 3,
                    done ? COL_BIO : COL_GOLD, false);

            int barX = rowX + 20;
            int barY = rowY + 17;
            int barW = 83;
            graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF0B1118);
            if (cur > 0 && max > 0) {
                int fill = Math.max(1, Math.min(barW, barW * cur / max));
                graphics.fill(barX, barY, barX + fill, barY + 3, done ? COL_BIO : COL_STARGATE);
            }

            int bx = rowX + 106;
            int by = rowY + 4;
            int bw = 30;
            int bh = 17;
            if (done) {
                graphics.fill(bx, by, bx + bw, by + bh, 0x66164638);
                drawOutline(graphics, bx, by, bw, bh, COL_BIO);
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.done"),
                        bx + bw / 2, by + 5, COL_BIO);
            } else {
                drawActionButton(graphics, bx, by, bw, bh,
                        Component.translatable("gui.ae2_lunyi.holographic_core.research.btn_submit"),
                        COL_STARGATE, true, mouseX, mouseY);
            }
        }

        // 下半区：解锁目标与 3×3 合成表预览
        int boxX = px + 189;
        int boxY = py + 114;
        int boxW = 138;
        int boxH = 101;
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0x88101822);
        drawOutline(graphics, boxX, boxY, boxW, boxH, unlocked ? 0xFF39A87D : COL_SUB_BORDER);

        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.recipe_title"),
                boxX + boxW / 2, boxY + 5, unlocked ? COL_BIO : COL_GOLD);

        int gridX = boxX + 16;
        int gridY = boxY + 18;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int sx = gridX + col * 18;
                int sy = gridY + row * 18;
                drawAe2Slot(graphics, sx, sy);
                ItemStack icon = this.stargateRecipeIcons[row * 3 + col];
                if (!icon.isEmpty()) {
                    graphics.renderItem(icon, sx + 1, sy + 1);
                }
            }
        }

        graphics.drawCenteredString(this.font, Component.literal("→"),
                boxX + 85, gridY + 23, unlocked ? COL_BIO : COL_TEXT_MUTED);

        int outX = boxX + 100;
        int outY = gridY + 18;
        drawAe2Slot(graphics, outX, outY);
        drawOutline(graphics, outX, outY, 18, 18, unlocked ? COL_BIO : COL_STARGATE);
        if (!this.prismBuilderIcon.isEmpty()) {
            graphics.renderItem(this.prismBuilderIcon, outX + 1, outY + 1);
        }

        graphics.drawCenteredString(this.font,
                Component.translatable(unlocked
                        ? "gui.ae2_lunyi.holographic_core.research.stargate.status_unlocked"
                        : "gui.ae2_lunyi.holographic_core.research.stargate.status_locked"),
                boxX + boxW / 2, boxY + 80, unlocked ? COL_BIO : COL_TEXT_MUTED);
    }

    private void drawActiveSlots(GuiGraphics graphics, int px, int py) {
        for (Slot slot : this.menu.slots) {
            if (!slot.isActive()) {
                continue;
            }
            drawAe2Slot(graphics, px + slot.x - 1, py + slot.y - 1);
        }
    }

    // ------------------------------------------------------------------
    // 标签页 0：星渊仪总览（ME 遥测 + 3D 旋转地球视口）
    // ------------------------------------------------------------------

    private void renderTelemetryCard(GuiGraphics graphics, int x, int y, int w, int h, int status, int accent) {
        graphics.fill(x, y, x + w, y + h, COL_CARD);
        drawOutline(graphics, x, y, w, h, COL_SUB_BORDER);

        graphics.fill(x + 1, y + 1, x + w - 1, y + 17, 0x80182433);
        graphics.fill(x + 1, y + 17, x + w - 1, y + 18, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.section_network"),
                x + 7, y + 5, COL_CYAN, false);

        boolean linked = status == HolographicCoreNetworkSnapshot.STATUS_ONLINE
                || status == HolographicCoreNetworkSnapshot.STATUS_NO_POWER
                || status == HolographicCoreNetworkSnapshot.STATUS_BOOTING;

        int rowY = y + 23;
        int rowStep = 14;
        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_state"),
                statusLabel(status), statusTextColor(status));
        rowY += rowStep;

        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_structure"),
                Component.translatable(this.menu.isIntegrated()
                        ? "gui.ae2_lunyi.holographic_core.form_astral"
                        : "gui.ae2_lunyi.holographic_core.form_standalone"),
                this.menu.isIntegrated() ? COL_GOLD : 0xFFFFA8B0);
        rowY += rowStep;

        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_nodes"),
                Component.literal(linked ? String.valueOf(this.menu.gridNodeCount()) : "—"),
                linked ? COL_CYAN_BRIGHT : COL_TEXT_MUTED);
        rowY += rowStep;

        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_cpus"),
                Component.literal(linked ? String.valueOf(this.menu.cpuCount()) : "—"),
                linked ? COL_TEXT_MAIN : COL_TEXT_MUTED);
        rowY += rowStep;

        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_channels"),
                Component.translatable("gui.ae2_lunyi.holographic_core.channel_free"),
                COL_CYAN);
        rowY += rowStep;

        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.stat_total"),
                Component.literal(this.menu.isIntegrated() ? String.valueOf(this.menu.totalPatterns()) : "—"),
                this.menu.isIntegrated() ? COL_GOLD : COL_TEXT_MUTED);
        rowY += rowStep + 2;

        int pct = this.menu.energyPercent();
        Component pctText = linked && pct >= 0 ? Component.literal(pct + "%") : Component.literal("—");
        drawMetricRow(graphics, x + 7, rowY, w - 14,
                Component.translatable("gui.ae2_lunyi.holographic_core.metric_energy"),
                pctText, linked && pct > 0 ? COL_CYAN_BRIGHT : COL_TEXT_MUTED);
        int barX = x + 7;
        int barY = rowY + 11;
        int barW = w - 14;
        graphics.fill(barX, barY, barX + barW, barY + 5, 0xFF0A1018);
        drawOutline(graphics, barX, barY, barW, 5, COL_SUB_BORDER);
        if (linked && pct > 0) {
            int fillW = Math.max(1, (int) Math.round((barW - 2) * (Math.min(100, pct) / 100.0)));
            graphics.fill(barX + 1, barY + 1, barX + 1 + fillW, barY + 4, accent);
        }

        int faceLabelY = y + h - 27;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.metric_faces"),
                x + 7, faceLabelY, COL_TEXT_MUTED, false);

        int chipY = y + h - 16;
        int gap = 2;
        int chipW = (w - 14 - gap * 5) / 6;
        for (int i = 0; i < FACE_ORDER.length; i++) {
            Direction dir = FACE_ORDER[i];
            boolean connected = this.menu.isIntegrated() && this.menu.isSideConnected(dir);
            int cx = x + 7 + i * (chipW + gap);
            graphics.fill(cx, chipY, cx + chipW, chipY + 12, connected ? 0x66164654 : 0x66121A24);
            drawOutline(graphics, cx, chipY, chipW, 12, connected ? COL_CYAN : 0xFF273645);
            Component faceName = Component.translatable("gui.ae2_lunyi.holographic_core.face." + dir.getName());
            graphics.drawCenteredString(this.font, faceName, cx + chipW / 2, chipY + 2,
                    connected ? COL_CYAN_BRIGHT : COL_TEXT_MUTED);
        }
    }

    private void renderMatrixViewport(GuiGraphics graphics, int x, int y, int w, int h,
                                      int status, int accent, float partialTick) {
        graphics.fill(x, y, x + w, y + h, COL_VIEWPORT);
        drawOutline(graphics, x, y, w, h, COL_SUB_BORDER);

        graphics.fill(x + 1, y + 1, x + w - 1, y + 17, 0x80182433);
        graphics.fill(x + 1, y + 17, x + w - 1, y + 18, COL_SUB_BORDER);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.section_matrix"),
                x + 7, y + 5, COL_CYAN, false);

        BlockPos pos = this.menu.corePos();
        String coord = pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
        graphics.drawString(this.font, coord, x + w - 7 - this.font.width(coord), y + 5, COL_TEXT_MUTED, false);

        int vx = x + 2;
        int vy = y + 19;
        int vw = w - 4;
        int vh = h - 21;
        for (int gx = vx + 16; gx < vx + vw; gx += 16) {
            graphics.fill(gx, vy, gx + 1, vy + vh, COL_GRID_LINE);
        }
        for (int gy = vy + 16; gy < vy + vh; gy += 16) {
            graphics.fill(vx, gy, vx + vw, gy + 1, COL_GRID_LINE);
        }

        drawCornerBrackets(graphics, vx + 6, vy + 6, vw - 12, vh - 12, accent);

        int cx = vx + vw / 2;
        int cy = vy + (vh - 30) / 2;

        if (status == HolographicCoreNetworkSnapshot.STATUS_ONLINE) {
            Minecraft mc = Minecraft.getInstance();
            long gameTime = mc.level != null ? mc.level.getGameTime() : Util.getMillis() / 50L;
            AstralGlobeRenderer.ready();
            graphics.flush();
            graphics.enableScissor(vx, vy, vx + vw, vy + vh - 26);
            Lighting.setupFor3DItems();
            AstralPackRenderer.drawGuiGlobe(graphics.pose(), graphics.bufferSource(), gameTime, partialTick,
                    cx, cy, 2.2F);
            graphics.flush();
            graphics.disableScissor();
        } else {
            double phase = (Util.getMillis() % 2400L) / 2400.0 * Math.PI * 2.0;
            int pulse = (int) Math.round(Math.sin(phase) * 2.0);
            int outerHalf = 26 + pulse;
            int innerHalf = 21;

            int ringColor = (accent & 0x00FFFFFF) | 0x66000000;
            drawOutline(graphics, cx - outerHalf, cy - outerHalf, outerHalf * 2, outerHalf * 2, ringColor);
            drawOutline(graphics, cx - innerHalf, cy - innerHalf, innerHalf * 2, innerHalf * 2, accent);

            graphics.fill(cx - outerHalf - 6, cy, cx - innerHalf - 2, cy + 1, ringColor);
            graphics.fill(cx + innerHalf + 2, cy, cx + outerHalf + 6, cy + 1, ringColor);
            graphics.fill(cx, cy - outerHalf - 5, cx + 1, cy - innerHalf - 2, ringColor);
            graphics.fill(cx, cy + innerHalf + 2, cx + 1, cy + outerHalf + 5, ringColor);

            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(cx - 16, cy - 16, 0);
            pose.scale(2.0F, 2.0F, 2.0F);
            graphics.renderItem(this.coreIcon, 0, 0);
            pose.popPose();
        }

        Component headline = viewportHeadline(status);
        Component subline = viewportSubline(status);
        graphics.drawCenteredString(this.font, headline, cx, vy + vh - 29, statusTextColor(status));
        graphics.drawCenteredString(this.font, subline, cx, vy + vh - 17, COL_TEXT_MUTED);
    }

    private void renderFooter(GuiGraphics graphics, int px, int py, int mouseX, int mouseY, int accent) {
        int footerY = py + PANEL_H - 28;
        graphics.fill(px + 10, footerY, px + PANEL_W - 10, footerY + 1, COL_SUB_BORDER);

        boolean showDismantle = this.menu.activeTab() == HolographicCoreMenu.TAB_OVERVIEW && this.menu.isIntegrated();
        int closeW = showDismantle ? 52 : 64;
        int btnH = 18;
        int closeX = px + PANEL_W - closeW - 10;
        int btnY = footerY + 5;

        Component hint = this.menu.isIntegrated()
                ? Component.translatable("gui.ae2_lunyi.holographic_core.footer_hint")
                : Component.translatable("gui.ae2_lunyi.holographic_core.footer_unformed");
        int maxHintW = (showDismantle ? closeX - 5 - 74 : closeX) - (px + 16);
        String hintStr = hint.getString();
        if (maxHintW > 16 && this.font.width(hintStr) > maxHintW) {
            hintStr = this.font.plainSubstrByWidth(hintStr, maxHintW - 6) + "..";
        }
        graphics.drawString(this.font, hintStr, px + 12, footerY + 10, COL_TEXT_MUTED, false);

        if (showDismantle) {
            int dismantleW = 74;
            int dismantleX = closeX - 5 - dismantleW;
            boolean online = this.menu.aeStatus() == HolographicCoreNetworkSnapshot.STATUS_ONLINE;
            boolean confirming = online && Util.getMillis() < this.dismantleConfirmUntilMs;
            boolean hoverD = hit(mouseX, mouseY, dismantleX, btnY, dismantleW, btnH);
            int bg = !online ? 0x881A1418 : (confirming ? 0xCC6B1C26 : (hoverD ? 0xEB49212A : 0xDD2C171E));
            int border = !online ? 0xFF5A343B : (confirming ? 0xFFFF5E6C : (hoverD ? COL_WARN : 0xFF8C464E));
            int textCol = !online ? 0xFF9A7076 : (confirming ? 0xFFFFE5E8 : (hoverD ? COL_TEXT_TITLE : 0xFFFFC0C6));
            graphics.fill(dismantleX, btnY, dismantleX + dismantleW, btnY + btnH, bg);
            drawOutline(graphics, dismantleX, btnY, dismantleW, btnH, border);
            Component dLabel = Component.translatable(confirming
                    ? "gui.ae2_lunyi.holographic_core.btn_dismantle_confirm"
                    : "gui.ae2_lunyi.holographic_core.btn_dismantle");
            graphics.drawCenteredString(this.font, dLabel, dismantleX + dismantleW / 2, btnY + 5, textCol);
        }

        boolean hover = hit(mouseX, mouseY, closeX, btnY, closeW, btnH);
        graphics.fill(closeX, btnY, closeX + closeW, btnY + btnH, hover ? COL_BTN_HOVER : COL_BTN_OFF);
        drawOutline(graphics, closeX, btnY, closeW, btnH, hover ? accent : COL_SUB_BORDER);
        graphics.drawCenteredString(this.font, Component.translatable("gui.ae2_lunyi.holographic_core.close"),
                closeX + closeW / 2, btnY + 5, hover ? COL_TEXT_TITLE : COL_TEXT_MAIN);
    }

    private void drawActionButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                  int borderAccent, boolean enabled, int mouseX, int mouseY) {
        boolean hover = enabled && hit(mouseX, mouseY, x, y, w, h);
        int bg = !enabled ? 0x88101720 : (hover ? COL_BTN_ACTIVE : COL_BTN_OFF);
        int border = !enabled ? COL_BORDER_DARK : (hover ? borderAccent : COL_SUB_BORDER);
        int textCol = !enabled ? 0xFF4D5D6E : (hover ? COL_TEXT_TITLE : COL_TEXT_MAIN);
        graphics.fill(x, y, x + w, y + h, bg);
        drawOutline(graphics, x, y, w, h, border);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, textCol);
    }

    private static void drawAe2Slot(GuiGraphics graphics, int x, int y) {
        int s = 18;
        graphics.fill(x, y, x + s, y + s, COL_AE2_SLOT);
        graphics.fill(x, y, x + s, y + 1, COL_AE2_SLOT_DARK);
        graphics.fill(x, y, x + 1, y + s, COL_AE2_SLOT_DARK);
        graphics.fill(x + s - 1, y, x + s, y + s, COL_AE2_SLOT_LIGHT);
        graphics.fill(x, y + s - 1, x + s, y + s, COL_AE2_SLOT_LIGHT);
    }

    private void drawMetricRow(GuiGraphics graphics, int x, int y, int w,
                               Component label, Component value, int valueColor) {
        graphics.drawString(this.font, label, x, y, COL_TEXT_MUTED, false);
        graphics.drawString(this.font, value, x + w - this.font.width(value), y, valueColor, false);
    }

    private static void drawOutline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void drawCornerBrackets(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        int len = 7;
        graphics.fill(x, y, x + len, y + 1, color);
        graphics.fill(x, y, x + 1, y + len, color);
        graphics.fill(x + w - len, y, x + w, y + 1, color);
        graphics.fill(x + w - 1, y, x + w, y + len, color);
        graphics.fill(x, y + h - 1, x + len, y + h, color);
        graphics.fill(x, y + h - len, x + 1, y + h, color);
        graphics.fill(x + w - len, y + h - 1, x + w, y + h, color);
        graphics.fill(x + w - 1, y + h - len, x + w, y + h, color);
    }

    private void renderBioScrollbar(GuiGraphics graphics, int px, int py, int subTab,
                                    int totalRows, int offset, int accentColor, int mouseX, int mouseY) {
        if (totalRows <= BEE_VISIBLE_ROWS) {
            if (this.draggingScrollSubTab == subTab) {
                this.draggingScrollSubTab = -1;
            }
            return;
        }
        int barX = px + BIO_SCROLLBAR_X_OFFSET;
        int barY = py + BIO_SCROLLBAR_Y_OFFSET;
        int barH = BIO_SCROLLBAR_H;
        graphics.fill(barX, barY, barX + 2, barY + barH, 0xFF1A2532);

        int thumbH = scrollbarThumbHeight(barH, totalRows, BEE_VISIBLE_ROWS);
        double thumbTop = scrollbarThumbTop(barY, barH, totalRows, BEE_VISIBLE_ROWS, offset);
        int thumbY = (int) Math.round(thumbTop);
        boolean activeDrag = this.draggingScrollSubTab == subTab;
        boolean hovered = hit(mouseX, mouseY, px + BIO_SCROLLBAR_HIT_X_OFFSET, barY, BIO_SCROLLBAR_HIT_W, barH);
        if (activeDrag || hovered) {
            graphics.fill(barX - 1, thumbY, barX + 2, thumbY + thumbH, brightenColor(accentColor));
        } else {
            graphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, accentColor);
        }
    }

    private static int brightenColor(int argb) {
        int a = argb & 0xFF000000;
        int r = Math.min(255, ((argb >>> 16) & 0xFF) + 45);
        int g = Math.min(255, ((argb >>> 8) & 0xFF) + 45);
        int b = Math.min(255, (argb & 0xFF) + 45);
        return a | (r << 16) | (g << 8) | b;
    }

    static int scrollbarThumbHeight(int barH, int totalRows, int visibleRows) {
        if (totalRows <= visibleRows) return barH;
        return Math.max(BIO_SCROLLBAR_MIN_THUMB_H, barH * visibleRows / totalRows);
    }

    static double scrollbarThumbTop(int barY, int barH, int totalRows, int visibleRows, int offset) {
        int maxScroll = Math.max(0, totalRows - visibleRows);
        if (maxScroll == 0) return barY;
        int thumbH = scrollbarThumbHeight(barH, totalRows, visibleRows);
        int clampedOffset = Math.max(0, Math.min(maxScroll, offset));
        return barY + (barH - thumbH) * (double) clampedOffset / maxScroll;
    }

    static int scrollbarOffsetForMouse(double mouseY, int barY, int barH,
                                       int totalRows, int visibleRows, double grabOffset) {
        int maxScroll = Math.max(0, totalRows - visibleRows);
        if (maxScroll == 0) return 0;
        int thumbH = scrollbarThumbHeight(barH, totalRows, visibleRows);
        int trackSpan = barH - thumbH;
        if (trackSpan <= 0) return 0;
        double fraction = (mouseY - barY - grabOffset) / trackSpan;
        return (int) Math.clamp(Math.round(fraction * maxScroll), 0, maxScroll);
    }

    static boolean isPointOnThumb(double mouseY, int barY, int barH,
                                  int totalRows, int visibleRows, int currentOffset) {
        int thumbH = scrollbarThumbHeight(barH, totalRows, visibleRows);
        double thumbTop = scrollbarThumbTop(barY, barH, totalRows, visibleRows, currentOffset);
        double roundedTop = Math.round(thumbTop);
        return mouseY >= roundedTop && mouseY < roundedTop + thumbH;
    }

    private int activeBioScrollSubTab() {
        if (this.menu.isSeedVaultSubTabActive()) return HolographicCoreMenu.SUBTAB_SEEDS;
        if (this.menu.isCatalysisSubTabActive()) return HolographicCoreMenu.SUBTAB_CATALYSIS;
        if (this.menu.isBeeHiveSubTabActive()) return HolographicCoreMenu.SUBTAB_BEES;
        return -1;
    }

    private int bioListSize(int subTab) {
        AstralBiologySyncPayload bio = this.menu.biologyState();
        return switch (subTab) {
            case HolographicCoreMenu.SUBTAB_BEES -> bio.bees().size();
            case HolographicCoreMenu.SUBTAB_SEEDS -> bio.seeds().size();
            case HolographicCoreMenu.SUBTAB_CATALYSIS -> bio.crystals().size();
            default -> 0;
        };
    }

    private int getBioScrollOffset(int subTab) {
        return switch (subTab) {
            case HolographicCoreMenu.SUBTAB_BEES -> this.beeScrollOffset;
            case HolographicCoreMenu.SUBTAB_SEEDS -> this.seedScrollOffset;
            case HolographicCoreMenu.SUBTAB_CATALYSIS -> this.crystalScrollOffset;
            default -> 0;
        };
    }

    private void setBioScrollOffset(int subTab, int value) {
        switch (subTab) {
            case HolographicCoreMenu.SUBTAB_BEES -> this.beeScrollOffset = value;
            case HolographicCoreMenu.SUBTAB_SEEDS -> this.seedScrollOffset = value;
            case HolographicCoreMenu.SUBTAB_CATALYSIS -> this.crystalScrollOffset = value;
            default -> {}
        }
    }

    private boolean tryBeginBioScrollbarDrag(double mouseX, double mouseY) {
        int subTab = activeBioScrollSubTab();
        if (subTab < 0) return false;
        int totalRows = bioListSize(subTab);
        if (totalRows <= BEE_VISIBLE_ROWS) return false;

        int barY = this.topPos + BIO_SCROLLBAR_Y_OFFSET;
        if (!hit(mouseX, mouseY, this.leftPos + BIO_SCROLLBAR_HIT_X_OFFSET, barY, BIO_SCROLLBAR_HIT_W, BIO_SCROLLBAR_H)) {
            return false;
        }

        int currentOffset = getBioScrollOffset(subTab);
        int thumbH = scrollbarThumbHeight(BIO_SCROLLBAR_H, totalRows, BEE_VISIBLE_ROWS);
        double thumbTop = scrollbarThumbTop(barY, BIO_SCROLLBAR_H, totalRows, BEE_VISIBLE_ROWS, currentOffset);
        this.draggingScrollSubTab = subTab;
        if (isPointOnThumb(mouseY, barY, BIO_SCROLLBAR_H, totalRows, BEE_VISIBLE_ROWS, currentOffset)) {
            this.scrollDragGrabOffset = mouseY - thumbTop;
        } else {
            this.scrollDragGrabOffset = thumbH / 2.0;
            setBioScrollOffset(subTab, scrollbarOffsetForMouse(
                    mouseY, barY, BIO_SCROLLBAR_H, totalRows, BEE_VISIBLE_ROWS, this.scrollDragGrabOffset));
        }
        return true;
    }

    private void clampBeeScroll(int total) {
        int max = Math.max(0, total - BEE_VISIBLE_ROWS);
        if (this.beeScrollOffset > max) {
            this.beeScrollOffset = max;
        }
        if (this.beeScrollOffset < 0) {
            this.beeScrollOffset = 0;
        }
    }

    private void clampSeedScroll(int total) {
        int max = Math.max(0, total - BEE_VISIBLE_ROWS);
        if (this.seedScrollOffset > max) {
            this.seedScrollOffset = max;
        }
        if (this.seedScrollOffset < 0) {
            this.seedScrollOffset = 0;
        }
    }

    private void clampCrystalScroll(int total) {
        int max = Math.max(0, total - BEE_VISIBLE_ROWS);
        if (this.crystalScrollOffset > max) {
            this.crystalScrollOffset = max;
        }
        if (this.crystalScrollOffset < 0) {
            this.crystalScrollOffset = 0;
        }
    }

    private void clampNeuralScroll(int total) {
        int max = Math.max(0, total - BEE_VISIBLE_ROWS);
        if (this.neuralScrollOffset > max) {
            this.neuralScrollOffset = max;
        }
        if (this.neuralScrollOffset < 0) {
            this.neuralScrollOffset = 0;
        }
    }

    private void clampMobScroll(int total) {
        int max = Math.max(0, total - BEE_VISIBLE_ROWS);
        if (this.mobScrollOffset > max) {
            this.mobScrollOffset = max;
        }
        if (this.mobScrollOffset < 0) {
            this.mobScrollOffset = 0;
        }
    }

    private static Component crystalResearchName(int id) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.crystal.item."
                + Math.max(0, Math.min(AstralCatalysisData.RESEARCH_COUNT - 1, id)));
    }

    private static Component extractionRecipeName(int index) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.extraction.recipe."
                + Math.max(0, Math.min(IndustrialForegoingBridge.TOTAL_RECIPE_COUNT - 1, index)));
    }

    private static String formatMultiplier(int multiplier) {
        return multiplier >= 10_000
                ? String.format(java.util.Locale.ROOT, "%,d×", multiplier)
                : multiplier + "×";
    }

    private static Component researchName(int id) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.item." + id);
    }

    private static Component researchEffect(int id) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.effect." + id);
    }

    private Component seedTierName(int tier) {
        int idx = Math.max(0, Math.min(AstralSeedVaultData.TIER_COUNT - 1, tier));
        String prefix = this.menu.isMysticalAgricultureAvailable()
                ? "gui.ae2_lunyi.holographic_core.research.seed.tier."
                : "gui.ae2_lunyi.holographic_core.research.seed.fallback.";
        return Component.translatable(prefix + idx);
    }

    private static Component neuralTierName(int tier) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.neural.tier."
                + Math.max(0, Math.min(AstralNeuralData.TIER_COUNT - 1, tier)));
    }

    private static Component mobTierName(int tier) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.mob.tier."
                + Math.max(0, Math.min(AstralMobFarmData.TIER_COUNT - 1, tier)));
    }

    private static Component stargateReqName(int reqIndex) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.research.stargate.req."
                + Math.max(0, Math.min(AstralResearchData.STARGATE_REQ_COUNT - 1, reqIndex)));
    }

    private static Component geneLabel(int gene) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.bio.gene." + Math.max(0, Math.min(3, gene)));
    }

    private static Component geneShortLabel(int gene) {
        return Component.translatable("gui.ae2_lunyi.holographic_core.bio.gene_short." + Math.max(0, Math.min(3, gene)));
    }

    private static Component seedYieldLabel(int multiplier) {
        // Keep the full upgraded value readable even at 1,280,000x.
        return Component.literal(multiplier >= 10_000
                ? String.format(java.util.Locale.ROOT,"%,d×",multiplier)
                : multiplier*100 + "% (" + multiplier + "×)");
    }

    private static String formatCompactCount(long value) {
        if (value >= 1_000_000_000L) {
            return String.format(java.util.Locale.ROOT, "%.1fG", value / 1_000_000_000.0);
        }
        if (value >= 1_000_000L) {
            return String.format(java.util.Locale.ROOT, "%.1fM", value / 1_000_000.0);
        }
        if (value >= 10_000L) {
            return String.format(java.util.Locale.ROOT, "%.1fK", value / 1_000.0);
        }
        return String.valueOf(value);
    }

    private static Component statusLabel(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.online");
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.booting");
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.no_power");
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.unformed");
            case HolographicCoreNetworkSnapshot.STATUS_AE2_UNAVAILABLE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.status.no_ae2");
            default -> Component.translatable("gui.ae2_lunyi.holographic_core.status.disconnected");
        };
    }

    private static Component viewportHeadline(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.online");
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.booting");
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.no_power");
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.unformed");
            case HolographicCoreNetworkSnapshot.STATUS_AE2_UNAVAILABLE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.no_ae2");
            default -> Component.translatable("gui.ae2_lunyi.holographic_core.viewport.disconnected");
        };
    }

    private static Component viewportSubline(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.online_hint");
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.no_power_hint");
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.unformed_hint");
            case HolographicCoreNetworkSnapshot.STATUS_AE2_UNAVAILABLE ->
                    Component.translatable("gui.ae2_lunyi.holographic_core.viewport.no_ae2_hint");
            default -> Component.translatable("gui.ae2_lunyi.holographic_core.viewport.disconnected_hint");
        };
    }

    private static int statusAccentColor(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE -> 0xFF4BE3C4;
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING -> 0xFFF0C65A;
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER -> 0xFFFF8C4C;
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED -> 0xFFE06C75;
            default -> 0xFF607488;
        };
    }

    private static int statusFillColor(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE -> 0x66103C34;
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING -> 0x663B2F12;
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER -> 0x663E2012;
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED -> 0x6640171D;
            default -> 0x661B242E;
        };
    }

    private static int statusTextColor(int status) {
        return switch (status) {
            case HolographicCoreNetworkSnapshot.STATUS_ONLINE -> 0xFF98FFE8;
            case HolographicCoreNetworkSnapshot.STATUS_BOOTING -> 0xFFFFE59E;
            case HolographicCoreNetworkSnapshot.STATUS_NO_POWER -> 0xFFFFC4A0;
            case HolographicCoreNetworkSnapshot.STATUS_UNFORMED -> 0xFFFFA8B0;
            default -> 0xFFB4C5D6;
        };
    }

    private void sendButton(int buttonId) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, buttonId);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        this.draggingScrollSubTab = -1;
        if (button == 0) {
            int tabY = this.topPos + 6;
            if (hit(mouseX, mouseY, this.tabOverviewX, tabY, this.tabOverviewW, 16)) {
                this.draggingScrollSubTab = -1;
                playClick();
                sendButton(HolographicCoreMenu.BTN_TAB_OVERVIEW);
                return true;
            }
            if (hit(mouseX, mouseY, this.tabPatternsX, tabY, this.tabPatternsW, 16)) {
                this.draggingScrollSubTab = -1;
                playClick();
                sendButton(HolographicCoreMenu.BTN_TAB_PATTERNS);
                return true;
            }
            if (this.menu.isAnyBiologyModAvailable()
                    && hit(mouseX, mouseY, this.tabBiologyX, tabY, this.tabBiologyW, 16)) {
                this.draggingScrollSubTab = -1;
                playClick();
                sendButton(HolographicCoreMenu.BTN_TAB_BIOLOGY);
                return true;
            }
            if (hit(mouseX, mouseY, this.tabResearchX, tabY, this.tabResearchW, 16)) {
                this.draggingScrollSubTab = -1;
                playClick();
                sendButton(HolographicCoreMenu.BTN_TAB_RESEARCH);
                return true;
            }

            if (this.menu.isPatternVaultActive()) {
                int btnX = this.leftPos + 190;
                int btnW = 134;
                if (hit(mouseX, mouseY, btnX, this.topPos + 74, btnW, 18)) {
                    playClick();
                    PacketDistributor.sendToServer(AstralPatternActionPayload.migrateNetwork());
                    return true;
                }
                if (hit(mouseX, mouseY, btnX, this.topPos + 96, btnW, 17)) {
                    playClick();
                    PacketDistributor.sendToServer(AstralPatternActionPayload.importInventory());
                    return true;
                }
                int pageY = this.topPos + 118;
                if (this.menu.page() > 0 && hit(mouseX, mouseY, btnX, pageY, 26, 16)) {
                    playClick();
                    sendButton(HolographicCoreMenu.BTN_PREV_PAGE);
                    return true;
                }
                if (this.menu.page() + 1 < this.menu.totalPages()
                        && hit(mouseX, mouseY, btnX + btnW - 26, pageY, 26, 16)) {
                    playClick();
                    sendButton(HolographicCoreMenu.BTN_NEXT_PAGE);
                    return true;
                }
            } else if (this.menu.isBiologyTabActive()) {
                int px = this.leftPos;
                int py = this.topPos;
                // 生物子模块切换条：[蜂箱] | [种子] | [催化] | [提取]
                List<ResearchSubTab> bioTabs = computeBioTabs(px + 11, py + 36, 168, 12);
                if (bioTabs.size() > 1) {
                    for (ResearchSubTab tab : bioTabs) {
                        if (hit(mouseX, mouseY, tab.x(), tab.y(), tab.w(), tab.h())) {
                            this.draggingScrollSubTab = -1;
                            playClick();
                            sendButton(tab.buttonId());
                            return true;
                        }
                    }
                }
                if (tryBeginBioScrollbarDrag(mouseX, mouseY)) {
                    return true;
                }
                AstralBiologySyncPayload bio = this.menu.biologyState();
                if (this.menu.isSeedVaultSubTabActive()) {
                    if (hit(mouseX, mouseY, px + 55, py + 51, 43, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.importInventorySeeds());
                        return true;
                    }
                    List<AstralBiologySyncPayload.SeedRow> seeds = bio.seeds();
                    clampSeedScroll(seeds.size());
                    int listX = px + 190;
                    int listW = 136;
                    for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                        int idx = this.seedScrollOffset + i;
                        if (idx >= seeds.size()) {
                            break;
                        }
                        int rowY = py + 53 + i * BEE_ROW_STEP;
                        AstralBiologySyncPayload.SeedRow row = seeds.get(idx);
                        if (row.selfToggleable() && hit(mouseX, mouseY, listX + listW - 60, rowY + 11, 25, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.toggleSeedSelfOutput(row.seedItemId()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 33, rowY + 11, 15, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.withdrawSeed(row.seedItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 16, rowY + 11, 14, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.removeSeed(row.seedItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isCatalysisSubTabActive()) {
                    if (hit(mouseX, mouseY, px + 55, py + 51, 43, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.importInventoryCrystals());
                        return true;
                    }
                    List<AstralBiologySyncPayload.CrystalRow> crystals = bio.crystals();
                    clampCrystalScroll(crystals.size());
                    int listX = px + 190;
                    int listW = 136;
                    for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                        int idx = this.crystalScrollOffset + i;
                        if (idx >= crystals.size()) {
                            break;
                        }
                        int rowY = py + 53 + i * BEE_ROW_STEP;
                        AstralBiologySyncPayload.CrystalRow row = crystals.get(idx);
                        if (row.outputToggleable() && hit(mouseX, mouseY, listX + listW - 66, rowY + 11, 31, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.toggleCatalysisOutput(row.blockItemId()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 33, rowY + 11, 15, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.withdrawCrystal(row.blockItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 16, rowY + 11, 14, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.removeCrystal(row.blockItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isExtractionSubTabActive()) {
                    // 提取槽通过原生容器槽位交互，无额外自定义点击按钮
                } else if (this.menu.isNeuralSubTabActive()) {
                    if (hit(mouseX, mouseY, px + 55, py + 51, 43, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.importInventoryNeural());
                        return true;
                    }
                    List<AstralBiologySyncPayload.NeuralRow> models = bio.neuralModels();
                    clampNeuralScroll(models.size());
                    int listX = px + 190;
                    int listW = 136;
                    for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                        int idx = this.neuralScrollOffset + i;
                        if (idx >= models.size()) {
                            break;
                        }
                        int rowY = py + 53 + i * BEE_ROW_STEP;
                        AstralBiologySyncPayload.NeuralRow row = models.get(idx);
                        if (hit(mouseX, mouseY, listX + listW - 60, rowY + 11, 25, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.toggleNeuralPrediction(row.modelId()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 33, rowY + 11, 15, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.withdrawNeural(row.modelId(), Screen.hasShiftDown()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 16, rowY + 11, 14, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.removeNeural(row.modelId(), Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isMobFarmSubTabActive()) {
                    if (hit(mouseX, mouseY, px + 55, py + 51, 43, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.importInventoryMobs());
                        return true;
                    }
                    List<AstralBiologySyncPayload.MobRow> mobs = bio.mobs();
                    clampMobScroll(mobs.size());
                    int listX = px + 190;
                    int listW = 136;
                    for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                        int idx = this.mobScrollOffset + i;
                        if (idx >= mobs.size()) {
                            break;
                        }
                        int rowY = py + 53 + i * BEE_ROW_STEP;
                        AstralBiologySyncPayload.MobRow row = mobs.get(idx);
                        if (hit(mouseX, mouseY, listX + listW - 33, rowY + 11, 15, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.withdrawMob(row.eggItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 16, rowY + 11, 14, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.removeMob(row.eggItemId(), Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else {
                    if (hit(mouseX, mouseY, px + 55, py + 51, 43, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.importInventoryBees());
                        return true;
                    }
                    if (bio.autoCentrifugeUnlocked() && hit(mouseX, mouseY, px + 101, py + 51, 75, 16)) {
                        playClick();
                        PacketDistributor.sendToServer(AstralBiologyActionPayload.toggleAutoCentrifuge());
                        return true;
                    }
                    if (this.menu.flowerPage() > 0 && hit(mouseX, mouseY, px + 122, py + 71, 13, 11)) {
                        playClick();
                        sendButton(HolographicCoreMenu.BTN_FLOWER_PREV);
                        return true;
                    }
                    if (this.menu.flowerPage() + 1 < this.menu.flowerTotalPages()
                            && hit(mouseX, mouseY, px + 163, py + 71, 13, 11)) {
                        playClick();
                        sendButton(HolographicCoreMenu.BTN_FLOWER_NEXT);
                        return true;
                    }
                    // 右侧蜂箱行内按钮：[笼] 取出 / [×] 移除
                    List<AstralBiologySyncPayload.BeeRow> bees = bio.bees();
                    clampBeeScroll(bees.size());
                    int listX = px + 190;
                    int listW = 136;
                    for (int i = 0; i < BEE_VISIBLE_ROWS; i++) {
                        int idx = this.beeScrollOffset + i;
                        if (idx >= bees.size()) {
                            break;
                        }
                        int rowY = py + 53 + i * BEE_ROW_STEP;
                        AstralBiologySyncPayload.BeeRow row = bees.get(idx);
                        if (hit(mouseX, mouseY, listX + listW - 33, rowY + 11, 15, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(AstralBiologyActionPayload.withdrawBeeCage(row.key()));
                            return true;
                        }
                        if (hit(mouseX, mouseY, listX + listW - 16, rowY + 11, 14, 11)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.removeBee(row.key(), Screen.hasShiftDown()));
                            return true;
                        }
                    }
                }
            } else if (this.menu.isAnyResearchTabActive()) {
                int px = this.leftPos;
                int py = this.topPos;
                // 研究模块选择器（蜜蜂研究 / 种子研究 / 星门跃迁）
                List<ResearchSubTab> researchTabs = computeResearchTabs(px + 11, py + 36, 168, 13);
                if (researchTabs.size() > 1) {
                    for (ResearchSubTab tab : researchTabs) {
                        if (hit(mouseX, mouseY, tab.x(), tab.y(), tab.w(), tab.h())) {
                            playClick();
                            sendButton(tab.buttonId());
                            return true;
                        }
                    }
                }
                AstralBiologySyncPayload bio = this.menu.biologyState();
                int rowX = px + 189;
                if (this.menu.isStargateResearchTabActive()) {
                    int[] prog = bio.stargateResearchProgress();
                    for (int i = 0; i < AstralResearchData.STARGATE_REQ_COUNT; i++) {
                        int rowY = py + 55 + i * STARGATE_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        int max = AstralResearchData.stargateMax(i);
                        if (cur < max && hit(mouseX, mouseY, rowX + 106, rowY + 4, 30, 17)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeStargateResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isCrystalResearchTabActive()) {
                    int[] prog = bio.crystalResearchProgress();
                    boolean ae2lt = bio.ae2ltLoaded() || this.menu.isAe2ltLoaded();
                    int count = ae2lt ? AstralCatalysisData.RESEARCH_COUNT : 1;
                    for (int i = 0; i < count; i++) {
                        int rowY = py + 55 + i * STARGATE_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        int max = AstralCatalysisData.researchMax(i);
                        boolean prereqMet = i == 0 || (prog.length > 0 && prog[0] >= AstralCatalysisData.MAX_ACCELERATOR);
                        if (cur < max && prereqMet && hit(mouseX, mouseY, rowX + 106, rowY + 4, 30, 17)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeCrystalResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isExtractionResearchTabActive()) {
                    int cur = bio.extractionLaserProgress();
                    int max = AstralExtractionData.MAX_LASER_DRILLS;
                    if (cur < max && hit(mouseX, mouseY, rowX + 106, py + 59, 30, 17)) {
                        playClick();
                        PacketDistributor.sendToServer(
                                AstralBiologyActionPayload.contributeExtractionResearch(Screen.hasShiftDown()));
                        return true;
                    }
                } else if (this.menu.isNeuralResearchTabActive()) {
                    int[] prog = bio.neuralResearchProgress();
                    boolean[] present = bio.neuralTierPresent();
                    for (int i = 0; i < AstralNeuralData.TIER_COUNT; i++) {
                        int rowY = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        int max = AstralNeuralData.researchMax(i);
                        boolean isPresent = i < present.length && present[i];
                        boolean prereqMet = i == 0 || (i - 1 < prog.length
                                && prog[i - 1] >= AstralNeuralData.researchMax(i - 1));
                        if (cur < max && isPresent && prereqMet
                                && hit(mouseX, mouseY, rowX + 106, rowY + 5, 30, 16)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeNeuralResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isMobResearchTabActive()) {
                    int[] prog = bio.mobResearchProgress();
                    for (int i = 0; i < AstralMobFarmData.TIER_COUNT; i++) {
                        int rowY = py + 54 + i * NEURAL_RESEARCH_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        int max = AstralMobFarmData.researchMax(i);
                        boolean prereqMet = i == 0 || (i - 1 < prog.length
                                && prog[i - 1] >= AstralMobFarmData.researchMax(i - 1));
                        if (cur < max && prereqMet
                                && hit(mouseX, mouseY, rowX + 106, rowY + 5, 30, 16)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeMobResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else if (this.menu.isSeedResearchTabActive()) {
                    int[] prog = bio.seedResearchProgress();
                    boolean[] present = bio.seedTierPresent();
                    int max = AstralSeedVaultData.REQ_PER_TIER;
                    for (int i = 0; i < AstralSeedVaultData.TIER_COUNT; i++) {
                        int rowY = py + 54 + i * SEED_RESEARCH_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        boolean isPresent = i < present.length && present[i];
                        boolean prereqMet = i == 0 || (i - 1 < prog.length && prog[i - 1] >= max);
                        if (cur < max && isPresent && prereqMet
                                && hit(mouseX, mouseY, rowX + 106, rowY + 4, 30, 16)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeSeedResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                } else {
                    int[] prog = bio.researchProgress();
                    for (int i = 0; i < AstralBeehiveData.RESEARCH_COUNT; i++) {
                        int rowY = py + 53 + i * RESEARCH_ROW_STEP;
                        int cur = i < prog.length ? prog[i] : 0;
                        int max = AstralBeehiveData.researchMax(i);
                        if (cur < max && hit(mouseX, mouseY, rowX + 106, rowY + 2, 30, 15)) {
                            playClick();
                            PacketDistributor.sendToServer(
                                    AstralBiologyActionPayload.contributeResearch(i, Screen.hasShiftDown()));
                            return true;
                        }
                    }
                }
            } else {
                // 非背包页（或未成型时）底部按钮：星渊仪主界面增加一键拆除 + 关闭按钮
                boolean showDismantle = this.menu.activeTab() == HolographicCoreMenu.TAB_OVERVIEW && this.menu.isIntegrated();
                int closeW = showDismantle ? 52 : 64;
                int btnH = 18;
                int closeX = this.leftPos + PANEL_W - closeW - 10;
                int btnY = this.topPos + PANEL_H - 23;
                if (showDismantle) {
                    int dismantleW = 74;
                    int dismantleX = closeX - 5 - dismantleW;
                    if (hit(mouseX, mouseY, dismantleX, btnY, dismantleW, btnH)) {
                        playClick();
                        boolean online = this.menu.aeStatus() == HolographicCoreNetworkSnapshot.STATUS_ONLINE;
                        if (!online) {
                            this.dismantleConfirmUntilMs = 0L;
                            sendButton(HolographicCoreMenu.BTN_DISMANTLE);
                            return true;
                        }
                        long now = Util.getMillis();
                        if (now < this.dismantleConfirmUntilMs) {
                            this.dismantleConfirmUntilMs = 0L;
                            sendButton(HolographicCoreMenu.BTN_DISMANTLE);
                        } else {
                            this.dismantleConfirmUntilMs = now + 5000L;
                        }
                        return true;
                    }
                }
                if (hit(mouseX, mouseY, closeX, btnY, closeW, btnH)) {
                    playClick();
                    this.onClose();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && this.draggingScrollSubTab != -1) {
            int activeSub = activeBioScrollSubTab();
            if (activeSub != this.draggingScrollSubTab) {
                this.draggingScrollSubTab = -1;
                return false;
            }
            int totalRows = bioListSize(activeSub);
            if (totalRows <= BEE_VISIBLE_ROWS) {
                this.draggingScrollSubTab = -1;
                return false;
            }
            int barY = this.topPos + BIO_SCROLLBAR_Y_OFFSET;
            setBioScrollOffset(activeSub, scrollbarOffsetForMouse(
                    mouseY, barY, BIO_SCROLLBAR_H, totalRows, BEE_VISIBLE_ROWS, this.scrollDragGrabOffset));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && this.draggingScrollSubTab != -1) {
            this.draggingScrollSubTab = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0.0) {
            if (this.menu.isPatternVaultActive()) {
                if (scrollY > 0.0 && this.menu.page() > 0) {
                    sendButton(HolographicCoreMenu.BTN_PREV_PAGE);
                    return true;
                }
                if (scrollY < 0.0 && this.menu.page() + 1 < this.menu.totalPages()) {
                    sendButton(HolographicCoreMenu.BTN_NEXT_PAGE);
                    return true;
                }
            } else if (this.menu.isSeedVaultSubTabActive()) {
                int rx = this.leftPos + 186;
                int ry = this.topPos + 34;
                if (hit(mouseX, mouseY, rx, ry, 144, 186)) {
                    int maxScroll = Math.max(0, this.menu.biologyState().seeds().size() - BEE_VISIBLE_ROWS);
                    if (maxScroll > 0) {
                        this.seedScrollOffset = Math.max(0, Math.min(maxScroll,
                                this.seedScrollOffset + (scrollY > 0.0 ? -1 : 1)));
                        return true;
                    }
                }
            } else if (this.menu.isCatalysisSubTabActive()) {
                int rx = this.leftPos + 186;
                int ry = this.topPos + 34;
                if (hit(mouseX, mouseY, rx, ry, 144, 186)) {
                    int maxScroll = Math.max(0, this.menu.biologyState().crystals().size() - BEE_VISIBLE_ROWS);
                    if (maxScroll > 0) {
                        this.crystalScrollOffset = Math.max(0, Math.min(maxScroll,
                                this.crystalScrollOffset + (scrollY > 0.0 ? -1 : 1)));
                        return true;
                    }
                }
            } else if (this.menu.isNeuralSubTabActive()) {
                int rx = this.leftPos + 186;
                int ry = this.topPos + 34;
                if (hit(mouseX, mouseY, rx, ry, 144, 186)) {
                    int maxScroll = Math.max(0, this.menu.biologyState().neuralModels().size() - BEE_VISIBLE_ROWS);
                    if (maxScroll > 0) {
                        this.neuralScrollOffset = Math.max(0, Math.min(maxScroll,
                                this.neuralScrollOffset + (scrollY > 0.0 ? -1 : 1)));
                        return true;
                    }
                }
            } else if (this.menu.isMobFarmSubTabActive()) {
                int rx = this.leftPos + 186;
                int ry = this.topPos + 34;
                if (hit(mouseX, mouseY, rx, ry, 144, 186)) {
                    int maxScroll = Math.max(0, this.menu.biologyState().mobs().size() - BEE_VISIBLE_ROWS);
                    if (maxScroll > 0) {
                        this.mobScrollOffset = Math.max(0, Math.min(maxScroll,
                                this.mobScrollOffset + (scrollY > 0.0 ? -1 : 1)));
                        return true;
                    }
                }
            } else if (this.menu.isBeeHiveSubTabActive()) {
                int rx = this.leftPos + 186;
                int ry = this.topPos + 34;
                if (hit(mouseX, mouseY, rx, ry, 144, 186)) {
                    int maxScroll = Math.max(0, this.menu.biologyState().bees().size() - BEE_VISIBLE_ROWS);
                    if (maxScroll > 0) {
                        this.beeScrollOffset = Math.max(0, Math.min(maxScroll,
                                this.beeScrollOffset + (scrollY > 0.0 ? -1 : 1)));
                        return true;
                    }
                } else if (hit(mouseX, mouseY, this.leftPos + 8, this.topPos + 68, 174, 58)) {
                    if (scrollY > 0.0 && this.menu.flowerPage() > 0) {
                        sendButton(HolographicCoreMenu.BTN_FLOWER_PREV);
                        return true;
                    }
                    if (scrollY < 0.0 && this.menu.flowerPage() + 1 < this.menu.flowerTotalPages()) {
                        sendButton(HolographicCoreMenu.BTN_FLOWER_NEXT);
                        return true;
                    }
                }
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.searchBox != null && this.searchBox.isVisible() && this.searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                this.searchBox.setFocused(false);
                return true;
            }
            if (this.searchBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            // 输入搜索词时拦截背包键（E），避免打字把界面关掉
            if (this.minecraft != null && this.minecraft.options.keyInventory.matches(keyCode, scanCode)) {
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35F, 1.2F);
        }
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
