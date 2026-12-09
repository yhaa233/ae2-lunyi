package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
 * 「世界权柄 · 生命权能」生物多选界面：
 * <ul>
 *   <li>打开时搜索栏始终为空，直接列出整合包内全部可召唤生物；</li>
 *   <li>左侧点击可多选 / 取消勾选生物；右侧专门栏位实时显示已选生物列表（支持点击移除或一键清空）；</li>
 *   <li>点确定后退出界面，右键方块一次性召唤所有已选生物。</li>
 * </ul>
 */
public final class ScepterEntityPickerScreen extends Screen {
    private static final int PANEL_W = 476;
    private static final int PANEL_H = 252;
    private static final int LEFT_W = 264;
    private static final int RIGHT_W = 180;
    private static final int COL_GAP = 10;
    private static final int ROW_H = 22;

    private record Entry(String id, String displayName, String searchKey) {}

    private final InteractionHand hand;
    private final GoldenScepterItem.CreationSettings initialSettings;
    private final List<Entry> allEntries = new ArrayList<>();
    private final List<Entry> filtered = new ArrayList<>();
    private final List<String> selectedIds = new ArrayList<>();

    private EditBox searchBox;
    private int leftScroll = 0;
    private int rightScroll = 0;

    public ScepterEntityPickerScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.life_picker_title"));
        this.hand = hand;
        this.initialSettings = GoldenScepterItem.readCreationSettings(stack);
        this.selectedIds.addAll(initialSettings.summonEntities());
        loadAllEntities();
    }

    private void loadAllEntities() {
        allEntries.clear();
        for (ResourceLocation key : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
            if (type == EntityType.PLAYER || !type.canSummon()) continue;
            String idStr = key.toString();
            String name = type.getDescription().getString();
            allEntries.add(new Entry(idStr, name, (name + " " + idStr).toLowerCase(Locale.ROOT)));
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
        return panelTop() + 50;
    }

    private int listHeight() {
        return PANEL_H - 92;
    }

    private int visibleRows() {
        return Math.max(1, listHeight() / ROW_H);
    }

    @Override
    protected void init() {
        this.searchBox = new EditBox(this.font, leftColX(), panelTop() + 24, LEFT_W, 18,
                Component.translatable("gui.ae2_lunyi.scepter.search_entity"));
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.search_entity_hint"));
        this.searchBox.setMaxLength(128);
        // 打开时不保留上次搜索内容，始终清空方便浏览全部生物
        this.searchBox.setValue("");
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);
        this.setInitialFocus(this.searchBox);
        rebuildFilter("");
    }

    private void rebuildFilter(String query) {
        filtered.clear();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            filtered.addAll(allEntries);
        } else {
            String[] terms = q.split("\\s+");
            for (Entry e : allEntries) {
                boolean match = true;
                for (String term : terms) {
                    if (!e.searchKey.contains(term)) {
                        match = false;
                        break;
                    }
                }
                if (match) filtered.add(e);
            }
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows());
        leftScroll = Mth.clamp(leftScroll, 0, maxScroll);
    }

    private void toggleEntity(String id) {
        if (selectedIds.contains(id)) {
            selectedIds.remove(id);
        } else if (selectedIds.size() < GoldenScepterItem.MAX_MULTI_SELECT) {
            selectedIds.add(id);
        }
        clampRightScroll();
        playClick();
    }

    private void clampRightScroll() {
        int maxScroll = Math.max(0, selectedIds.size() - visibleRows());
        rightScroll = Mth.clamp(rightScroll, 0, maxScroll);
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
        }
    }

    private void confirmAndClose() {
        LinkedHashSet<String> finalList = new LinkedHashSet<>(selectedIds);
        if (finalList.isEmpty() && searchBox != null) {
            String typed = searchBox.getValue().trim();
            ResourceLocation parsed = ResourceLocation.tryParse(typed);
            if (parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed)) {
                EntityType<?> t = BuiltInRegistries.ENTITY_TYPE.get(parsed);
                if (t != EntityType.PLAYER && t.canSummon()) {
                    finalList.add(parsed.toString());
                }
            } else if (!typed.isEmpty() && !filtered.isEmpty()) {
                finalList.add(filtered.get(0).id);
            }
        }

        List<String> list = List.copyOf(finalList);
        GoldenScepterItem.CreationSettings next = initialSettings.withSummonEntities(list);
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
                                ScepterCreationRadialScreen.resolveEntityDisplayName(list.get(0)))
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

        graphics.drawCenteredString(this.font, this.title, left + PANEL_W / 2, top + 8, 0xFFFFE8A6);

        // 左侧：全部生物列表
        int lx = leftColX();
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();
        String leftCount = filtered.size() + " / " + allEntries.size();
        graphics.drawString(this.font, leftCount, lx + LEFT_W - this.font.width(leftCount), top + 10, 0xFFB89E70, false);

        graphics.fill(lx - 1, ly - 1, lx + LEFT_W + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(lx, ly, lx + LEFT_W, ly + lh, 0xDD110B04);

        int leftContentW = LEFT_W - 8;
        for (int i = 0; i < rows; i++) {
            int idx = leftScroll + i;
            if (idx >= filtered.size()) break;
            Entry entry = filtered.get(idx);
            int ry = ly + i * ROW_H;
            boolean isSelected = selectedIds.contains(entry.id);
            boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;

            int rowBg = isSelected ? 0xE65E3A0E : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
            graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
            if (isSelected) {
                graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, 0xFFFFE288);
                graphics.drawString(this.font, "✓", lx + leftContentW - 12, ry + 6, 0xFFFFEA8A, false);
            }
            graphics.drawString(this.font, trimToWidth(entry.displayName, leftContentW - 22), lx + 7, ry + 3,
                    isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
            graphics.drawString(this.font, trimToWidth(entry.id, leftContentW - 22), lx + 7, ry + 12,
                    isSelected ? 0xFFFFD66B : 0xFF9C845E, false);
        }
        drawScrollbar(graphics, lx + LEFT_W - 6, ly, lh, filtered.size(), rows, leftScroll);

        // 右侧：已选生物栏位（支持多选、点击移除、一键清空）
        int rx = rightColX();
        Component rightTitle = Component.translatable("gui.ae2_lunyi.scepter.selected_panel_title", selectedIds.size());
        graphics.drawString(this.font, rightTitle, rx, top + 30, 0xFFFFE28A, false);
        drawSmallButton(graphics, rx + RIGHT_W - 36, top + 26, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + RIGHT_W + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + RIGHT_W, ly + lh, 0xDD150E05);

        int rightContentW = RIGHT_W - 8;
        if (selectedIds.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.selected_empty_hint"),
                    rx + RIGHT_W / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = rightScroll + i;
                if (idx >= selectedIds.size()) break;
                String id = selectedIds.get(idx);
                int ry = ly + i * ROW_H;
                boolean isHover = mouseX >= rx && mouseX < rx + rightContentW && mouseY >= ry && mouseY < ry + ROW_H;
                int rowBg = isHover ? 0xE05E2A16 : (i % 2 == 0 ? 0xB838230A : 0xB82E1C08);
                graphics.fill(rx + 1, ry + 1, rx + rightContentW, ry + ROW_H - 1, rowBg);

                String name = ScepterCreationRadialScreen.resolveEntityDisplayName(id);
                graphics.drawString(this.font, trimToWidth(name, rightContentW - 18), rx + 5, ry + 3, 0xFFFFF8DF, false);
                graphics.drawString(this.font, trimToWidth(id, rightContentW - 18), rx + 5, ry + 12, 0xFFD9B568, false);
                graphics.drawString(this.font, "×", rx + rightContentW - 10, ry + 6, isHover ? 0xFFFF7A7A : 0xFFCFA866, false);
            }
        }
        drawScrollbar(graphics, rx + RIGHT_W - 6, ly, lh, selectedIds.size(), rows, rightScroll);

        // 底部提示与按钮
        int btnY = top + PANEL_H - 28;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.multi_entity_hint"),
                lx, btnY + 6, 0xFFC0A678, false);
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
        if (mouseX >= rx + RIGHT_W - 36 && mouseX < rx + RIGHT_W && mouseY >= top + 26 && mouseY < top + 41) {
            if (!selectedIds.isEmpty()) {
                selectedIds.clear();
                rightScroll = 0;
                playClick();
            }
            return true;
        }

        int ly = listTop();
        int lh = listHeight();
        // 左侧列表：点击勾选或取消勾选
        int lx = leftColX();
        if (mouseX >= lx && mouseX < lx + LEFT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = leftScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < filtered.size()) {
                toggleEntity(filtered.get(idx).id);
                return true;
            }
        }
        // 右侧已选列表：点击移除
        if (mouseX >= rx && mouseX < rx + RIGHT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = rightScroll + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < selectedIds.size()) {
                selectedIds.remove(idx);
                clampRightScroll();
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
        if (mouseX >= rightColX()) {
            int maxR = Math.max(0, selectedIds.size() - visibleRows());
            rightScroll = Mth.clamp(rightScroll + delta, 0, maxR);
        } else {
            int maxL = Math.max(0, filtered.size() - visibleRows());
            leftScroll = Mth.clamp(leftScroll + delta, 0, maxL);
        }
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
