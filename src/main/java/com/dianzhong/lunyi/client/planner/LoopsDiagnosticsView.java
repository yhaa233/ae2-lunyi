package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.ByproductEntry;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.CycleSummary;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import com.dianzhong.lunyi.compat.ae2.planner.PlannerDiagnostics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 子视图 3：循环增殖求解、样板校验与缺料排查、副产物与余量回流面板。
 * 所有提示均采用普通玩家易懂的中文说明。
 */
public final class LoopsDiagnosticsView {
    private CraftTreeSnapshot snapshot;
    private final Consumer<TreeNode> onSelectNode;
    private final Consumer<String> onToast;
    private int scrollY = 0;
    private int contentHeight = 0;

    private record RowClick(int x, int y, int w, int h, TreeNode node) {}
    private record ActionBtn(int x, int y, int w, int h, Runnable action) {}
    private final List<RowClick> rowClicks = new ArrayList<>();
    private final List<ActionBtn> actionBtns = new ArrayList<>();

    public LoopsDiagnosticsView(CraftTreeSnapshot snapshot, Consumer<TreeNode> onSelectNode, Consumer<String> onToast) {
        this.snapshot = snapshot;
        this.onSelectNode = onSelectNode;
        this.onToast = onToast;
    }

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.scrollY = 0;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY) {
        rowClicks.clear();
        actionBtns.clear();
        g.fill(x, y, x + w, y + h, LunyiPlannerPalette.CANVAS_BG);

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

        // 卡片 1：样板校验与缺料排查
        int issueCount = errors.size() + missing.size();
        int card1H = issueCount == 0 ? 48 : (28 + issueCount * 30 + 6);
        LunyiPlannerPalette.drawCard(g, x + pad, curY, innerW, card1H, LunyiPlannerPalette.CARD_BG, LunyiPlannerPalette.BORDER_MAIN);
        g.fill(x + pad + 8, curY + 10, x + pad + 13, curY + 15, issueCount > 0 ? 0xFFEA580C : 0xFF2F9E67);
        g.drawString(font, "样板校验与缺料排查", x + pad + 17, curY + 8, issueCount > 0 ? 0xFFC2410C : 0xFF1D7A4E, false);
        String issueBadge = issueCount > 0 ? (issueCount + " 项需要处理") : "全部正常";
        int badgeX = x + pad + innerW - font.width(issueBadge) - 16;
        LunyiPlannerPalette.drawPill(g, font, badgeX, curY + 6,
                issueBadge, issueCount > 0 ? 0xFFFEE2E2 : 0xFFDCFCE7,
                issueCount > 0 ? 0xFFF8C2BE : 0xFFBFEBD3, issueCount > 0 ? 0xFFC0392B : 0xFF1D7A4E);
        if (issueCount > 0 && PlannerJeiBridge.isAvailable()) {
            String bmLbl = "★ 缺料加书签";
            int bmw = font.width(bmLbl) + 10;
            int bmx = badgeX - bmw - 6;
            if (bmx > x + pad + 115) {
                boolean bmHov = mouseY >= y && mouseY < y + h
                        && LunyiPlannerPalette.inRect(mouseX, mouseY, bmx, curY + 5, bmw, 15);
                LunyiPlannerPalette.drawSoftButton(g, font, bmx, curY + 5, bmw, 15, bmLbl, bmHov, false, true);
                List<appeng.api.stacks.AEKey> allIssues = new ArrayList<>(issueCount);
                for (TreeNode err : errors) allIssues.add(err.key());
                for (TreeNode miss : missing) allIssues.add(miss.key());
                actionBtns.add(new ActionBtn(bmx, curY + 5, bmw, 15, () -> {
                    int added = PlannerJeiBridge.bookmarkKeys(allIssues);
                    onToast.accept(added > 0
                            ? "已将 " + added + " 项缺料加入 JEI 书签"
                            : "当前 JEI 版本暂不支持自动写入书签");
                }));
            }
        }

        int ry = curY + 24;
        if (issueCount == 0) {
            LunyiPlannerPalette.drawCard(g, x + pad + 8, ry, innerW - 16, 18, 0xFFF2FBF6, 0xFFBFEBD3);
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, "所有样板均已通过核验，且所需材料或无限元件全部充足。", innerW - 28),
                    x + pad + 14, ry + 5, 0xFF1D7A4E, false);
        } else {
            boolean inVp = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
            for (TreeNode err : errors) {
                boolean hov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, x + pad + 8, ry, innerW - 16, 26);
                LunyiPlannerPalette.drawCard(g, x + pad + 8, ry, innerW - 16, 26,
                        0xFFFFF5F0, hov ? LunyiPlannerPalette.BORDER_FOCUS : 0xFFFBC4A8);
                String name = err.key().getDisplayName().getString();
                String tag = PlannerDiagnostics.validationBadge(err.validationCode());
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, innerW - 96), x + pad + 14, ry + 4, 0xFFC2410C, false);
                g.drawString(font, tag, x + pad + innerW - 14 - font.width(tag), ry + 4, 0xFFC2410C, false);
                String reason = err.diagnosticNote().isBlank()
                        ? PlannerDiagnostics.humanizeReason(err.validationCode()) : err.diagnosticNote();
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, reason, innerW - 28),
                        x + pad + 14, ry + 15, LunyiPlannerPalette.TEXT_SECONDARY, false);
                rowClicks.add(new RowClick(x + pad + 8, ry, innerW - 16, 26, err));
                ry += 30;
            }
            for (TreeNode miss : missing) {
                boolean hov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, x + pad + 8, ry, innerW - 16, 26);
                LunyiPlannerPalette.drawCard(g, x + pad + 8, ry, innerW - 16, 26,
                        0xFFFEF2F2, hov ? LunyiPlannerPalette.BORDER_FOCUS : 0xFFF8C2BE);
                String name = miss.key().getDisplayName().getString();
                String shortTxt = "缺少 " + QuantityExprParser.formatCompact(miss.missingAmount());
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, innerW - font.width(shortTxt) - 36),
                        x + pad + 14, ry + 4, 0xFFC0392B, false);
                g.drawString(font, shortTxt, x + pad + innerW - 14 - font.width(shortTxt), ry + 4, 0xFFC0392B, false);
                String detail = "总共需要 " + QuantityExprParser.formatFull(miss.totalNeed())
                        + "，当前可用 " + QuantityExprParser.formatFull(miss.fromStock());
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, detail, innerW - 28),
                        x + pad + 14, ry + 15, LunyiPlannerPalette.TEXT_SECONDARY, false);
                rowClicks.add(new RowClick(x + pad + 8, ry, innerW - 16, 26, miss));
                ry += 30;
            }
        }
        curY += card1H + 8;

        // 卡片 2：循环与增殖配方求解
        List<CycleSummary> cycles = snapshot.cycles();
        int card2H = cycles.isEmpty() ? 44 : (28 + cycles.size() * 36 + 6);
        LunyiPlannerPalette.drawCard(g, x + pad, curY, innerW, card2H, LunyiPlannerPalette.CARD_BG, LunyiPlannerPalette.BORDER_MAIN);
        g.fill(x + pad + 8, curY + 10, x + pad + 13, curY + 15, 0xFFA64B7A);
        g.drawString(font, "自增殖与循环配方求解", x + pad + 17, curY + 8, 0xFF8B3A62, false);
        String cycBadge = cycles.size() + " 组";
        LunyiPlannerPalette.drawPill(g, font, x + pad + innerW - font.width(cycBadge) - 16, curY + 6,
                cycBadge, 0xFFFCE7F3, 0xFFEBCBE0, 0xFF8B3A62);

        int cy = curY + 24;
        if (cycles.isEmpty()) {
            g.drawString(font, "本次下单没有涉及需要借种子的循环增殖配方。", x + pad + 12, cy + 4,
                    LunyiPlannerPalette.TEXT_MUTED, false);
        } else {
            for (CycleSummary c : cycles) {
                LunyiPlannerPalette.drawCard(g, x + pad + 8, cy, innerW - 16, 32, 0xFFFDF6FA, 0xFFEBCBE0);
                String rounds = "执行 " + QuantityExprParser.formatCompact(c.totalRounds()) + " 轮";
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, c.formulaText(), innerW - font.width(rounds) - 34),
                        x + pad + 14, cy + 5, 0xFF8B3A62, false);
                g.drawString(font, rounds, x + pad + innerW - 14 - font.width(rounds), cy + 5, 0xFF8B3A62, false);
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, c.seedSourceNote(), innerW - 28),
                        x + pad + 14, cy + 18, LunyiPlannerPalette.TEXT_SECONDARY, false);
                cy += 36;
            }
        }
        curY += card2H + 8;

        // 卡片 3：副产物与多余成品回流
        List<ByproductEntry> bps = snapshot.byproducts();
        int rowsBp = bps.isEmpty() ? 1 : (bps.size() + 1) / 2;
        int card3H = 28 + rowsBp * 22 + 8;
        LunyiPlannerPalette.drawCard(g, x + pad, curY, innerW, card3H, LunyiPlannerPalette.CARD_BG, LunyiPlannerPalette.BORDER_MAIN);
        g.drawString(font, "副产物与多余成品回流", x + pad + 10, curY + 8, LunyiPlannerPalette.TEXT_PRIMARY, false);
        String bpHint = "合成完毕后自动返还 ME 网络";
        g.drawString(font, bpHint, x + pad + innerW - font.width(bpHint) - 10, curY + 8, LunyiPlannerPalette.TEXT_MUTED, false);

        int by = curY + 24;
        if (bps.isEmpty()) {
            g.drawString(font, "本次下单没有额外副产物或批次余量。", x + pad + 12, by + 4,
                    LunyiPlannerPalette.TEXT_MUTED, false);
        } else {
            int colW = (innerW - 22) / 2;
            for (int i = 0; i < bps.size(); i++) {
                ByproductEntry bp = bps.get(i);
                int col = i % 2;
                int row = i / 2;
                int bx = x + pad + 8 + col * (colW + 6);
                int bRowY = by + row * 22;
                LunyiPlannerPalette.drawCard(g, bx, bRowY, colW, 18,
                        bp.isBatchRemainder() ? 0xFFFAF4EB : 0xFFFFF7E8,
                        bp.isBatchRemainder() ? 0xFFE7D8C5 : 0xFFF0D4A8);
                String prefix = bp.isBatchRemainder() ? "余量：" : "副产：";
                String label = prefix + bp.key().getDisplayName().getString()
                        + " +" + QuantityExprParser.formatCompact(bp.amount());
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, label, colW - 10),
                        bx + 5, bRowY + 5, bp.isBatchRemainder() ? LunyiPlannerPalette.TEXT_PRIMARY : 0xFF9A4A0B, false);
            }
        }
        curY += card3H + pad;
        contentHeight = (curY + scrollY) - y;
        scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - h));
        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 6, y + 4, h - 8, contentHeight, h, scrollY);
    }

    public @org.jetbrains.annotations.Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return null;
        for (RowClick rc : rowClicks) {
            if (LunyiPlannerPalette.inRect(mx, my, rc.x(), rc.y(), rc.w(), rc.h())) {
                return rc.node();
            }
        }
        return null;
    }

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (button != 0 || !LunyiPlannerPalette.inRect(mx, my, x, y, w, h)) return false;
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
        return false;
    }

    public boolean mouseScrolled(double mx, double my, double dy, int x, int y, int w, int h) {
        if (!LunyiPlannerPalette.inRect(mx, my, x, y, w, h) || dy == 0 || contentHeight <= h) return false;
        scrollY = Math.clamp(scrollY - (int) (dy * 18), 0, contentHeight - h);
        return true;
    }
}
