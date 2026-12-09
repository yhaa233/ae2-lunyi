package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.EffectEntry;
import com.dianzhong.lunyi.item.GoldenScepterItem.EnchantEntry;
import com.dianzhong.lunyi.item.GoldenScepterItem.MagicSubMode;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 魔法权能」双页签（顶部：药水 / 附魔）多选界面：
 * <ul>
 *   <li><b>药水页签</b>：多选全整合包药水效果并独立配置等级（1~255）与时长，Shift+右键自己 / 右键生物施加；</li>
 *   <li><b>附魔页签</b>：多选全整合包原版与模组附魔并独立配置等级（1~255），零经验消耗、无任何物品/冲突/等级限制，对空气右键直接为副手物品附魔。</li>
 * </ul>
 */
public final class ScepterEffectPickerScreen extends Screen {
    private static final int PANEL_W = 496;
    private static final int PANEL_H = 290;
    private static final int LEFT_W = 272;
    private static final int RIGHT_W = 192;
    private static final int COL_GAP = 10;
    private static final int ROW_H = 21;
    private static final int SLIDER_W = 224;
    private static final int SLIDER_H = 11;
    private static final int TAB_W = 72;
    private static final int TAB_H = 16;

    private static final int[] LEVEL_PRESETS = {1, 5, 20, 100, 255};
    private static final int[] DURATION_PRESETS = {30, 180, 600, GoldenScepterItem.INFINITE_EFFECT_DURATION_SEC};

    private record PotionMeta(String id, String displayName, int color, MobEffectCategory category, String searchKey) {}
    private record EnchantMeta(String id, String displayName, int vanillaMaxLevel, String searchKey) {}

    private final InteractionHand hand;
    private final GoldenScepterItem.CreationSettings initialSettings;

    private final List<PotionMeta> allPotions = new ArrayList<>();
    private final Map<String, PotionMeta> potionById = new LinkedHashMap<>();
    private final List<PotionMeta> filteredPotions = new ArrayList<>();
    private final List<EffectEntry> selectedEffects = new ArrayList<>();

    private final List<EnchantMeta> allEnchants = new ArrayList<>();
    private final Map<String, EnchantMeta> enchantById = new LinkedHashMap<>();
    private final List<EnchantMeta> filteredEnchants = new ArrayList<>();
    private final List<EnchantEntry> selectedEnchants = new ArrayList<>();

    private MagicSubMode activeTab;
    private EditBox searchBox;

    private String editingEffectId = "";
    private int effectLevel = GoldenScepterItem.MIN_LEVEL;
    private int durationSeconds = GoldenScepterItem.DEFAULT_EFFECT_DURATION_SEC;

    private String editingEnchantId = "";
    private int enchantLevel = GoldenScepterItem.MIN_LEVEL;

    private int leftScroll = 0;
    private int rightScroll = 0;
    private boolean draggingSlider = false;

    public ScepterEffectPickerScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.magic_picker_title"));
        this.hand = hand;
        this.initialSettings = GoldenScepterItem.readCreationSettings(stack);
        this.activeTab = initialSettings.magicSubMode();
        this.selectedEffects.addAll(initialSettings.effects());
        this.selectedEnchants.addAll(initialSettings.enchantments());

        if (!selectedEffects.isEmpty()) {
            EffectEntry last = selectedEffects.get(selectedEffects.size() - 1);
            this.editingEffectId = last.effectId();
            this.effectLevel = last.level();
            this.durationSeconds = last.durationSeconds();
        }
        if (!selectedEnchants.isEmpty()) {
            EnchantEntry last = selectedEnchants.get(selectedEnchants.size() - 1);
            this.editingEnchantId = last.enchantId();
            this.enchantLevel = last.level();
        }
        loadAllPotions();
        loadAllEnchants();
    }

    private void loadAllPotions() {
        allPotions.clear();
        potionById.clear();
        for (ResourceLocation key : BuiltInRegistries.MOB_EFFECT.keySet()) {
            MobEffect effect = BuiltInRegistries.MOB_EFFECT.get(key);
            if (effect == null) continue;
            String idStr = key.toString();
            String name = effect.getDisplayName().getString();
            PotionMeta e = new PotionMeta(idStr, name, effect.getColor(), effect.getCategory(),
                    (name + " " + idStr).toLowerCase(Locale.ROOT));
            allPotions.add(e);
            potionById.put(idStr, e);
        }
        allPotions.sort(Comparator.comparing(PotionMeta::id));
    }

    private void loadAllEnchants() {
        allEnchants.clear();
        enchantById.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        try {
            var registry = mc.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            for (ResourceLocation key : registry.keySet()) {
                var holderOpt = registry.getHolder(ResourceKey.create(Registries.ENCHANTMENT, key));
                if (holderOpt.isEmpty()) continue;
                Enchantment ench = holderOpt.get().value();
                String idStr = key.toString();
                String name = ench.description().getString();
                EnchantMeta meta = new EnchantMeta(idStr, name, ench.getMaxLevel(),
                        (name + " " + idStr).toLowerCase(Locale.ROOT));
                allEnchants.add(meta);
                enchantById.put(idStr, meta);
            }
            allEnchants.sort(Comparator.comparing(EnchantMeta::id));
        } catch (Throwable ignored) {
        }
    }

    private boolean isEnchantTab() {
        return activeTab == MagicSubMode.ENCHANT;
    }

    private int panelLeft() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelTop() {
        return (this.height - PANEL_H) / 2;
    }

    private int leftColX() {
        return panelLeft() + 11;
    }

    private int rightColX() {
        return leftColX() + LEFT_W + COL_GAP;
    }

    private int tabY() {
        return panelTop() + 7;
    }

    private int potionTabX() {
        return panelLeft() + PANEL_W / 2 - TAB_W - 3;
    }

    private int enchantTabX() {
        return panelLeft() + PANEL_W / 2 + 3;
    }

    private int searchTop() {
        return panelTop() + 30;
    }

    private int listTop() {
        return panelTop() + 54;
    }

    private int listHeight() {
        return 132;
    }

    private int visibleRows() {
        return Math.max(1, listHeight() / ROW_H);
    }

    private int sliderLeft() {
        return leftColX();
    }

    private int sliderTop() {
        return listTop() + listHeight() + 16;
    }

    private int presetRowTop() {
        return sliderTop() + 16;
    }

    private int durationRowTop() {
        return presetRowTop() + 19;
    }

    @Override
    protected void init() {
        this.searchBox = new EditBox(this.font, leftColX(), searchTop(), LEFT_W, 18,
                Component.translatable("gui.ae2_lunyi.scepter.search_effect"));
        updateSearchHint();
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue("");
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);
        rebuildFilter("");
    }

    private void updateSearchHint() {
        if (this.searchBox == null) return;
        this.searchBox.setHint(Component.translatable(isEnchantTab()
                ? "gui.ae2_lunyi.scepter.search_enchant_hint"
                : "gui.ae2_lunyi.scepter.search_effect_hint"));
    }

    private void switchTab(MagicSubMode nextTab) {
        if (this.activeTab == nextTab) return;
        this.activeTab = nextTab;
        this.leftScroll = 0;
        this.rightScroll = 0;
        if (this.searchBox != null) {
            this.searchBox.setValue("");
            updateSearchHint();
        }
        rebuildFilter("");
        playClick();
    }

    private void rebuildFilter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String[] terms = q.isEmpty() ? new String[0] : q.split("\\s+");

        filteredPotions.clear();
        for (PotionMeta e : allPotions) {
            if (matchesTerms(e.searchKey, terms)) filteredPotions.add(e);
        }

        filteredEnchants.clear();
        for (EnchantMeta e : allEnchants) {
            if (matchesTerms(e.searchKey, terms)) filteredEnchants.add(e);
        }

        int total = isEnchantTab() ? filteredEnchants.size() : filteredPotions.size();
        int maxScroll = Math.max(0, total - visibleRows());
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);
    }

    private static boolean matchesTerms(String haystack, String[] terms) {
        for (String term : terms) {
            if (!haystack.contains(term)) return false;
        }
        return true;
    }

    private int indexOfSelectedEffect(String effectId) {
        for (int i = 0; i < selectedEffects.size(); i++) {
            if (selectedEffects.get(i).effectId().equals(effectId)) return i;
        }
        return -1;
    }

    private int indexOfSelectedEnchant(String enchantId) {
        for (int i = 0; i < selectedEnchants.size(); i++) {
            if (selectedEnchants.get(i).enchantId().equals(enchantId)) return i;
        }
        return -1;
    }

    private void onClickLeftPotion(String id) {
        int idx = indexOfSelectedEffect(id);
        if (idx >= 0) {
            if (id.equals(editingEffectId)) {
                selectedEffects.remove(idx);
                if (!selectedEffects.isEmpty()) {
                    EffectEntry last = selectedEffects.get(selectedEffects.size() - 1);
                    editingEffectId = last.effectId();
                    effectLevel = last.level();
                    durationSeconds = last.durationSeconds();
                } else {
                    editingEffectId = "";
                }
            } else {
                EffectEntry existing = selectedEffects.get(idx);
                editingEffectId = existing.effectId();
                effectLevel = existing.level();
                durationSeconds = existing.durationSeconds();
            }
        } else if (selectedEffects.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEffects.add(new EffectEntry(id, effectLevel, durationSeconds));
            editingEffectId = id;
        }
        clampRightScroll();
        playClick();
    }

    private void onClickLeftEnchant(String id) {
        int idx = indexOfSelectedEnchant(id);
        if (idx >= 0) {
            if (id.equals(editingEnchantId)) {
                selectedEnchants.remove(idx);
                if (!selectedEnchants.isEmpty()) {
                    EnchantEntry last = selectedEnchants.get(selectedEnchants.size() - 1);
                    editingEnchantId = last.enchantId();
                    enchantLevel = last.level();
                } else {
                    editingEnchantId = "";
                }
            } else {
                EnchantEntry existing = selectedEnchants.get(idx);
                editingEnchantId = existing.enchantId();
                enchantLevel = existing.level();
            }
        } else if (selectedEnchants.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEnchants.add(new EnchantEntry(id, enchantLevel));
            editingEnchantId = id;
        }
        clampRightScroll();
        playClick();
    }

    private void syncSliderToEditing() {
        if (isEnchantTab()) {
            if (editingEnchantId == null || editingEnchantId.isEmpty()) return;
            int idx = indexOfSelectedEnchant(editingEnchantId);
            if (idx >= 0) {
                selectedEnchants.set(idx, new EnchantEntry(editingEnchantId, enchantLevel));
            }
        } else {
            if (editingEffectId == null || editingEffectId.isEmpty()) return;
            int idx = indexOfSelectedEffect(editingEffectId);
            if (idx >= 0) {
                selectedEffects.set(idx, new EffectEntry(editingEffectId, effectLevel, durationSeconds));
            }
        }
    }

    private void clampRightScroll() {
        int size = isEnchantTab() ? selectedEnchants.size() : selectedEffects.size();
        int maxScroll = Math.max(0, size - visibleRows());
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);
    }

    private void confirmAndClose() {
        List<EffectEntry> finalEffects = new ArrayList<>(selectedEffects);
        List<EnchantEntry> finalEnchants = new ArrayList<>(selectedEnchants);

        if (searchBox != null) {
            String typed = searchBox.getValue().trim();
            if (!typed.isEmpty()) {
                if (isEnchantTab() && finalEnchants.isEmpty() && !filteredEnchants.isEmpty()) {
                    finalEnchants.add(new EnchantEntry(filteredEnchants.get(0).id, enchantLevel));
                } else if (!isEnchantTab() && finalEffects.isEmpty()) {
                    ResourceLocation parsed = ResourceLocation.tryParse(typed);
                    if (parsed != null && BuiltInRegistries.MOB_EFFECT.containsKey(parsed)) {
                        finalEffects.add(new EffectEntry(parsed.toString(), effectLevel, durationSeconds));
                    } else if (!filteredPotions.isEmpty()) {
                        finalEffects.add(new EffectEntry(filteredPotions.get(0).id, effectLevel, durationSeconds));
                    }
                }
            }
        }

        GoldenScepterItem.CreationSettings next = initialSettings.withMagicSelection(activeTab, finalEffects, finalEnchants);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeCreationSettings(stack, next);
            }
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.7F, 1.35F);

            if (isEnchantTab()) {
                if (finalEnchants.size() == 1) {
                    EnchantEntry only = finalEnchants.get(0);
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.magic_enchant_ready",
                                    ScepterCreationRadialScreen.resolveEnchantDisplayName(only.enchantId()),
                                    only.level()).withStyle(ChatFormatting.GOLD),
                            true);
                } else if (!finalEnchants.isEmpty()) {
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.magic_enchant_ready_multi",
                                    finalEnchants.size()).withStyle(ChatFormatting.GOLD),
                            true);
                }
            } else {
                if (finalEffects.size() == 1) {
                    EffectEntry only = finalEffects.get(0);
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.magic_ready",
                                    ScepterCreationRadialScreen.resolveEffectDisplayName(only.effectId()),
                                    only.level()).withStyle(ChatFormatting.GOLD),
                            true);
                } else if (!finalEffects.isEmpty()) {
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.magic_ready_multi",
                                    finalEffects.size()).withStyle(ChatFormatting.GOLD),
                            true);
                }
            }
        }
        this.onClose();
    }

    private void backToWheel() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                mc.setScreen(new ScepterCreationRadialScreen(hand, stack));
                return;
            }
        }
        this.onClose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = panelLeft();
        int top = panelTop();

        graphics.fill(0, 0, this.width, this.height, 0x66120B03);
        graphics.fill(left - 2, top - 2, left + PANEL_W + 2, top + PANEL_H + 2, 0xFFFFCA58);
        graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xF0181006);

        // 顶部标题（居左） + 顶部居中【药水 / 附魔】页签 + 顶部右侧计数（无重叠）
        int lx = leftColX();
        int rx = rightColX();
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.auth.magic"),
                lx, top + 11, 0xFFFFE8A6, false);

        drawSmallGoldChip(graphics, potionTabX(), tabY(), TAB_W, TAB_H,
                Component.translatable("gui.ae2_lunyi.scepter.magic.tab_potion"),
                !isEnchantTab(), mouseX, mouseY);
        drawSmallGoldChip(graphics, enchantTabX(), tabY(), TAB_W, TAB_H,
                Component.translatable("gui.ae2_lunyi.scepter.magic.tab_enchant"),
                isEnchantTab(), mouseX, mouseY);

        int shownCount = isEnchantTab() ? filteredEnchants.size() : filteredPotions.size();
        int totalCount = isEnchantTab() ? allEnchants.size() : allPotions.size();
        String countText = shownCount + " / " + totalCount;
        graphics.drawString(this.font, countText, rx + RIGHT_W - this.font.width(countText), top + 11, 0xFFB89E70, false);

        // 左侧列表框
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();
        graphics.fill(lx - 1, ly - 1, lx + LEFT_W + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(lx, ly, lx + LEFT_W, ly + lh, 0xDD110B04);

        int leftContentW = LEFT_W - 8;
        if (isEnchantTab()) {
            for (int i = 0; i < rows; i++) {
                int idx = leftScroll + i;
                if (idx >= filteredEnchants.size()) break;
                EnchantMeta entry = filteredEnchants.get(idx);
                int ry = ly + i * ROW_H;
                boolean isSelected = indexOfSelectedEnchant(entry.id) >= 0;
                boolean isEditing = entry.id.equals(editingEnchantId);
                boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;

                int rowBg = isEditing ? 0xE86C420E : (isSelected ? 0xD8482B0A : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05)));
                graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
                graphics.fill(lx + 5, ry + 4, lx + 16, ry + 15, isSelected ? 0xFFE5B4FF : 0xFF9F6CE0);

                graphics.drawString(this.font, trimToWidth(entry.displayName, leftContentW - 56), lx + 21, ry + 3,
                        isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
                graphics.drawString(this.font, trimToWidth(entry.id, leftContentW - 56), lx + 21, ry + 12,
                        isSelected ? 0xFFFFD66B : 0xFF9C845E, false);

                int rightEdge = lx + leftContentW - 4;
                if (isSelected) {
                    graphics.drawString(this.font, "✓", rightEdge - 7, ry + 6, 0xFFFFEA8A, false);
                    rightEdge -= 12;
                }
                String maxStr = "原版 " + entry.vanillaMaxLevel;
                graphics.drawString(this.font, maxStr, rightEdge - this.font.width(maxStr), ry + 6, 0xFFC59BFF, false);
            }
            drawScrollbar(graphics, lx + LEFT_W - 6, ly, lh, filteredEnchants.size(), rows, leftScroll);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = leftScroll + i;
                if (idx >= filteredPotions.size()) break;
                PotionMeta entry = filteredPotions.get(idx);
                int ry = ly + i * ROW_H;
                boolean isSelected = indexOfSelectedEffect(entry.id) >= 0;
                boolean isEditing = entry.id.equals(editingEffectId);
                boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;

                int rowBg = isEditing ? 0xE86C420E : (isSelected ? 0xD8482B0A : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05)));
                graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
                graphics.fill(lx + 5, ry + 4, lx + 16, ry + 15, 0xFF000000 | (entry.color & 0xFFFFFF));

                graphics.drawString(this.font, trimToWidth(entry.displayName, leftContentW - 56), lx + 21, ry + 3,
                        isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
                graphics.drawString(this.font, trimToWidth(entry.id, leftContentW - 56), lx + 21, ry + 12,
                        isSelected ? 0xFFFFD66B : 0xFF9C845E, false);

                Component catLabel = categoryLabel(entry.category);
                int catColor = switch (entry.category) {
                    case BENEFICIAL -> 0xFF8CFF9E;
                    case HARMFUL -> 0xFFFF8888;
                    case NEUTRAL -> 0xFFFFDC73;
                };
                int rightEdge = lx + leftContentW - 4;
                if (isSelected) {
                    graphics.drawString(this.font, "✓", rightEdge - 7, ry + 6, 0xFFFFEA8A, false);
                    rightEdge -= 12;
                }
                graphics.drawString(this.font, catLabel, rightEdge - this.font.width(catLabel), ry + 6, catColor, false);
            }
            drawScrollbar(graphics, lx + LEFT_W - 6, ly, lh, filteredPotions.size(), rows, leftScroll);
        }

        // 右侧：已选栏位
        int selectedCount = isEnchantTab() ? selectedEnchants.size() : selectedEffects.size();
        Component rightTitle = Component.translatable(
                isEnchantTab() ? "gui.ae2_lunyi.scepter.selected_enchants_title" : "gui.ae2_lunyi.scepter.selected_effects_title",
                selectedCount);
        graphics.drawString(this.font, rightTitle, rx, searchTop() + 5, 0xFFFFE28A, false);
        drawSmallButton(graphics, rx + RIGHT_W - 36, searchTop() + 1, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + RIGHT_W + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + RIGHT_W, ly + lh, 0xDD150E05);

        int rightContentW = RIGHT_W - 8;
        if (selectedCount == 0) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.selected_empty_hint"),
                    rx + RIGHT_W / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else if (isEnchantTab()) {
            for (int i = 0; i < rows; i++) {
                int idx = rightScroll + i;
                if (idx >= selectedEnchants.size()) break;
                EnchantEntry ench = selectedEnchants.get(idx);
                int ry = ly + i * ROW_H;
                boolean isEditing = ench.enchantId().equals(editingEnchantId);
                boolean isHover = mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ry && mouseY < ry + ROW_H;
                boolean hoverClose = isHover && mouseX >= rx + rightContentW - 14;
                int rowBg = isEditing ? 0xEB6A400E : (isHover ? 0xDC482B0C : (i % 2 == 0 ? 0xB8322009 : 0xB8281907));
                graphics.fill(rx + 1, ry + 1, rx + rightContentW, ry + ROW_H - 1, rowBg);
                if (isEditing) {
                    graphics.fill(rx + 1, ry + 1, rx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                EnchantMeta meta = enchantById.get(ench.enchantId());
                String name = meta != null ? meta.displayName
                        : ScepterCreationRadialScreen.resolveEnchantDisplayName(ench.enchantId());
                graphics.fill(rx + 5, ry + 5, rx + 13, ry + 15, 0xFFD09CFF);
                graphics.drawString(this.font, trimToWidth(name, rightContentW - 30), rx + 17, ry + 2, 0xFFFFF8DF, false);
                graphics.drawString(this.font, "Lv." + ench.level(), rx + 17, ry + 11, 0xFFFFD66B, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6,
                        hoverClose ? 0xFFFF6E6E : 0xFFCFA866, false);
            }
            drawScrollbar(graphics, rx + RIGHT_W - 6, ly, lh, selectedEnchants.size(), rows, rightScroll);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = rightScroll + i;
                if (idx >= selectedEffects.size()) break;
                EffectEntry eff = selectedEffects.get(idx);
                int ry = ly + i * ROW_H;
                boolean isEditing = eff.effectId().equals(editingEffectId);
                boolean isHover = mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ry && mouseY < ry + ROW_H;
                boolean hoverClose = isHover && mouseX >= rx + rightContentW - 14;
                int rowBg = isEditing ? 0xEB6A400E : (isHover ? 0xDC482B0C : (i % 2 == 0 ? 0xB8322009 : 0xB8281907));
                graphics.fill(rx + 1, ry + 1, rx + rightContentW, ry + ROW_H - 1, rowBg);
                if (isEditing) {
                    graphics.fill(rx + 1, ry + 1, rx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                PotionMeta meta = potionById.get(eff.effectId());
                int color = meta != null ? meta.color : 0xFFDCA842;
                String name = meta != null ? meta.displayName
                        : ScepterCreationRadialScreen.resolveEffectDisplayName(eff.effectId());
                graphics.fill(rx + 5, ry + 5, rx + 13, ry + 15, 0xFF000000 | (color & 0xFFFFFF));

                graphics.drawString(this.font, trimToWidth(name, rightContentW - 30), rx + 17, ry + 2, 0xFFFFF8DF, false);
                String metaTxt = "Lv." + eff.level() + " · " + ScepterCreationRadialScreen.formatDuration(eff.durationSeconds());
                graphics.drawString(this.font, metaTxt, rx + 17, ry + 11, 0xFFFFD66B, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6,
                        hoverClose ? 0xFFFF6E6E : 0xFFCFA866, false);
            }
            drawScrollbar(graphics, rx + RIGHT_W - 6, ly, lh, selectedEffects.size(), rows, rightScroll);
        }

        // 底部等级滑动条 + 快捷预设（药水页签额外显示时长档位，附魔页签显示无限制副手附魔说明）
        int sLeft = sliderLeft();
        int sTop = sliderTop();
        int curLvl = isEnchantTab() ? enchantLevel : effectLevel;
        String editingLabel;
        if (isEnchantTab()) {
            editingLabel = editingEnchantId.isEmpty()
                    ? Component.translatable("gui.ae2_lunyi.scepter.enchant_level", curLvl).getString()
                    : ScepterCreationRadialScreen.resolveEnchantDisplayName(editingEnchantId) + " · Lv." + curLvl;
        } else {
            editingLabel = editingEffectId.isEmpty()
                    ? Component.translatable("gui.ae2_lunyi.scepter.effect_level", curLvl).getString()
                    : ScepterCreationRadialScreen.resolveEffectDisplayName(editingEffectId) + " · Lv." + curLvl;
        }
        graphics.drawString(this.font, editingLabel, sLeft, sTop - 11, 0xFFFFE28A, false);

        graphics.fill(sLeft - 1, sTop - 1, sLeft + SLIDER_W + 1, sTop + SLIDER_H + 1, 0xFFDCA842);
        graphics.fill(sLeft, sTop, sLeft + SLIDER_W, sTop + SLIDER_H, 0xDD1A1107);
        float frac = (curLvl - GoldenScepterItem.MIN_LEVEL) / (float) (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL);
        int fillW = Math.round(frac * SLIDER_W);
        graphics.fill(sLeft, sTop, sLeft + fillW, sTop + SLIDER_H, 0xFFDF9728);
        int knobX = sLeft + Mth.clamp(fillW - 2, 0, SLIDER_W - 4);
        graphics.fill(knobX, sTop - 2, knobX + 4, sTop + SLIDER_H + 2, 0xFFFFF4CE);

        int px = sLeft;
        int py = presetRowTop();
        for (int preset : LEVEL_PRESETS) {
            drawSmallGoldChip(graphics, px, py, 38, 15, Component.literal(Integer.toString(preset)),
                    curLvl == preset, mouseX, mouseY);
            px += 42;
        }

        if (!isEnchantTab()) {
            int dx = sLeft;
            int dy = durationRowTop();
            for (int dur : DURATION_PRESETS) {
                Component dLabel = Component.literal(ScepterCreationRadialScreen.formatDuration(dur));
                drawSmallGoldChip(graphics, dx, dy, 48, 15, dLabel, durationSeconds == dur, mouseX, mouseY);
                dx += 52;
            }
        } else {
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.magic.enchant_usage_tip"),
                    sLeft, durationRowTop() + 3, 0xFFFFD878, false);
        }

        int btnY = top + PANEL_H - 28;
        graphics.drawString(this.font,
                Component.translatable(isEnchantTab()
                        ? "gui.ae2_lunyi.scepter.multi_enchant_hint"
                        : "gui.ae2_lunyi.scepter.multi_effect_hint"),
                rx, sliderTop() - 10, 0xFFC0A678, false);
        drawGoldButton(graphics, left + PANEL_W - 178, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.back"), mouseX, mouseY, false);
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"), mouseX, mouseY, true);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private String trimToWidth(String text, int maxW) {
        if (this.font.width(text) <= maxW) return text;
        return this.font.plainSubstrByWidth(text, Math.max(8, maxW - 8)) + "…";
    }

    private static Component categoryLabel(MobEffectCategory category) {
        return switch (category) {
            case BENEFICIAL -> Component.translatable("gui.ae2_lunyi.scepter.cat.beneficial");
            case HARMFUL -> Component.translatable("gui.ae2_lunyi.scepter.cat.harmful");
            case NEUTRAL -> Component.translatable("gui.ae2_lunyi.scepter.cat.neutral");
        };
    }

    private static void drawScrollbar(GuiGraphics graphics, int barX, int top, int height,
                                      int total, int visible, int offset) {
        if (total <= visible) return;
        graphics.fill(barX, top + 1, barX + 4, top + height - 1, 0x88241809);
        int thumbH = Math.max(16, height * visible / total);
        int maxScroll = Math.max(1, total - visible);
        int thumbY = top + 1 + (height - 2 - thumbH) * offset / maxScroll;
        graphics.fill(barX, thumbY, barX + 4, thumbY + thumbH, 0xFFDCA842);
    }

    private void drawSmallButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                 int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, hover ? 0xFFFFD878 : 0xFF7A5B2C);
        graphics.fill(x, y, x + w, y + h, hover ? 0xDC4A2C0E : 0xCC221609);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + 4, hover ? 0xFFFFFFFF : 0xFFDDC698);
    }

    private void drawSmallGoldChip(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                   boolean selected, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = selected ? 0xEA68400F : (hover ? 0xDC38240C : 0xCC1B1208);
        int border = selected ? 0xFFFFEC8E : (hover ? 0xFFDCA842 : 0xFF6B5028);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + 4, selected ? 0xFFFFFFFF : 0xFFE2D0A4);
    }

    private void drawGoldButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                int mouseX, int mouseY, boolean primary) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = primary ? (hover ? 0xEB6E440E : 0xDE4B2D08) : (hover ? 0xDC38240C : 0xCC1E1409);
        int border = primary ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFDCA842 : 0xFF6B5028);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + 6, primary ? 0xFFFFF8DF : 0xFFE0CCA4);
    }

    private void updateLevelFromMouse(double mouseX) {
        float frac = (float) Mth.clamp((mouseX - sliderLeft()) / SLIDER_W, 0.0, 1.0);
        int lvl = GoldenScepterItem.MIN_LEVEL + Math.round(frac * (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL));
        if (isEnchantTab()) {
            enchantLevel = lvl;
        } else {
            effectLevel = lvl;
        }
        syncSliderToEditing();
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) return false;

        // 顶部【药水 / 附魔】页签切换
        int ty = tabY();
        if (mouseX >= potionTabX() && mouseX < potionTabX() + TAB_W && mouseY >= ty && mouseY < ty + TAB_H) {
            switchTab(MagicSubMode.POTION);
            return true;
        }
        if (mouseX >= enchantTabX() && mouseX < enchantTabX() + TAB_W && mouseY >= ty && mouseY < ty + TAB_H) {
            switchTab(MagicSubMode.ENCHANT);
            return true;
        }

        int left = panelLeft();
        int top = panelTop();
        int btnY = top + PANEL_H - 28;
        if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
            confirmAndClose();
            return true;
        }
        if (mouseX >= left + PANEL_W - 178 && mouseX < left + PANEL_W - 98 && mouseY >= btnY && mouseY < btnY + 20) {
            backToWheel();
            return true;
        }

        // 右侧「清空」按钮
        int rx = rightColX();
        if (mouseX >= rx + RIGHT_W - 36 && mouseX < rx + RIGHT_W && mouseY >= searchTop() + 1 && mouseY < searchTop() + 16) {
            if (isEnchantTab()) {
                if (!selectedEnchants.isEmpty()) {
                    selectedEnchants.clear();
                    editingEnchantId = "";
                    rightScroll = 0;
                    playClick();
                }
            } else {
                if (!selectedEffects.isEmpty()) {
                    selectedEffects.clear();
                    editingEffectId = "";
                    rightScroll = 0;
                    playClick();
                }
            }
            return true;
        }

        // 等级滑条
        int sLeft = sliderLeft();
        int sTop = sliderTop();
        if (mouseX >= sLeft - 4 && mouseX <= sLeft + SLIDER_W + 4 && mouseY >= sTop - 4 && mouseY <= sTop + SLIDER_H + 4) {
            draggingSlider = true;
            updateLevelFromMouse(mouseX);
            playClick();
            return true;
        }

        // 等级预设
        int px = sLeft;
        int py = presetRowTop();
        for (int preset : LEVEL_PRESETS) {
            if (mouseX >= px && mouseX < px + 38 && mouseY >= py && mouseY < py + 15) {
                if (isEnchantTab()) {
                    enchantLevel = preset;
                } else {
                    effectLevel = preset;
                }
                syncSliderToEditing();
                playClick();
                return true;
            }
            px += 42;
        }

        // 时长预设（仅药水页签）
        if (!isEnchantTab()) {
            int dx = sLeft;
            int dy = durationRowTop();
            for (int dur : DURATION_PRESETS) {
                if (mouseX >= dx && mouseX < dx + 48 && mouseY >= dy && mouseY < dy + 15) {
                    durationSeconds = dur;
                    syncSliderToEditing();
                    playClick();
                    return true;
                }
                dx += 52;
            }
        }

        int ly = listTop();
        int lh = listHeight();
        int lx = leftColX();
        if (mouseX >= lx && mouseX < lx + LEFT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = leftScroll + (int) ((mouseY - ly) / ROW_H);
            if (isEnchantTab()) {
                if (idx >= 0 && idx < filteredEnchants.size()) {
                    onClickLeftEnchant(filteredEnchants.get(idx).id);
                    return true;
                }
            } else {
                if (idx >= 0 && idx < filteredPotions.size()) {
                    onClickLeftPotion(filteredPotions.get(idx).id);
                    return true;
                }
            }
        }

        int rightContentW = RIGHT_W - 8;
        if (mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ly && mouseY < ly + lh) {
            int idx = rightScroll + (int) ((mouseY - ly) / ROW_H);
            if (isEnchantTab()) {
                if (idx >= 0 && idx < selectedEnchants.size()) {
                    EnchantEntry ench = selectedEnchants.get(idx);
                    if (mouseX >= rx + rightContentW - 16) {
                        selectedEnchants.remove(idx);
                        if (ench.enchantId().equals(editingEnchantId)) {
                            if (!selectedEnchants.isEmpty()) {
                                EnchantEntry next = selectedEnchants.get(Math.min(idx, selectedEnchants.size() - 1));
                                editingEnchantId = next.enchantId();
                                enchantLevel = next.level();
                            } else {
                                editingEnchantId = "";
                            }
                        }
                        clampRightScroll();
                    } else {
                        editingEnchantId = ench.enchantId();
                        enchantLevel = ench.level();
                    }
                    playClick();
                    return true;
                }
            } else {
                if (idx >= 0 && idx < selectedEffects.size()) {
                    EffectEntry eff = selectedEffects.get(idx);
                    if (mouseX >= rx + rightContentW - 16) {
                        selectedEffects.remove(idx);
                        if (eff.effectId().equals(editingEffectId)) {
                            if (!selectedEffects.isEmpty()) {
                                EffectEntry next = selectedEffects.get(Math.min(idx, selectedEffects.size() - 1));
                                editingEffectId = next.effectId();
                                effectLevel = next.level();
                                durationSeconds = next.durationSeconds();
                            } else {
                                editingEffectId = "";
                            }
                        }
                        clampRightScroll();
                    } else {
                        editingEffectId = eff.effectId();
                        effectLevel = eff.level();
                        durationSeconds = eff.durationSeconds();
                    }
                    playClick();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingSlider && button == 0) {
            updateLevelFromMouse(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingSlider && button == 0) {
            draggingSlider = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int ly = listTop();
        if (mouseY >= ly && mouseY <= ly + listHeight()) {
            int delta = scrollY > 0 ? -2 : 2;
            if (mouseX >= rightColX()) {
                int count = isEnchantTab() ? selectedEnchants.size() : selectedEffects.size();
                int maxR = Math.max(0, count - visibleRows());
                rightScroll = Mth.clamp(rightScroll + delta, 0, maxR);
            } else {
                int count = isEnchantTab() ? filteredEnchants.size() : filteredPotions.size();
                int maxL = Math.max(0, count - visibleRows());
                leftScroll = Mth.clamp(leftScroll + delta, 0, maxL);
            }
            return true;
        }
        int step = hasControlDown() ? 50 : (hasShiftDown() ? 10 : 1);
        if (isEnchantTab()) {
            enchantLevel = GoldenScepterItem.clampLevel(enchantLevel + (scrollY > 0 ? step : -step));
        } else {
            effectLevel = GoldenScepterItem.clampLevel(effectLevel + (scrollY > 0 ? step : -step));
        }
        syncSliderToEditing();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            confirmAndClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            backToWheel();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
