package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.item.GoldenScepterItem.TimeSettings;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.network.ScepterTimeConfigPayload;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.BlockInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.EntityInfo;
import com.dianzhong.lunyi.network.ScepterTimeStatusPayload.RegionInfo;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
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
 * 「世界权柄 · 时间权能」全金色配置界面：
 * 左侧调整最大加速倍率（2~2048×）、加速持续时间（10s~永久）与当前选区管理；
 * 右侧实时展示当前维度正在加速的所有目标、倍率与剩余倒计时。
 */
public final class ScepterTimeConfigScreen extends Screen {
    private static final int PANEL_W = 544;
    private static final int PANEL_H = 264;
    private static final int LEFT_W = 324;
    private static final int COL_GAP = 12;
    private static final int RIGHT_W = PANEL_W - 28 - LEFT_W - COL_GAP;
    private static final int ACTIVE_ROW_H = 24;
    private static final int ACTIVE_VISIBLE_ROWS = 7;

    private static final int[] RATE_PRESETS = {16, 64, 256, 512, 1024, 2048};
    private static final int[] DUR_PRESETS = {10, 30, 60, 300, 1800, GoldenScepterItem.INFINITE_EFFECT_DURATION_SEC};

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
    private static final int COL_TEXT_CYAN = 0xFF7BE8FF;
    private static final int COL_TEXT_WARN = 0xFFFFB56B;

    private record ActiveRow(String title, String detail, int accentColor) {}

    private final InteractionHand hand;
    private int accelRate;
    private int durationSeconds;
    private int activeScroll = 0;
    private boolean draggingSlider = false;

    public ScepterTimeConfigScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.time_config_title"));
        this.hand = hand;
        TimeSettings ts = GoldenScepterItem.readTimeSettings(stack);
        this.accelRate = ts.accelRate();
        this.durationSeconds = ts.durationSeconds();
    }

    private int panelLeft() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelTop() {
        return (this.height - PANEL_H) / 2;
    }

    private int leftColX() {
        return panelLeft() + 14;
    }

    private int rightColX() {
        return leftColX() + LEFT_W + COL_GAP;
    }

    private int sliderTop() {
        return panelTop() + 46;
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

    private void saveAndSend(boolean clearSel, boolean stopAll) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) return;

        TimeSettings cur = GoldenScepterItem.readTimeSettings(stack);
        TimeSettings next = (clearSel ? cur.clearSelection() : cur).withConfig(accelRate, durationSeconds);
        GoldenScepterItem.writeTimeSettings(stack, next);
        PacketDistributor.sendToServer(new ScepterTimeConfigPayload(
                hand == InteractionHand.OFF_HAND, accelRate, durationSeconds, clearSel, stopAll));

        GoldenScepterItem.CreationSettings cs = GoldenScepterItem.readCreationSettings(stack);
        if (cs.activeAuthority() != CreationAuthority.TIME) {
            GoldenScepterItem.CreationSettings nextCs = cs.withActiveAuthority(CreationAuthority.TIME);
            GoldenScepterItem.writeCreationSettings(stack, nextCs);
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, nextCs));
        }
    }

    private void updateRateFromMouse(double mouseX) {
        double ratio = (mouseX - leftColX()) / (double) LEFT_W;
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        int rate = GoldenScepterItem.MIN_TIME_RATE
                + (int) Math.round(ratio * (GoldenScepterItem.MAX_TIME_RATE - GoldenScepterItem.MIN_TIME_RATE));
        this.accelRate = GoldenScepterItem.clampTimeRate(rate);
    }

    private List<ActiveRow> buildActiveRows() {
        List<ActiveRow> rows = new ArrayList<>();
        if (ScepterTimeStatusCache.skyRate() > 0) {
            rows.add(new ActiveRow(
                    "☀ " + Component.translatable("gui.ae2_lunyi.scepter.time.active_sky").getString(),
                    ScepterTimeStatusCache.skyRate() + "× · 剩余 "
                            + ScepterTimeStatusCache.formatRemaining(ScepterTimeStatusCache.skyRemainingTicks()),
                    0xFFFFD86B));
        }
        for (RegionInfo r : ScepterTimeStatusCache.regions()) {
            int sx = r.max().getX() - r.min().getX() + 1;
            int sy = r.max().getY() - r.min().getY() + 1;
            int sz = r.max().getZ() - r.min().getZ() + 1;
            rows.add(new ActiveRow(
                    "▣ 选区 " + sx + "×" + sy + "×" + sz,
                    r.rate() + "× · 剩余 " + ScepterTimeStatusCache.formatRemaining(r.remainingTicks()),
                    COL_TEXT_CYAN));
        }
        for (BlockInfo b : ScepterTimeStatusCache.blocks()) {
            rows.add(new ActiveRow(
                    "◆ " + b.label() + " (" + b.pos().getX() + "," + b.pos().getY() + "," + b.pos().getZ() + ")",
                    b.rate() + "× · 剩余 " + ScepterTimeStatusCache.formatRemaining(b.remainingTicks()),
                    0xFFFFE585));
        }
        for (EntityInfo e : ScepterTimeStatusCache.entities()) {
            rows.add(new ActiveRow(
                    "★ " + e.label(),
                    e.rate() + "× · 剩余 " + ScepterTimeStatusCache.formatRemaining(e.remainingTicks()),
                    0xFF9BF0A8));
        }
        return rows;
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
        int sx = leftColX();
        int sw = LEFT_W;

        graphics.fill(px - 2, py - 2, px + PANEL_W + 2, py + PANEL_H + 2, COL_BORDER);
        graphics.fill(px, py, px + PANEL_W, py + PANEL_H, COL_BG);

        graphics.drawCenteredString(this.font, this.title, px + PANEL_W / 2, py + 11, COL_TEXT_TITLE);

        // ---------------- 左侧：倍率、时长与选区说明 ----------------
        int sy = sliderTop();
        int sh = 12;
        graphics.drawString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.time.rate_label", accelRate),
                sx, sy - 13, COL_TEXT_CYAN, false);
        Component scrollTip = Component.translatable("gui.ae2_lunyi.scepter.time.scroll_tip");
        graphics.drawString(this.font, scrollTip, sx + sw - this.font.width(scrollTip), sy - 13, COL_TEXT_MUTED, false);

        graphics.fill(sx - 1, sy - 1, sx + sw + 1, sy + sh + 1, COL_BORDER);
        graphics.fill(sx, sy, sx + sw, sy + sh, 0xE6150E06);
        float frac = (accelRate - GoldenScepterItem.MIN_TIME_RATE)
                / (float) (GoldenScepterItem.MAX_TIME_RATE - GoldenScepterItem.MIN_TIME_RATE);
        int fillW = Math.max(2, Math.round(sw * frac));
        graphics.fill(sx, sy, sx + fillW, sy + sh, 0xFFE6A935);
        int knobX = sx + Math.min(sw - 4, Math.max(0, Math.round(sw * frac) - 2));
        graphics.fill(knobX, sy - 2, knobX + 4, sy + sh + 2, 0xFFFFF5CC);

        int presetY = sy + sh + 7;
        int gap = 5;
        int pW = (sw - gap * (RATE_PRESETS.length - 1)) / RATE_PRESETS.length;
        for (int i = 0; i < RATE_PRESETS.length; i++) {
            int bx = sx + i * (pW + gap);
            drawChip(graphics, bx, presetY, pW, 18, mouseX, mouseY, accelRate == RATE_PRESETS[i],
                    Component.literal(RATE_PRESETS[i] + "×"));
        }

        int durTitleY = presetY + 28;
        graphics.drawString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.time.dur_label",
                        ScepterCreationRadialScreen.formatDuration(durationSeconds)),
                sx, durTitleY, COL_TEXT_TITLE, false);
        int durY = durTitleY + 12;
        int dW = (sw - gap * (DUR_PRESETS.length - 1)) / DUR_PRESETS.length;
        for (int i = 0; i < DUR_PRESETS.length; i++) {
            int bx = sx + i * (dW + gap);
            drawChip(graphics, bx, durY, dW, 19, mouseX, mouseY, durationSeconds == DUR_PRESETS[i],
                    Component.literal(ScepterCreationRadialScreen.formatDuration(DUR_PRESETS[i])));
        }

        int cardY = durY + 28;
        int cardH = 82;
        graphics.fill(sx - 1, cardY - 1, sx + sw + 1, cardY + cardH + 1, COL_SUB_BORDER);
        graphics.fill(sx, cardY, sx + sw, cardY + cardH, COL_CARD_BG);

        TimeSettings ts = GoldenScepterItem.readTimeSettings(stack);
        Component boxText;
        int boxColor;
        if (ts.hasFullSelection()) {
            boxText = Component.translatable("gui.ae2_lunyi.scepter.time.box_info",
                    ts.selectionSpanX(), ts.selectionSpanY(), ts.selectionSpanZ());
            boxColor = COL_TEXT_CYAN;
        } else if (ts.pos1() != null || ts.pos2() != null) {
            GlobalPos p = ts.pos1() != null ? ts.pos1() : ts.pos2();
            boxText = Component.translatable("gui.ae2_lunyi.scepter.destr.box_partial",
                    p.pos().getX(), p.pos().getY(), p.pos().getZ());
            boxColor = COL_TEXT_WARN;
        } else {
            boxText = Component.translatable("gui.ae2_lunyi.scepter.time.box_none");
            boxColor = COL_TEXT_MUTED;
        }
        graphics.drawString(this.font, trimToWidth(boxText.getString(), sw - 78), sx + 8, cardY + 9, boxColor, false);

        int clearW = 60;
        int clearX = sx + sw - clearW - 6;
        drawChip(graphics, clearX, cardY + 6, clearW, 17, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.destr.clear_box"));

        String execKey = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
        graphics.drawString(this.font,
                trimToWidth(Component.translatable("gui.ae2_lunyi.scepter.time.hint1", execKey).getString(), sw - 16),
                sx + 8, cardY + 31, COL_TEXT_MAIN, false);
        graphics.drawString(this.font,
                trimToWidth(Component.translatable("gui.ae2_lunyi.scepter.time.hint2").getString(), sw - 16),
                sx + 8, cardY + 46, COL_TEXT_WARN, false);
        graphics.drawString(this.font,
                trimToWidth(Component.translatable("gui.ae2_lunyi.scepter.time.hint3").getString(), sw - 16),
                sx + 8, cardY + 61, COL_TEXT_MUTED, false);

        // ---------------- 右侧：正在加速列表面板（实时倍率与倒计时） ----------------
        int rx = rightColX();
        int rw = RIGHT_W;
        List<ActiveRow> activeRows = buildActiveRows();
        int maxScroll = Math.max(0, activeRows.size() - ACTIVE_VISIBLE_ROWS);
        if (activeScroll > maxScroll) activeScroll = maxScroll;

        graphics.drawString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.time.active_panel_title", activeRows.size()),
                rx, sy - 13, COL_TEXT_TITLE, false);
        int stopBtnW = 54;
        drawChip(graphics, rx + rw - stopBtnW, sy - 16, stopBtnW, 15, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.time.stop_all_short"));

        int listTop = sy;
        int listH = cardY + cardH - listTop;
        graphics.fill(rx - 1, listTop - 1, rx + rw + 1, listTop + listH + 1, COL_SUB_BORDER);
        graphics.fill(rx, listTop, rx + rw, listTop + listH, COL_CARD_BG);

        if (activeRows.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.time.active_empty"),
                    rx + rw / 2, listTop + listH / 2 - 4, COL_TEXT_MUTED);
        } else {
            int visible = Math.max(1, listH / ACTIVE_ROW_H);
            int contentW = rw - 7;
            for (int i = 0; i < visible; i++) {
                int idx = activeScroll + i;
                if (idx >= activeRows.size()) break;
                ActiveRow row = activeRows.get(idx);
                int ry = listTop + i * ACTIVE_ROW_H;
                graphics.fill(rx + 1, ry + 1, rx + contentW, ry + ACTIVE_ROW_H - 1,
                        i % 2 == 0 ? 0x80241809 : 0x601A1107);
                graphics.fill(rx + 1, ry + 1, rx + 3, ry + ACTIVE_ROW_H - 1, row.accentColor());
                graphics.drawString(this.font, trimToWidth(row.title(), contentW - 10),
                        rx + 6, ry + 3, COL_TEXT_MAIN, false);
                graphics.drawString(this.font, trimToWidth(row.detail(), contentW - 10),
                        rx + 6, ry + 13, row.accentColor(), false);
            }
            if (activeRows.size() > visible) {
                int trackH = listH - 4;
                int barH = Math.max(16, trackH * visible / activeRows.size());
                int barMax = Math.max(1, activeRows.size() - visible);
                int barY = listTop + 2 + (trackH - barH) * activeScroll / barMax;
                graphics.fill(rx + rw - 4, listTop + 2, rx + rw - 1, listTop + listH - 2, 0x66403018);
                graphics.fill(rx + rw - 4, barY, rx + rw - 1, barY + barH, COL_BORDER);
            }
        }

        // 底部按钮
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

    private String trimToWidth(String text, int maxW) {
        if (this.font.width(text) <= maxW) return text;
        return this.font.plainSubstrByWidth(text, Math.max(8, maxW - 6)) + "…";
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
        int sx = leftColX();
        int sw = LEFT_W;
        int rx = rightColX();
        int rw = RIGHT_W;
        int sy = sliderTop();
        int gap = 5;

        if (hit(mouseX, mouseY, sx - 2, sy - 4, sw + 4, 20)) {
            draggingSlider = true;
            updateRateFromMouse(mouseX);
            playClick();
            return true;
        }

        int presetY = sy + 19;
        int pW = (sw - gap * (RATE_PRESETS.length - 1)) / RATE_PRESETS.length;
        for (int i = 0; i < RATE_PRESETS.length; i++) {
            int bx = sx + i * (pW + gap);
            if (hit(mouseX, mouseY, bx, presetY, pW, 18)) {
                accelRate = RATE_PRESETS[i];
                playClick();
                return true;
            }
        }

        int durY = presetY + 40;
        int dW = (sw - gap * (DUR_PRESETS.length - 1)) / DUR_PRESETS.length;
        for (int i = 0; i < DUR_PRESETS.length; i++) {
            int bx = sx + i * (dW + gap);
            if (hit(mouseX, mouseY, bx, durY, dW, 19)) {
                durationSeconds = DUR_PRESETS[i];
                playClick();
                return true;
            }
        }

        int cardY = durY + 28;
        int clearW = 60;
        int clearX = sx + sw - clearW - 6;
        if (hit(mouseX, mouseY, clearX, cardY + 6, clearW, 17)) {
            saveAndSend(true, false);
            playClick();
            return true;
        }

        // 右侧顶部「全部停止」按钮
        int stopBtnW = 54;
        if (hit(mouseX, mouseY, rx + rw - stopBtnW, sy - 16, stopBtnW, 15)) {
            saveAndSend(false, true);
            playClick();
            return true;
        }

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
            saveAndSend(false, false);
            playClick();
            this.onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingSlider && button == 0) {
            updateRateFromMouse(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingSlider = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            if (mouseX >= rightColX()) {
                int maxScroll = Math.max(0, buildActiveRows().size() - ACTIVE_VISIBLE_ROWS);
                activeScroll = Math.max(0, Math.min(maxScroll, activeScroll + (scrollY > 0 ? -1 : 1)));
                return true;
            }
            int step = Screen.hasControlDown() ? 256 : (Screen.hasShiftDown() ? 64 : 8);
            accelRate = GoldenScepterItem.clampTimeRate(accelRate + (scrollY > 0 ? step : -step));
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
            saveAndSend(false, false);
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
