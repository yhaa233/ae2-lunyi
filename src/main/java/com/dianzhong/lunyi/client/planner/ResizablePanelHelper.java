package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * 窗口可调节长度与宽度辅助器：
 * <ul>
 *   <li>开启 JEI 留边模式（默认开启）时，自动在屏幕左右两侧为 JEI 书签栏与物品/配方列表留出安全边距；</li>
 *   <li>支持底边、右边与右下角自由拖拽调整尺寸，并自动保存到 {@link ClientSettings}；</li>
 *   <li>支持一键切换「JEI 留边」与「宽屏模式」。</li>
 * </ul>
 */
public final class ResizablePanelHelper {
    public static final int BOTTOM_HANDLE_H = 5;
    public static final int RIGHT_HANDLE_W = 4;
    public static final int CORNER_SIZE = 10;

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

    /** 计算在指定屏幕逻辑宽度下，需要为 JEI 左右侧边栏保留的单侧安全边距（像素）。 */
    public static int computeSideGutter(int screenW, boolean jeiAvailable, boolean reserveJeiMargins) {
        if (!jeiAvailable || !reserveJeiMargins) {
            return 8;
        }
        if (screenW >= 920) return 156; // 7~8 列 JEI 书签/物品栏
        if (screenW >= 760) return 132; // 6 列
        if (screenW >= 580) return 108; // 5 列（1920x1080 GUI Scale 3 = 640px 时中间保留 424px）
        if (screenW >= 460) return 82;  // 4 列（GUI Scale 4 = 480px 时中间保留 316px）
        if (screenW >= 380) return 64;  // 3 列
        return 10;
    }

    public int currentSideGutter() {
        return computeSideGutter(screenW, PlannerJeiBridge.isAvailable(), ClientSettings.plannerJeiMargins);
    }

    public void init(int screenW, int screenH) {
        this.screenW = Math.max(240, screenW);
        this.screenH = Math.max(180, screenH);
        int gutter = currentSideGutter();
        int defaultW = Math.max(300, this.screenW - gutter * 2);
        int defaultH = Math.round(this.screenH * 0.88F);
        int savedW = ClientSettings.plannerWidth > 0 ? ClientSettings.plannerWidth : defaultW;
        int savedH = ClientSettings.plannerHeight > 0 ? ClientSettings.plannerHeight : defaultH;
        // 若开启 JEI 留边，优先采用不遮挡 JEI 左右栏的最大舒适宽度
        if (PlannerJeiBridge.isAvailable() && ClientSettings.plannerJeiMargins) {
            savedW = Math.min(savedW, defaultW);
        }
        applySize(savedW, savedH, false);
    }

    /** 切换「JEI 留边 ↔ 宽屏展开」模式并立即重算窗口边界。 */
    public void toggleJeiMargins() {
        ClientSettings.plannerJeiMargins = !ClientSettings.plannerJeiMargins;
        ClientSettings.save();
        int gutter = currentSideGutter();
        int desiredW = ClientSettings.plannerJeiMargins
                ? Math.max(300, screenW - gutter * 2)
                : Math.round(screenW * 0.90F);
        applySize(desiredW, panelHeight, false);
    }

    public void applyPreset(String preset) {
        int gutter = currentSideGutter();
        int availW = Math.max(240, screenW - gutter * 2);
        int w;
        int h;
        switch (preset) {
            case "compact" -> {
                w = Math.min(availW, Math.round(screenW * 0.64F));
                h = Math.round(screenH * 0.70F);
            }
            case "tall" -> {
                w = availW;
                h = Math.round(screenH * 0.90F);
            }
            case "wide" -> {
                w = Math.round(screenW * 0.94F);
                h = Math.round(screenH * 0.92F);
            }
            default -> {
                w = availW;
                h = Math.round(screenH * 0.84F);
            }
        }
        applySize(w, h, true);
    }

    public void applySize(int desiredW, int desiredH, boolean save) {
        int gutter = currentSideGutter();
        int maxW = Math.max(220, screenW - gutter * 2);
        int maxH = Math.max(170, screenH - 14);
        int minW = Math.min(300, maxW);
        int minH = Math.min(220, maxH);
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

        int barTop = (hoverBottom || draggingBottom) ? 0xFFFDEBD0 : 0xFFF5ECE0;
        int barBot = (hoverBottom || draggingBottom) ? 0xFFF7D8AE : 0xFFEDE1D0;
        g.fillGradient(panelLeft + 1, hy, right() - 1, bottom() - 1, barTop, barBot);
        g.fill(panelLeft + 1, hy, right() - 1, hy + 1, LunyiPlannerPalette.BORDER_SOFT);

        int cx = panelLeft + panelWidth / 2;
        String tip = isResizing()
                ? (panelWidth + " × " + panelHeight)
                : (panelWidth >= 420 ? "上下拖动调节窗口长度" : "拖动调节高度");
        int tw = font.width(tip);
        int pillW = Math.min(28, Math.max(12, (panelWidth - tw - 40) / 4));
        int barColor = (hoverBottom || draggingBottom) ? 0xFFC8823A : 0xFFBFA68A;
        g.fill(cx - tw / 2 - pillW - 6, hy + 4, cx - tw / 2 - 6, hy + 6, barColor);
        g.drawString(font, tip, cx - tw / 2, hy + 1,
                (hoverBottom || draggingBottom) ? LunyiPlannerPalette.ACTIVE_SOFT_TEXT : LunyiPlannerPalette.TEXT_MUTED, false);
        g.fill(cx + tw / 2 + 6, hy + 4, cx + tw / 2 + 6 + pillW, hy + 6, barColor);

        if (hoverRight || draggingRight) {
            g.fill(right() - 3, panelTop + 2, right() - 1, hy - 1, 0x66E08A2E);
        }
        drawCornerGrip(g, mouseX, mouseY);
    }

    /** 绘制右下角斜纹抓手。 */
    public void drawCornerGrip(GuiGraphics g, int mouseX, int mouseY) {
        boolean hoverCorner = LunyiPlannerPalette.inRect(mouseX, mouseY,
                right() - CORNER_SIZE, bottom() - CORNER_SIZE, CORNER_SIZE + 2, CORNER_SIZE + 2);
        int rx = right() - 5;
        int ry = bottom() - 5;
        int cCol = (hoverCorner || isResizing()) ? LunyiPlannerPalette.BORDER_FOCUS : 0xFF9F8466;
        g.fill(rx - 5, ry, rx + 1, ry + 1, cCol);
        g.fill(rx - 3, ry - 2, rx + 1, ry - 1, cCol);
        g.fill(rx - 1, ry - 4, rx + 1, ry - 3, cCol);
    }
}
