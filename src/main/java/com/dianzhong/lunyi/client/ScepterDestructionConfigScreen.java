package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.item.GoldenScepterItem.DestructionOutput;
import com.dianzhong.lunyi.item.GoldenScepterItem.DestructionSettings;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
import com.dianzhong.lunyi.network.ScepterDestructionActionPayload;
import com.dianzhong.lunyi.network.ScepterDestructionConfigPayload;
import com.dianzhong.lunyi.network.ScepterDestructionUndoInfoPayload;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.Util;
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
 * 「世界权柄 · 破坏权能」全金色选区挖掘配置界面：
 * 配置精准采集、时运（1~255）、自动熔炼、掉落回传目标（自动 / AE 终端 / 绑定容器），
 * 并实时展示当前选区尺寸、绑定容器/AE 无线节点状态与操作按键说明。
 */
public final class ScepterDestructionConfigScreen extends Screen {
    private static final int PANEL_W = 368;
    private static final int PANEL_H = 316;
    private static final int[] LEVEL_PRESETS = {1, 5, 50, 100, 255};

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
    private static final int COL_TEXT_GREEN = 0xFF9BF0A8;
    private static final int COL_TEXT_WARN = 0xFFFFB56B;

    private final InteractionHand hand;
    private boolean silkTouch;
    private boolean fortuneEnabled;
    private int fortuneLevel;
    private boolean autoSmelt;
    private DestructionOutput outputMode;
    private boolean clearSelectionPending = false;
    private boolean draggingSlider = false;
    private long rollbackConfirmUntilMs = 0L;

    public ScepterDestructionConfigScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter.destr_config_title"));
        this.hand = hand;
        DestructionSettings ds = GoldenScepterItem.readDestructionSettings(stack);
        this.silkTouch = ds.silkTouch();
        this.fortuneEnabled = ds.fortuneEnabled();
        this.fortuneLevel = ds.fortuneLevel();
        this.autoSmelt = ds.autoSmelt();
        this.outputMode = ds.outputMode();
    }

    @Override
    protected void init() {
        super.init();
        PacketDistributor.sendToServer(
                ScepterDestructionActionPayload.requestUndoInfo(hand == InteractionHand.OFF_HAND));
    }

    private int panelLeft() {
        return (this.width - PANEL_W) / 2;
    }

    private int panelTop() {
        return (this.height - PANEL_H) / 2;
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

    private void saveAndSend(boolean clearNow) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) return;

        DestructionSettings cur = GoldenScepterItem.readDestructionSettings(stack);
        DestructionSettings base = clearNow ? cur.clearSelection() : cur;
        DestructionSettings next = new DestructionSettings(
                silkTouch, fortuneEnabled, fortuneLevel, autoSmelt, outputMode,
                base.pos1(), base.pos2(), base.boundContainer());
        GoldenScepterItem.writeDestructionSettings(stack, next);
        PacketDistributor.sendToServer(ScepterDestructionConfigPayload.of(
                hand == InteractionHand.OFF_HAND, next, clearNow));

        GoldenScepterItem.CreationSettings cs = GoldenScepterItem.readCreationSettings(stack);
        if (cs.activeAuthority() != CreationAuthority.DESTRUCTION) {
            GoldenScepterItem.CreationSettings nextCs = cs.withActiveAuthority(CreationAuthority.DESTRUCTION);
            GoldenScepterItem.writeCreationSettings(stack, nextCs);
            PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, nextCs));
        }
    }

    private int sliderLeft() {
        return panelLeft() + 18;
    }

    private int sliderTop() {
        return panelTop() + 74;
    }

    private int sliderWidth() {
        return PANEL_W - 36;
    }

    private void updateLevelFromMouse(double mouseX) {
        double ratio = (mouseX - sliderLeft()) / (double) sliderWidth();
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        int lvl = GoldenScepterItem.MIN_LEVEL
                + (int) Math.round(ratio * (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL));
        this.fortuneLevel = GoldenScepterItem.clampLevel(lvl);
        if (!this.fortuneEnabled) {
            this.fortuneEnabled = true;
            this.silkTouch = false;
        }
    }

    /** 屏蔽 1.21 默认背景高斯模糊，保持金色面板文字清晰锐利。 */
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

        // 标题
        graphics.drawCenteredString(this.font, this.title, px + PANEL_W / 2, py + 11, COL_TEXT_TITLE);

        // 第 1 行：精准采集 / 时运开关 / 自动熔炼
        int row1Y = py + 30;
        int chipGap = 8;
        int chipW = (PANEL_W - 36 - chipGap * 2) / 3;
        int chipH = 22;
        drawChip(graphics, px + 18, row1Y, chipW, chipH, mouseX, mouseY, silkTouch,
                Component.translatable("gui.ae2_lunyi.scepter.destr.silk",
                        Component.translatable(silkTouch ? "gui.ae2_lunyi.muchu.on" : "gui.ae2_lunyi.muchu.off")));
        drawChip(graphics, px + 18 + chipW + chipGap, row1Y, chipW, chipH, mouseX, mouseY, fortuneEnabled,
                Component.translatable("gui.ae2_lunyi.scepter.destr.fortune",
                        Component.translatable(fortuneEnabled ? "gui.ae2_lunyi.muchu.on" : "gui.ae2_lunyi.muchu.off")));
        drawChip(graphics, px + 18 + (chipW + chipGap) * 2, row1Y, chipW, chipH, mouseX, mouseY, autoSmelt,
                Component.translatable("gui.ae2_lunyi.scepter.destr.smelt",
                        Component.translatable(autoSmelt ? "gui.ae2_lunyi.muchu.on" : "gui.ae2_lunyi.muchu.off")));

        // 第 2 行：时运等级滑动条 + 快捷挡位
        int sx = sliderLeft();
        int sy = sliderTop();
        int sw = sliderWidth();
        int sh = 12;
        Component lvlLabel = Component.translatable("gui.ae2_lunyi.scepter.destr.fortune_lvl", fortuneLevel);
        graphics.drawString(this.font, lvlLabel, sx, sy - 13, fortuneEnabled ? COL_TEXT_TITLE : COL_TEXT_MUTED, false);
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.destr.scroll_tip"),
                sx + sw - this.font.width(Component.translatable("gui.ae2_lunyi.scepter.destr.scroll_tip")),
                sy - 13, COL_TEXT_MUTED, false);

        graphics.fill(sx - 1, sy - 1, sx + sw + 1, sy + sh + 1, fortuneEnabled ? COL_BORDER : COL_SUB_BORDER);
        graphics.fill(sx, sy, sx + sw, sy + sh, 0xE6150E06);
        float frac = (fortuneLevel - GoldenScepterItem.MIN_LEVEL)
                / (float) (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL);
        int fillW = Math.max(2, Math.round(sw * frac));
        graphics.fill(sx, sy, sx + fillW, sy + sh, fortuneEnabled ? 0xFFE6A935 : 0xFF6B5326);
        int knobX = sx + Math.min(sw - 4, Math.max(0, Math.round(sw * frac) - 2));
        graphics.fill(knobX, sy - 2, knobX + 4, sy + sh + 2, 0xFFFFF5CC);

        int presetY = sy + sh + 6;
        int pGap = 6;
        int pW = (sw - pGap * (LEVEL_PRESETS.length - 1)) / LEVEL_PRESETS.length;
        int pH = 18;
        for (int i = 0; i < LEVEL_PRESETS.length; i++) {
            int bx = sx + i * (pW + pGap);
            boolean active = fortuneEnabled && fortuneLevel == LEVEL_PRESETS[i];
            drawChip(graphics, bx, presetY, pW, pH, mouseX, mouseY, active,
                    Component.literal(Integer.toString(LEVEL_PRESETS[i])));
        }

        // 第 3 行：回传目标（自动 / AE 终端 / 绑定容器）
        int outTitleY = presetY + pH + 10;
        graphics.drawString(this.font, Component.translatable("gui.ae2_lunyi.scepter.destr.output_label"),
                sx, outTitleY, COL_TEXT_TITLE, false);
        int outY = outTitleY + 12;
        DestructionOutput[] outs = DestructionOutput.values();
        int outGap = 8;
        int outW = (sw - outGap * (outs.length - 1)) / outs.length;
        for (int i = 0; i < outs.length; i++) {
            int bx = sx + i * (outW + outGap);
            drawChip(graphics, bx, outY, outW, 20, mouseX, mouseY, outputMode == outs[i],
                    Component.translatable(outs[i].translationKey));
        }

        // 第 4 区域：选区状态与绑定状态卡片
        int cardY = outY + 28;
        int cardH = 68;
        graphics.fill(sx - 1, cardY - 1, sx + sw + 1, cardY + cardH + 1, COL_SUB_BORDER);
        graphics.fill(sx, cardY, sx + sw, cardY + cardH, COL_CARD_BG);

        DestructionSettings ds = GoldenScepterItem.readDestructionSettings(stack);
        if (clearSelectionPending) {
            ds = ds.clearSelection();
        }
        GlobalPos aePos = GoldenScepterItem.getAeLinkPos(stack);
        GlobalPos containerPos = ds.boundContainer();

        // 选区信息 + 清除按钮
        Component boxText;
        int boxColor;
        if (ds.hasFullSelection()) {
            boxText = Component.translatable("gui.ae2_lunyi.scepter.destr.box_info",
                    ds.selectionSpanX(), ds.selectionSpanY(), ds.selectionSpanZ(), ds.selectionVolume());
            boxColor = COL_TEXT_TITLE;
        } else if (ds.pos1() != null || ds.pos2() != null) {
            GlobalPos p = ds.pos1() != null ? ds.pos1() : ds.pos2();
            boxText = Component.translatable("gui.ae2_lunyi.scepter.destr.box_partial",
                    p.pos().getX(), p.pos().getY(), p.pos().getZ());
            boxColor = COL_TEXT_WARN;
        } else {
            boxText = Component.translatable("gui.ae2_lunyi.scepter.destr.box_none");
            boxColor = COL_TEXT_MUTED;
        }
        graphics.drawString(this.font, boxText, sx + 8, cardY + 8, boxColor, false);

        int clearW = 64;
        int clearX = sx + sw - clearW - 6;
        int clearY = cardY + 5;
        drawChip(graphics, clearX, clearY, clearW, 16, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.destr.clear_box"));

        // 绑定容器状态
        Component contText = (containerPos != null)
                ? Component.translatable("gui.ae2_lunyi.scepter.destr.container_ok",
                containerPos.dimension().location().getPath(),
                containerPos.pos().getX(), containerPos.pos().getY(), containerPos.pos().getZ())
                : Component.translatable("gui.ae2_lunyi.scepter.destr.container_none");
        graphics.drawString(this.font, contText, sx + 8, cardY + 25,
                containerPos != null ? COL_TEXT_GREEN : COL_TEXT_MUTED, false);

        // AE 绑定状态
        Component aeText = (aePos != null)
                ? Component.translatable("gui.ae2_lunyi.scepter.destr.ae_ok",
                aePos.dimension().location().getPath(),
                aePos.pos().getX(), aePos.pos().getY(), aePos.pos().getZ())
                : Component.translatable("gui.ae2_lunyi.scepter.destr.ae_none");
        graphics.drawString(this.font, aeText, sx + 8, cardY + 39,
                aePos != null ? COL_TEXT_GREEN : COL_TEXT_MUTED, false);

        // 快捷操作提示（动态显示当前执行键）
        String execKeyName = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
        Component controlsHint = Component.translatable("gui.ae2_lunyi.scepter.destr.controls_hint", execKeyName);
        graphics.drawString(this.font, controlsHint, sx + 8, cardY + 54, COL_TEXT_WARN, false);

        // 第 5 区域：最近挖掘记录与回溯挖掘操作卡片
        int undoY = cardY + cardH + 6;
        int undoH = 38;
        graphics.fill(sx - 1, undoY - 1, sx + sw + 1, undoY + undoH + 1, COL_SUB_BORDER);
        graphics.fill(sx, undoY, sx + sw, undoY + undoH, COL_CARD_BG);

        ScepterDestructionUndoInfoPayload undoInfo = ScepterDestructionUndoInfoPayload.clientLatest();
        int rbW = 84;
        int rbH = 24;
        int rbX = sx + sw - rbW - 6;
        int rbY = undoY + (undoH - rbH) / 2;
        int maxUndoTextW = rbX - (sx + 12);

        if (undoInfo.hasRecord()) {
            String dimShort = undoInfo.dimension().contains(":")
                    ? undoInfo.dimension().substring(undoInfo.dimension().indexOf(':') + 1)
                    : undoInfo.dimension();
            Component line1 = Component.translatable("gui.ae2_lunyi.scepter.destr.undo_summary",
                    undoInfo.spanX(), undoInfo.spanY(), undoInfo.spanZ(), undoInfo.minedBlocks(), dimShort);
            Component line2 = Component.translatable("gui.ae2_lunyi.scepter.destr.undo_items",
                    undoInfo.deliveredItems(), undoInfo.uniqueItemTypes());
            drawEllipsized(graphics, line1, sx + 8, undoY + 7, maxUndoTextW, COL_TEXT_TITLE);
            drawEllipsized(graphics, line2, sx + 8, undoY + 21, maxUndoTextW, COL_TEXT_MUTED);

            boolean confirming = Util.getMillis() < rollbackConfirmUntilMs;
            boolean hoverRb = hit(mouseX, mouseY, rbX, rbY, rbW, rbH);
            int rbBorder = confirming ? 0xFFFF6464 : (hoverRb ? COL_BORDER : 0xFFC78436);
            int rbBg = confirming ? 0xE6781E1E : (hoverRb ? 0xE65C3210 : 0xD83B200B);
            graphics.fill(rbX - 1, rbY - 1, rbX + rbW + 1, rbY + rbH + 1, rbBorder);
            graphics.fill(rbX, rbY, rbX + rbW, rbY + rbH, rbBg);
            Component rbLabel = Component.translatable(confirming
                    ? "gui.ae2_lunyi.scepter.destr.rollback_confirm"
                    : "gui.ae2_lunyi.scepter.destr.rollback_btn");
            graphics.drawCenteredString(this.font, rbLabel, rbX + rbW / 2, rbY + (rbH - 8) / 2,
                    confirming ? 0xFFFFEFEF : COL_TEXT_MAIN);
        } else {
            drawEllipsized(graphics, Component.translatable("gui.ae2_lunyi.scepter.destr.undo_empty"),
                    sx + 8, undoY + 7, maxUndoTextW, COL_TEXT_MUTED);
            drawEllipsized(graphics, Component.translatable("gui.ae2_lunyi.scepter.destr.undo_empty_hint"),
                    sx + 8, undoY + 21, maxUndoTextW, 0xFF8C7A58);
            graphics.fill(rbX - 1, rbY - 1, rbX + rbW + 1, rbY + rbH + 1, 0xFF4F3E22);
            graphics.fill(rbX, rbY, rbX + rbW, rbY + rbH, 0xB8181209);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.ae2_lunyi.scepter.destr.rollback_btn"),
                    rbX + rbW / 2, rbY + (rbH - 8) / 2, 0xFF6B5C42);
        }

        // 底部按钮：返回轮盘 / 确定
        int btnY = py + PANEL_H - 30;
        int btnW = 104;
        int btnH = 22;
        int backX = px + PANEL_W - btnW * 2 - 26;
        int okX = px + PANEL_W - btnW - 18;
        drawChip(graphics, backX, btnY, btnW, btnH, mouseX, mouseY, false,
                Component.translatable("gui.ae2_lunyi.scepter.back"));
        drawChip(graphics, okX, btnY, btnW, btnH, mouseX, mouseY, true,
                Component.translatable("gui.ae2_lunyi.scepter.confirm"));
    }

    private void drawEllipsized(GuiGraphics graphics, Component text, int x, int y, int maxW, int color) {
        String s = text.getString();
        if (maxW > 12 && this.font.width(s) > maxW) {
            s = this.font.plainSubstrByWidth(s, maxW - 6) + "..";
        }
        graphics.drawString(this.font, s, x, y, color, false);
    }

    private void drawChip(GuiGraphics graphics, int x, int y, int w, int h,
                          int mouseX, int mouseY, boolean active, Component label) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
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
        int sx = sliderLeft();
        int sw = sliderWidth();

        // 第 1 行开关
        int row1Y = py + 30;
        int chipGap = 8;
        int chipW = (PANEL_W - 36 - chipGap * 2) / 3;
        if (hit(mouseX, mouseY, px + 18, row1Y, chipW, 22)) {
            silkTouch = !silkTouch;
            if (silkTouch) fortuneEnabled = false;
            playClick();
            return true;
        }
        if (hit(mouseX, mouseY, px + 18 + chipW + chipGap, row1Y, chipW, 22)) {
            fortuneEnabled = !fortuneEnabled;
            if (fortuneEnabled) silkTouch = false;
            playClick();
            return true;
        }
        if (hit(mouseX, mouseY, px + 18 + (chipW + chipGap) * 2, row1Y, chipW, 22)) {
            autoSmelt = !autoSmelt;
            playClick();
            return true;
        }

        // 时运滑动条
        int sy = sliderTop();
        if (hit(mouseX, mouseY, sx - 2, sy - 4, sw + 4, 20)) {
            draggingSlider = true;
            updateLevelFromMouse(mouseX);
            playClick();
            return true;
        }

        // 快捷挡位
        int presetY = sy + 18;
        int pGap = 6;
        int pW = (sw - pGap * (LEVEL_PRESETS.length - 1)) / LEVEL_PRESETS.length;
        for (int i = 0; i < LEVEL_PRESETS.length; i++) {
            int bx = sx + i * (pW + pGap);
            if (hit(mouseX, mouseY, bx, presetY, pW, 18)) {
                fortuneLevel = LEVEL_PRESETS[i];
                fortuneEnabled = true;
                silkTouch = false;
                playClick();
                return true;
            }
        }

        // 回传目标
        int outY = presetY + 18 + 22;
        DestructionOutput[] outs = DestructionOutput.values();
        int outGap = 8;
        int outW = (sw - outGap * (outs.length - 1)) / outs.length;
        for (int i = 0; i < outs.length; i++) {
            int bx = sx + i * (outW + outGap);
            if (hit(mouseX, mouseY, bx, outY, outW, 20)) {
                outputMode = outs[i];
                playClick();
                return true;
            }
        }

        // 清除选区按钮
        int cardY = outY + 28;
        int clearW = 64;
        int clearX = sx + sw - clearW - 6;
        int clearY = cardY + 5;
        if (hit(mouseX, mouseY, clearX, clearY, clearW, 16)) {
            clearSelectionPending = true;
            saveAndSend(true);
            playClick();
            return true;
        }

        // 回溯挖掘按钮（二次点击确认）
        int undoY = cardY + 68 + 6;
        int rbW = 84;
        int rbH = 24;
        int rbX = sx + sw - rbW - 6;
        int rbY = undoY + (38 - rbH) / 2;
        if (hit(mouseX, mouseY, rbX, rbY, rbW, rbH)) {
            ScepterDestructionUndoInfoPayload undoInfo = ScepterDestructionUndoInfoPayload.clientLatest();
            if (undoInfo.hasRecord()) {
                playClick();
                long now = Util.getMillis();
                if (now < rollbackConfirmUntilMs) {
                    rollbackConfirmUntilMs = 0L;
                    PacketDistributor.sendToServer(
                            ScepterDestructionActionPayload.rollback(hand == InteractionHand.OFF_HAND));
                    this.onClose();
                } else {
                    rollbackConfirmUntilMs = now + 5000L;
                }
            }
            return true;
        }

        // 返回轮盘 / 确定
        int btnY = py + PANEL_H - 30;
        int btnW = 104;
        int backX = px + PANEL_W - btnW * 2 - 26;
        int okX = px + PANEL_W - btnW - 18;
        if (hit(mouseX, mouseY, backX, btnY, btnW, 22)) {
            playClick();
            Minecraft.getInstance().setScreen(new ScepterCreationRadialScreen(hand, currentStack()));
            return true;
        }
        if (hit(mouseX, mouseY, okX, btnY, btnW, 22)) {
            saveAndSend(clearSelectionPending);
            playClick();
            this.onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
        draggingSlider = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int step = Screen.hasControlDown() ? 50 : (Screen.hasShiftDown() ? 10 : 1);
            int delta = scrollY > 0 ? step : -step;
            fortuneLevel = GoldenScepterItem.clampLevel(fortuneLevel + delta);
            fortuneEnabled = true;
            silkTouch = false;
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
            saveAndSend(clearSelectionPending);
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
