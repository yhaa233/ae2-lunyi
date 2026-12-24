package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.ByproductEntry;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.CycleSummary;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import com.dianzhong.lunyi.compat.ae2.planner.PlannerDiagnostics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 子视图 3：循环增殖求解、样板校验与缺料排查、副产物与余量回流面板。
 * 每条缺料/异常行均提供一键 JEI 书签（★/☆）、直查 JEI 配方与在合成树中定位按钮。
 */
public final class LoopsDiagnosticsView {
    private CraftTreeSnapshot snapshot;
    private final Consumer<TreeNode> onSelectNode;
    private final Consumer<TreeNode> onLocateNode;
    private final Consumer<String> onToast;
    private int scrollY = 0;
    private int contentHeight = 0;

    private record RowClick(int x, int y, int w, int h, TreeNode node) {}
    private record ActionBtn(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<RowClick> rowClicks = new ArrayList<>();
    private final List<ActionBtn> actionBtns = new ArrayList<>();

    public LoopsDiagnosticsView(CraftTreeSnapshot snapshot, Consumer<TreeNode> onSelectNode,
                                Consumer<TreeNode> onLocateNode, Consumer<String> onToast) {
        this.snapshot = snapshot;
        this.onSelectNode = onSelectNode;
        this.onLocateNode = onLocateNode;
        this.onToast = onToast;
    }

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.scrollY = 0;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY) {
        rowClicks.clear();
        actionBtns.clear();
        boolean glass = LunyiPlannerPalette.isGlass();
        LunyiPlannerPalette.fillRectF(g, x, y, x + w, y + h, LunyiPlannerPalette.canvasBg());

        List<TreeNode> errors = new ArrayList<>();
        List<TreeNode> missing = new ArrayList<>();
        for (TreeNode n : snapshot.nodes()) {
            if (n.status() == NodeStatus.ERROR) errors.add(n);
            else if (n.status() == NodeStatus.MISSING) missing.add(n);
        }

        g.enableScissor(x, y, x + w, y + h);
        int pad = 8;
        int innerW = w - pad * 2 - 6;
        int curY = y + pad - scrollY;
        boolean inVp = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        boolean jeiOk = PlannerJeiBridge.isAvailable();

        // 卡片 1：样板校验与缺料排查
        int issueCount = errors.size() + missing.size();
        int card1H = issueCount == 0 ? 48 : (28 + issueCount * 32 + 6);
        LunyiPlannerPalette.drawElevatedCardF(g, x + pad, curY, innerW, card1H, 6.5F,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        LunyiPlannerPalette.fillCircle(g, x + pad + 10.5F, curY + 12.0F, 3.0F,
                issueCount > 0 ? (glass ? 0xFFFB7185 : 0xFFD92D20) : (glass ? 0xFF34D399 : 0xFF228B57));
        g.drawString(font, "样板校验与缺料排查", x + pad + 17, curY + 8,
                issueCount > 0 ? LunyiPlannerPalette.negativeText() : LunyiPlannerPalette.positiveText(), false);
        String issueBadge = issueCount > 0 ? (issueCount + " 项") : "全部正常";
        int badgeW = font.width(issueBadge) + 10;
        int badgeX = x + pad + innerW - badgeW - 8;
        LunyiPlannerPalette.drawPill(g, font, badgeX, curY + 6,
                issueBadge,
                issueCount > 0 ? (glass ? 0x666E1A26 : 0xFFFCD8D8) : (glass ? 0x55104B3A : 0xFFD5F5E3),
                issueCount > 0 ? (glass ? 0xCCF87171 : 0xFFDC3D3D) : (glass ? 0xAA34D399 : 0xFF399E6B),
                issueCount > 0 ? LunyiPlannerPalette.negativeText() : LunyiPlannerPalette.positiveText());

        int ry = curY + 25;
        if (issueCount == 0) {
            LunyiPlannerPalette.drawCard(g, x + pad + 8, ry, innerW - 16, 18,
                    glass ? 0x550D2C25 : 0xFFF4FCF7, glass ? 0xAA34D399 : 0xFF399E6B);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, "所有样板均已通过核验，且所需材料或无限元件全部充足。", innerW - 28),
                    x + pad + 14, ry + 5, LunyiPlannerPalette.positiveText(), false);
        } else {
            for (TreeNode err : errors) {
                renderIssueRow(g, font, x + pad + 8, ry, innerW - 16, err, true, inVp, jeiOk, mouseX, mouseY);
                ry += 32;
            }
            for (TreeNode miss : missing) {
                renderIssueRow(g, font, x + pad + 8, ry, innerW - 16, miss, false, inVp, jeiOk, mouseX, mouseY);
                ry += 32;
            }
        }
        curY += card1H + 8;

        // 卡片 2：循环与增殖配方求解
        List<CycleSummary> cycles = snapshot.cycles();
        int card2H = cycles.isEmpty() ? 44 : (28 + cycles.size() * 36 + 6);
        LunyiPlannerPalette.drawElevatedCardF(g, x + pad, curY, innerW, card2H, 6.5F,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        LunyiPlannerPalette.fillCircle(g, x + pad + 10.5F, curY + 12.0F, 3.0F, glass ? 0xFFE879F9 : 0xFF9E2B6B);
        int cycTxt = glass ? 0xFFF0ABFC : 0xFF781F50;
        g.drawString(font, "自增殖与循环配方求解", x + pad + 17, curY + 8, cycTxt, false);
        String cycBadge = cycles.size() + " 组";
        LunyiPlannerPalette.drawPill(g, font, x + pad + innerW - font.width(cycBadge) - 18, curY + 6,
                cycBadge, glass ? 0x55581C6E : 0xFFF9D8EA, glass ? 0xAAE879F9 : 0xFFA83E78, cycTxt);

        int cy = curY + 24;
        if (cycles.isEmpty()) {
            g.drawString(font, "本次下单没有涉及需要借种子的循环增殖配方。", x + pad + 12, cy + 4,
                    LunyiPlannerPalette.textMuted(), false);
        } else {
            for (CycleSummary c : cycles) {
                LunyiPlannerPalette.drawCard(g, x + pad + 8, cy, innerW - 16, 32,
                        glass ? 0x602D143B : 0xFFFDF3F8, glass ? 0xAAE879F9 : 0xFFA83E78);
                String rounds = "执行 " + QuantityExprParser.formatCompact(c.totalRounds()) + " 轮";
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, c.formulaText(), innerW - font.width(rounds) - 34),
                        x + pad + 14, cy + 5, cycTxt, false);
                g.drawString(font, rounds, x + pad + innerW - 14 - font.width(rounds), cy + 5, cycTxt, false);
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, c.seedSourceNote(), innerW - 28),
                        x + pad + 14, cy + 18, LunyiPlannerPalette.textSecondary(), false);
                cy += 36;
            }
        }
        curY += card2H + 8;

        // 卡片 3：副产物与多余成品回流
        List<ByproductEntry> bps = snapshot.byproducts();
        int rowsBp = bps.isEmpty() ? 1 : (bps.size() + 1) / 2;
        int card3H = 28 + rowsBp * 22 + 8;
        LunyiPlannerPalette.drawElevatedCard(g, x + pad, curY, innerW, card3H, 6,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        g.drawString(font, "副产物与多余成品回流", x + pad + 10, curY + 8, LunyiPlannerPalette.textPrimary(), false);
        String bpHint = "合成后自动返还 ME";
        if (innerW > 200) {
            g.drawString(font, bpHint, x + pad + innerW - font.width(bpHint) - 10, curY + 8, LunyiPlannerPalette.textMuted(), false);
        }

        int by = curY + 24;
        if (bps.isEmpty()) {
            g.drawString(font, "本次下单没有额外副产物或批次余量。", x + pad + 12, by + 4,
                    LunyiPlannerPalette.textMuted(), false);
        } else {
            int colW = (innerW - 22) / 2;
            for (int i = 0; i < bps.size(); i++) {
                ByproductEntry bp = bps.get(i);
                int col = i % 2;
                int row = i / 2;
                int bx = x + pad + 8 + col * (colW + 6);
                int bRowY = by + row * 22;
                LunyiPlannerPalette.drawCard(g, bx, bRowY, colW, 18,
                        bp.isBatchRemainder() ? (glass ? 0x5512263C : 0xFFFAF4EB) : (glass ? 0x55103452 : 0xFFFFF7E8),
                        bp.isBatchRemainder() ? LunyiPlannerPalette.borderMain() : (glass ? 0xAA38BDF8 : 0xFFD68D33));
                String prefix = bp.isBatchRemainder() ? "余量：" : "副产：";
                String label = prefix + bp.key().getDisplayName().getString()
                        + " +" + QuantityExprParser.formatCompact(bp.amount());
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, label, colW - 10),
                        bx + 5, bRowY + 5, bp.isBatchRemainder() ? LunyiPlannerPalette.textPrimary() : LunyiPlannerPalette.accentText(), false);
            }
        }
        curY += card3H + pad;
        contentHeight = (curY + scrollY) - y;
        scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - h));
        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 6, y + 4, h - 8, contentHeight, h, scrollY);
    }

    private void renderIssueRow(GuiGraphics g, Font font, int rx, int ry, int rw, TreeNode node,
                                boolean isError, boolean inVp, boolean jeiOk, int mouseX, int mouseY) {
        boolean glass = LunyiPlannerPalette.isGlass();
        boolean hov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, rx, ry, rw, 28);
        int bg = isError ? (glass ? 0x6E3B1D0F : 0xFFFFF5EE) : (glass ? 0x723B131B : 0xFFFFF5F5);
        int bd = hov ? LunyiPlannerPalette.borderFocus()
                : (isError ? (glass ? 0xCCFB923C : 0xFFDC4D12) : (glass ? 0xCCF87171 : 0xFFDC3D3D));
        int accent = isError ? (glass ? 0xFFFB923C : 0xFFE0480D) : (glass ? 0xFFFB7185 : 0xFFD92D20);
        int txtCol = isError ? (glass ? 0xFFFDBA74 : 0xFF9C2E06) : LunyiPlannerPalette.negativeText();

        LunyiPlannerPalette.drawRoundedCardF(g, rx, ry, rw, 28.0F, 5.5F, bg, bd);
        LunyiPlannerPalette.drawRoundedAccentBar(g, rx + 2.0F, ry + 3.5F, 2.4F, 21.0F, accent);

        // 物品图标
        LunyiPlannerPalette.drawKeyIcon(g, node.key(), rx + 7, ry + 6, 16);

        // 右侧快捷操作按钮：★ 书签 / 配方 / 定位
        int rightX = rx + rw - 4;
        int locW = 28;
        int locX = rightX - locW;
        boolean locHov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, locX, ry + 6, locW, 16);
        LunyiPlannerPalette.drawSoftButton(g, font, locX, ry + 6, locW, 16, "定位", locHov, false, true);
        actionBtns.add(new ActionBtn(locX, ry + 6, locW, 16, () -> onLocateNode.accept(node), "在合成树中居中定位该节点"));
        rightX = locX - 3;

        if (jeiOk) {
            int recW = 28;
            int recX = rightX - recW;
            boolean recHov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, recX, ry + 6, recW, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, recX, ry + 6, recW, 16, "配方", recHov, false, true);
            actionBtns.add(new ActionBtn(recX, ry + 6, recW, 16, () -> {
                if (!PlannerJeiBridge.showRecipes(node.key())) {
                    onToast.accept("未在 JEI 中找到「" + node.key().getDisplayName().getString() + "」的合成配方");
                }
            }, "查看 JEI 合成配方 (R)"));
            rightX = recX - 3;

            boolean bookmarked = PlannerJeiBridge.isBookmarked(node.key());
            int bmW = 18;
            int bmX = rightX - bmW;
            boolean bmHov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, bmX, ry + 6, bmW, 16);
            LunyiPlannerPalette.drawTintedButton(g, font, bmX, ry + 6, bmW, 16, bookmarked ? "★" : "☆", bmHov,
                    bookmarked ? LunyiPlannerPalette.bookmarkGoldBg() : (glass ? 0x481B314C : 0xFFFFFFFF),
                    glass ? 0x7736547A : 0xFFFDE68A,
                    bookmarked ? LunyiPlannerPalette.bookmarkGold() : LunyiPlannerPalette.borderMain(),
                    bookmarked ? (glass ? 0xFFFDE047 : 0xFFB45309) : LunyiPlannerPalette.textSecondary());
            actionBtns.add(new ActionBtn(bmX, ry + 6, bmW, 16, () -> toggleBookmark(node.key()),
                    bookmarked ? "点击从 JEI 书签移出" : "点击加入 JEI 书签 (A)"));
            rightX = bmX - 5;
        }

        int textX = rx + 26;
        int textMaxW = Math.max(30, rightX - textX);
        String name = node.key().getDisplayName().getString();
        String badge = isError
                ? PlannerDiagnostics.validationBadge(node.validationCode())
                : ("缺 " + QuantityExprParser.formatCompact(node.missingAmount()));
        int bw = font.width(badge);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, Math.max(20, textMaxW - bw - 6)),
                textX, ry + 4, txtCol, false);
        g.drawString(font, badge, rightX - bw, ry + 4, txtCol, false);

        String sub = isError
                ? (node.diagnosticNote().isBlank() ? PlannerDiagnostics.humanizeReason(node.validationCode()) : node.diagnosticNote())
                : ("共需 " + QuantityExprParser.formatFull(node.totalNeed()) + "，现有 " + QuantityExprParser.formatFull(node.fromStock()));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, sub, textMaxW),
                textX, ry + 16, LunyiPlannerPalette.textSecondary(), false);

        rowClicks.add(new RowClick(rx, ry, rw, 28, node));
    }

    private void toggleBookmark(AEKey key) {
        String disp = key.getDisplayName().getString();
        var res = PlannerJeiBridge.toggleBookmark(key);
        switch (res) {
            case ADDED -> onToast.accept("★ 已加入 JEI 书签：「" + disp + "」");
            case REMOVED -> onToast.accept("☆ 已从 JEI 书签移出：「" + disp + "」");
            case UNSUPPORTED -> onToast.accept("当前 JEI 版本暂不支持自动修改书签");
        }
    }

    public @Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return null;
        for (RowClick rc : rowClicks) {
            if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                return rc.node();
            }
        }
        return null;
    }

    public @Nullable PlannerJeiBridge.HoveredKeyBounds hoveredKeyBounds(int mx, int my, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return null;
        for (RowClick rc : rowClicks) {
            if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                return new PlannerJeiBridge.HoveredKeyBounds(rc.node().key(), rc.x(), rc.y(), rc.w(), rc.h());
            }
        }
        return null;
    }

    public @Nullable String hoveredTooltip(int mx, int my) {
        for (ActionBtn ab : actionBtns) {
            if (ab.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, ab.x(), ab.y(), ab.w(), ab.h())) {
                return ab.tooltip();
            }
        }
        return null;
    }

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return false;
        if (button == 0) {
            for (ActionBtn ab : actionBtns) {
                if (LunyiPlannerPalette.inRect(mx, my, ab.x(), ab.y(), ab.w(), ab.h())) {
                    ab.action().run();
                    return true;
                }
            }
            for (RowClick rc : rowClicks) {
                if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                    onSelectNode.accept(rc.node());
                    return true;
                }
            }
        } else if (button == 1 && PlannerJeiBridge.isAvailable()) {
            for (RowClick rc : rowClicks) {
                if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                    if (Screen.hasShiftDown()) {
                        if (!PlannerJeiBridge.showUses(rc.node().key())) {
                            onToast.accept("未在 JEI 中找到「" + rc.node().key().getDisplayName().getString() + "」的用途");
                        }
                    } else if (!PlannerJeiBridge.showRecipes(rc.node().key())) {
                        onToast.accept("未在 JEI 中找到「" + rc.node().key().getDisplayName().getString() + "」的合成配方");
                    }
                    return true;
                }
            }
        } else if (button == 2 && PlannerJeiBridge.isAvailable()) {
            for (RowClick rc : rowClicks) {
                if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                    toggleBookmark(rc.node().key());
                    return true;
                }
            }
        }
        return false;
    }

    public boolean mouseScrolled(double mx, double my, double dy, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h) || dy == 0 || contentHeight <= h) return false;
        scrollY = Math.clamp(scrollY - (int) (dy * 18), 0, contentHeight - h);
        return true;
    }
}
