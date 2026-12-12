package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.item.GoldenScepterItem.SpaceSettings;
import com.dianzhong.lunyi.item.SpacePocketStorage.SpaceSnapshotMeta;
import com.dianzhong.lunyi.network.RequestSpaceListPayload;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.network.ScepterSpaceActionPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 空间权能」全金色静止空间仓库界面：
 * 浏览每次收纳进特殊静止空间的裁取选区，点击选中后退出并 Shift+右键方块即可原样放出。
 */
public final class ScepterSpaceVaultScreen extends Screen {
    private static final int PANEL_W = 420;
    private static final int PANEL_H = 264;
    private static final int ROW_H = 28;
    private static final int VISIBLE_ROWS = 6;
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("MM-dd HH:mm:ss");

    private static final int COL_BG = 0xEA171006;
    private static final int COL_CARD_BG = 0xCC120C05;
    private static final int COL_BORDER = 0xFFFFCA54;
    private static final int COL_SUB_BORDER = 0xFF8A682C;
    private static final int COL_BTN_OFF = 0xD8241809;
    private static final int COL_BTN_ON = 0xEA68400F;
    private static final int COL_BTN_HOVER = 0xE64B2F0B;
    private static final int COL_TEXT_TITLE = 0xFFFFEAA6;
    private static final int COL_TEXT_MAIN = 0xFFFFF6DC;
    private static final int COL_TEXT_MUTED = 0xFFC5AE84;
    private static final int COL_TEXT_VIOLET = 0xFFD9A6FF;
    private static final int COL_TEXT_WARN = 0xFFFFB56B;

    private final InteractionHand hand;
    private String selectedId;
    private int scrollOffset = 0;

    public ScepterSpaceVaultScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.space_vault_title"));
        this.hand = hand;
        this.selectedId = GoldenScepterItem.readSpaceSettings(stack).selectedSnapshotId();
    }

    @Override
    protected void init() {
        PacketDistributor.sendToServer(RequestSpaceListPayload.INSTANCE);
    }

    private int panelLeft() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelTop() {
        return (this.height - PANEL_H) / 2;
    }

    private int listLeft() {
        return panelLeft() + 14;
    }

    private int listTop() {
        return panelTop() + 30;
    }

    private int listWidth() {
        return 222;
    }

    private int listHeight() {
        return VISIBLE_ROWS * ROW_H;
    }

    private int rightLeft() {
        return listLeft() + listWidth() + 10;
    }

    private int rightWidth() {
        return PANEL_W - 28 - listWidth() - 10;
    }

    private ItemStack currentStack() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? ItemStack.EMPTY : mc.player.getItemInHand(hand);
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35F, 1.25F);
        }
    }

    private void confirmSelection() {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) return;
        SpaceSettings cur = GoldenScepterItem.readSpaceSettings(stack);
        GoldenScepterItem.writeSpaceSettings(stack, cur.withSelectedSnapshot(selectedId));
        PacketDistributor.sendToServer(ScepterSpaceActionPayload.selectSnapshot(
                hand == InteractionHand.OFF_HAND, selectedId));

        GoldenScepterItem.CreationSettings cs = GoldenScepterItem.readCreationSettings(stack);
        if (cs.activeAuthority() != CreationAuthority.SPACE) {
            GoldenScepterItem.CreationSettings nextCs = cs.withActiveAuthority(CreationAuthority.SPACE);
            GoldenScepterItem.writeCreationSettings(stack, nextCs);
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, nextCs));
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) {
            this.onClose();
            return;
        }

        graphics.fill(0, 0, this.width, this.height, 0x66120B03);

        int px = panelLeft();
        int py = panelTop();
        graphics.fill(px - 2, py - 2, px + PANEL_W + 2, py + PANEL_H + 2, COL_BORDER);
        graphics.fill(px, py, px + PANEL_W, py + PANEL_H, COL_BG);

        List<SpaceSnapshotMeta> list = ScepterSpaceCache.get();
        int maxScroll = Math.max(0, list.size() - VISIBLE_ROWS);
        if (scrollOffset > maxScroll) scrollOffset = maxScroll;

        graphics.drawCenteredString(this.font, this.title, px + PANEL_W / 2, py + 11, COL_TEXT_TITLE);
        String countText = list.size() + " 条";
        graphics.drawString(this.font, countText, px + PANEL_W - 16 - this.font.width(countText), py + 11, COL_TEXT_MUTED, false);

        // 左侧：已收纳空间选区列表
        int lx = listLeft();
        int ly = listTop();
        int lw = listWidth();
        int lh = listHeight();
        graphics.fill(lx - 1, ly - 1, lx + lw + 1, ly + lh + 1, COL_SUB_BORDER);
        graphics.fill(lx, ly, lx + lw, ly + lh, COL_CARD_BG);

        if (!ScepterSpaceCache.isLoaded()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.loading"),
                    lx + lw / 2, ly + lh / 2 - 4, COL_TEXT_MUTED);
        } else if (list.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.vault_empty"),
                    lx + lw / 2, ly + lh / 2 - 4, COL_TEXT_MUTED);
        } else {
            for (int row = 0; row < VISIBLE_ROWS; row++) {
                int idx = scrollOffset + row;
                if (idx >= list.size()) break;
                SpaceSnapshotMeta meta = list.get(idx);
                int ry = ly + row * ROW_H;
                boolean selected = meta.id().equals(selectedId);
                boolean hover = hit(mouseX, mouseY, lx, ry, lw - 6, ROW_H);
                int bg = selected ? COL_BTN_ON : (hover ? COL_BTN_HOVER : (row % 2 == 0 ? 0x801C1308 : 0x55140D05));
                graphics.fill(lx + 1, ry + 1, lx + lw - 6, ry + ROW_H - 1, bg);
                if (selected) {
                    graphics.fill(lx + 1, ry + 1, lx + 3, ry + ROW_H - 1, COL_BORDER);
                }
                String title = trimToWidth(meta.name(), lw - 16);
                String sub = meta.blockCount() + " 方块 · " + meta.entityCount() + " 实体";
                graphics.drawString(this.font, title, lx + 7, ry + 4, selected ? COL_TEXT_MAIN : COL_TEXT_TITLE, false);
                graphics.drawString(this.font, sub, lx + 7, ry + 15, selected ? COL_TEXT_VIOLET : COL_TEXT_MUTED, false);
            }

            if (list.size() > VISIBLE_ROWS) {
                int trackH = lh - 4;
                int barH = Math.max(18, trackH * VISIBLE_ROWS / list.size());
                int barY = ly + 2 + (trackH - barH) * scrollOffset / maxScroll;
                graphics.fill(lx + lw - 4, ly + 2, lx + lw - 1, ly + lh - 2, 0x66403018);
                graphics.fill(lx + lw - 4, barY, lx + lw - 1, barY + barH, COL_BORDER);
            }
        }

        // 右侧：当前选中样本详情 + 当前框选状态
        int rx = rightLeft();
        int rw = rightWidth();
        graphics.fill(rx - 1, ly - 1, rx + rw + 1, ly + lh + 1, COL_SUB_BORDER);
        graphics.fill(rx, ly, rx + rw, ly + lh, COL_CARD_BG);

        SpaceSnapshotMeta chosen = ScepterSpaceCache.findById(selectedId);
        if (chosen != null) {
            graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.space.detail_title"),
                    rx + 8, ly + 8, COL_TEXT_TITLE, false);
            graphics.drawString(this.font, trimToWidth(chosen.name(), rw - 16), rx + 8, ly + 22, COL_TEXT_MAIN, false);
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.detail_size",
                            chosen.sizeX(), chosen.sizeY(), chosen.sizeZ()),
                    rx + 8, ly + 36, COL_TEXT_VIOLET, false);
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.detail_counts",
                            chosen.blockCount(), chosen.entityCount()),
                    rx + 8, ly + 50, COL_TEXT_MUTED, false);
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.detail_time",
                            TIME_FMT.format(new Date(chosen.capturedAtEpochMs()))),
                    rx + 8, ly + 64, COL_TEXT_MUTED, false);
            graphics.drawString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.stasis_badge"),
                    rx + 8, ly + 80, 0xFF9BF0A8, false);

            drawChip(graphics, rx + 8, ly + 98, rw - 16, 18, mouseX, mouseY, false,
                    Component.translatable("gui.ae2_lunyi.scepter.space.delete_btn"));
        } else {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.space.pick_hint"),
                    rx + rw / 2, ly + 48, COL_TEXT_MUTED);
        }

        // 右下：当前框选状态与清除按钮
        graphics.fill(rx + 6, ly + 124, rx + rw - 6, ly + 125, COL_SUB_BORDER);
        SpaceSettings ss = GoldenScepterItem.readSpaceSettings(stack);
        Component boxText = ss.hasFullSelection()
                ? Component.translatable("gui.ae2_lunyi.scepter.space.box_short",
                ss.selectionSpanX(), ss.selectionSpanY(), ss.selectionSpanZ())
                : (ss.pos1() != null || ss.pos2() != null)
                ? Component.translatable("gui.ae2_lunyi.scepter.space.box_single")
                : Component.translatable("gui.ae2_lunyi.scepter.space.box_none");
        graphics.drawString(this.font, boxText, rx + 8, ly + 131, ss.hasFullSelection() ? COL_TEXT_VIOLET : COL_TEXT_MUTED, false);
        drawChip(graphics, rx + 8, ly + 145, rw - 16, 17, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.destr.clear_box"));

        // 底部操作说明与按钮
        String execKey = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
        graphics.drawString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.space.controls_hint", execKey),
                lx, ly + lh + 10, COL_TEXT_WARN, false);

        int btnY = py + PANEL_H - 30;
        int btnW = 104;
        int btnH = 22;
        int backX = px + PANEL_W - btnW * 2 - 22;
        int okX = px + PANEL_W - btnW - 14;
        drawChip(graphics, backX, btnY, btnW, btnH, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.back"));
        drawChip(graphics, okX, btnY, btnW, btnH, mouseX, mouseY, true,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"));
    }

    private String trimToWidth(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        return this.font.plainSubstrByWidth(text, Math.max(8, maxWidth - 6)) + "…";
    }

    private void drawChip(GuiGraphics graphics, int x, int y, int w, int h,
                          int mouseX, int mouseY, boolean active, Component label) {
        boolean hover = hit(mouseX, mouseY, x, y, w, h);
        int border = active ? COL_BORDER : (hover ? 0xFFE5BA5D : COL_SUB_BORDER);
        int bg = active ? COL_BTN_ON : (hover ? COL_BTN_HOVER : COL_BTN_OFF);
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, border);
        graphics.fill(x, y, x + w, y + h, bg);
        graphics.drawCenteredString(this.font, label, x + w / 2, y + (h - 8) / 2,
                active ? COL_TEXT_MAIN : COL_TEXT_MUTED);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int px = panelLeft();
        int py = panelTop();
        int lx = listLeft();
        int ly = listTop();
        int lw = listWidth();
        int rx = rightLeft();
        int rw = rightWidth();

        // 点击列表行选择样本
        List<SpaceSnapshotMeta> list = ScepterSpaceCache.get();
        if (hit(mouseX, mouseY, lx, ly, lw - 6, listHeight())) {
            int row = (int) ((mouseY - ly) / ROW_H);
            int idx = scrollOffset + row;
            if (idx >= 0 && idx < list.size()) {
                String clicked = list.get(idx).id();
                selectedId = clicked.equals(selectedId) ? "" : clicked;
                playClick();
                return true;
            }
        }

        // 删除样本按钮
        if (ScepterSpaceCache.findById(selectedId) != null
                && hit(mouseX, mouseY, rx + 8, ly + 98, rw - 16, 18)) {
            PacketDistributor.sendToServer(ScepterSpaceActionPayload.deleteSnapshot(
                    hand == InteractionHand.OFF_HAND, selectedId));
            selectedId = "";
            playClick();
            return true;
        }

        // 清除选区按钮
        if (hit(mouseX, mouseY, rx + 8, ly + 145, rw - 16, 17)) {
            ItemStack stack = currentStack();
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeSpaceSettings(stack, GoldenScepterItem.readSpaceSettings(stack).clearSelection());
            }
            PacketDistributor.sendToServer(ScepterSpaceActionPayload.clearSelection(hand == InteractionHand.OFF_HAND));
            playClick();
            return true;
        }

        // 返回轮盘 / 确定
        int btnY = py + PANEL_H - 30;
        int btnW = 104;
        int backX = px + PANEL_W - btnW * 2 - 22;
        int okX = px + PANEL_W - btnW - 14;
        if (hit(mouseX, mouseY, backX, btnY, btnW, 22)) {
            playClick();
            Minecraft.getInstance().setScreen(new ScepterCreationRadialScreen(hand, currentStack()));
            return true;
        }
        if (hit(mouseX, mouseY, okX, btnY, btnW, 22)) {
            confirmSelection();
            playClick();
            this.onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int maxScroll = Math.max(0, ScepterSpaceCache.get().size() - VISIBLE_ROWS);
            scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset + (scrollY > 0 ? -1 : 1)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            confirmSelection();
            playClick();
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
