package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * 子视图 2：高对比物料清单矩阵（支持状态筛选、排序、卡片内直达 JEI 书签/配方、批量加当前筛选结果到书签）。
 */
public final class MaterialMatrixView {
    private static final int BAR_H = 24;

    private CraftTreeSnapshot snapshot;
    private final Consumer<TreeNode> onSelectNode;
    private final Consumer<String> onToast;
    private String filter = "all"; // all | missing | craft | stock | infinite | byproduct
    private String sortMode = "status"; // status | qty | order
    private int scrollY = 0;
    private int contentHeight = 0;
    private int selectedNodeId = -1;

    private record Area(int x, int y, int w, int h, Runnable action, @Nullable TreeNode node, @Nullable String tooltip) {}
    private final List<Area> barAreas = new ArrayList<>();
    private final List<Area> cardAreas = new ArrayList<>();
    private final List<Area> inlineBtnAreas = new ArrayList<>();

    public MaterialMatrixView(CraftTreeSnapshot snapshot, Consumer<TreeNode> onSelectNode, Consumer<String> onToast) {
        this.snapshot = snapshot;
        this.onSelectNode = onSelectNode;
        this.onToast = onToast;
    }

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.scrollY = 0;
    }

    public void setSelectedNodeId(int id) {
        this.selectedNodeId = id;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY) {
        barAreas.clear();
        cardAreas.clear();
        inlineBtnAreas.clear();

        boolean glass = LunyiPlannerPalette.isGlass();
        // 顶部筛选栏
        LunyiPlannerPalette.fillGradientF(g, x, y, x + w, y + BAR_H,
                glass ? LunyiPlannerPalette.subbarBg() : 0xFFF8F1E7, LunyiPlannerPalette.subbarBg());
        LunyiPlannerPalette.drawHairlineH(g, x, y + BAR_H - LunyiPlannerPalette.hairlineWidth(),
                x + w, LunyiPlannerPalette.borderMain());

        List<TreeNode> items = filteredNodes();

        // 右侧：排序切换 + 当前筛选一键加书签
        String sortLabel = switch (sortMode) {
            case "qty" -> "按数量";
            case "order" -> "按层级";
            default -> "异常优先";
        };
        int sw = font.width(sortLabel) + 10;
        int sx = x + w - sw - 6;
        boolean sHover = LunyiPlannerPalette.inRect(mouseX, mouseY, sx, y + 4, sw, 16);
        LunyiPlannerPalette.drawSoftButton(g, font, sx, y + 4, sw, 16, sortLabel, sHover, false, true);
        barAreas.add(new Area(sx, y + 4, sw, 16, this::cycleSortMode, null, "点击切换排序方式"));

        int rightLimit = sx - 4;
        if (PlannerJeiBridge.isAvailable() && !items.isEmpty()) {
            String bmLbl = "all".equals(filter) ? "★ 全加书签" : "★ 筛选加书签";
            int bmw = font.width(bmLbl) + 10;
            int bmx = rightLimit - bmw;
            if (bmx > x + 92) {
                boolean bmHov = LunyiPlannerPalette.inRect(mouseX, mouseY, bmx, y + 4, bmw, 16);
                LunyiPlannerPalette.drawTintedButton(g, font, bmx, y + 4, bmw, 16, bmLbl, bmHov,
                        LunyiPlannerPalette.bookmarkGoldBg(), glass ? 0x887A5610 : 0xFFFDE68A,
                        LunyiPlannerPalette.bookmarkGold(), glass ? 0xFFFDE047 : 0xFF8C3F05);
                List<AEKey> filteredKeys = new ArrayList<>(items.size());
                for (TreeNode n : items) filteredKeys.add(n.key());
                barAreas.add(new Area(bmx, y + 4, bmw, 16, () -> {
                    var res = PlannerJeiBridge.bookmarkKeysDetailed(filteredKeys);
                    if (res.newlyAdded() > 0) {
                        onToast.accept("★ 已新增 " + res.newlyAdded() + " 项当前筛选物料到 JEI 书签");
                    } else if (res.alreadyPresent() > 0) {
                        onToast.accept("当前筛选的 " + res.alreadyPresent() + " 项物料均已在 JEI 书签");
                    } else {
                        onToast.accept("当前 JEI 版本暂不支持自动写入书签");
                    }
                }, null, "将当前筛选显示的 " + items.size() + " 项物料一键加入 JEI 书签"));
                rightLimit = bmx - 4;
            }
        }

        String[][] filters = {
                {"all", "全部"},
                {"missing", "缺料"},
                {"craft", "合成"},
                {"stock", "库存"},
                {"infinite", "无限"},
                {"byproduct", "余量"}
        };
        int fx = x + 6;
        for (String[] f : filters) {
            int bw = font.width(f[1]) + 10;
            if (fx + bw > rightLimit) break;
            boolean active = f[0].equals(filter);
            boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, fx, y + 4, bw, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, fx, y + 4, bw, 16, f[1], hover, active, true);
            String fid = f[0];
            barAreas.add(new Area(fx, y + 4, bw, 16, () -> { filter = fid; scrollY = 0; }, null, null));
            fx += bw + 3;
        }

        // 网格视口
        int vpY = y + BAR_H;
        int vpH = Math.max(20, h - BAR_H);
        LunyiPlannerPalette.fillRectF(g, x, vpY, x + w, vpY + vpH, LunyiPlannerPalette.canvasBg());

        g.enableScissor(x, vpY, x + w, vpY + vpH);
        if (items.isEmpty()) {
            String empty = "当前筛选条件下没有匹配的物料";
            g.drawString(font, empty, x + (w - font.width(empty)) / 2, vpY + vpH / 2 - 4,
                    LunyiPlannerPalette.textMuted(), false);
            contentHeight = 0;
        } else {
            int cols = w >= 540 ? 4 : (w >= 370 ? 3 : (w >= 230 ? 2 : 1));
            int gap = 6;
            int pad = 7;
            int cardW = (w - pad * 2 - 6 - gap * (cols - 1)) / cols;
            int cardH = 46;
            int rows = (items.size() + cols - 1) / cols;
            contentHeight = rows * (cardH + gap) + pad * 2;
            scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - vpH));
            boolean jeiOk = PlannerJeiBridge.isAvailable();

            for (int i = 0; i < items.size(); i++) {
                TreeNode n = items.get(i);
                int col = i % cols;
                int row = i / cols;
                int cx = x + pad + col * (cardW + gap);
                int cy = vpY + pad + row * (cardH + gap) - scrollY;
                if (cy + cardH < vpY || cy > vpY + vpH) continue;

                var st = LunyiPlannerPalette.forStatus(n.status());
                boolean sel = n.nodeId() == selectedNodeId;
                boolean inVp = mouseY >= vpY && mouseY < vpY + vpH && mouseX >= x && mouseX < x + w;
                boolean hover = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, cx, cy, cardW, cardH);
                int bd = (sel || hover) ? LunyiPlannerPalette.borderFocus() : st.border();
                if (sel) {
                    LunyiPlannerPalette.fillRoundedRectF(g, cx - 1.8F, cy - 1.8F, cardW + 3.6F, cardH + 3.6F, 7.6F,
                            glass ? 0x3638BDF8 : 0x36D97706);
                }
                LunyiPlannerPalette.drawElevatedCardF(g, cx, cy, cardW, cardH, 6.5F, st.cardBg(), bd);
                // 左侧状态强调条
                LunyiPlannerPalette.drawRoundedAccentBar(g, cx + 2.2F, cy + 4.5F, 2.6F, cardH - 9.0F, st.accent());

                LunyiPlannerPalette.drawRoundedCardF(g, cx + 7.0F, cy + 12.0F, 20.0F, 20.0F, 5.0F,
                        glass ? 0x48102236 : 0xFFFFFCF7, glass ? 0x667CC0EA : 0xFFD9C3A8);
                LunyiPlannerPalette.drawKeyIcon(g, n.key(), cx + 9, cy + 14, 16);

                int tx = cx + 29;
                int actionRight = cx + cardW - 4;
                if (jeiOk) {
                    // 卡片右上角：★ 书签按钮 + R 配方按钮
                    boolean bookmarked = PlannerJeiBridge.isBookmarked(n.key());
                    int starX = actionRight - 13;
                    int starY = cy + 4;
                    boolean starHov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, starX, starY, 13, 12);
                    LunyiPlannerPalette.drawRoundedCard(g, starX, starY, 13, 12, 3,
                            bookmarked ? LunyiPlannerPalette.bookmarkGoldBg() : (starHov ? LunyiPlannerPalette.hoverSoftBg() : (glass ? 0x481B314C : 0xFFF5ECE0)),
                            bookmarked ? LunyiPlannerPalette.bookmarkGold() : (starHov ? LunyiPlannerPalette.borderFocus() : LunyiPlannerPalette.borderMain()));
                    g.drawString(font, bookmarked ? "★" : "☆", starX + 3, starY + 2,
                            bookmarked ? (glass ? 0xFFFDE047 : 0xFFB45309) : LunyiPlannerPalette.textMuted(), false);
                    inlineBtnAreas.add(new Area(starX, starY, 13, 12, () -> toggleBookmark(n.key()), n,
                            bookmarked ? "点击从 JEI 书签移出" : "点击加入 JEI 书签 (A)"));
                    actionRight = starX - 2;

                    if (cardW >= 145) {
                        int recX = actionRight - 13;
                        int recY = cy + 4;
                        boolean recHov = inVp && LunyiPlannerPalette.inRect(mouseX, mouseY, recX, recY, 13, 12);
                        LunyiPlannerPalette.drawRoundedCard(g, recX, recY, 13, 12, 3,
                                recHov ? LunyiPlannerPalette.hoverSoftBg() : (glass ? 0x481B314C : 0xFFF5ECE0),
                                recHov ? LunyiPlannerPalette.borderFocus() : LunyiPlannerPalette.borderMain());
                        g.drawString(font, "R", recX + 4, recY + 2, LunyiPlannerPalette.textPrimary(), false);
                        inlineBtnAreas.add(new Area(recX, recY, 13, 12, () -> showRecipe(n.key()), n,
                                "查看 JEI 合成配方 (R)"));
                        actionRight = recX - 2;
                    }
                }

                int titleW = Math.max(20, actionRight - tx - 2);
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.key().getDisplayName().getString(), titleW),
                        tx, cy + 5, LunyiPlannerPalette.textPrimary(), false);

                int tw = cardW - 35;
                String badge = n.status().displayName();
                int bw = font.width(badge) + 8;
                LunyiPlannerPalette.fillRoundedRectF(g, tx, cy + 16.5F, bw, 9.5F, 4.5F, st.badgeBg());
                g.drawString(font, badge, tx + 4, cy + 18, st.text(), false);

                String prov = n.providerLabel();
                if (tw - bw - 6 > 24) {
                    g.drawString(font, LunyiPlannerPalette.ellipsize(font, prov, tw - bw - 6),
                            tx + bw + 4, cy + 18, LunyiPlannerPalette.textMuted(), false);
                }

                String needStr = "需 " + QuantityExprParser.formatCompact(n.totalNeed());
                String actStr = n.missingAmount().signum() > 0 ? ("缺 " + QuantityExprParser.formatCompact(n.missingAmount()))
                        : n.status() == NodeStatus.INFINITE ? "∞ 直供"
                        : n.toCraft().signum() > 0 ? ("造 " + QuantityExprParser.formatCompact(n.toCraft()))
                        : ("取 " + QuantityExprParser.formatCompact(n.fromStock()));
                g.drawString(font, needStr, tx, cy + 31, LunyiPlannerPalette.textSecondary(), false);
                g.drawString(font, actStr, cx + cardW - font.width(actStr) - 5, cy + 31, st.text(), false);

                float stockF = 0.0F;
                float craftF = 0.0F;
                float missF = 0.0F;
                switch (n.status()) {
                    case STOCK, INFINITE, CATALYST -> stockF = 1.0F;
                    case ERROR -> missF = 1.0F;
                    case MISSING -> {
                        stockF = Math.min(0.92F, CraftingTreeCanvas.ratioFraction(n.fromStock(), n.totalNeed()));
                        missF = 1.0F - stockF;
                    }
                    default -> {
                        stockF = CraftingTreeCanvas.ratioFraction(n.fromStock(), n.totalNeed());
                        craftF = 1.0F - stockF;
                    }
                }
                LunyiPlannerPalette.drawMiniRatioBar(g, cx + 7.0F, cy + cardH - 3.8F, cardW - 12.0F, 1.8F,
                        stockF, craftF, missF, 255);

                cardAreas.add(new Area(cx, cy, cardW, cardH, () -> {
                    selectedNodeId = n.nodeId();
                    onSelectNode.accept(n);
                }, n, null));
            }
        }
        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 6, vpY + 4, vpH - 8, contentHeight, vpH, scrollY);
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

    private void showRecipe(AEKey key) {
        if (!PlannerJeiBridge.showRecipes(key)) {
            onToast.accept("未在 JEI 中找到「" + key.getDisplayName().getString() + "」的合成配方");
        }
    }

    private List<TreeNode> filteredNodes() {
        List<TreeNode> out = new ArrayList<>();
        for (TreeNode n : snapshot.nodes()) {
            boolean keep = switch (filter) {
                case "missing" -> n.status() == NodeStatus.MISSING || n.status() == NodeStatus.ERROR;
                case "craft" -> n.status() == NodeStatus.CRAFT || n.status() == NodeStatus.CYCLE;
                case "stock" -> n.fromStock().signum() > 0 && n.status() != NodeStatus.INFINITE;
                case "infinite" -> n.status() == NodeStatus.INFINITE;
                case "byproduct" -> n.surplusAmount().signum() > 0;
                default -> true;
            };
            if (keep) out.add(n);
        }
        if ("qty".equals(sortMode)) {
            out.sort((a, b) -> b.totalNeed().compareTo(a.totalNeed()));
        } else if ("status".equals(sortMode)) {
            out.sort(Comparator.comparingInt(n -> statusRank(n.status())));
        }
        return out;
    }

    private static int statusRank(NodeStatus s) {
        return switch (s) {
            case ERROR -> 0;
            case MISSING -> 1;
            case CYCLE -> 2;
            case CRAFT -> 3;
            case CATALYST -> 4;
            case INFINITE -> 5;
            case STOCK -> 6;
        };
    }

    private void cycleSortMode() {
        sortMode = switch (sortMode) {
            case "status" -> "qty";
            case "qty" -> "order";
            default -> "status";
        };
    }

    public @Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + BAR_H;
        int vpH = Math.max(20, h - BAR_H);
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) return null;
        for (Area a : cardAreas) {
            if (a.node() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                return a.node();
            }
        }
        return null;
    }

    public @Nullable PlannerJeiBridge.HoveredKeyBounds hoveredKeyBounds(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + BAR_H;
        int vpH = Math.max(20, h - BAR_H);
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) return null;
        for (Area a : cardAreas) {
            if (a.node() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                return new PlannerJeiBridge.HoveredKeyBounds(a.node().key(), a.x(), a.y(), a.w(), a.h());
            }
        }
        return null;
    }

    public @Nullable String hoveredTooltip(int mx, int my) {
        for (Area a : barAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                return a.tooltip();
            }
        }
        for (Area a : inlineBtnAreas) {
            if (a.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                return a.tooltip();
            }
        }
        return null;
    }

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (button == 0) {
            for (Area a : barAreas) {
                if (LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
                }
            }
        }
        if (my >= y + BAR_H && my <= y + h) {
            if (button == 0) {
                for (Area a : inlineBtnAreas) {
                    if (LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                        a.action().run();
                        return true;
                    }
                }
                for (Area a : cardAreas) {
                    if (LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                        a.action().run();
                        return true;
                    }
                }
            } else if (button == 1 && PlannerJeiBridge.isAvailable()) {
                for (Area a : cardAreas) {
                    if (a.node() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                        if (Screen.hasShiftDown()) {
                            if (!PlannerJeiBridge.showUses(a.node().key())) {
                                onToast.accept("未在 JEI 中找到「" + a.node().key().getDisplayName().getString() + "」的用途");
                            }
                        } else {
                            showRecipe(a.node().key());
                        }
                        return true;
                    }
                }
            } else if (button == 2 && PlannerJeiBridge.isAvailable()) {
                for (Area a : cardAreas) {
                    if (a.node() != null && LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                        toggleBookmark(a.node().key());
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public boolean mouseScrolled(double mx, double my, double dy, int x, int y, int w, int h) {
        int vpY = y + BAR_H;
        int vpH = Math.max(20, h - BAR_H);
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH) || dy == 0) return false;
        if (contentHeight <= vpH) return false;
        scrollY = Math.clamp(scrollY - (int) (dy * 20), 0, contentHeight - vpH);
        return true;
    }
}
