package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.StructureNameLocalizer;
import com.dianzhong.lunyi.network.RequestStructureListPayload;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 创造权能」结构选择界面（单选）：
 * 打开时搜索栏默认清空，实时同步整合包全部已注册结构；右侧栏位展示当前已选结构。
 */
public final class ScepterStructurePickerScreen extends Screen {
    private static final int PANEL_W = 476;
    private static final int PANEL_H = 252;
    private static final int LEFT_W = 274;
    private static final int RIGHT_W = 170;
    private static final int COL_GAP = 10;
    private static final int ROW_H = 21;

    private record Entry(String id, String displayName, PinyinSearch.Target searchTarget) {}

    private final InteractionHand hand;
    private final GoldenScepterItem.CreationSettings initialSettings;
    private final List<Entry> allEntries = new ArrayList<>();
    private final List<Entry> filtered = new ArrayList<>();

    private EditBox searchBox;
    private String selectedId;
    private int scrollOffset = 0;
    private long lastClickMs = 0L;
    private String lastClickedId = "";

    public ScepterStructurePickerScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.creation_picker_title"));
        this.hand = hand;
        this.initialSettings = GoldenScepterItem.readCreationSettings(stack);
        this.selectedId = initialSettings.structureId();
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
                Component.translatable("gui.ae2_lunyi.scepter.search_structure"));
        this.searchBox.setHint(Component.translatable("gui.ae2_lunyi.scepter.search_structure_hint"));
        this.searchBox.setMaxLength(160);
        // 打开时不保留上次搜索内容
        this.searchBox.setValue("");
        this.searchBox.setResponder(this::rebuildFilter);
        this.addRenderableWidget(this.searchBox);
        this.addRenderableWidget(new ScepterListScrollbar(leftColX() + LEFT_W, listTop(), listHeight(), visibleRows(),
                () -> filtered.size(), () -> scrollOffset, value -> scrollOffset = value));
        this.setInitialFocus(this.searchBox);
        reloadEntries();
        rebuildFilter("");

        PacketDistributor.sendToServer(RequestStructureListPayload.INSTANCE);
    }

    public void onStructuresUpdated() {
        reloadEntries();
        rebuildFilter(searchBox != null ? searchBox.getValue() : "");
    }

    private void reloadEntries() {
        allEntries.clear();
        for (String id : ScepterStructureCache.getStructures()) {
            String name = resolveStructureDisplayName(id);
            allEntries.add(new Entry(id, name, PinyinSearch.compile(name, id)));
        }
    }

    static String resolveStructureDisplayName(String idStr) {
        return StructureNameLocalizer.displayName(idStr);
    }

    private void rebuildFilter(String query) {
        filtered.clear();
        String[] terms = PinyinSearch.splitTerms(query);
        if (terms.length == 0) {
            filtered.addAll(allEntries);
        } else {
            for (Entry entry : allEntries) {
                if (PinyinSearch.matchesAll(entry.searchTarget, terms)) {
                    filtered.add(entry);
                }
            }
        }
        int maxScroll = Math.max(0, filtered.size() - visibleRows());
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);
    }

    private void confirmAndClose() {
        String chosen = selectedId == null ? "" : selectedId.trim();
        if (chosen.isEmpty() && searchBox != null) {
            String typed = searchBox.getValue().trim();
            if (!typed.isEmpty()) {
                if (ScepterStructureCache.getStructures().contains(typed)) {
                    chosen = typed;
                } else if (!filtered.isEmpty()) {
                    chosen = filtered.get(0).id;
                } else if (typed.indexOf(':') >= 0 && ResourceLocation.tryParse(typed) != null) {
                    chosen = typed;
                }
            }
        }

        GoldenScepterItem.CreationSettings next = initialSettings.withStructure(chosen);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack stack = mc.player.getItemInHand(hand);
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeCreationSettings(stack, next);
            }
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
            mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.7F, 1.25F);
            if (!chosen.isEmpty()) {
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.creation_ready",
                                StructureNameLocalizer.displayName(chosen))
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

        // 左侧：全整合包结构列表
        int lx = leftColX();
        int ly = listTop();
        int lh = listHeight();
        int rows = visibleRows();
        int totalCount = ScepterStructureCache.getStructures().size();
        String countText = filtered.size() + " / " + totalCount;
        graphics.drawString(this.font, countText, left + PANEL_W - 12 - this.font.width(countText), top + 10, 0xFFB89E70, false);

        graphics.fill(lx - 1, ly - 1, lx + LEFT_W + 1, ly + lh + 1, 0xFF7A5B2C);
        graphics.fill(lx, ly, lx + LEFT_W, ly + lh, 0xDD110B04);

        int leftContentW = LEFT_W - 8;
        if (!ScepterStructureCache.isLoaded() && filtered.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.loading_structures"),
                    lx + LEFT_W / 2, ly + lh / 2 - 4, 0xFFD2BA8E);
        } else {
            for (int i = 0; i < rows; i++) {
                int idx = scrollOffset + i;
                if (idx >= filtered.size()) break;
                Entry entry = filtered.get(idx);
                String id = entry.id;
                int ry = ly + i * ROW_H;
                boolean isSelected = id.equals(selectedId);
                boolean isHover = mouseX >= lx && mouseX < lx + leftContentW && mouseY >= ry && mouseY < ry + ROW_H;

                int rowBg = isSelected ? 0xE65E3A0E : (isHover ? 0xD036220B : (i % 2 == 0 ? 0x80181007 : 0x80120C05));
                graphics.fill(lx + 1, ry + 1, lx + leftContentW, ry + ROW_H - 1, rowBg);
                if (isSelected) {
                    graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, 0xFFFFE288);
                }
                graphics.drawString(this.font, trimToWidth(entry.displayName, leftContentW - 14), lx + 7, ry + 2,
                        isSelected ? 0xFFFFF8DF : 0xFFE8D8B4, false);
                graphics.drawString(this.font, trimToWidth(id, leftContentW - 14), lx + 7, ry + 11,
                        isSelected ? 0xFFFFD66B : 0xFF9C845E, false);
            }
        }

        // 右侧：当前已选结构展示栏（单选）
        int rx = rightColX();
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.selected_structure_title"),
                rx, top + 30, 0xFFFFE28A, false);
        drawSmallButton(graphics, rx + RIGHT_W - 36, top + 26, 36, 15,
                Component.translatable("gui.ae2_lunyi.scepter.clear"), mouseX, mouseY);

        graphics.fill(rx - 1, ly - 1, rx + RIGHT_W + 1, ly + lh + 1, 0xFF9C7638);
        graphics.fill(rx, ly, rx + RIGHT_W, ly + lh, 0xDD150E05);

        if (selectedId == null || selectedId.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.none_selected"),
                    rx + RIGHT_W / 2, ly + lh / 2 - 4, 0xFF8C7856);
        } else {
            int cardY = ly + 8;
            graphics.fill(rx + 6, cardY, rx + RIGHT_W - 6, cardY + 52, 0xDE482B09);
            graphics.fill(rx + 6, cardY, rx + 8, cardY + 52, 0xFFFFE288);
            int colon = selectedId.indexOf(':');
            String ns = colon >= 0 ? selectedId.substring(0, colon) : "minecraft";
            String displayName = resolveStructureDisplayName(selectedId);
            graphics.drawString(this.font, trimToWidth(displayName, RIGHT_W - 22), rx + 12, cardY + 8, 0xFFFFF8DF, false);
            graphics.drawString(this.font, trimToWidth(ns, RIGHT_W - 22), rx + 12, cardY + 21, 0xFFFFD66B, false);
            graphics.drawString(this.font, trimToWidth(selectedId, RIGHT_W - 22), rx + 12, cardY + 34, 0xFFC0A678, false);
        }

        int btnY = top + PANEL_H - 28;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.single_structure_hint"),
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

        int rx = rightColX();
        if (mouseX >= rx + RIGHT_W - 36 && mouseX < rx + RIGHT_W && mouseY >= top + 26 && mouseY < top + 41) {
            if (selectedId != null && !selectedId.isEmpty()) {
                selectedId = "";
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
                }
            }
            return true;
        }

        int lx = leftColX();
        int ly = listTop();
        int lh = listHeight();
        if (mouseX >= lx && mouseX < lx + LEFT_W - 8 && mouseY >= ly && mouseY < ly + lh) {
            int idx = scrollOffset + (int) ((mouseY - ly) / ROW_H);
            if (idx >= 0 && idx < filtered.size()) {
                String id = filtered.get(idx).id;
                selectedId = id;
                long now = System.currentTimeMillis();
                if (id.equals(lastClickedId) && now - lastClickMs < 350L) {
                    confirmAndClose();
                } else {
                    lastClickedId = id;
                    lastClickMs = now;
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.3F, 1.25F);
                    }
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0.0) {
            int maxScroll = Math.max(0, filtered.size() - visibleRows());
            scrollOffset = Mth.clamp(scrollOffset + (scrollY > 0 ? -2 : 2), 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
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
