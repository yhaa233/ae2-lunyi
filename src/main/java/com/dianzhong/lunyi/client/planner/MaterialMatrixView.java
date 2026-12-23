package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * 子视图 2：物料清单矩阵（支持按状态筛选、多模式排序、自适应 2/3/4 列网格）。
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

    private record Area(int x, int y, int w, int h, Runnable action, @org.jetbrains.annotations.Nullable TreeNode node) {}
    private final List<Area> barAreas = new ArrayList<>();
    private final List<Area> cardAreas = new ArrayList<>();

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

        // 顶部筛选栏
        g.fill(x, y, x + w, y + BAR_H, LunyiPlannerPalette.SUBBAR_BG);
        g.fill(x, y + BAR_H - 1, x + w, y + BAR_H, LunyiPlannerPalette.BORDER_SOFT);

        // 右侧排序切换按钮 + 一键缺料加 JEI 书签
        String sortLabel = switch (sortMode) {
            case "qty" -> "排序：数量降序";
            case "order" -> "排序：层级顺序";
            default -> "排序：异常优先";
        };
        int sw = font.width(sortLabel) + 12;
        int sx = x + w - sw - 6;
        boolean sHover = LunyiPlannerPalette.inRect(mouseX, mouseY, sx, y + 4, sw, 16);
        LunyiPlannerPalette.drawSoftButton(g, font, sx, y + 4, sw, 16, sortLabel, sHover, false, true);
        barAreas.add(new Area(sx, y + 4, sw, 16, this::cycleSortMode, null));

        int rightLimit = sx - 4;
        List<appeng.api.stacks.AEKey> missingKeys = collectMissingKeys();
        if (PlannerJeiBridge.isAvailable() && !missingKeys.isEmpty()) {
            String bmLbl = "★ 缺料加书签";
            int bmw = font.width(bmLbl) + 10;
            int bmx = sx - bmw - 4;
            if (bmx > x + 90) {
                boolean bmHov = LunyiPlannerPalette.inRect(mouseX, mouseY, bmx, y + 4, bmw, 16);
                LunyiPlannerPalette.drawSoftButton(g, font, bmx, y + 4, bmw, 16, bmLbl, bmHov, false, true);
                barAreas.add(new Area(bmx, y + 4, bmw, 16, () -> {
                    int added = PlannerJeiBridge.bookmarkKeys(missingKeys);
                    onToast.accept(added > 0
                            ? "已将 " + added + " 项缺料加入 JEI 书签"
                            : "当前 JEI 版本暂不支持自动写入书签");
                }, null));
                rightLimit = bmx - 4;
            }
        }

        String[][] filters = {
                {"all", "全部"},
                {"missing", "缺失/异常"},
                {"craft", "需合成"},
                {"stock", "消耗库存"},
                {"infinite", "无限供应"},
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
            barAreas.add(new Area(fx, y + 4, bw, 16, () -> { filter = fid; scrollY = 0; }, null));
            fx += bw + 3;
        }

        // 网格视口
        int vpY = y + BAR_H;
        int vpH = Math.max(20, h - BAR_H);
        g.fill(x, vpY, x + w, vpY + vpH, LunyiPlannerPalette.CANVAS_BG);

        List<TreeNode> items = filteredNodes();
        g.enableScissor(x, vpY, x + w, vpY + vpH);
        if (items.isEmpty()) {
            String empty = "当前筛选条件下没有匹配的物料";
            g.drawString(font, empty, x + (w - font.width(empty)) / 2, vpY + vpH / 2 - 4,
                    LunyiPlannerPalette.TEXT_MUTED, false);
            contentHeight = 0;
        } else {
            int cols = w >= 540 ? 4 : (w >= 370 ? 3 : (w >= 230 ? 2 : 1));
            int gap = 6;
            int pad = 8;
            int cardW = (w - pad * 2 - 6 - gap * (cols - 1)) / cols;
            int cardH = 44;
            int rows = (items.size() + cols - 1) / cols;
            contentHeight = rows * (cardH + gap) + pad * 2;
            scrollY = Math.clamp(scrollY, 0, Math.max(0, contentHeight - vpH));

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
                int bd = (sel || hover) ? LunyiPlannerPalette.BORDER_FOCUS : st.border();
                LunyiPlannerPalette.drawCard(g, cx, cy, cardW, cardH, st.cardBg(), bd);

                LunyiPlannerPalette.drawCard(g, cx + 5, cy + 12, 20, 20, 0xFFFFFFFF, 0xFFEDE0CF);
                LunyiPlannerPalette.drawKeyIcon(g, n.key(), cx + 7, cy + 14, 16);

                int tx = cx + 29;
                int tw = cardW - 34;
                String badge = n.status().displayName();
                int bw = font.width(badge) + 6;
                g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.key().getDisplayName().getString(), Math.max(20, tw - bw - 4)),
                        tx, cy + 5, LunyiPlannerPalette.TEXT_PRIMARY, false);
                g.fill(cx + cardW - bw - 5, cy + 4, cx + cardW - 5, cy + 14, st.badgeBg());
                g.drawString(font, badge, cx + cardW - bw - 2, cy + 5, st.text(), false);

                g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.providerLabel() + " · " + n.patternSummary(), tw),
                        tx, cy + 17, LunyiPlannerPalette.TEXT_MUTED, false);

                String needStr = "需 " + QuantityExprParser.formatCompact(n.totalNeed());
                String actStr = n.missingAmount().signum() > 0 ? ("缺 " + QuantityExprParser.formatCompact(n.missingAmount()))
                        : n.status() == NodeStatus.INFINITE ? "∞ 直供"
                        : n.toCraft().signum() > 0 ? ("造 " + QuantityExprParser.formatCompact(n.toCraft()))
                        : ("取 " + QuantityExprParser.formatCompact(n.fromStock()));
                g.drawString(font, needStr, tx, cy + 31, LunyiPlannerPalette.TEXT_SECONDARY, false);
                g.drawString(font, actStr, cx + cardW - font.width(actStr) - 5, cy + 31, st.text(), false);

                cardAreas.add(new Area(cx, cy, cardW, cardH, () -> {
                    selectedNodeId = n.nodeId();
                    onSelectNode.accept(n);
                }, n));
            }
        }
        g.disableScissor();
        LunyiPlannerPalette.drawScrollbar(g, x + w - 6, vpY + 4, vpH - 8, contentHeight, vpH, scrollY);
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

    private List<appeng.api.stacks.AEKey> collectMissingKeys() {
        List<appeng.api.stacks.AEKey> keys = new ArrayList<>();
        for (TreeNode n : snapshot.nodes()) {
            if (n.status() == NodeStatus.MISSING || n.status() == NodeStatus.ERROR) {
                keys.add(n.key());
            }
        }
        return keys;
    }

    public @org.jetbrains.annotations.Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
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

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (button != 0) return false;
        for (Area a : barAreas) {
            if (LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                a.action().run();
                return true;
            }
        }
        if (my >= y + BAR_H && my <= y + h) {
            for (Area a : cardAreas) {
                if (LunyiPlannerPalette.inRect(mx, my, a.x(), a.y(), a.w(), a.h())) {
                    a.action().run();
                    return true;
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
