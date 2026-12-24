package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import com.dianzhong.lunyi.compat.ae2.planner.PlannerDiagnostics;
import com.dianzhong.lunyi.compat.ae2.planner.StockReservePolicy;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 右侧滑出节点详情抽屉（高对比版）：
 * 展示任意节点完整精度的数量明细、样板来源、中文诊断原因与快捷动作
 * （JEI 书签实时切换 / 查看配方 / 查看用途 / 树中定位 / 复制 ID / 设为全局保留原料）。
 */
public final class NodeInspectorPanel {
    private @Nullable TreeNode node;
    private int scrollY = 0;
    private int contentHeight = 0;

    private final Runnable onClose;
    private final Runnable onReserveChanged;
    private final Consumer<TreeNode> onLocateInTree;
    private final Consumer<String> onToast;

    private record Btn(int x, int y, int w, int h, Runnable action) {}
    private final List<Btn> buttons = new ArrayList<>();
    private final List<Btn> headerBtns = new ArrayList<>();
    private int iconBoxX;
    private int iconBoxY;
    private int iconBoxW;
    private int iconBoxH;

    public NodeInspectorPanel(Runnable onClose, Runnable onReserveChanged,
                              Consumer<TreeNode> onLocateInTree, Consumer<String> onToast) {
        this.onClose = onClose;
        this.onReserveChanged = onReserveChanged;
        this.onLocateInTree = onLocateInTree;
        this.onToast = onToast;
    }

    public void setNode(@Nullable TreeNode node) {
        this.node = node;
        this.scrollY = 0;
    }

    public @Nullable TreeNode getNode() {
        return node;
    }

    public boolean isVisible() {
        return node != null;
    }

    public @Nullable PlannerJeiBridge.HoveredKeyBounds hoveredKeyBounds(int mx, int my) {
        if (node == null) return null;
        if (iconBoxW > 0 && LunyiPlannerPalette.inRect(mx, my, iconBoxX, iconBoxY, iconBoxW, iconBoxH)) {
            return new PlannerJeiBridge.HoveredKeyBounds(node.key(), iconBoxX, iconBoxY, iconBoxW, iconBoxH);
        }
        return null;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY) {
        if (node == null) return;
        buttons.clear();
        headerBtns.clear();

        boolean glass = LunyiPlannerPalette.isGlass();
        // 左侧投影 + 抽屉底 + 精细分隔线
        LunyiPlannerPalette.fillRectF(g, x - 6.0F, y, x, y + h, glass ? 0x18020814 : 0x1026160A);
        LunyiPlannerPalette.fillRectF(g, x - 3.5F, y, x, y + h, glass ? 0x28020814 : 0x1A26160A);
        LunyiPlannerPalette.fillRectF(g, x - 1.5F, y, x, y + h, glass ? 0x38020814 : 0x2626160A);
        LunyiPlannerPalette.fillRectF(g, x, y, x + w, y + h, glass ? 0xCC0D1B2E : LunyiPlannerPalette.CARD_BG);
        LunyiPlannerPalette.drawHairlineV(g, x, y, y + h, LunyiPlannerPalette.borderOuter());

        // 抽屉顶栏
        int topH = 22;
        if (glass) {
            LunyiPlannerPalette.fillGradientF(g, x + LunyiPlannerPalette.hairlineWidth(), y, x + w, y + topH,
                    0xCC0C1C32, 0xCC112640);
            LunyiPlannerPalette.drawHairlineH(g, x + LunyiPlannerPalette.hairlineWidth(),
                    y + topH - LunyiPlannerPalette.hairlineWidth(), x + w, 0x667CC8F8);
        } else {
            LunyiPlannerPalette.fillGradientF(g, x + LunyiPlannerPalette.hairlineWidth(), y, x + w, y + topH,
                    LunyiPlannerPalette.HEADER_TOP, LunyiPlannerPalette.HEADER_BOTTOM);
            LunyiPlannerPalette.drawHairlineH(g, x + LunyiPlannerPalette.hairlineWidth(),
                    y + topH - LunyiPlannerPalette.hairlineWidth(), x + w, 0xFF1A120C);
        }
        g.drawString(font, "节点详情", x + 8, y + 7, LunyiPlannerPalette.headerText(), false);

        int cx = x + w - 19;
        boolean hoverClose = LunyiPlannerPalette.inRect(mouseX, mouseY, cx, y + 3, 15, 15);
        LunyiPlannerPalette.drawHeaderButton(g, font, cx, y + 3, 15, 15, "✕", hoverClose, false);
        headerBtns.add(new Btn(cx, y + 3, 15, 15, onClose));

        // 滚动内容区
        int bodyY = y + topH;
        int bodyH = Math.max(20, h - topH);
        g.enableScissor(x + 1, bodyY, x + w, y + h);

        int pad = 8;
        int iw = w - pad * 2 - 4;
        int curY = bodyY + 8 - scrollY;

        // 物品头
        var st = LunyiPlannerPalette.forStatus(node.status());
        this.iconBoxX = x + pad;
        this.iconBoxY = curY;
        this.iconBoxW = iw;
        this.iconBoxH = 34;
        LunyiPlannerPalette.drawCard(g, x + pad, curY, 26, 26, glass ? 0x5512263C : 0xFFFFF8EE, st.border());
        LunyiPlannerPalette.drawKeyIcon(g, node.key(), x + pad + 5, curY + 5, 16);
        String dispName = node.key().getDisplayName().getString();
        String itemId = String.valueOf(node.key().getId());
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, dispName, iw - 32),
                x + pad + 32, curY + 1, LunyiPlannerPalette.textPrimary(), false);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, itemId, iw - 32),
                x + pad + 32, curY + 11, LunyiPlannerPalette.textMuted(), false);
        LunyiPlannerPalette.drawPill(g, font, x + pad + 32, curY + 21, node.status().displayName(),
                st.badgeBg(), st.border(), st.text());
        curY += 38;

        // 精确数量明细表
        int rows = 3 + (node.missingAmount().signum() > 0 ? 1 : 0) + (node.surplusAmount().signum() > 0 ? 1 : 0);
        int tblH = rows * 13 + 10;
        LunyiPlannerPalette.drawCard(g, x + pad, curY, iw, tblH,
                glass ? 0x62112238 : 0xFFF7EFE4, LunyiPlannerPalette.borderMain());
        int ty = curY + 5;
        drawMetricRow(g, font, x + pad + 6, ty, iw - 12, "精确总需求",
                QuantityExprParser.formatFull(node.totalNeed()), LunyiPlannerPalette.textPrimary());
        ty += 13;
        drawMetricRow(g, font, x + pad + 6, ty, iw - 12, "从库存提取",
                node.status() == NodeStatus.INFINITE
                        ? "∞ 无限直供" : QuantityExprParser.formatFull(node.fromStock()), LunyiPlannerPalette.positiveText());
        ty += 13;
        drawMetricRow(g, font, x + pad + 6, ty, iw - 12, "需要新合成",
                QuantityExprParser.formatFull(node.toCraft()), LunyiPlannerPalette.accentText());
        ty += 13;
        if (node.missingAmount().signum() > 0) {
            drawMetricRow(g, font, x + pad + 6, ty, iw - 12, "缺少数量",
                    QuantityExprParser.formatFull(node.missingAmount()), LunyiPlannerPalette.negativeText());
            ty += 13;
        }
        if (node.surplusAmount().signum() > 0) {
            drawMetricRow(g, font, x + pad + 6, ty, iw - 12, "多余返还",
                    "+" + QuantityExprParser.formatFull(node.surplusAmount()), LunyiPlannerPalette.activeSoftText());
        }
        curY += tblH + 8;

        // 样板与说明卡片
        List<String> noteLines = wrapLines(font, node.diagnosticNote(), iw - 12);
        int infoH = 44 + (noteLines.isEmpty() ? 0 : noteLines.size() * 10 + 6);
        LunyiPlannerPalette.drawCard(g, x + pad, curY, iw, infoH, LunyiPlannerPalette.cardSoftBg(), LunyiPlannerPalette.borderMain());
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, "方式：" + node.patternSummary(), iw - 12),
                x + pad + 6, curY + 6, LunyiPlannerPalette.textSecondary(), false);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, "来源：" + node.providerLabel(), iw - 12),
                x + pad + 6, curY + 18, LunyiPlannerPalette.textSecondary(), false);
        boolean ok = "OK".equalsIgnoreCase(node.validationCode());
        g.drawString(font, "校验：" + PlannerDiagnostics.validationBadge(node.validationCode()),
                x + pad + 6, curY + 30, ok ? LunyiPlannerPalette.positiveText() : (glass ? 0xFFFDBA74 : 0xFF9C2E06), false);
        int ny = curY + 43;
        for (String line : noteLines) {
            g.drawString(font, line, x + pad + 6, ny, st.text(), false);
            ny += 10;
        }
        curY += infoH + 8;

        // 快捷操作按钮
        g.drawString(font, "快捷操作", x + pad, curY, LunyiPlannerPalette.textPrimary(), false);
        curY += 12;

        boolean inBody = mouseX >= x + 1 && mouseX < x + w && mouseY >= bodyY && mouseY < y + h;
        if (PlannerJeiBridge.isAvailable()) {
            boolean bookmarked = PlannerJeiBridge.isBookmarked(node.key());
            boolean bmHov = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, x + pad, curY, iw, 18);
            String bmLbl = bookmarked ? "★ 已在 JEI 书签（点击移出）" : "☆ 加入 JEI 书签 (A)";
            if (bookmarked) {
                LunyiPlannerPalette.drawTintedButton(g, font, x + pad, curY, iw, 18, bmLbl, bmHov,
                        LunyiPlannerPalette.bookmarkGoldBg(), glass ? 0x887A5610 : 0xFFFDE68A,
                        LunyiPlannerPalette.bookmarkGold(), glass ? 0xFFFDE047 : 0xFF8C3F05);
            } else {
                LunyiPlannerPalette.drawPrimaryButton(g, font, x + pad, curY, iw, 18, bmLbl, bmHov, true);
            }
            buttons.add(new Btn(x + pad, curY, iw, 18, () -> {
                var res = PlannerJeiBridge.toggleBookmark(node.key());
                switch (res) {
                    case ADDED -> onToast.accept("★ 已加入 JEI 书签：「" + dispName + "」");
                    case REMOVED -> onToast.accept("☆ 已从 JEI 书签移出：「" + dispName + "」");
                    case UNSUPPORTED -> onToast.accept("当前 JEI 版本暂不支持自动修改书签");
                }
            }));
            curY += 21;

            int halfW = (iw - 4) / 2;
            drawActionBtn(g, font, x + pad, curY, halfW, "JEI 配方 (R)", mouseX, mouseY, inBody, () -> {
                if (!PlannerJeiBridge.showRecipes(node.key())) {
                    onToast.accept("未在 JEI 中找到「" + dispName + "」的合成配方");
                }
            });
            drawActionBtn(g, font, x + pad + halfW + 4, curY, iw - halfW - 4, "JEI 用途 (U)", mouseX, mouseY, inBody, () -> {
                if (!PlannerJeiBridge.showUses(node.key())) {
                    onToast.accept("未在 JEI 中找到「" + dispName + "」的用途");
                }
            });
            curY += 21;
        }

        int halfW = (iw - 4) / 2;
        drawActionBtn(g, font, x + pad, curY, halfW, "在树中定位", mouseX, mouseY, inBody, () -> onLocateInTree.accept(node));
        drawActionBtn(g, font, x + pad + halfW + 4, curY, iw - halfW - 4, "复制 ID", mouseX, mouseY, inBody, () -> {
            boolean copied = PlannerJeiBridge.copyToClipboard(itemId);
            onToast.accept(copied ? "已复制 ID：" + itemId : "复制失败");
        });
        curY += 21;

        String reserveKey = StockReservePolicy.keyFor(node.key());
        boolean reserved = ClientSettings.plannerGlobalReserves.containsKey(reserveKey);
        String resLabel = reserved ? "取消全局保留原料 (已保护)" : "设为全局保留原料 (留 64)";
        drawActionBtn(g, font, x + pad, curY, iw, resLabel, mouseX, mouseY, inBody, () -> {
            ClientSettings.toggleGlobalReserve(reserveKey, 64L);
            boolean now = ClientSettings.plannerGlobalReserves.containsKey(reserveKey);
            if (now) {
                ClientSettings.plannerReserveMode = "global";
                ClientSettings.save();
            } else if (ClientSettings.plannerGlobalReserves.isEmpty()
                    && "global".equals(ClientSettings.plannerReserveMode)) {
                ClientSettings.plannerReserveMode = "none";
                ClientSettings.save();
            }
            onToast.accept(now ? "已保护「" + dispName + "」（全局保留 64）" : "已取消「" + dispName + "」的全局保留");
            onReserveChanged.run();
        });
        curY += 26;

        contentHeight = (curY + scrollY) - bodyY;
        scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - bodyH));
        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 5, bodyY + 4, bodyH - 8, contentHeight, bodyH, scrollY);
    }

    private void drawMetricRow(GuiGraphics g, Font font, int x, int y, int w, String label, String val, int valColor) {
        g.drawString(font, label, x, y, LunyiPlannerPalette.textSecondary(), false);
        String shown = LunyiPlannerPalette.ellipsize(font, val, Math.max(24, w - font.width(label) - 6));
        g.drawString(font, shown, x + w - font.width(shown), y, valColor, false);
    }

    private void drawActionBtn(GuiGraphics g, Font font, int x, int y, int w, String label,
                               int mouseX, int mouseY, boolean inBody, Runnable action) {
        boolean hover = inBody && LunyiPlannerPalette.inRect(mouseX, mouseY, x, y, w, 18);
        LunyiPlannerPalette.drawSoftButton(g, font, x, y, w, 18, label, hover, false, true);
        buttons.add(new Btn(x, y, w, 18, action));
    }

    private static List<String> wrapLines(Font font, @Nullable String text, int maxW) {
        if (text == null || text.isBlank() || maxW < 20) return List.of();
        List<String> lines = new ArrayList<>();
        String rem = text.trim();
        while (!rem.isEmpty() && lines.size() < 6) {
            String part = font.plainSubstrByWidth(rem, maxW);
            if (part.isEmpty()) break;
            lines.add(part);
            rem = rem.substring(part.length()).trim();
        }
        return lines;
    }

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (node == null || button != 0 || !LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) {
            return false;
        }
        for (Btn b : headerBtns) {
            if (LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                b.action().run();
                return true;
            }
        }
        if (my >= y + 22 && my < y + h) {
            for (Btn b : buttons) {
                if (LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                    b.action().run();
                    return true;
                }
            }
        }
        return true;
    }

    public boolean mouseScrolled(double mx, double my, double dy, int x, int y, int w, int h) {
        if (node == null || dy == 0 || !LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return false;
        int bodyH = Math.max(20, h - 22);
        if (contentHeight <= bodyH) return true;
        scrollY = Math.clamp(scrollY - (int) (dy * 16), 0, contentHeight - bodyH);
        return true;
    }
}
