package com.dianzhong.lunyi.client.planner;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 高对比度温润陶石 + 深胡桃木顶栏 + 蜂蜜琥珀金 ARGB 色板与纯矢量圆角绘制工具。
 * <p>
 * 全部控件采用自研多像素圆角几何绘制，不依赖原版 {@code widget/button} 或 {@code text_field} 贴图，
 * 避免被第三方 UI 资源包覆盖导致配色错乱或对比度下降。
 */
public final class LunyiPlannerPalette {
    private LunyiPlannerPalette() {}

    // 窗口与基础层次（增强明暗层次与边界清晰度）
    public static final int BACKDROP_DIM      = 0x9C14100C;
    public static final int WINDOW_TOP        = 0xFFFFFDF9;
    public static final int WINDOW_BOTTOM     = 0xFFFBF3E6;
    public static final int HEADER_TOP        = 0xFF2D2118;
    public static final int HEADER_BOTTOM     = 0xFF3E2E22;
    public static final int HEADER_BG         = 0xFF35271D;
    public static final int HEADER_BORDER     = 0xFF564130;
    public static final int HEADER_TEXT       = 0xFFFFF8EE;
    public static final int HEADER_SUBTEXT    = 0xFFD9C3AC;
    public static final int FOOTER_BG         = 0xFFFFF9F0;
    public static final int SUMMARY_BG        = 0xFFFFFCF6;
    public static final int SUBBAR_BG         = 0xFFF5ECE0;
    public static final int CANVAS_BG         = 0xFFECE2D4;
    public static final int CANVAS_DOT        = 0xFFCBB69B;
    public static final int RING_GUIDE        = 0x2E8A6A4A;
    public static final int CARD_BG           = 0xFFFFFFFF;
    public static final int CARD_SOFT_BG      = 0xFFFFFCF7;
    public static final int WELL_BG           = 0xFFEFE4D5;
    public static final int BORDER_OUTER      = 0xFF9F8263;
    public static final int BORDER_MAIN       = 0xFFCEB79C;
    public static final int BORDER_SOFT       = 0xFFDDCBB5;
    public static final int BORDER_FOCUS      = 0xFFD97706;
    public static final int SHADOW_OUTER      = 0x383A220C;

    // 强调色（高对比蜂蜜琥珀金）
    public static final int PRIMARY_TOP       = 0xFFE88422;
    public static final int PRIMARY_BOTTOM    = 0xFFC55710;
    public static final int PRIMARY_HOVER_TOP = 0xFFF49532;
    public static final int PRIMARY_HOVER_BOT = 0xFFD46318;
    public static final int DISABLED_BG       = 0xFFE2D7C9;
    public static final int DISABLED_TEXT     = 0xFF7D6D5E;
    public static final int ACTIVE_PILL_BG    = 0xFFD97706;
    public static final int ACTIVE_PILL_TEXT  = 0xFFFFFFFF;
    public static final int ACTIVE_SOFT_BG    = 0xFFFFEDD2;
    public static final int ACTIVE_SOFT_TEXT  = 0xFF8C3F05;
    public static final int HOVER_SOFT_BG     = 0xFFFCECD6;
    public static final int BOOKMARK_GOLD     = 0xFFD97706;
    public static final int BOOKMARK_GOLD_BG  = 0xFFFEF0C7;

    // 文字色阶（WCAG AA/AAA 高可读深焙咖色）
    public static final int TEXT_PRIMARY      = 0xFF1F160F;
    public static final int TEXT_SECONDARY    = 0xFF473729;
    public static final int TEXT_MUTED        = 0xFF6B5644;
    public static final int TEXT_WHITE        = 0xFFFFFFFF;

    // 七大节点状态色（边框 / 卡片底 / 徽章底 / 徽章文字 / 连线 / 左侧强调条 / 是否脉冲虚线）
    public record StatusColors(int border, int cardBg, int badgeBg, int text, int edge, int accent, boolean animated) {}

    public static final StatusColors ST_CRAFT    = new StatusColors(0xFFD68D33, 0xFFFFFFFF, 0xFFFEF0D4, 0xFF964206, 0xFFC87216, 0xFFE0821B, false);
    public static final StatusColors ST_STOCK    = new StatusColors(0xFF399E6B, 0xFFF4FCF7, 0xFFD5F5E3, 0xFF145E39, 0xFF288B59, 0xFF228B57, false);
    public static final StatusColors ST_MISSING  = new StatusColors(0xFFDC3D3D, 0xFFFFF5F5, 0xFFFCD8D8, 0xFFA61B1B, 0xFFD43030, 0xFFD92D20, true);
    public static final StatusColors ST_INFINITE = new StatusColors(0xFF128BA3, 0xFFF0FBFC, 0xFFD1F2F7, 0xFF0A5B6B, 0xFF0E8299, 0xFF0E8FA6, false);
    public static final StatusColors ST_CYCLE    = new StatusColors(0xFFA83E78, 0xFFFDF3F8, 0xFFF9D8EA, 0xFF781F50, 0xFF9C326C, 0xFF9E2B6B, true);
    public static final StatusColors ST_CATALYST = new StatusColors(0xFFB88812, 0xFFFFFCEB, 0xFFFDF0B5, 0xFF7D5904, 0xFFA67809, 0xFFB8860B, false);
    public static final StatusColors ST_ERROR    = new StatusColors(0xFFDC4D12, 0xFFFFF5EE, 0xFFFFDFC7, 0xFF9C2E06, 0xFFD9480F, 0xFFE0480D, true);

    public static StatusColors forStatus(NodeStatus status) {
        if (status == null) return ST_CRAFT;
        return switch (status) {
            case CRAFT -> ST_CRAFT;
            case STOCK -> ST_STOCK;
            case MISSING -> ST_MISSING;
            case INFINITE -> ST_INFINITE;
            case CYCLE -> ST_CYCLE;
            case CATALYST -> ST_CATALYST;
            case ERROR -> ST_ERROR;
        };
    }

    /** 在每个渲染段前重置 GL/RenderSystem 状态，防止光影、HUD 或其他 UI 资源包染色穿透。 */
    public static void resetRenderState() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // -----------------------------------------------------------------------
    // 真正的多像素平滑圆角几何原语
    // -----------------------------------------------------------------------

    private static int cornerInset(int radius, int rowFromEdge) {
        if (radius <= 0 || rowFromEdge >= radius) return 0;
        double dy = (radius - 0.5) - rowFromEdge;
        double dx = Math.sqrt(Math.max(0.0, (double) radius * radius - dy * dy));
        return Math.max(0, (int) Math.floor(radius - dx + 0.35));
    }

    /** 绘制实心平滑圆角矩形。 */
    public static void fillRoundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        if (h > r * 2) {
            g.fill(x, y + r, x + w, y + h - r, argb);
        }
        for (int row = 0; row < r; row++) {
            int inset = cornerInset(r, row);
            int lx = x + inset;
            int rx = x + w - inset;
            if (rx > lx) {
                g.fill(lx, y + row, rx, y + row + 1, argb);
                int by = y + h - 1 - row;
                if (by > y + row) {
                    g.fill(lx, by, rx, by + 1, argb);
                }
            }
        }
    }

    /** 绘制垂直渐变的平滑圆角矩形。 */
    public static void fillRoundedGradient(GuiGraphics g, int x, int y, int w, int h, int radius, int topArgb, int botArgb) {
        if (w <= 0 || h <= 0) return;
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        if (r <= 0) {
            g.fillGradient(x, y, x + w, y + h, topArgb, botArgb);
            return;
        }
        if (h > r * 2) {
            int midTop = lerpColor(topArgb, botArgb, (float) r / Math.max(1, h - 1));
            int midBot = lerpColor(topArgb, botArgb, (float) (h - r) / Math.max(1, h - 1));
            g.fillGradient(x, y + r, x + w, y + h - r, midTop, midBot);
        }
        for (int row = 0; row < r; row++) {
            int inset = cornerInset(r, row);
            int lx = x + inset;
            int rx = x + w - inset;
            if (rx > lx) {
                int tc = lerpColor(topArgb, botArgb, (float) row / Math.max(1, h - 1));
                g.fill(lx, y + row, rx, y + row + 1, tc);
                int by = y + h - 1 - row;
                if (by > y + row) {
                    int bc = lerpColor(topArgb, botArgb, (float) (h - 1 - row) / Math.max(1, h - 1));
                    g.fill(lx, by, rx, by + 1, bc);
                }
            }
        }
    }

    /** 绘制带 1px 圆角描边与填充的卡片。 */
    public static void drawRoundedCard(GuiGraphics g, int x, int y, int w, int h, int radius, int bg, int border) {
        if (w <= 2 || h <= 2) return;
        int r = Math.min(radius, Math.min(w / 2, h / 2));
        fillRoundedRect(g, x, y, w, h, r, border);
        fillRoundedRect(g, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), bg);
    }

    /** 绘制带柔和暖底投影的圆角卡片。 */
    public static void drawElevatedCard(GuiGraphics g, int x, int y, int w, int h, int radius, int bg, int border) {
        if (w <= 2 || h <= 2) return;
        fillRoundedRect(g, x, y + 2, w, h, radius, 0x1F4A2B0E);
        fillRoundedRect(g, x, y + 1, w, h, radius, 0x144A2B0E);
        drawRoundedCard(g, x, y, w, h, radius, bg, border);
    }

    /** 绘制深胡桃木渐变顶栏背景。 */
    public static void drawDarkHeader(GuiGraphics g, int x, int y, int w, int h) {
        fillRoundedGradient(g, x + 1, y + 1, w - 2, h - 1, 7, HEADER_TOP, HEADER_BOTTOM);
        g.fill(x + 1, y + h - 7, x + w - 1, y + h, HEADER_BOTTOM);
        g.fill(x + 8, y + 1, x + w - 8, y + 2, 0x28FFF2DE);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0xFF1F160F);
    }

    /** 绘制主窗口高对比圆角陶瓷外框（深层投影 + 清晰外框 + 渐变面板）。 */
    public static void drawWindowShell(GuiGraphics g, int x, int y, int w, int h, boolean resizing) {
        resetRenderState();
        fillRoundedRect(g, x - 5, y - 2, w + 10, h + 8, 12, 0x18180E06);
        fillRoundedRect(g, x - 3, y - 1, w + 6, h + 5, 10, 0x2626160A);
        fillRoundedRect(g, x - 1, y, w + 2, h + 2, 9, SHADOW_OUTER);

        int border = resizing ? BORDER_FOCUS : BORDER_OUTER;
        fillRoundedRect(g, x, y, w, h, 8, border);
        fillRoundedGradient(g, x + 1, y + 1, w - 2, h - 2, 7, WINDOW_TOP, WINDOW_BOTTOM);
        if (resizing) {
            drawRoundedCard(g, x - 1, y - 1, w + 2, h + 2, 9, 0x00000000, 0x88E08524);
        }
    }

    /** 绘制标准圆角卡片（默认 5px 圆角）。 */
    public static void drawCard(GuiGraphics g, int x, int y, int w, int h, int bg, int border) {
        drawRoundedCard(g, x, y, w, h, 5, bg, border);
    }

    public static void drawBorder(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** 绘制深色顶栏专用高对比按钮。 */
    public static void drawHeaderButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                        String label, boolean hover, boolean active) {
        int r = Math.min(5, h / 3);
        int bg;
        int border;
        int textColor;
        if (active) {
            bg = hover ? 0xFFEA8A24 : 0xFFD97706;
            border = 0xFFF7B96A;
            textColor = TEXT_WHITE;
        } else if (hover) {
            bg = 0xFF533E2E;
            border = 0xFF9C7B5C;
            textColor = TEXT_WHITE;
        } else {
            bg = 0xFF423124;
            border = HEADER_BORDER;
            textColor = HEADER_TEXT;
        }
        drawRoundedCard(g, x, y, w, h, r, bg, border);
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, textColor, false);
    }

    /** 绘制高对比暖白圆角按钮（激活态采用饱满琥珀金白字，清晰区分选中状态）。 */
    public static void drawSoftButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                      String label, boolean hover, boolean active, boolean enabled) {
        int bg;
        int border;
        int textColor;
        if (!enabled) {
            bg = DISABLED_BG;
            border = BORDER_SOFT;
            textColor = DISABLED_TEXT;
        } else if (active) {
            bg = hover ? PRIMARY_HOVER_TOP : ACTIVE_PILL_BG;
            border = 0xFFB05408;
            textColor = ACTIVE_PILL_TEXT;
        } else if (hover) {
            bg = HOVER_SOFT_BG;
            border = 0xFFCE8B45;
            textColor = TEXT_PRIMARY;
        } else {
            bg = CARD_BG;
            border = BORDER_MAIN;
            textColor = TEXT_SECONDARY;
        }
        int r = Math.min(5, h / 3);
        drawRoundedCard(g, x, y, w, h, r, bg, border);
        if (enabled && !active) {
            g.fill(x + r, y + 1, x + w - r, y + 2, 0x88FFFFFF);
        }
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        int tx = x + (w - font.width(shown)) / 2;
        int ty = y + (h - font.lineHeight) / 2;
        g.drawString(font, shown, tx, ty, textColor, false);
    }

    /** 绘制带语义底色的高对比微强调按钮（如缺料书签/危险清除操作）。 */
    public static void drawTintedButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                        String label, boolean hover, int bg, int hoverBg, int border, int textColor) {
        int r = Math.min(5, h / 3);
        drawRoundedCard(g, x, y, w, h, r, hover ? hoverBg : bg, border);
        String shown = ellipsize(font, label, Math.max(8, w - 6));
        int tx = x + (w - font.width(shown)) / 2;
        int ty = y + (h - font.lineHeight) / 2;
        g.drawString(font, shown, tx, ty, textColor, false);
    }

    /** 绘制蜂蜜琥珀金圆角主 CTA 按钮。 */
    public static void drawPrimaryButton(GuiGraphics g, Font font, int x, int y, int w, int h,
                                         String label, boolean hover, boolean enabled) {
        int r = Math.min(6, h / 3);
        if (!enabled) {
            drawRoundedCard(g, x, y, w, h, r, DISABLED_BG, BORDER_MAIN);
            String shown = ellipsize(font, label, Math.max(8, w - 8));
            g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, DISABLED_TEXT, false);
            return;
        }
        fillRoundedRect(g, x, y + 1, w, h, r, 0x389A440C);
        int top = hover ? PRIMARY_HOVER_TOP : PRIMARY_TOP;
        int bot = hover ? PRIMARY_HOVER_BOT : PRIMARY_BOTTOM;
        fillRoundedRect(g, x, y, w, h, r, 0xFF9E440C);
        fillRoundedGradient(g, x + 1, y + 1, w - 2, h - 2, Math.max(1, r - 1), top, bot);
        g.fill(x + r, y + 1, x + w - r, y + 2, 0x66FFFFFF);
        String shown = ellipsize(font, label, Math.max(8, w - 8));
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - font.lineHeight) / 2, TEXT_WHITE, false);
    }

    /** 绘制全圆角胶囊标签。 */
    public static int drawPill(GuiGraphics g, Font font, int x, int y, String text, int bg, int border, int textColor) {
        int tw = font.width(text);
        int w = tw + 10;
        int h = 13;
        drawRoundedCard(g, x, y, w, h, 6, bg, border);
        g.drawString(font, text, x + 5, y + 2, textColor, false);
        return w;
    }

    /** 绘制暖色圆角复选框开关。 */
    public static void drawCheckbox(GuiGraphics g, int x, int y, boolean checked, boolean hover) {
        int size = 12;
        int bg = checked ? PRIMARY_TOP : (hover ? HOVER_SOFT_BG : CARD_BG);
        int border = checked ? 0xFFA4470C : (hover ? BORDER_FOCUS : BORDER_OUTER);
        drawRoundedCard(g, x, y, size, size, 3, bg, border);
        if (checked) {
            g.fill(x + 3, y + 6, x + 5, y + 9, TEXT_WHITE);
            g.fill(x + 5, y + 7, x + 7, y + 9, TEXT_WHITE);
            g.fill(x + 6, y + 5, x + 9, y + 7, TEXT_WHITE);
            g.fill(x + 8, y + 3, x + 10, y + 5, TEXT_WHITE);
        }
    }

    /** 绘制暖金圆角双输入汇流轮椅规划器徽标。 */
    public static void drawWarmEmblem(GuiGraphics g, int x, int y, int size) {
        fillRoundedRect(g, x, y, size, size, 5, 0xFFEA9636);
        fillRoundedGradient(g, x + 1, y + 1, size - 2, size - 2, 4, 0xFFF7B55C, 0xFFC55710);
        int m = size / 2;
        g.fill(x + 3, y + 4, x + m, y + 5, 0xF0FFFFFF);
        g.fill(x + 3, y + size - 5, x + m, y + size - 4, 0xF0FFFFFF);
        g.fill(x + m - 1, y + 4, x + m, y + size - 4, 0xF0FFFFFF);
        g.fill(x + m, y + m - 1, x + size - 5, y + m + 1, 0xF0FFFFFF);
        g.fill(x + 2, y + 3, x + 5, y + 6, 0xFFFFF7ED);
        g.fill(x + 2, y + size - 6, x + 5, y + size - 3, 0xFFFFF7ED);
        g.fill(x + size - 6, y + m - 2, x + size - 2, y + m + 2, 0xFFFFFFFF);
        g.fill(x + size - 5, y + m - 1, x + size - 3, y + m + 1, 0xFFD97706);
    }

    /** 绘制暖石制图点阵画布背景。 */
    public static void drawDotGrid(GuiGraphics g, int x, int y, int w, int h, float offsetX, float offsetY, int spacing) {
        g.fill(x, y, x + w, y + h, CANVAS_BG);
        int step = Math.max(10, spacing);
        int startX = x + (((int) Math.floor(offsetX) % step) + step) % step;
        int startY = y + (((int) Math.floor(offsetY) % step) + step) % step;
        for (int gx = startX; gx < x + w; gx += step) {
            for (int gy = startY; gy < y + h; gy += step) {
                g.fill(gx, gy, gx + 1, gy + 1, CANVAS_DOT);
            }
        }
    }

    /** 绘制放射状合成树的淡色同心引导环。 */
    public static void drawRingOutline(GuiGraphics g, float cx, float cy, float radius, int argb) {
        if (radius < 12.0F || (argb >>> 24) == 0) return;
        int segments = Math.clamp((int) (radius * 0.55F), 36, 160);
        for (int i = 0; i < segments; i++) {
            double a = (Math.PI * 2.0D * i) / segments;
            int px = Math.round(cx + (float) (Math.cos(a) * radius));
            int py = Math.round(cy + (float) (Math.sin(a) * radius));
            g.fill(px, py, px + 1, py + 1, argb);
        }
    }

    /** 绘制圆角细滚动条。 */
    public static void drawScrollbar(GuiGraphics g, int x, int y, int h, int contentHeight, int viewHeight, int scrollY) {
        if (contentHeight <= viewHeight || h <= 8) return;
        fillRoundedRect(g, x, y, 4, h, 2, 0xFFE3D4C0);
        int thumbH = Math.max(18, (int) ((long) h * viewHeight / contentHeight));
        int maxScroll = Math.max(1, contentHeight - viewHeight);
        int thumbY = y + (int) ((long) (h - thumbH) * Math.clamp(scrollY, 0, maxScroll) / maxScroll);
        fillRoundedRect(g, x, thumbY, 4, thumbH, 2, 0xFFAD8F70);
    }

    /** 安全渲染任意 AEKey 图标（支持物品、流体、Mekanism 化学品与 AppliedFlux FE），隔离光照与矩阵。 */
    public static void drawKeyIcon(GuiGraphics g, AEKey key, int x, int y, int size) {
        if (key == null) return;
        Minecraft mc = Minecraft.getInstance();
        g.pose().pushPose();
        try {
            g.pose().translate(x, y, 0.0F);
            if (size != 16) {
                float scale = size / 16.0F;
                g.pose().scale(scale, scale, 1.0F);
            }
            Lighting.setupFor3DItems();
            AEKeyRendering.drawInGui(mc, g, 0, 0, key);
        } catch (Throwable ignored) {
            fillRoundedRect(g, 0, 0, 16, 16, 3, ACTIVE_SOFT_BG);
        } finally {
            g.pose().popPose();
            resetRenderState();
        }
    }

    /** 绘制自顶向下平滑三次贝塞尔连线（可选流动虚线动画用于缺料/循环路径）。 */
    public static void drawBezierEdge(GuiGraphics g, float x1, float y1, float x2, float y2,
                                      int argb, float thickness, boolean dashed, float phase) {
        float midY = (y1 + y2) * 0.5F;
        drawCubicEdge(g, x1, y1, x1, midY, x2, midY, x2, y2, argb, thickness, dashed, phase);
    }

    /** 绘制放射状平滑连线（沿父→子径向平滑过渡并带终点圆点）。 */
    public static void drawRadialEdge(GuiGraphics g, float x1, float y1, float x2, float y2,
                                      float rootX, float rootY,
                                      int argb, float thickness, boolean dashed, float phase) {
        float vx = x2 - x1;
        float vy = y2 - y1;
        float dist = (float) Math.hypot(vx, vy);
        if (dist < 1.0F) return;

        // 起点沿从圆心向外方向推演控制点，终点沿逆向收束，形成优雅的放射弧线
        float r1x = x1 - rootX;
        float r1y = y1 - rootY;
        float r1Len = (float) Math.hypot(r1x, r1y);
        float c1x;
        float c1y;
        if (r1Len > 1.0F) {
            float pull = dist * 0.34F;
            c1x = x1 + (r1x / r1Len) * pull;
            c1y = y1 + (r1y / r1Len) * pull;
        } else {
            c1x = x1 + vx * 0.35F;
            c1y = y1 + vy * 0.35F;
        }
        float c2x = x2 - vx * 0.30F;
        float c2y = y2 - vy * 0.30F;
        drawCubicEdge(g, x1, y1, c1x, c1y, c2x, c2y, x2, y2, argb, thickness, dashed, phase);
    }

    private static void drawCubicEdge(GuiGraphics g,
                                      float x1, float y1, float c1x, float c1y,
                                      float c2x, float c2y, float x2, float y2,
                                      int argb, float thickness, boolean dashed, float phase) {
        int steps = 16;
        float prevX = x1;
        float prevY = y1;
        float accum = 0.0F;
        for (int i = 1; i <= steps; i++) {
            float t = (float) i / steps;
            float u = 1.0F - t;
            float cx = u * u * u * x1 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x2;
            float cy = u * u * u * y1 + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y2;
            float dx = cx - prevX;
            float dy = cy - prevY;
            float segLen = (float) Math.hypot(dx, dy);
            boolean drawSeg = !dashed || (((int) ((accum + phase) / 5.0F)) & 1) == 0;
            if (drawSeg) {
                drawThickSegment(g, prevX, prevY, cx, cy, thickness, argb);
            }
            accum += segLen;
            prevX = cx;
            prevY = cy;
        }
        int rx = Math.round(x2);
        int ry = Math.round(y2);
        fillRoundedRect(g, rx - 2, ry - 2, 4, 4, 2, argb);
    }

    private static void drawThickSegment(GuiGraphics g, float x0, float y0, float x1, float y1, float thickness, int argb) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        int samples = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        int r = Math.max(1, Math.round(thickness));
        int half = r / 2;
        for (int i = 0; i <= samples; i++) {
            int px = Math.round(x0 + dx * i / samples);
            int py = Math.round(y0 + dy * i / samples);
            g.fill(px - half, py - half, px - half + r, py - half + r, argb);
        }
    }

    private static int lerpColor(int a, int b, float t) {
        float k = Math.clamp(t, 0.0F, 1.0F);
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int ca = Math.round(aa + (ba - aa) * k);
        int cr = Math.round(ar + (br - ar) * k);
        int cg = Math.round(ag + (bg - ag) * k);
        int cb = Math.round(ab + (bb - ab) * k);
        return (ca << 24) | (cr << 16) | (cg << 8) | cb;
    }

    public static int withAlpha(int rgbOrArgb, int alpha0to255) {
        return ((Math.clamp(alpha0to255, 0, 255)) << 24) | (rgbOrArgb & 0x00FFFFFF);
    }

    public static String ellipsize(Font font, String text, int maxWidth) {
        if (text == null) return "";
        if (maxWidth <= 6) return "";
        if (font.width(text) <= maxWidth) return text;
        int ellW = font.width("…");
        if (maxWidth <= ellW) return "…";
        return font.plainSubstrByWidth(text, maxWidth - ellW) + "…";
    }

    public static boolean inRect(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    public static void drawHoverTooltip(GuiGraphics g, Font font, int mouseX, int mouseY, Component... lines) {
        if (lines == null || lines.length == 0) return;
        g.renderComponentTooltip(font, java.util.List.of(lines), mouseX, mouseY);
    }
}
