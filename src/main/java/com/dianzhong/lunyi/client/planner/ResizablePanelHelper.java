package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 窗口可调节长度与宽度辅助器：
 * <ul>
 *   <li>底边长度把手（10px 高）：上下拖拽实时改变窗口高度；</li>
 *   <li>右边宽度把手（6px 宽）与右下角斜向把手（14×14px）：支持自由调节宽度；</li>
 *   <li>4 档一键尺寸预设（紧凑 / 标准 / 加长 / 全景）；</li>
 *   <li>自动根据屏幕分辨率与 GUI Scale 裁剪边界，松开鼠标自动保存到 {@link ClientSettings}。</li>
 * </ul>
 */
public final class ResizablePanelHelper {
    public static final int BOTTOM_HANDLE_H = 10;
    public static final int RIGHT_HANDLE_W = 6;
    public static final int CORNER_SIZE = 14;

    private int screenW;
    private int screenH;
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;

    private boolean draggingBottom;
    private boolean draggingRight;
    private double dragStartX;
    private double dragStartY;
    private int dragStartW;
    private int dragStartH;

    public ResizablePanelHelper() {}

    public void init(int screenW, int screenH) {
        this.screenW = Math.max(240, screenW);
        this.screenH = Math.max(180, screenH);
        int savedW = ClientSettings.plannerWidth > 0 ? ClientSettings.plannerWidth : (int) (screenW * 0.84F);
        int savedH = ClientSettings.plannerHeight > 0 ? ClientSettings.plannerHeight : (int) (screenH * 0.78F);
        applySize(savedW, savedH, false);
    }

    public void applyPreset(String preset) {
        int w;
        int h;
        switch (preset) {
            case "compact" -> {
                w = Math.round(screenW * 0.72F);
                h = Math.round(screenH * 0.64F);
            }
            case "tall" -> {
                w = Math.round(screenW * 0.84F);
                h = Math.round(screenH * 0.88F);
            }
            case "wide" -> {
                w = Math.round(screenW * 0.94F);
                h = Math.round(screenH * 0.92F);
            }
            default -> { // standard
                w = Math.round(screenW * 0.82F);
                h = Math.round(screenH * 0.76F);
            }
        }
        applySize(w, h, true);
    }

    public void applySize(int desiredW, int desiredH, boolean save) {
        int maxW = Math.max(220, screenW - 16);
        int maxH = Math.max(170, screenH - 14);
        int minW = Math.min(340, maxW);
        int minH = Math.min(230, maxH);
        this.panelWidth = Math.clamp(desiredW, minW, maxW);
        this.panelHeight = Math.clamp(desiredH, minH, maxH);
        this.panelLeft = (screenW - panelWidth) / 2;
        this.panelTop = (screenH - panelHeight) / 2;
        if (save) {
            ClientSettings.plannerWidth = this.panelWidth;
            ClientSettings.plannerHeight = this.panelHeight;
            ClientSettings.save();
        }
    }

    public int left() { return panelLeft; }
    public int top() { return panelTop; }
    public int width() { return panelWidth; }
    public int height() { return panelHeight; }
    public int right() { return panelLeft + panelWidth; }
    public int bottom() { return panelTop + panelHeight; }
    public int innerBottom() { return bottom() - BOTTOM_HANDLE_H; }
    public boolean isResizing() { return draggingBottom || draggingRight; }

    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        boolean onCorner = mx >= right() - CORNER_SIZE && mx <= right() + 2
                && my >= bottom() - CORNER_SIZE && my <= bottom() + 2;
        boolean onBottom = mx >= panelLeft && mx <= right()
                && my >= bottom() - BOTTOM_HANDLE_H && my <= bottom() + 2;
        boolean onRight = mx >= right() - RIGHT_HANDLE_W && mx <= right() + 2
                && my >= panelTop && my <= bottom() - BOTTOM_HANDLE_H;
        if (onCorner) {
            draggingBottom = true;
            draggingRight = true;
        } else if (onBottom) {
            draggingBottom = true;
            draggingRight = false;
        } else if (onRight) {
            draggingRight = true;
            draggingBottom = false;
        } else {
            return false;
        }
        dragStartX = mx;
        dragStartY = my;
        dragStartW = panelWidth;
        dragStartH = panelHeight;
        return true;
    }

    public boolean mouseDragged(double mx, double my) {
        if (!isResizing()) return false;
        int nextW = panelWidth;
        int nextH = panelHeight;
        if (draggingRight) {
            // 居中窗口拖拽右边时按 2x 增量保持鼠标跟手
            nextW = dragStartW + (int) Math.round((mx - dragStartX) * 2.0D);
        }
        if (draggingBottom) {
            nextH = dragStartH + (int) Math.round((my - dragStartY) * 2.0D);
        }
        applySize(nextW, nextH, false);
        return true;
    }

    public boolean mouseReleased() {
        if (!isResizing()) return false;
        draggingBottom = false;
        draggingRight = false;
        ClientSettings.plannerWidth = this.panelWidth;
        ClientSettings.plannerHeight = this.panelHeight;
        ClientSettings.save();
        return true;
    }

    public void renderHandles(GuiGraphics g, Font font, int mouseX, int mouseY) {
        int hy = innerBottom();
        boolean hoverBottom = LunyiPlannerPalette.inRect(mouseX, mouseY, panelLeft, hy, panelWidth, BOTTOM_HANDLE_H + 2);
        boolean hoverRight = LunyiPlannerPalette.inRect(mouseX, mouseY, right() - RIGHT_HANDLE_W, panelTop, RIGHT_HANDLE_W + 2, panelHeight - BOTTOM_HANDLE_H);

        int barTop = (hoverBottom || draggingBottom) ? 0xFFFDEBD0 : 0xFFF8F0E5;
        int barBot = (hoverBottom || draggingBottom) ? 0xFFF7D8AE : 0xFFF2E6D6;
        g.fillGradient(panelLeft + 1, hy, right() - 1, bottom() - 1, barTop, barBot);
        g.fill(panelLeft + 1, hy, right() - 1, hy + 1, LunyiPlannerPalette.BORDER_SOFT);

        // 中央拖拽短横杠 + 提示文字
        int cx = panelLeft + panelWidth / 2;
        String tip = isResizing()
                ? (panelWidth + " × " + panelHeight)
                : (panelWidth >= 420 ? "上下拖动调节窗口长度" : "拖动调节高度");
        int tw = font.width(tip);
        int pillW = Math.min(28, Math.max(12, (panelWidth - tw - 40) / 4));
        int barColor = (hoverBottom || draggingBottom) ? 0xFFC8823A : 0xFFD5C0A7;
        g.fill(cx - tw / 2 - pillW - 6, hy + 4, cx - tw / 2 - 6, hy + 6, barColor);
        g.drawString(font, tip, cx - tw / 2, hy + 1,
                (hoverBottom || draggingBottom) ? LunyiPlannerPalette.ACTIVE_PILL_TEXT : LunyiPlannerPalette.TEXT_MUTED, false);
        g.fill(cx + tw / 2 + 6, hy + 4, cx + tw / 2 + 6 + pillW, hy + 6, barColor);

        // 右侧拖拽微高亮
        if (hoverRight || draggingRight) {
            g.fill(right() - 3, panelTop + 2, right() - 1, hy - 1, 0x55E08A2E);
        }

        // 右下角斜纹抓手
        drawCornerGrip(g, mouseX, mouseY);
    }

    /** 仅绘制简洁的右下角斜纹抓手与拖拽尺寸胶囊，适配圆角底栏。 */
    public void drawCornerGrip(GuiGraphics g, int mouseX, int mouseY) {
        boolean hoverCorner = LunyiPlannerPalette.inRect(mouseX, mouseY,
                right() - CORNER_SIZE, bottom() - CORNER_SIZE, CORNER_SIZE + 2, CORNER_SIZE + 2);
        int rx = right() - 5;
        int ry = bottom() - 5;
        int cCol = (hoverCorner || isResizing()) ? LunyiPlannerPalette.BORDER_FOCUS : 0xFFC8B298;
        g.fill(rx - 5, ry, rx + 1, ry + 1, cCol);
        g.fill(rx - 3, ry - 2, rx + 1, ry - 1, cCol);
        g.fill(rx - 1, ry - 4, rx + 1, ry - 3, cCol);
    }
}
