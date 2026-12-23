package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.SummonEntry;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 生命权能」生物多选与 NBT 配置界面：
 * <ul>
 *   <li>左侧列出整合包全部可召唤生物（支持拼音/ID 搜索），点击添加到已选并聚焦编辑 NBT；</li>
 *   <li>右侧列出已选条目（支持同一生物配置不同 NBT），点击条目切换编辑，点击 × 移除；</li>
 *   <li>底部 NBT 配置区支持：一键打开「NBT 预设 / 变体选择器」（含丰产蜜蜂全蜂种、全模组刷怪蛋变体、原版变体与附近生物采样）、
 *       副手刷怪蛋/蜜蜂笼一键导入、通用布尔标签快捷开关、以及自由输入 SNBT 并实时语法校验。</li>
 * </ul>
 */
public final class ScepterEntityPickerScreen extends Screen {
    private static final int PANEL_W = 508;
    private static final int PANEL_H = 306;
    private static final int LEFT_W = 276;
    private static final int RIGHT_W = 200;
    private static final int COL_GAP = 10;
    private static final int ROW_H = 21;

    private record Entry(String id, String displayName, PinyinSearch.Target searchTarget) {}

    private final InteractionHand hand;
    private final GoldenScepterItem.CreationSettings initialSettings;
    private final List<Entry> allEntries = new ArrayList<>();
    private final List<Entry> filtered = new ArrayList<>();
    private final List<SummonEntry> selectedEntries = new ArrayList<>();

    private EditBox searchBox;
    private EditBox nbtBox;
    private EditBox presetSearchBox;

    private int leftScroll = 0;
    private int rightScroll = 0;
    private int editingIndex = -1;
    private boolean syncingNbtBox = false;

    private boolean presetOverlayOpen = false;
    private final List<EntityNbtCatalog.NbtPreset> activePresets = new ArrayList<>();
    private final List<EntityNbtCatalog.NbtPreset> filteredPresets = new ArrayList<>();
    private int presetScroll = 0;

    public ScepterEntityPickerScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.life_picker_title"));
        this.hand = hand;
        this.initialSettings = GoldenScepterItem.readCreationSettings(stack);
        this.selectedEntries.addAll(initialSettings.summonEntries());
        if (!selectedEntries.isEmpty()) {
            this.editingIndex = selectedEntries.size() - 1;
        }
        loadAllEntities();
    }

    private void loadAllEntities() {
        allEntries.clear();
        for (ResourceLocation key : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
            if (type == EntityType.PLAYER || !type.canSummon()) continue;
            String idStr = key.toString();
            String name = type.getDescription().getString();
            allEntries.add(new Entry(idStr, name, PinyinSearch.compile(name, idStr)));
        }
        allEntries.sort(Comparator.comparing(Entry::id));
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

    private int listTop() {
        return panelTop() + 48;
    }

    private int listHeight() {
        return 148;
    }

    private int visibleRows() {
        return Math.max(1, listHeight() / ROW_H);
    }

    private int nbtSectionTop() {
        return listTop() + listHeight() + 8;
    }

    private int nbtBoxTop() {
        return nbtSectionTop() + 16;
    }

    private int quickFlagRowTop() {
        return nbtBoxTop() + 22;
    }

    private int overlayListTop() {
        return panelTop() + 50;
    }

    private int overlayListHeight() {
        return PANEL_H - 92;
    }

    private int overlayVisibleRows() {
        return Math.max(1, overlayListHeight() / ROW_H);
    }

    @Override
    protected void init() {
        this.searchBox = new EditBox(this.font, leftColX(), panelTop() + 24, LEFT_W, 18,
                Component.translatable("gui.ae2_lunyi.scepter.search_entity"));
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.search_entity_hint"));
        this.searchBox.setMaxLength(128);
        this.searchBox.setValue("");
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);

        this.nbtBox = new EditBox(this.font, leftColX(), nbtBoxTop(), PANEL_W - 22, 18,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_input"));
        this.nbtBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.nbt_input_hint"));
        this.nbtBox.setMaxLength(GoldenScepterItem.MAX_ENTITY_NBT_LENGTH);
        this.nbtBox.setResponder(this::onNbtTextChanged);
        this.addRenderableWidget(this.nbtBox);

        this.presetSearchBox = new EditBox(this.font, leftColX(), panelTop() + 26, PANEL_W - 92, 18,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search"));
        this.presetSearchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_search_hint"));
        this.presetSearchBox.setMaxLength(128);
        this.presetSearchBox.setResponder(this::rebuildPresetFilter);
        this.presetSearchBox.visible = false;
        this.addRenderableWidget(this.presetSearchBox);

        this.addRenderableWidget(new ScepterListScrollbar(leftColX() + LEFT_W, listTop(), listHeight(), visibleRows(),
                () -> presetOverlayOpen ? 0 : filtered.size(), () -> leftScroll, value -> leftScroll = value));
        this.addRenderableWidget(new ScepterListScrollbar(rightColX() + RIGHT_W, listTop(), listHeight(), visibleRows(),
                () -> presetOverlayOpen ? 0 : selectedEntries.size(), () -> rightScroll, value -> rightScroll = value));
        this.addRenderableWidget(new ScepterListScrollbar(leftColX() + PANEL_W - 22, overlayListTop(), overlayListHeight(),
                overlayVisibleRows(), () -> presetOverlayOpen ? filteredPresets.size() : 0,
                () -> presetScroll, value -> presetScroll = value));

        syncNbtBoxFromEditing();
        updateWidgetVisibility();
        this.setInitialFocus(this.searchBox);
        rebuildFilter("");
    }

    private void updateWidgetVisibility() {
        if (searchBox != null) searchBox.visible = !presetOverlayOpen;
        if (nbtBox != null) nbtBox.visible = !presetOverlayOpen;
        if (presetSearchBox != null) presetSearchBox.visible = presetOverlayOpen;
    }

    private SummonEntry currentEditing() {
        if (editingIndex < 0 || editingIndex >= selectedEntries.size()) return null;
        return selectedEntries.get(editingIndex);
    }

    private void syncNbtBoxFromEditing() {
        if (nbtBox == null) return;
        syncingNbtBox = true;
        try {
            SummonEntry cur = currentEditing();
            if (cur == null) {
                nbtBox.setValue("");
                nbtBox.setEditable(false);
            } else {
                nbtBox.setEditable(true);
                nbtBox.setValue(cur.nbtSnbt());
            }
        } finally {
            syncingNbtBox = false;
        }
    }

    private void onNbtTextChanged(String value) {
        if (syncingNbtBox) return;
        SummonEntry cur = currentEditing();
        if (cur == null) return;
        selectedEntries.set(editingIndex, cur.withNbt(value));
    }

    private void rebuildFilter(String query) {
        filtered.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        if (terms.length == 0) {
            filtered.addAll(allEntries);
        } else {
            for (Entry e : allEntries) {
                if (PinyinSearch.matchesAll(e.searchTarget, terms)) {
                    filtered.add(e);
                }
            }
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows());
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);
    }

    private void rebuildPresetFilter(String query) {
        filteredPresets.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        if (terms.length == 0) {
            filteredPresets.addAll(activePresets);
        } else {
            for (EntityNbtCatalog.NbtPreset p : activePresets) {
                if (PinyinSearch.matchesAll(p.searchTarget(), terms)) {
                    filteredPresets.add(p);
                }
            }
        }
        int maxScroll = Math.max(0, filteredPresets.size() - overlayVisibleRows());
        presetScroll = Mth.clamp(presetScroll, 0, maxScroll);
    }

    private int firstSelectedIndexByEntity(String entityId) {
        for (int i = 0; i < selectedEntries.size(); i++) {
            if (selectedEntries.get(i).entityId().equals(entityId)) return i;
        }
        return -1;
    }

    private void onClickLeftEntity(String id) {
        int existingIdx = firstSelectedIndexByEntity(id);
        if (existingIdx >= 0) {
            if (editingIndex == existingIdx) {
                selectedEntries.remove(existingIdx);
                editingIndex = selectedEntries.isEmpty() ? -1 : Math.min(existingIdx, selectedEntries.size() - 1);
            } else {
                editingIndex = existingIdx;
            }
        } else if (selectedEntries.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEntries.add(new SummonEntry(id, ""));
            editingIndex = selectedEntries.size() - 1;
        }
        clampRightScroll();
        syncNbtBoxFromEditing();
        playClick();
    }

    private void duplicateEditingEntity() {
        SummonEntry cur = currentEditing();
        if (cur == null || selectedEntries.size() >= GoldenScepterItem.MAX_MULTI_SELECT) return;
        selectedEntries.add(new SummonEntry(cur.entityId(), ""));
        editingIndex = selectedEntries.size() - 1;
        clampRightScroll();
        syncNbtBoxFromEditing();
        playClick();
    }

    private void importFromOtherHand() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        SummonEntry imported = EntityNbtCatalog.extractFromOtherHand(mc.player, hand);
        if (imported == null) return;
        if (selectedEntries.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedEntries.add(imported);
            editingIndex = selectedEntries.size() - 1;
            clampRightScroll();
            syncNbtBoxFromEditing();
            playClick();
        }
    }

    private void openPresetOverlay() {
        SummonEntry cur = currentEditing();
        if (cur == null) return;
        activePresets.clear();
        activePresets.addAll(EntityNbtCatalog.getPresetsFor(cur.entityId(), hand));
        presetOverlayOpen = true;
        presetScroll = 0;
        updateWidgetVisibility();
        if (presetSearchBox != null) {
            presetSearchBox.setValue("");
            this.setFocused(presetSearchBox);
        }
        rebuildPresetFilter("");
        playClick();
    }

    private void closePresetOverlay() {
        presetOverlayOpen = false;
        updateWidgetVisibility();
        if (searchBox != null) {
            this.setFocused(searchBox);
        }
        playClick();
    }

    private void applySelectedPreset(EntityNbtCatalog.NbtPreset preset) {
        SummonEntry cur = currentEditing();
        if (cur != null) {
            String nextNbt = EntityNbtCatalog.applyPreset(cur.nbtSnbt(), preset);
            selectedEntries.set(editingIndex, cur.withNbt(nextNbt));
            syncNbtBoxFromEditing();
        }
        closePresetOverlay();
    }

    private void clampRightScroll() {
        int maxScroll = Math.max(0, selectedEntries.size() - visibleRows());
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
        }
    }

    private void confirmAndClose() {
        // 校验是否有语法错误的 NBT
        for (int i = 0; i < selectedEntries.size(); i++) {
            SummonEntry e = selectedEntries.get(i);
            if (!SummonEntry.isValidNbtOrEmpty(e.nbtSnbt())) {
                editingIndex = i;
                syncNbtBoxFromEditing();
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.life_invalid_nbt",
                                    ScepterCreationRadialScreen.resolveEntityDisplayName(e.entityId()))
                                    .withStyle(ChatFormatting.RED),
                            true);
                }
                playClick();
                return;
            }
        }

        Map<String, SummonEntry> finalMap = new LinkedHashMap<>();
        for (SummonEntry entry : selectedEntries) {
            finalMap.putIfAbsent(entry.uniqueKey(), entry);
        }
        if (finalMap.isEmpty() && searchBox != null) {
            String typed = searchBox.getValue().trim();
            ResourceLocation parsed = ResourceLocation.tryParse(typed);
            if (parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed)) {
                EntityType<?> t = BuiltInRegistries.ENTITY_TYPE.get(parsed);
                if (t != EntityType.PLAYER && t.canSummon()) {
                    SummonEntry se = new SummonEntry(parsed.toString(), "");
                    finalMap.put(se.uniqueKey(), se);
                }
            } else if (!typed.isEmpty() && !filtered.isEmpty()) {
                SummonEntry se = new SummonEntry(filtered.get(0).id, "");
                finalMap.put(se.uniqueKey(), se);
            }
        }

        List<SummonEntry> list = List.copyOf(finalMap.values());
        GoldenScepterItem.CreationSettings next = initialSettings.withSummonEntries(list);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeCreationSettings(stack, next);
            }
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.7F, 1.3F);
            if (list.size() == 1) {
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_ready",
                                EntityNbtCatalog.resolveEntryDisplayName(list.get(0)))
                                .withStyle(ChatFormatting.GOLD),
                        true);
            } else if (!list.isEmpty()) {
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_ready_multi", list.size())
                                .withStyle(ChatFormatting.GOLD),
                        true);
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
        // 禁用 1.21 原版全屏高斯模糊
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = panelLeft();
        int top = panelTop();

        graphics.fill(0, 0, this.width, this.height, 0x66120B03);
        graphics.fill(left - 2, top - 2, left + PANEL_W + 2, top + PANEL_H + 2, 0xFFFFCA58);
        graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xF0181006);

        if (presetOverlayOpen) {
            renderPresetOverlay(graphics, mouseX, mouseY);
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }

        graphics.drawCenteredString(this.font, this.title, left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        // 左侧：全部生物列表
        int lx = leftColX();
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();
        String leftCount = filtered.size() + " / " + allEntries.size();
        graphics.drawString(this.font, leftCount, left + PANEL_W - 12 - this.font.width(leftCount), top + 10, 0xFFB89E70, false);

        graphics.fill(lx - 1, ly - 1, lx + LEFT_W + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(lx, ly, lx + LEFT_W, ly + lh, 0xDD110B04);

        SummonEntry editing = currentEditing();
        int leftContentW = LEFT_W - 8;
        for (int i = 0; i < rows; i++) {
            int idx = leftScroll + i;
            if (idx >= filtered.size()) break;
            Entry entry = filtered.get(idx);
            int ry = ly + i * ROW_H;
            boolean isSelected = firstSelectedIndexByEntity(entry.id) >= 0;
            boolean isEditing = editing != null && editing.entityId().equals(entry.id);
            boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;

            int rowBg = isEditing ? 0xE86C420E : (isSelected ? 0xD8482B0A : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05)));
            graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
            if (isSelected) {
                graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, isEditing ? 0xFFFFF0A0 : 0xFFFFD068);
                graphics.drawString(this.font, "✓", lx + leftContentW - 12, ry + 6, 0xFFFFEA8A, false);
            }
            graphics.drawString(this.font, trimToWidth(entry.displayName, leftContentW - 22), lx + 7, ry + 2,
                    isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
            graphics.drawString(this.font, trimToWidth(entry.id, leftContentW - 22), lx + 7, ry + 11,
                    isSelected ? 0xFFFFD66B : 0xFF9C845E, false);
        }

        // 右侧：已选生物与 NBT 栏位
        int rx = rightColX();
        Component rightTitle = Component.translatable("gui.ae2_lunyi.scepter.selected_panel_title", selectedEntries.size());
        graphics.drawString(this.font, rightTitle, rx, top + 29, 0xFFFFE28A, false);

        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport) {
            drawSmallButton(graphics, rx + RIGHT_W - 92, top + 25, 52, 15,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt.import_offhand"), mouseX, mouseY);
        }
        drawSmallButton(graphics, rx + RIGHT_W - 36, top + 25, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + RIGHT_W + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + RIGHT_W, ly + lh, 0xDD150E05);

        int rightContentW = RIGHT_W - 8;
        if (selectedEntries.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.selected_empty_hint"),
                    rx + RIGHT_W / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = rightScroll + i;
                if (idx >= selectedEntries.size()) break;
                SummonEntry entry = selectedEntries.get(idx);
                int ry = ly + i * ROW_H;
                boolean isEditing = (idx == editingIndex);
                boolean isHover = mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ry && mouseY < ry + ROW_H;
                boolean hoverClose = isHover && mouseX >= rx + rightContentW - 14;
                int rowBg = isEditing ? 0xEB6A400E : (isHover ? 0xDC482B0C : (i % 2 == 0 ? 0xB8322009 : 0xB8281907));
                graphics.fill(rx + 1, ry + 1, rx + rightContentW, ry + ROW_H - 1, rowBg);
                if (isEditing) {
                    graphics.fill(rx + 1, ry + 1, rx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                String name = EntityNbtCatalog.resolveEntryDisplayName(entry);
                boolean validNbt = SummonEntry.isValidNbtOrEmpty(entry.nbtSnbt());
                String subLine = entry.hasNbt()
                        ? (validNbt ? "NBT: " + entry.nbtSnbt() : "✗ NBT 语法错误")
                        : entry.entityId();
                int subColor = entry.hasNbt() ? (validNbt ? 0xFF8CFFD6 : 0xFFFF7A7A) : 0xFFD9B568;
                graphics.drawString(this.font, trimToWidth(name, rightContentW - 18), rx + 6, ry + 2, 0xFFFFF8DF, false);
                graphics.drawString(this.font, trimToWidth(subLine, rightContentW - 18), rx + 6, ry + 11, subColor, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6,
                        hoverClose ? 0xFFFF6E6E : 0xFFCFA866, false);
            }
        }

        // 底部 NBT 配置区
        int secY = nbtSectionTop();
        if (editing == null) {
            graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.nbt_none_selected"),
                    lx, secY + 3, 0xFF9C845E, false);
        } else {
            String curName = EntityNbtCatalog.resolveEntryDisplayName(editing);
            boolean valid = SummonEntry.isValidNbtOrEmpty(editing.nbtSnbt());
            Component statusComp = !editing.hasNbt()
                    ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_default")
                    : (valid ? Component.translatable("gui.ae2_lunyi.scepter.nbt_status_valid")
                             : Component.translatable("gui.ae2_lunyi.scepter.nbt_status_invalid"));
            int statusColor = !editing.hasNbt() ? 0xFFA89470 : (valid ? 0xFF7BFF9A : 0xFFFF6B6B);
            String titleStr = "NBT · " + trimToWidth(curName, 140) + "  ";
            graphics.drawString(this.font, titleStr, lx, secY + 3, 0xFFFFE28A, false);
            graphics.drawString(this.font, statusComp, lx + this.font.width(titleStr), secY + 3, statusColor, false);

            int rightEdge = left + PANEL_W - 11;
            drawSmallButton(graphics, rightEdge - 46, secY, 46, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_clear"), mouseX, mouseY);
            drawSmallButton(graphics, rightEdge - 108, secY, 58, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_add_variant"), mouseX, mouseY);
            drawSmallGoldChip(graphics, rightEdge - 196, secY, 84, 14,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_choose_preset"),
                    true, mouseX, mouseY);
        }

        // 通用 NBT 快捷布尔标签
        int fx = lx;
        int fy = quickFlagRowTop();
        String curNbt = editing != null ? editing.nbtSnbt() : "";
        for (EntityNbtCatalog.QuickFlag flag : EntityNbtCatalog.QUICK_FLAGS) {
            Component label = Component.translatable(flag.translationKey());
            int chipW = Math.max(46, this.font.width(label) + 12);
            boolean active = editing != null && EntityNbtCatalog.hasBooleanFlag(curNbt, flag.nbtKey());
            drawSmallGoldChip(graphics, fx, fy, chipW, 15, label, active, mouseX, mouseY);
            fx += chipW + 5;
        }

        // 底部提示与确认/返回按钮
        int btnY = top + PANEL_H - 27;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.multi_entity_nbt_hint"),
                lx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + PANEL_W - 178, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.back"), mouseX, mouseY, false);
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"), mouseX, mouseY, true);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderPresetOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = panelLeft();
        int top = panelTop();
        int lx = leftColX();
        int listW = PANEL_W - 22;

        SummonEntry editing = currentEditing();
        String entityName = editing != null
                ? ScepterCreationRadialScreen.resolveEntityDisplayName(editing.entityId()) : "";
        Component overlayTitle = Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_title", entityName);
        graphics.drawCenteredString(this.font, overlayTitle, left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        String count = filteredPresets.size() + " / " + activePresets.size();
        graphics.drawString(this.font, count, left + PANEL_W - 12 - this.font.width(count), top + 10, 0xFFB89E70, false);

        drawSmallButton(graphics, left + PANEL_W - 77, top + 27, 66, 16,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY);

        int ly = overlayListTop();
        int lh = overlayListHeight();
        int rows = overlayVisibleRows();
        graphics.fill(lx - 1, ly - 1, lx + listW + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(lx, ly, lx + listW, ly + lh, 0xDD110B04);

        int contentW = listW - 8;
        if (filteredPresets.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_empty"),
                    lx + contentW / 2, ly + lh / 2 - 4, 0xFF9C845E);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = presetScroll + i;
                if (idx >= filteredPresets.size()) break;
                EntityNbtCatalog.NbtPreset preset = filteredPresets.get(idx);
                int ry = ly + i * ROW_H;
                boolean isCurrent = editing != null && editing.nbtSnbt().equals(preset.nbtSnbt());
                boolean isHover = mouseX >= lx && mouseX < lx + contentW && mouseY >= ry && mouseY < ry + ROW_H;

                int rowBg = isCurrent ? 0xE86C420E : (isHover ? 0xD8482B0A : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
                graphics.fill(lx + 1, ry + 1, lx + contentW, ry + ROW_H - 1, rowBg);
                if (isCurrent) {
                    graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, 0xFFFFEC8E);
                }

                String catTag = "[" + preset.category() + "]";
                int catW = this.font.width(catTag);
                int catX = lx + contentW - catW - 6;
                graphics.drawString(this.font, catTag, catX, ry + 6, 0xFFFFD66B, false);

                graphics.drawString(this.font, trimToWidth(preset.label(), contentW - catW - 18),
                        lx + 7, ry + 2, 0xFFFFF8DF, false);
                graphics.drawString(this.font, trimToWidth(preset.nbtSnbt(), contentW - catW - 18),
                        lx + 7, ry + 11, 0xFF8CFFD6, false);
            }
        }

        int btnY = top + PANEL_H - 27;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_hint"),
                lx, btnY + 6, 0xFFC0A678, false);
        drawGoldButton(graphics, left + PANEL_W - 92, btnY, 80, 20,
                Component.translatable("gui.ae2_lunyi.scepter.nbt_preset_back"), mouseX, mouseY, false);
    }

    private String trimToWidth(String text, int maxW) {
        if (this.font.width(text) <= maxW) return text;
        return this.font.plainSubstrByWidth(text, Math.max(8, maxW - 8)) + "…";
    }

    private void drawSmallButton(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                 int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, hover ? 0xFFFFD878 : 0xFF7A5B2C);
        graphics.fill(x, y, x + w, y + h, hover ? 0xDC4A2C0E : 0xCC221609);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, hover ? 0xFFFFFFFF : 0xFFDDC698);
    }

    private void drawSmallGoldChip(GuiGraphics graphics, int x, int y, int w, int h, Component label,
                                   boolean selected, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        int bg = selected ? 0xEA68400F : (hover ? 0xDC38240C : 0xCC1B1208);
        int border = selected ? 0xFFFFEC8E : (hover ? 0xFFDCA842 : 0xFF6B5028);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2, selected ? 0xFFFFFFFF : 0xFFE2D0A4);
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) return false;

        int left = panelLeft();
        int top = panelTop();
        int lx = leftColX();

        if (presetOverlayOpen) {
            // 返回按钮（右上 + 右下）
            if (mouseX >= left + PANEL_W - 77 && mouseX < left + PANEL_W - 11 && mouseY >= top + 27 && mouseY < top + 43) {
                closePresetOverlay();
                return true;
            }
            int btnY = top + PANEL_H - 27;
            if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
                closePresetOverlay();
                return true;
            }
            int ly = overlayListTop();
            int lh = overlayListHeight();
            int contentW = PANEL_W - 30;
            if (mouseX >= lx && mouseX < lx + contentW && mouseY >= ly && mouseY < ly + lh) {
                int idx = presetScroll + (int) ((mouseY - ly) / ROW_H);
                if (idx >= 0 && idx < filteredPresets.size()) {
                    applySelectedPreset(filteredPresets.get(idx));
                    return true;
                }
            }
            return false;
        }

        int btnY = top + PANEL_H - 27;
        if (mouseX >= left + PANEL_W - 92 && mouseX < left + PANEL_W - 12 && mouseY >= btnY && mouseY < btnY + 20) {
            confirmAndClose();
            return true;
        }
        if (mouseX >= left + PANEL_W - 178 && mouseX < left + PANEL_W - 98 && mouseY >= btnY && mouseY < btnY + 20) {
            backToWheel();
            return true;
        }

        // 右侧「导入副手」与「清空」按钮
        int rx = rightColX();
        Minecraft mc = Minecraft.getInstance();
        boolean hasOffhandImport = mc.player != null && EntityNbtCatalog.extractFromOtherHand(mc.player, hand) != null;
        if (hasOffhandImport && mouseX >= rx + RIGHT_W - 92 && mouseX < rx + RIGHT_W - 40
                && mouseY >= top + 25 && mouseY < top + 40) {
            importFromOtherHand();
            return true;
        }
        if (mouseX >= rx + RIGHT_W - 36 && mouseX < rx + RIGHT_W && mouseY >= top + 25 && mouseY < top + 40) {
            if (!selectedEntries.isEmpty()) {
                selectedEntries.clear();
                editingIndex = -1;
                rightScroll = 0;
                syncNbtBoxFromEditing();
                playClick();
            }
            return true;
        }

        // NBT 配置区按钮（选择 NBT 预设 / +再加一只 / 清空 NBT）
        SummonEntry editing = currentEditing();
        int secY = nbtSectionTop();
        int rightEdge = left + PANEL_W - 11;
        if (editing != null && mouseY >= secY && mouseY < secY + 14) {
            if (mouseX >= rightEdge - 46 && mouseX < rightEdge) {
                selectedEntries.set(editingIndex, editing.withNbt(""));
                syncNbtBoxFromEditing();
                playClick();
                return true;
            }
            if (mouseX >= rightEdge - 108 && mouseX < rightEdge - 50) {
                duplicateEditingEntity();
                return true;
            }
            if (mouseX >= rightEdge - 196 && mouseX < rightEdge - 112) {
                openPresetOverlay();
                return true;
            }
        }

        // 通用 NBT 快捷开关
        int fx = lx;
        int fy = quickFlagRowTop();
        if (editing != null && mouseY >= fy && mouseY < fy + 15) {
            for (EntityNbtCatalog.QuickFlag flag : EntityNbtCatalog.QUICK_FLAGS) {
                Component label = Component.translatable(flag.translationKey());
                int chipW = Math.max(46, this.font.width(label) + 12);
                if (mouseX >= fx && mouseX < fx + chipW) {
                    String nextNbt = EntityNbtCatalog.toggleBooleanFlag(editing.nbtSnbt(), flag.nbtKey());
                    selectedEntries.set(editingIndex, editing.withNbt(nextNbt));
                    syncNbtBoxFromEditing();
                    playClick();
                    return true;
                }
                fx += chipW + 5;
            }
        }

        int ly = listTop();
        int lh = listHeight();
        // 左侧列表：点击添加或聚焦（再次点击当前聚焦项则取消）
        if (mouseX >= lx && mouseX < lx + LEFT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = leftScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < filtered.size()) {
                onClickLeftEntity(filtered.get(idx).id);
                return true;
            }
        }
        // 右侧已选列表：点击 × 移除，点击条目主体聚焦编辑 NBT
        int rightContentW = RIGHT_W - 8;
        if (mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ly && mouseY < ly + lh) {
            int idx = rightScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < selectedEntries.size()) {
                if (mouseX >= rx + rightContentW - 14) {
                    selectedEntries.remove(idx);
                    if (selectedEntries.isEmpty()) {
                        editingIndex = -1;
                    } else if (editingIndex >= selectedEntries.size()) {
                        editingIndex = selectedEntries.size() - 1;
                    } else if (idx < editingIndex) {
                        editingIndex--;
                    }
                    clampRightScroll();
                    syncNbtBoxFromEditing();
                } else {
                    editingIndex = idx;
                    syncNbtBoxFromEditing();
                }
                playClick();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int delta = scrollY > 0 ? -2 : 2;
        if (presetOverlayOpen) {
            int maxP = Math.max(0, filteredPresets.size() - overlayVisibleRows());
            presetScroll = Mth.clamp(presetScroll + delta, 0, maxP);
            return true;
        }
        if (mouseX >= rightColX()) {
            int maxR = Math.max(0, selectedEntries.size() - visibleRows());
            rightScroll = Mth.clamp(rightScroll + delta, 0, maxR);
        } else {
            int maxL = Math.max(0, filtered.size() - visibleRows());
            leftScroll = Mth.clamp(leftScroll + delta, 0, maxL);
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (presetOverlayOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closePresetOverlay();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !filteredPresets.isEmpty()) {
                applySelectedPreset(filteredPresets.get(0));
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            backToWheel();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && (nbtBox == null || !nbtBox.isFocused())) {
            confirmAndClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
