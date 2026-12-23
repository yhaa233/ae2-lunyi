package com.dianzhong.lunyi.client.planner;

import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.client.PinyinSearch;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeEdge;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

/**
 * 交互式合成树画布（子视图 1）：
 * <ul>
 *   <li>自顶向下不重叠树状布局（公共中间产物仅展开一次，二次引用以轻卡片标注「已在主支展开」防节点爆炸）；</li>
 *   <li>支持左键拖拽平移、滚轮居中缩放（0.45x ~ 1.60x）、单节点折叠/展开与一键全部展开/折叠；</li>
 *   <li>内置 {@link PinyinSearch} 中文/拼音/首字母/ID 实时过滤与「仅看缺料路径」脉冲高亮；</li>
 *   <li>支持导出带数量标注的暖色合成树 PNG 快照到 {@code screenshots/} 目录。</li>
 * </ul>
 */
public final class CraftingTreeCanvas {
    private static final int TOOLBAR_H = 24;

    private CraftTreeSnapshot snapshot;
    private final Consumer<TreeNode> onSelectNode;
    private final Consumer<String> onToast;

    private float panX = 16.0F;
    private float panY = 14.0F;
    private float zoom = 1.0F;
    private boolean panning = false;
    private double panStartX;
    private double panStartY;

    private String filterMode = "all"; // all | missing | cycle | craft
    private String searchQuery = "";
    private final Set<Integer> collapsedNodeIds = new HashSet<>();
    private int selectedNodeId = -1;

    private final Map<Integer, TreeNode> nodeById = new LinkedHashMap<>();
    private final Map<Integer, PinyinSearch.Target> searchIndex = new HashMap<>();
    private final Set<Integer> onMissingPath = new HashSet<>();
    private final List<PlacedNode> placedNodes = new ArrayList<>();
    private final List<PlacedEdge> placedEdges = new ArrayList<>();
    private float treeTotalWidth = 300.0F;
    private float treeTotalHeight = 200.0F;

    private record PlacedNode(
            TreeNode node,
            int instanceKey,
            boolean secondaryRef,
            float x, float y, float w, float h,
            int childCount,
            boolean collapsed
    ) {}

    private record PlacedEdge(
            float fromX, float fromY, float toX, float toY,
            TreeNode child,
            boolean cycleBack,
            boolean catalyst
    ) {}

    private record ToolbarBtn(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<ToolbarBtn> toolbarBtns = new ArrayList<>();

    public CraftingTreeCanvas(CraftTreeSnapshot snapshot, Consumer<TreeNode> onSelectNode, Consumer<String> onToast) {
        this.onSelectNode = onSelectNode;
        this.onToast = onToast;
        setSnapshot(snapshot);
    }

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.collapsedNodeIds.clear();
        this.nodeById.clear();
        this.searchIndex.clear();
        this.onMissingPath.clear();
        for (TreeNode n : snapshot.nodes()) {
            nodeById.put(n.nodeId(), n);
            searchIndex.put(n.nodeId(), PinyinSearch.compile(
                    n.key().getDisplayName().getString(),
                    String.valueOf(n.key().getId()),
                    n.patternSummary()
            ));
        }
        computeMissingPaths();
        rebuildLayout();
    }

    public void setSelectedNodeId(int nodeId) {
        this.selectedNodeId = nodeId;
    }

    public void setSearchQuery(String query) {
        this.searchQuery = query == null ? "" : query.trim();
    }

    public void resetView(int viewportW) {
        this.zoom = 1.0F;
        this.panX = viewportW > treeTotalWidth ? (viewportW - treeTotalWidth) * 0.5F : 16.0F;
        this.panY = 14.0F;
    }

    private void computeMissingPaths() {
        Map<Integer, List<Integer>> parentsOf = new HashMap<>();
        for (TreeEdge e : snapshot.edges()) {
            if (!e.isCycleBackEdge()) {
                parentsOf.computeIfAbsent(e.childNodeId(), k -> new ArrayList<>()).add(e.parentNodeId());
            }
        }
        Deque<Integer> q = new ArrayDeque<>();
        for (TreeNode n : snapshot.nodes()) {
            if (n.status() == NodeStatus.MISSING || n.status() == NodeStatus.ERROR) {
                if (onMissingPath.add(n.nodeId())) q.add(n.nodeId());
            }
        }
        while (!q.isEmpty()) {
            int cur = q.poll();
            for (int p : parentsOf.getOrDefault(cur, List.of())) {
                if (onMissingPath.add(p)) q.add(p);
            }
        }
    }

    private void rebuildLayout() {
        placedNodes.clear();
        placedEdges.clear();
        if (snapshot.nodes().isEmpty()) return;

        Map<Integer, List<TreeEdge>> childrenOf = new HashMap<>();
        for (TreeEdge e : snapshot.edges()) {
            if (e.isCycleBackEdge()) continue;
            childrenOf.computeIfAbsent(e.parentNodeId(), k -> new ArrayList<>()).add(e);
        }

        boolean compact = ClientSettings.plannerCompactTree;
        float nodeW = compact ? 116.0F : 142.0F;
        float nodeH = compact ? 42.0F : 54.0F;
        float gapX = compact ? 12.0F : 18.0F;
        float gapY = compact ? 28.0F : 36.0F;

        TreeNode root = nodeById.getOrDefault(0, snapshot.nodes().get(0));
        Set<Integer> expandedOnce = new HashSet<>();
        int[] nextInst = {1};

        // 先构建逻辑展开树（公共节点首次完整展开，后续引用标注为轻卡片避免指数爆炸）
        class LayoutNode {
            final TreeNode data;
            final int instKey;
            final boolean secondaryRef;
            final int rawChildCount;
            final List<LayoutNode> children = new ArrayList<>();
            float subW;
            LayoutNode(TreeNode d, boolean sec, int rawKids) {
                this.data = d;
                this.instKey = nextInst[0]++;
                this.secondaryRef = sec;
                this.rawChildCount = rawKids;
            }
        }

        Deque<Integer> pathStack = new ArrayDeque<>();
        java.util.function.Function<TreeNode, LayoutNode> buildTree = new java.util.function.Function<>() {
            @Override
            public LayoutNode apply(TreeNode cur) {
                List<TreeEdge> rawEdges = childrenOf.getOrDefault(cur.nodeId(), List.of());
                boolean alreadyExpanded = !expandedOnce.add(cur.nodeId());
                LayoutNode ln = new LayoutNode(cur, alreadyExpanded && !rawEdges.isEmpty(), rawEdges.size());
                if (ln.secondaryRef || collapsedNodeIds.contains(cur.nodeId()) || pathStack.contains(cur.nodeId())) {
                    return ln;
                }
                pathStack.push(cur.nodeId());
                for (TreeEdge e : rawEdges) {
                    TreeNode child = nodeById.get(e.childNodeId());
                    if (child != null) {
                        ln.children.add(apply(child));
                    }
                }
                pathStack.pop();
                return ln;
            }
        };

        LayoutNode rootLayout = buildTree.apply(root);

        // 自底向上计算子树宽度
        java.util.function.Consumer<LayoutNode> measure = new java.util.function.Consumer<>() {
            @Override
            public void accept(LayoutNode n) {
                if (n.children.isEmpty()) {
                    n.subW = nodeW;
                    return;
                }
                float sum = 0.0F;
                for (int i = 0; i < n.children.size(); i++) {
                    LayoutNode c = n.children.get(i);
                    accept(c);
                    sum += c.subW + (i > 0 ? gapX : 0.0F);
                }
                n.subW = Math.max(nodeW, sum);
            }
        };
        measure.accept(rootLayout);

        // 自顶向下分配绝对画布坐标
        float[] maxXY = {nodeW + 24.0F, nodeH + 40.0F};
        interface Assigner {
            void place(LayoutNode n, float leftX, int depth);
        }
        Assigner[] ref = new Assigner[1];
        ref[0] = (n, leftX, depth) -> {
            float x = leftX + (n.subW - nodeW) * 0.5F;
            float y = 12.0F + depth * (nodeH + gapY);
            placedNodes.add(new PlacedNode(
                    n.data, n.instKey, n.secondaryRef, x, y, nodeW, nodeH,
                    n.secondaryRef ? 0 : n.rawChildCount,
                    collapsedNodeIds.contains(n.data.nodeId())));
            maxXY[0] = Math.max(maxXY[0], x + nodeW + 24.0F);
            maxXY[1] = Math.max(maxXY[1], y + nodeH + 36.0F);

            float childrenTotal = 0.0F;
            for (int i = 0; i < n.children.size(); i++) {
                childrenTotal += n.children.get(i).subW + (i > 0 ? gapX : 0.0F);
            }
            float curX = leftX + (n.subW - childrenTotal) * 0.5F;
            for (LayoutNode c : n.children) {
                float cx = curX + (c.subW - nodeW) * 0.5F;
                float cy = 12.0F + (depth + 1) * (nodeH + gapY);
                placedEdges.add(new PlacedEdge(
                        x + nodeW * 0.5F, y + nodeH,
                        cx + nodeW * 0.5F, cy,
                        c.data,
                        c.data.status() == NodeStatus.CYCLE,
                        c.data.status() == NodeStatus.CATALYST
                ));
                ref[0].place(c, curX, depth + 1);
                curX += c.subW + gapX;
            }
        };
        ref[0].place(rootLayout, 16.0F, 0);
        treeTotalWidth = maxXY[0];
        treeTotalHeight = maxXY[1];
    }

    public int toolbarHeight() {
        return TOOLBAR_H;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h,
                       int searchBoxRightX, int mouseX, int mouseY) {
        toolbarBtns.clear();

        // 1. 顶部工具栏
        g.fill(x, y, x + w, y + TOOLBAR_H, LunyiPlannerPalette.SUBBAR_BG);
        g.fill(x, y + TOOLBAR_H - 1, x + w, y + TOOLBAR_H, LunyiPlannerPalette.BORDER_SOFT);

        // 筛选胶囊（精简保留最常用的全部 / 缺料路径，保持工具栏整洁）
        int fx = searchBoxRightX + 6;
        String[][] filters = {
                {"all", "全部"},
                {"missing", "仅看缺料"}
        };
        for (String[] f : filters) {
            int bw = font.width(f[1]) + 12;
            if (fx + bw > x + w - 120) break;
            boolean active = f[0].equals(filterMode);
            boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, fx, y + 4, bw, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, fx, y + 4, bw, 16, f[1], hover, active, true);
            String fid = f[0];
            toolbarBtns.add(new ToolbarBtn(fx, y + 4, bw, 16, () -> filterMode = fid, null));
            fx += bw + 4;
        }

        // 右侧视图控制按钮（简洁居中 / 缩放 / 展开折叠 / 一键缺料加书签）
        int rx = x + w - 8;
        rx = addRightToolBtn(g, font, rx, y + 4, "居中", false, mouseX, mouseY, () -> resetView(w), "居中并重置缩放");
        rx = addRightToolBtn(g, font, rx, y + 4, "+", false, mouseX, mouseY, () -> adjustZoom(0.15F, w * 0.5F, (h - TOOLBAR_H) * 0.5F), "放大画布");
        String zoomTxt = Math.round(zoom * 100) + "%";
        int zw = font.width(zoomTxt) + 6;
        rx -= zw;
        if (rx > fx + 10) {
            g.drawString(font, zoomTxt, rx + 3, y + 8, LunyiPlannerPalette.TEXT_SECONDARY, false);
        }
        rx = addRightToolBtn(g, font, rx, y + 4, "-", false, mouseX, mouseY, () -> adjustZoom(-0.15F, w * 0.5F, (h - TOOLBAR_H) * 0.5F), "缩小画布");
        rx = addRightToolBtn(g, font, rx, y + 4, collapsedNodeIds.isEmpty() ? "折叠" : "展开", false, mouseX, mouseY, this::toggleExpandCollapseAll, "一键展开或折叠所有分支");
        List<appeng.api.stacks.AEKey> missingKeys = collectMissingKeys();
        if (PlannerJeiBridge.isAvailable() && !missingKeys.isEmpty() && rx - (font.width("★ 缺料加书签") + 12) > fx + 4) {
            addRightToolBtn(g, font, rx, y + 4, "★ 缺料加书签", false, mouseX, mouseY, () -> {
                int added = PlannerJeiBridge.bookmarkKeys(missingKeys);
                onToast.accept(added > 0
                        ? "已将 " + added + " 项缺料加入 JEI 书签"
                        : "当前 JEI 版本暂不支持自动写入书签");
            }, "将全部缺失/异常材料加入 JEI 书签（悬停节点按 A 也可单独加书签）");
        }

        // 2. 交互画布区域（严格 enableScissor 裁剪，杜绝缩放溢出遮挡顶栏底栏）
        int vpY = y + TOOLBAR_H;
        int vpH = Math.max(20, h - TOOLBAR_H);
        g.enableScissor(x, vpY, x + w, vpY + vpH);
        LunyiPlannerPalette.drawDotGrid(g, x, vpY, w, vpH, panX, panY, Math.max(12, Math.round(20 * zoom)));

        String[] terms = PinyinSearch.splitTerms(searchQuery);
        float dashPhase = (Util.getMillis() % 1200L) / 50.0F;

        // 绘制贝塞尔连线
        for (PlacedEdge e : placedEdges) {
            boolean matched = matchesFilter(e.child(), terms);
            var st = LunyiPlannerPalette.forStatus(e.child().status());
            int edgeColor = matched ? st.edge() : LunyiPlannerPalette.withAlpha(st.edge(), 45);
            boolean alert = onMissingPath.contains(e.child().nodeId()) || e.cycleBack();
            float x1 = x + panX + e.fromX() * zoom;
            float y1 = vpY + panY + e.fromY() * zoom;
            float x2 = x + panX + e.toX() * zoom;
            float y2 = vpY + panY + e.toY() * zoom;
            if (Math.max(x1, x2) < x - 20 || Math.min(x1, x2) > x + w + 20
                    || Math.max(y1, y2) < vpY - 20 || Math.min(y1, y2) > vpY + vpH + 20) {
                continue;
            }
            LunyiPlannerPalette.drawBezierEdge(g, x1, y1, x2, y2, edgeColor,
                    alert ? 2.0F : 1.3F, st.animated() && matched, dashPhase);
        }

        // 绘制节点卡片（使用矩阵缩放以保证任意 zoom 下排版比例完全一致）
        g.pose().pushPose();
        g.pose().translate(x + panX, vpY + panY, 0.0F);
        g.pose().scale(zoom, zoom, 1.0F);
        for (PlacedNode pn : placedNodes) {
            float sx = x + panX + pn.x() * zoom;
            float sy = vpY + panY + pn.y() * zoom;
            if (sx + pn.w() * zoom < x - 10 || sx > x + w + 10
                    || sy + pn.h() * zoom < vpY - 10 || sy > vpY + vpH + 10) {
                continue;
            }
            boolean matched = matchesFilter(pn.node(), terms);
            renderNodeCard(g, font, pn, matched);
        }
        g.pose().popPose();
        LunyiPlannerPalette.resetRenderState();

        // 若有超大树折叠提示，在右上角显示温和提示胶囊（抬高 Z 层防止节点 3D 物品图标穿透）
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 200.0F);
        if (snapshot.collapsedLeafCount() > 0) {
            String note = "已自动折叠 " + snapshot.collapsedLeafCount() + " 个深层叶子以保持流畅";
            int nw = font.width(note) + 12;
            LunyiPlannerPalette.drawCard(g, x + w - nw - 6, vpY + 6, nw, 15, 0xEEFFF7EA, 0xFFF0D7B4);
            g.drawString(font, note, x + w - nw, vpY + 9, 0xFF8C4E12, false);
        }

        // 左下角悬浮图例胶囊
        renderLegend(g, font, x + 6, vpY + vpH - 18, w - 12);
        g.pose().popPose();
        g.disableScissor();
    }

    private int addRightToolBtn(GuiGraphics g, Font font, int rightX, int y, String label,
                                boolean active, int mouseX, int mouseY, Runnable action, @Nullable String tip) {
        int bw = font.width(label) + 10;
        int bx = rightX - bw;
        boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, y, bw, 16);
        LunyiPlannerPalette.drawSoftButton(g, font, bx, y, bw, 16, label, hover, active, true);
        toolbarBtns.add(new ToolbarBtn(bx, y, bw, 16, action, tip));
        return bx - 3;
    }

    private void renderNodeCard(GuiGraphics g, Font font, PlacedNode pn, boolean matched) {
        TreeNode n = pn.node();
        var st = LunyiPlannerPalette.forStatus(n.status());
        int nx = Math.round(pn.x());
        int ny = Math.round(pn.y());
        int nw = Math.round(pn.w());
        int nh = Math.round(pn.h());
        boolean selected = n.nodeId() == selectedNodeId;
        boolean compact = ClientSettings.plannerCompactTree;

        int alpha = matched ? 255 : 85;
        int cardBg = LunyiPlannerPalette.withAlpha(st.cardBg(), alpha);
        int border = LunyiPlannerPalette.withAlpha(selected ? LunyiPlannerPalette.BORDER_FOCUS : st.border(), alpha);

        if (selected) {
            LunyiPlannerPalette.fillRoundedRect(g, nx - 2, ny - 2, nw + 4, nh + 4, 7, 0x4CE08524);
        }
        LunyiPlannerPalette.drawElevatedCard(g, nx, ny, nw, nh, 6, cardBg, border);

        // 左侧图标槽
        LunyiPlannerPalette.drawCard(g, nx + 4, ny + 4, 20, 20,
                LunyiPlannerPalette.withAlpha(0xFFFFFFFF, alpha),
                LunyiPlannerPalette.withAlpha(0xFFEDE0CF, alpha));
        if (matched) {
            LunyiPlannerPalette.drawKeyIcon(g, n.key(), nx + 6, ny + 6, 16);
        }

        // 名称 + 状态胶囊
        int textX = nx + 27;
        int textW = nw - 31;
        String name = n.key().getDisplayName().getString();
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, textW),
                textX, ny + 4, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_PRIMARY, alpha), false);

        String badge = pn.secondaryRef() ? "↗ 已在主支展开" : n.status().displayName();
        int bw = Math.min(textW, font.width(badge) + 6);
        g.fill(textX, ny + 14, textX + bw, ny + 23, LunyiPlannerPalette.withAlpha(st.badgeBg(), alpha));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, badge, bw - 4),
                textX + 3, ny + 15, LunyiPlannerPalette.withAlpha(st.text(), alpha), false);

        // 分隔线与双列核心数值
        g.fill(nx + 4, ny + 26, nx + nw - 4, ny + 27, LunyiPlannerPalette.withAlpha(0xFFEFE3D3, alpha));
        String leftMetric;
        String rightMetric;
        int leftColor = st.text();
        switch (n.status()) {
            case INFINITE -> {
                leftMetric = "∞ 无限供应";
                rightMetric = "需 " + QuantityExprParser.formatCompact(n.totalNeed());
            }
            case MISSING -> {
                leftMetric = "缺 " + QuantityExprParser.formatCompact(n.missingAmount());
                rightMetric = "有 " + QuantityExprParser.formatCompact(n.fromStock());
            }
            case ERROR -> {
                leftMetric = n.patternSummary();
                rightMetric = "需 " + QuantityExprParser.formatCompact(n.totalNeed());
            }
            case CATALYST -> {
                leftMetric = "复用 ×" + QuantityExprParser.formatCompact(n.totalNeed());
                rightMetric = "不消耗";
            }
            case CYCLE -> {
                leftMetric = "造 " + QuantityExprParser.formatCompact(n.toCraft());
                rightMetric = QuantityExprParser.formatCompact(n.craftTimes()) + " 轮";
            }
            case STOCK -> {
                leftMetric = "取 " + QuantityExprParser.formatCompact(n.fromStock());
                rightMetric = "无需合成";
            }
            default -> {
                leftMetric = "造 " + QuantityExprParser.formatCompact(n.toCraft());
                rightMetric = n.fromStock().signum() > 0
                        ? "存 " + QuantityExprParser.formatCompact(n.fromStock())
                        : QuantityExprParser.formatCompact(n.craftTimes()) + " 次";
            }
        }
        int rw = font.width(rightMetric);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, leftMetric, Math.max(24, nw - rw - 12)),
                nx + 5, ny + 30, LunyiPlannerPalette.withAlpha(leftColor, alpha), false);
        g.drawString(font, rightMetric, nx + nw - rw - 5, ny + 30,
                LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_SECONDARY, alpha), false);

        if (!compact) {
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.patternSummary(), nw - 10),
                    nx + 5, ny + 42, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_MUTED, alpha), false);
        }

        // 底边居中折叠/展开小胶囊
        if (pn.childCount() > 0) {
            String btnTxt = pn.collapsed() ? ("+" + pn.childCount()) : "−";
            int cbW = Math.max(16, font.width(btnTxt) + 8);
            int cbX = nx + (nw - cbW) / 2;
            int cbY = ny + nh - 5;
            LunyiPlannerPalette.drawCard(g, cbX, cbY, cbW, 10, 0xFFFFFFFF, 0xFFDECBB3);
            g.drawString(font, btnTxt, cbX + (cbW - font.width(btnTxt)) / 2, cbY + 1,
                    pn.collapsed() ? 0xFFB45309 : LunyiPlannerPalette.TEXT_SECONDARY, false);
        }
    }

    private void renderLegend(GuiGraphics g, Font font, int x, int y, int maxW) {
        String[] labels = {"需合成", "库存充足", "缺料", "∞无限", "增殖循环"};
        int[] colors = {0xFFF59E0B, 0xFF2F9E67, 0xFFDC4C3E, 0xFFD97706, 0xFFA64B7A};
        int totalW = 10;
        for (String l : labels) totalW += font.width(l) + 14;
        String hint = "· 拖拽平移 / 滚轮缩放";
        boolean showHint = totalW + font.width(hint) + 8 <= maxW;
        int pillW = Math.min(maxW, totalW + (showHint ? font.width(hint) + 6 : 0));
        LunyiPlannerPalette.drawCard(g, x, y, pillW, 14, 0xE6FFFFFF, LunyiPlannerPalette.BORDER_MAIN);
        int cx = x + 6;
        for (int i = 0; i < labels.length; i++) {
            int needW = font.width(labels[i]) + 14;
            if (cx + needW > x + pillW - 4) break;
            g.fill(cx, y + 4, cx + 6, y + 10, colors[i]);
            g.drawString(font, labels[i], cx + 8, y + 3, LunyiPlannerPalette.TEXT_SECONDARY, false);
            cx += needW;
        }
        if (showHint) {
            g.drawString(font, hint, cx, y + 3, LunyiPlannerPalette.TEXT_MUTED, false);
        }
    }

    private boolean matchesFilter(TreeNode n, String[] terms) {
        if (terms.length > 0) {
            PinyinSearch.Target target = searchIndex.get(n.nodeId());
            if (target == null || !PinyinSearch.matchesAll(target, terms)) {
                return false;
            }
        }
        return switch (filterMode) {
            case "missing" -> onMissingPath.contains(n.nodeId());
            case "cycle" -> n.status() == NodeStatus.CYCLE || n.nodeId() == 0;
            case "craft" -> n.status() == NodeStatus.CRAFT || n.status() == NodeStatus.CYCLE;
            default -> true;
        };
    }

    private void toggleCompactMode() {
        ClientSettings.plannerCompactTree = !ClientSettings.plannerCompactTree;
        ClientSettings.save();
        rebuildLayout();
    }

    private void toggleExpandCollapseAll() {
        if (!collapsedNodeIds.isEmpty()) {
            collapsedNodeIds.clear();
        } else {
            for (TreeNode n : snapshot.nodes()) {
                if (n.nodeId() != 0) collapsedNodeIds.add(n.nodeId());
            }
        }
        rebuildLayout();
    }

    private void adjustZoom(float delta, float pivotLocalX, float pivotLocalY) {
        float prev = zoom;
        float next = Math.clamp(prev + delta, 0.45F, 1.60F);
        if (next == prev) return;
        float ratio = next / prev;
        panX = pivotLocalX - (pivotLocalX - panX) * ratio;
        panY = pivotLocalY - (pivotLocalY - panY) * ratio;
        zoom = next;
    }

    public boolean mouseClicked(double mx, double my, int button, int x, int y, int w, int h) {
        if (button == 0) {
            for (ToolbarBtn b : toolbarBtns) {
                if (LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                    b.action().run();
                    return true;
                }
            }
        }
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return false;
        }
        if (button == 0) {
            // 转换到画布逻辑坐标检测节点与折叠按钮命中
            float lx = (float) ((mx - x - panX) / zoom);
            float ly = (float) ((my - vpY - panY) / zoom);
            for (int i = placedNodes.size() - 1; i >= 0; i--) {
                PlacedNode pn = placedNodes.get(i);
                if (pn.childCount() > 0) {
                    float cbX = pn.x() + (pn.w() - 24.0F) * 0.5F;
                    float cbY = pn.y() + pn.h() - 6.0F;
                    if (lx >= cbX && lx <= cbX + 24.0F && ly >= cbY && ly <= cbY + 12.0F) {
                        int nid = pn.node().nodeId();
                        if (!collapsedNodeIds.remove(nid)) collapsedNodeIds.add(nid);
                        rebuildLayout();
                        return true;
                    }
                }
                if (lx >= pn.x() && lx <= pn.x() + pn.w() && ly >= pn.y() && ly <= pn.y() + pn.h()) {
                    selectedNodeId = pn.node().nodeId();
                    onSelectNode.accept(pn.node());
                    return true;
                }
            }
            panning = true;
            panStartX = mx - panX;
            panStartY = my - panY;
            return true;
        }
        return false;
    }

    public boolean mouseDragged(double mx, double my) {
        if (!panning) return false;
        panX = (float) (mx - panStartX);
        panY = (float) (my - panStartY);
        return true;
    }

    public boolean mouseReleased() {
        if (!panning) return false;
        panning = false;
        return true;
    }

    public boolean mouseScrolled(double mx, double my, double dy, int x, int y, int w, int h) {
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH) || dy == 0) {
            return false;
        }
        adjustZoom(dy > 0 ? 0.10F : -0.10F, (float) (mx - x), (float) (my - vpY));
        return true;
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

    public @Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return null;
        }
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);
        for (int i = placedNodes.size() - 1; i >= 0; i--) {
            PlacedNode pn = placedNodes.get(i);
            if (lx >= pn.x() && lx <= pn.x() + pn.w() && ly >= pn.y() && ly <= pn.y() + pn.h()) {
                return pn.node();
            }
        }
        return null;
    }

    public @Nullable String hoveredTooltip(int mx, int my) {
        for (ToolbarBtn b : toolbarBtns) {
            if (b.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                return b.tooltip();
            }
        }
        return null;
    }

    /** 将当前合成树以暖白高清图导出到游戏目录 {@code screenshots/lunyi_tree_<时间>.png}。 */
    private void exportSnapshotPng() {
        try {
            int imgW = Math.clamp((int) Math.ceil(treeTotalWidth) + 24, 320, 2400);
            int imgH = Math.clamp((int) Math.ceil(treeTotalHeight) + 24, 240, 1800);
            try (NativeImage img = new NativeImage(imgW, imgH, true)) {
                int bgAbgr = argbToAbgr(LunyiPlannerPalette.CANVAS_BG);
                int dotAbgr = argbToAbgr(LunyiPlannerPalette.CANVAS_DOT);
                img.fillRect(0, 0, imgW, imgH, bgAbgr);
                for (int gx = 10; gx < imgW; gx += 20) {
                    for (int gy = 10; gy < imgH; gy += 20) {
                        img.setPixelRGBA(gx, gy, dotAbgr);
                    }
                }
                for (PlacedEdge e : placedEdges) {
                    int col = argbToAbgr(LunyiPlannerPalette.forStatus(e.child().status()).edge());
                    drawLineOnImage(img, Math.round(e.fromX()), Math.round(e.fromY()),
                            Math.round(e.toX()), Math.round(e.toY()), col);
                }
                for (PlacedNode pn : placedNodes) {
                    var st = LunyiPlannerPalette.forStatus(pn.node().status());
                    int nx = Math.clamp(Math.round(pn.x()), 1, imgW - 4);
                    int ny = Math.clamp(Math.round(pn.y()), 1, imgH - 4);
                    int nw = Math.min(Math.round(pn.w()), imgW - nx - 1);
                    int nh = Math.min(Math.round(pn.h()), imgH - ny - 1);
                    img.fillRect(nx, ny, nw, nh, argbToAbgr(st.border()));
                    if (nw > 2 && nh > 2) {
                        img.fillRect(nx + 1, ny + 1, nw - 2, nh - 2, argbToAbgr(st.cardBg()));
                        img.fillRect(nx + 1, ny + 1, nw - 2, Math.min(6, nh - 2), argbToAbgr(st.badgeBg()));
                    }
                }
                Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
                Files.createDirectories(dir);
                String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                Path file = dir.resolve("lunyi_tree_" + ts + ".png");
                img.writeToFile(file);
                onToast.accept("已导出合成树快照：screenshots/" + file.getFileName());
            }
        } catch (Throwable t) {
            onToast.accept("导出快照失败：" + t.getMessage());
        }
    }

    private static int argbToAbgr(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        return (a << 24) | (b << 16) | (g << 8) | r;
    }

    private static void drawLineOnImage(NativeImage img, int x0, int y0, int x1, int y1, int abgr) {
        int steps = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        int w = img.getWidth();
        int h = img.getHeight();
        for (int i = 0; i <= steps; i++) {
            int px = x0 + (x1 - x0) * i / steps;
            int py = y0 + (y1 - y0) * i / steps;
            if (px >= 0 && px < w && py >= 0 && py < h) {
                img.setPixelRGBA(px, py, abgr);
            }
        }
    }
}
