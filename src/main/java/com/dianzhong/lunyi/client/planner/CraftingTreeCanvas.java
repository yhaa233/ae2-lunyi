package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.client.PinyinSearch;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeEdge;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;

/**
 * 交互式合成树画布（子视图 1）：
 * <ul>
 *   <li>默认采用清晰的<b>自顶向下树状布局</b>，也可一键切换「中心放射状」或「自动（大树放射）」布局；</li>
 *   <li>「仅缺料」模式真正隐藏全部可合成/库存满足节点，只保留缺少材料与异常节点并紧凑排版；</li>
 *   <li>内置独立「隐藏」选项：支持<b>隐藏缺材料连线以外的线上的材料（默认）</b>、<b>隐藏全部可合成</b>与<b>不隐藏</b>；</li>
 *   <li>支持左键拖拽平移、滚轮居中缩放（0.20x ~ 2.20x）、单节点折叠/展开、一键展开/折叠与定位缺失节点；</li>
 *   <li>节点卡片内置 JEI 书签星标（★/☆）一键切换，右键直查 JEI 配方（Shift+右键查用途），中键切换 JEI 书签；</li>
 *   <li>全矢量物理像素抗锯齿卡片、微缩库存进度条与缺料路径流动脉冲高亮。</li>
 * </ul>
 */
public final class CraftingTreeCanvas {
    private static final int TOOLBAR_H = 26;
    private static final int TOOLBAR_H_GLASS = 22;
    static final int RADIAL_AUTO_NODE_THRESHOLD = 9;
    static final int RADIAL_AUTO_BREADTH_THRESHOLD = 5;
    static final float RADIAL_AUTO_WIDTH_THRESHOLD = 620.0F;

    public static final String LAYOUT_TOPDOWN = "topdown";
    public static final String LAYOUT_RADIAL = "radial";
    public static final String LAYOUT_AUTO = "auto";

    public static final String HIDE_NON_MISSING_LINES = "non_missing_lines";
    public static final String HIDE_ALL_CRAFTABLE = "all_craftable";
    public static final String HIDE_NONE = "none";

    private CraftTreeSnapshot snapshot;
    private final Consumer<TreeNode> onSelectNode;
    private final Consumer<String> onToast;

    private float panX = 16.0F;
    private float panY = 14.0F;
    private float zoom = 1.0F;
    private boolean viewInitialized = false;
    private boolean panning = false;
    private double panStartX;
    private double panStartY;

    private String filterMode = "all"; // all | missing
    private String searchQuery = "";
    private final Set<Integer> collapsedNodeIds = new HashSet<>();
    private int selectedNodeId = -1;
    private int missingCursor = -1;

    private final Map<Integer, TreeNode> nodeById = new LinkedHashMap<>();
    private final Map<Integer, PinyinSearch.Target> searchIndex = new HashMap<>();
    private final Set<Integer> missingNodeIds = new LinkedHashSet<>();
    private final Set<Integer> onMissingPath = new LinkedHashSet<>();
    private final List<PlacedNode> placedNodes = new ArrayList<>();
    private final List<PlacedEdge> placedEdges = new ArrayList<>();
    private final List<Float> radialRings = new ArrayList<>();
    private boolean effectiveRadial = false;
    private int hiddenNodeCount = 0;
    private float rootCenterX = 0.0F;
    private float rootCenterY = 0.0F;
    private float minBoundsX = 0.0F;
    private float minBoundsY = 0.0F;
    private float maxBoundsX = 300.0F;
    private float maxBoundsY = 200.0F;

    private int lastVpX;
    private int lastVpY;
    private int lastVpW = 360;
    private int lastVpH = 220;

    record PlacedNode(
            TreeNode node,
            int instanceKey,
            boolean secondaryRef,
            float x, float y, float w, float h,
            int childCount,
            boolean collapsed,
            int depth
    ) {}

    private record PlacedEdge(
            int parentNodeId,
            float fromX, float fromY, float toX, float toY,
            TreeNode child,
            boolean cycleBack,
            boolean catalyst
    ) {}

    private record ToolbarBtn(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<ToolbarBtn> toolbarBtns = new ArrayList<>();
    private final List<ToolbarBtn> overlayBtns = new ArrayList<>();

    /** 纯几何放射布局求解结果（无客户端渲染依赖，便于单元测试验证零重叠与四象限分布）。 */
    public record RadialBox(int nodeId, int depth, float x, float y, float w, float h) {}
    public record RadialLayoutSolution(
            List<RadialBox> boxes,
            List<Float> ringRadii,
            float rootCenterX,
            float rootCenterY
    ) {}

    public CraftingTreeCanvas(CraftTreeSnapshot snapshot, Consumer<TreeNode> onSelectNode, Consumer<String> onToast) {
        this.onSelectNode = onSelectNode;
        this.onToast = onToast;
        setSnapshot(snapshot);
    }

    public static boolean isMissingOrError(@Nullable TreeNode node) {
        if (node == null) return false;
        return node.status() == NodeStatus.MISSING
                || node.status() == NodeStatus.ERROR
                || node.missingAmount().signum() > 0;
    }

    public static String sanitizeLayoutPref(@Nullable String pref) {
        if (LAYOUT_RADIAL.equals(pref) || LAYOUT_AUTO.equals(pref) || LAYOUT_TOPDOWN.equals(pref)) {
            return pref;
        }
        return LAYOUT_TOPDOWN;
    }

    public static String sanitizeHideMode(@Nullable String mode) {
        if (HIDE_ALL_CRAFTABLE.equals(mode) || HIDE_NONE.equals(mode) || HIDE_NON_MISSING_LINES.equals(mode)) {
            return mode;
        }
        return HIDE_NON_MISSING_LINES;
    }

    /**
     * 计算当前过滤模式（{@code all / missing}）与独立隐藏选项（{@code non_missing_lines / all_craftable / none}）
     * 下应当保留显示的节点 ID 集合（纯算法静态入口，便于单元测试直接校验）。
     */
    public static Set<Integer> computeVisibleNodeIds(
            Set<Integer> allNodeIds,
            Set<Integer> missingOrErrorIds,
            Set<Integer> onMissingPathIds,
            @Nullable String filterMode,
            @Nullable String hideMode) {
        String cleanHide = sanitizeHideMode(hideMode);
        if ("missing".equals(filterMode) || HIDE_ALL_CRAFTABLE.equals(cleanHide)) {
            return new LinkedHashSet<>(missingOrErrorIds);
        }
        if (HIDE_NON_MISSING_LINES.equals(cleanHide) && !onMissingPathIds.isEmpty()) {
            return new LinkedHashSet<>(onMissingPathIds);
        }
        return new LinkedHashSet<>(allNodeIds);
    }

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.collapsedNodeIds.clear();
        this.nodeById.clear();
        this.searchIndex.clear();
        this.missingNodeIds.clear();
        this.onMissingPath.clear();
        this.missingCursor = -1;
        this.viewInitialized = false;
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

    public boolean isEffectiveRadial() {
        return effectiveRadial;
    }

    public boolean isViewInitialized() {
        return viewInitialized;
    }

    public void resetView(int viewportW) {
        resetView(viewportW, Math.max(160, lastVpH));
    }

    public void resetView(int viewportW, int viewportH) {
        int vw = Math.max(140, viewportW);
        int vh = Math.max(120, viewportH);
        this.viewInitialized = true;
        if (placedNodes.isEmpty()) {
            this.zoom = 1.0F;
            this.panX = 0.0F;
            this.panY = 0.0F;
            return;
        }
        float contentW = Math.max(120.0F, maxBoundsX - minBoundsX);
        float contentH = Math.max(80.0F, maxBoundsY - minBoundsY);

        if (effectiveRadial) {
            float fitW = (vw - 24.0F) / contentW;
            float fitH = (vh - 28.0F) / contentH;
            this.zoom = Math.clamp(Math.min(fitW, fitH), 0.36F, 1.0F);
            this.panX = vw * 0.5F - rootCenterX * this.zoom;
            this.panY = vh * 0.5F - rootCenterY * this.zoom;
        } else {
            float fitW = (vw - 24.0F) / contentW;
            float fitH = (vh - 30.0F) / contentH;
            this.zoom = Math.clamp(Math.min(1.0F, Math.min(fitW, Math.max(fitH, 0.72F))), 0.55F, 1.0F);
            float scaledW = contentW * this.zoom;
            float scaledH = contentH * this.zoom;
            this.panX = vw > scaledW
                    ? (vw - scaledW) * 0.5F - minBoundsX * this.zoom
                    : (14.0F - minBoundsX * this.zoom);
            this.panY = vh > scaledH + 16.0F
                    ? Math.max(12.0F, (vh - scaledH) * 0.35F) - minBoundsY * this.zoom
                    : (14.0F - minBoundsY * this.zoom);
        }
    }

    /** 将视角平滑定位到指定节点并高亮选中；若该节点当前被过滤/隐藏或父级折叠，则自动展开并显示。 */
    public boolean focusNode(int nodeId) {
        if (!containsPlacedNode(nodeId) && nodeById.containsKey(nodeId)) {
            TreeNode target = nodeById.get(nodeId);
            boolean needRebuild = false;
            if (!collapsedNodeIds.isEmpty()) {
                collapsedNodeIds.clear();
                needRebuild = true;
            }
            if ("missing".equals(filterMode) && !isMissingOrError(target)) {
                filterMode = "all";
                needRebuild = true;
            }
            String hideMode = sanitizeHideMode(ClientSettings.plannerTreeHideMode);
            if ((HIDE_ALL_CRAFTABLE.equals(hideMode) && !isMissingOrError(target))
                    || (HIDE_NON_MISSING_LINES.equals(hideMode) && !onMissingPath.isEmpty() && !onMissingPath.contains(nodeId))) {
                ClientSettings.plannerTreeHideMode = HIDE_NONE;
                ClientSettings.save();
                needRebuild = true;
            }
            if (needRebuild) {
                rebuildLayout();
            }
        }
        for (PlacedNode pn : placedNodes) {
            if (pn.node().nodeId() == nodeId) {
                float cx = pn.x() + pn.w() * 0.5F;
                float cy = pn.y() + pn.h() * 0.5F;
                this.zoom = Math.clamp(Math.max(this.zoom, 0.90F), 0.45F, 1.35F);
                this.panX = lastVpW * 0.5F - cx * this.zoom;
                this.panY = lastVpH * 0.5F - cy * this.zoom;
                this.selectedNodeId = nodeId;
                return true;
            }
        }
        return false;
    }

    private boolean containsPlacedNode(int nodeId) {
        for (PlacedNode pn : placedNodes) {
            if (pn.node().nodeId() == nodeId) return true;
        }
        return false;
    }

    /** 循环定位下一个缺失或异常节点。 */
    public @Nullable TreeNode focusNextMissingNode() {
        List<PlacedNode> issues = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (PlacedNode pn : placedNodes) {
            if (isMissingOrError(pn.node()) && seen.add(pn.node().nodeId())) {
                issues.add(pn);
            }
        }
        if (issues.isEmpty()) return null;
        missingCursor = (missingCursor + 1) % issues.size();
        PlacedNode target = issues.get(missingCursor);
        focusNode(target.node().nodeId());
        onSelectNode.accept(target.node());
        return target.node();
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
            if (isMissingOrError(n)) {
                missingNodeIds.add(n.nodeId());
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

    private static final class LayoutNode {
        final TreeNode data;
        final int instKey;
        final boolean secondaryRef;
        final int rawChildCount;
        final List<LayoutNode> children = new ArrayList<>();
        int depth;
        float subW;
        double angularWeight;
        double startAngle;
        double endAngle;
        double midAngle;
        float cx;
        float cy;

        LayoutNode(TreeNode d, int instKey, boolean sec, int rawKids) {
            this.data = d;
            this.instKey = instKey;
            this.secondaryRef = sec;
            this.rawChildCount = rawKids;
        }
    }

    private void rebuildLayout() {
        placedNodes.clear();
        placedEdges.clear();
        radialRings.clear();
        hiddenNodeCount = 0;
        if (snapshot.nodes().isEmpty()) {
            effectiveRadial = false;
            return;
        }

        String hideMode = sanitizeHideMode(ClientSettings.plannerTreeHideMode);
        Set<Integer> visibleIds = computeVisibleNodeIds(
                nodeById.keySet(), missingNodeIds, onMissingPath, filterMode, hideMode);
        hiddenNodeCount = Math.max(0, nodeById.size() - visibleIds.size());

        if (visibleIds.isEmpty()) {
            effectiveRadial = false;
            minBoundsX = 0.0F;
            minBoundsY = 0.0F;
            maxBoundsX = 240.0F;
            maxBoundsY = 120.0F;
            return;
        }

        Map<Integer, List<TreeEdge>> visibleChildrenOf = new HashMap<>();
        Set<Integer> hasVisibleParent = new HashSet<>();
        for (TreeEdge e : snapshot.edges()) {
            if (e.isCycleBackEdge()) continue;
            if (visibleIds.contains(e.parentNodeId()) && visibleIds.contains(e.childNodeId())) {
                visibleChildrenOf.computeIfAbsent(e.parentNodeId(), k -> new ArrayList<>()).add(e);
                if (e.parentNodeId() != e.childNodeId()) {
                    hasVisibleParent.add(e.childNodeId());
                }
            }
        }

        boolean compact = ClientSettings.plannerCompactTree;
        float nodeW = compact ? 116.0F : 138.0F;
        float nodeH = compact ? 44.0F : 52.0F;
        float gapX = compact ? 14.0F : 18.0F;
        float gapY = compact ? 28.0F : 34.0F;

        // 收集可见子树的根列表：若目标根节点(0)可见则优先作为主根，否则以所有无可见父节点的可见节点为根
        List<TreeNode> roots = new ArrayList<>();
        TreeNode primaryRoot = nodeById.getOrDefault(0, snapshot.nodes().get(0));
        if (visibleIds.contains(primaryRoot.nodeId())) {
            roots.add(primaryRoot);
        }
        for (int id : visibleIds) {
            if (!hasVisibleParent.contains(id)) {
                TreeNode n = nodeById.get(id);
                if (n != null && !roots.contains(n)) {
                    roots.add(n);
                }
            }
        }
        if (roots.isEmpty()) {
            // 极端环图兜底：取第一个可见节点
            int firstId = visibleIds.iterator().next();
            TreeNode n = nodeById.get(firstId);
            if (n != null) roots.add(n);
        }

        Set<Integer> expandedOnce = new HashSet<>();
        int[] nextInst = {1};
        Deque<Integer> pathStack = new ArrayDeque<>();
        List<LayoutNode> allLogicalNodes = new ArrayList<>();
        Map<Integer, Integer> depthCounts = new HashMap<>();

        java.util.function.BiFunction<TreeNode, Integer, LayoutNode> buildTree = new java.util.function.BiFunction<>() {
            @Override
            public LayoutNode apply(TreeNode cur, Integer depth) {
                List<TreeEdge> rawEdges = visibleChildrenOf.getOrDefault(cur.nodeId(), List.of());
                boolean alreadyExpanded = !expandedOnce.add(cur.nodeId());
                LayoutNode ln = new LayoutNode(cur, nextInst[0]++, alreadyExpanded && !rawEdges.isEmpty(), rawEdges.size());
                ln.depth = depth;
                allLogicalNodes.add(ln);
                depthCounts.merge(depth, 1, Integer::sum);
                if (ln.secondaryRef || collapsedNodeIds.contains(cur.nodeId()) || pathStack.contains(cur.nodeId())) {
                    return ln;
                }
                pathStack.push(cur.nodeId());
                for (TreeEdge e : rawEdges) {
                    TreeNode child = nodeById.get(e.childNodeId());
                    if (child != null) {
                        ln.children.add(apply(child, depth + 1));
                    }
                }
                pathStack.pop();
                return ln;
            }
        };

        List<LayoutNode> rootLayouts = new ArrayList<>();
        for (TreeNode r : roots) {
            if (!expandedOnce.contains(r.nodeId())) {
                rootLayouts.add(buildTree.apply(r, 0));
            }
        }
        // 补录仍未被覆盖的孤立可见节点（例如被折叠/断开的子环）
        for (int id : visibleIds) {
            if (!expandedOnce.contains(id)) {
                TreeNode n = nodeById.get(id);
                if (n != null) {
                    rootLayouts.add(buildTree.apply(n, 0));
                }
            }
        }

        // 先测算自顶向下子树总宽
        float totalTopDownW = 0.0F;
        for (int i = 0; i < rootLayouts.size(); i++) {
            LayoutNode rl = rootLayouts.get(i);
            measureSubtreeWidth(rl, nodeW, gapX);
            totalTopDownW += rl.subW + (i > 0 ? gapX * 1.5F : 0.0F);
        }

        boolean allLeafForest = rootLayouts.size() > 1 && rootLayouts.stream().allMatch(r -> r.children.isEmpty());
        int maxBreadth = 1;
        for (int c : depthCounts.values()) maxBreadth = Math.max(maxBreadth, c);
        String pref = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        boolean canRadial = allLogicalNodes.size() > 1;
        boolean shouldUseRadial = canRadial && switch (pref) {
            case LAYOUT_RADIAL -> true;
            case LAYOUT_TOPDOWN -> false;
            default -> !allLeafForest && (allLogicalNodes.size() >= RADIAL_AUTO_NODE_THRESHOLD
                    || maxBreadth >= RADIAL_AUTO_BREADTH_THRESHOLD
                    || totalTopDownW > RADIAL_AUTO_WIDTH_THRESHOLD);
        };
        this.effectiveRadial = shouldUseRadial;

        if (shouldUseRadial) {
            float rNodeW = compact ? 112.0F : 130.0F;
            float rNodeH = compact ? 42.0F : 48.0F;
            if (rootLayouts.size() == 1) {
                buildRadialLayout(rootLayouts.get(0), rNodeW, rNodeH);
            } else {
                buildRadialForestLayout(rootLayouts, rNodeW, rNodeH);
            }
        } else if (allLeafForest) {
            buildLeafGridLayout(rootLayouts, nodeW, nodeH, gapX, 16.0F);
        } else {
            buildTopDownForestLayout(rootLayouts, nodeW, nodeH, gapX, gapY);
        }
    }

    /** 仅剩缺失材料卡片（无中间可合成节点）时，采用优雅自适应多列网格排布，避免拉成过长单行。 */
    private void buildLeafGridLayout(List<LayoutNode> leaves, float nodeW, float nodeH, float gapX, float gapY) {
        int count = leaves.size();
        int cols = count <= 2 ? count : (count <= 6 ? 3 : Math.min(4, (int) Math.ceil(Math.sqrt(count))));
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        for (int i = 0; i < count; i++) {
            LayoutNode n = leaves.get(i);
            int col = i % cols;
            int row = i / cols;
            float x = 16.0F + col * (nodeW + gapX);
            float y = 16.0F + row * (nodeH + gapY);
            placedNodes.add(new PlacedNode(
                    n.data, n.instKey, false, x, y, nodeW, nodeH,
                    0, false, 0));
            minX = Math.min(minX, x - 16.0F);
            minY = Math.min(minY, y - 14.0F);
            maxX = Math.max(maxX, x + nodeW + 16.0F);
            maxY = Math.max(maxY, y + nodeH + 20.0F);
        }
        minBoundsX = Float.isFinite(minX) ? minX : 0.0F;
        minBoundsY = Float.isFinite(minY) ? minY : 0.0F;
        maxBoundsX = Float.isFinite(maxX) ? maxX : nodeW + 32.0F;
        maxBoundsY = Float.isFinite(maxY) ? maxY : nodeH + 34.0F;
        rootCenterX = (minBoundsX + maxBoundsX) * 0.5F;
        rootCenterY = (minBoundsY + maxBoundsY) * 0.5F;
    }

    private static void measureSubtreeWidth(LayoutNode n, float nodeW, float gapX) {
        if (n.children.isEmpty()) {
            n.subW = nodeW;
            return;
        }
        float sum = 0.0F;
        for (int i = 0; i < n.children.size(); i++) {
            LayoutNode c = n.children.get(i);
            measureSubtreeWidth(c, nodeW, gapX);
            sum += c.subW + (i > 0 ? gapX : 0.0F);
        }
        n.subW = Math.max(nodeW, sum);
    }

    private void buildTopDownForestLayout(List<LayoutNode> roots, float nodeW, float nodeH, float gapX, float gapY) {
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        boolean[] rootCaptured = {false};
        interface Assigner {
            void place(LayoutNode n, float leftX, int depth);
        }
        Assigner[] ref = new Assigner[1];
        ref[0] = (n, leftX, depth) -> {
            float x = leftX + (n.subW - nodeW) * 0.5F;
            float y = 14.0F + depth * (nodeH + gapY);
            if (depth == 0 && !rootCaptured[0]) {
                rootCenterX = x + nodeW * 0.5F;
                rootCenterY = y + nodeH * 0.5F;
                rootCaptured[0] = true;
            }
            placedNodes.add(new PlacedNode(
                    n.data, n.instKey, n.secondaryRef, x, y, nodeW, nodeH,
                    n.secondaryRef ? 0 : n.rawChildCount,
                    collapsedNodeIds.contains(n.data.nodeId()),
                    depth));
            bounds[0] = Math.min(bounds[0], x - 16.0F);
            bounds[1] = Math.min(bounds[1], y - 14.0F);
            bounds[2] = Math.max(bounds[2], x + nodeW + 16.0F);
            bounds[3] = Math.max(bounds[3], y + nodeH + 24.0F);

            float childrenTotal = 0.0F;
            for (int i = 0; i < n.children.size(); i++) {
                childrenTotal += n.children.get(i).subW + (i > 0 ? gapX : 0.0F);
            }
            float curX = leftX + (n.subW - childrenTotal) * 0.5F;
            for (LayoutNode c : n.children) {
                float cx = curX + (c.subW - nodeW) * 0.5F;
                float cy = 14.0F + (depth + 1) * (nodeH + gapY);
                placedEdges.add(new PlacedEdge(
                        n.data.nodeId(),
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

        float startX = 16.0F;
        for (LayoutNode r : roots) {
            ref[0].place(r, startX, 0);
            startX += r.subW + gapX * 1.5F;
        }
        minBoundsX = Float.isFinite(bounds[0]) ? bounds[0] : 0.0F;
        minBoundsY = Float.isFinite(bounds[1]) ? bounds[1] : 0.0F;
        maxBoundsX = Float.isFinite(bounds[2]) ? bounds[2] : nodeW + 32.0F;
        maxBoundsY = Float.isFinite(bounds[3]) ? bounds[3] : nodeH + 36.0F;
    }

    /**
     * 中心放射状（Sunburst）无重叠布局：
     * 最终目标物品位于圆心，按深度逐环向外 360° 辐射，并通过双遍矩形间距求解器保证任意深度任意节点均零重叠。
     */
    private void buildRadialLayout(LayoutNode rootLayout, float nodeW, float nodeH) {
        computeAngularWeights(rootLayout);
        rootLayout.startAngle = -Math.PI * 0.5D;
        rootLayout.endAngle = Math.PI * 1.5D;
        rootLayout.midAngle = -Math.PI * 0.5D;
        assignSectorAngles(rootLayout);

        Map<Integer, List<LayoutNode>> byDepth = new TreeMap<>();
        collectByDepth(rootLayout, byDepth);
        int maxDepth = byDepth.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        float[] radii = solveCollisionFreeRingRadii(byDepth, maxDepth, nodeW, nodeH);
        for (int d = 1; d <= maxDepth; d++) {
            radialRings.add(radii[d]);
        }

        rootLayout.cx = 0.0F;
        rootLayout.cy = 0.0F;
        for (int d = 1; d <= maxDepth; d++) {
            float r = radii[d];
            for (LayoutNode ln : byDepth.getOrDefault(d, List.of())) {
                ln.cx = (float) (Math.cos(ln.midAngle) * r);
                ln.cy = (float) (Math.sin(ln.midAngle) * r);
            }
        }

        rootCenterX = 0.0F;
        rootCenterY = 0.0F;
        float minX = -nodeW * 0.5F - 24.0F;
        float minY = -nodeH * 0.5F - 24.0F;
        float maxX = nodeW * 0.5F + 24.0F;
        float maxY = nodeH * 0.5F + 24.0F;

        for (List<LayoutNode> levelNodes : byDepth.values()) {
            for (LayoutNode ln : levelNodes) {
                float x = ln.cx - nodeW * 0.5F;
                float y = ln.cy - nodeH * 0.5F;
                placedNodes.add(new PlacedNode(
                        ln.data, ln.instKey, ln.secondaryRef, x, y, nodeW, nodeH,
                        ln.secondaryRef ? 0 : ln.rawChildCount,
                        collapsedNodeIds.contains(ln.data.nodeId()),
                        ln.depth));
                minX = Math.min(minX, x - 24.0F);
                minY = Math.min(minY, y - 24.0F);
                maxX = Math.max(maxX, x + nodeW + 24.0F);
                maxY = Math.max(maxY, y + nodeH + 28.0F);

                for (LayoutNode c : ln.children) {
                    float[] fromPt = rectBorderAnchor(ln.cx, ln.cy, nodeW, nodeH, c.cx - ln.cx, c.cy - ln.cy);
                    float[] toPt = rectBorderAnchor(c.cx, c.cy, nodeW, nodeH, ln.cx - c.cx, ln.cy - c.cy);
                    placedEdges.add(new PlacedEdge(
                            ln.data.nodeId(),
                            fromPt[0], fromPt[1], toPt[0], toPt[1],
                            c.data,
                            c.data.status() == NodeStatus.CYCLE,
                            c.data.status() == NodeStatus.CATALYST
                    ));
                }
            }
        }
        minBoundsX = minX;
        minBoundsY = minY;
        maxBoundsX = maxX;
        maxBoundsY = maxY;
    }

    /** 多根森林 / 仅缺料多叶子在「中心放射状」模式下的无重叠星环布局：所有根节点沿第 1 环均匀 360° 分布，子树逐环向外辐射。 */
    private void buildRadialForestLayout(List<LayoutNode> roots, float nodeW, float nodeH) {
        LayoutNode virtualCenter = new LayoutNode(null, -1, false, roots.size());
        virtualCenter.depth = 0;
        for (LayoutNode r : roots) {
            shiftDepth(r, 1);
            virtualCenter.children.add(r);
        }
        computeAngularWeights(virtualCenter);
        virtualCenter.startAngle = -Math.PI * 0.5D;
        virtualCenter.endAngle = Math.PI * 1.5D;
        virtualCenter.midAngle = -Math.PI * 0.5D;
        assignSectorAngles(virtualCenter);

        Map<Integer, List<LayoutNode>> byDepth = new TreeMap<>();
        for (LayoutNode r : roots) {
            collectByDepth(r, byDepth);
        }
        int maxDepth = byDepth.keySet().stream().mapToInt(Integer::intValue).max().orElse(1);
        float[] radii = solveCollisionFreeRingRadii(byDepth, maxDepth, nodeW, nodeH);
        for (int d = 1; d <= maxDepth; d++) {
            radialRings.add(radii[d]);
        }

        for (int d = 1; d <= maxDepth; d++) {
            float r = radii[d];
            for (LayoutNode ln : byDepth.getOrDefault(d, List.of())) {
                ln.cx = (float) (Math.cos(ln.midAngle) * r);
                ln.cy = (float) (Math.sin(ln.midAngle) * r);
            }
        }

        rootCenterX = 0.0F;
        rootCenterY = 0.0F;
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        for (List<LayoutNode> levelNodes : byDepth.values()) {
            for (LayoutNode ln : levelNodes) {
                float x = ln.cx - nodeW * 0.5F;
                float y = ln.cy - nodeH * 0.5F;
                placedNodes.add(new PlacedNode(
                        ln.data, ln.instKey, ln.secondaryRef, x, y, nodeW, nodeH,
                        ln.secondaryRef ? 0 : ln.rawChildCount,
                        collapsedNodeIds.contains(ln.data.nodeId()),
                        ln.depth - 1));
                minX = Math.min(minX, x - 24.0F);
                minY = Math.min(minY, y - 24.0F);
                maxX = Math.max(maxX, x + nodeW + 24.0F);
                maxY = Math.max(maxY, y + nodeH + 28.0F);

                for (LayoutNode c : ln.children) {
                    float[] fromPt = rectBorderAnchor(ln.cx, ln.cy, nodeW, nodeH, c.cx - ln.cx, c.cy - ln.cy);
                    float[] toPt = rectBorderAnchor(c.cx, c.cy, nodeW, nodeH, ln.cx - c.cx, ln.cy - c.cy);
                    placedEdges.add(new PlacedEdge(
                            ln.data.nodeId(),
                            fromPt[0], fromPt[1], toPt[0], toPt[1],
                            c.data,
                            c.data.status() == NodeStatus.CYCLE,
                            c.data.status() == NodeStatus.CATALYST
                    ));
                }
            }
        }
        minBoundsX = Float.isFinite(minX) ? minX : -nodeW;
        minBoundsY = Float.isFinite(minY) ? minY : -nodeH;
        maxBoundsX = Float.isFinite(maxX) ? maxX : nodeW;
        maxBoundsY = Float.isFinite(maxY) ? maxY : nodeH;
    }

    private static void shiftDepth(LayoutNode n, int delta) {
        n.depth += delta;
        for (LayoutNode c : n.children) {
            shiftDepth(c, delta);
        }
    }

    private static double computeAngularWeights(LayoutNode n) {
        if (n.children.isEmpty()) {
            n.angularWeight = 1.0D;
            return 1.0D;
        }
        double sum = 0.0D;
        for (LayoutNode c : n.children) {
            sum += computeAngularWeights(c);
        }
        n.angularWeight = Math.max(1.0D, sum);
        return n.angularWeight;
    }

    private static void assignSectorAngles(LayoutNode parent) {
        if (parent.children.isEmpty()) return;
        double span = parent.endAngle - parent.startAngle;

        // 单分支链在放射模式下沿同心轨螺旋展开，避免全部笔直向下排成一列而与自顶向下树状雷同
        if (parent.children.size() == 1) {
            LayoutNode only = parent.children.get(0);
            double nextMid = parent.depth == 0 ? (-Math.PI / 6.0D) : (parent.midAngle + 0.42D);
            double childSpan = parent.depth == 0 ? Math.PI : Math.min(span, Math.PI * 0.85D);
            only.midAngle = nextMid;
            only.startAngle = nextMid - childSpan * 0.5D;
            only.endAngle = nextMid + childSpan * 0.5D;
            assignSectorAngles(only);
            return;
        }

        double totalWeight = 0.0D;
        for (LayoutNode c : parent.children) totalWeight += c.angularWeight;
        if (totalWeight <= 0.0D) totalWeight = parent.children.size();

        double cur = parent.startAngle;
        for (LayoutNode c : parent.children) {
            double slice = span * (c.angularWeight / totalWeight);
            c.startAngle = cur;
            c.endAngle = cur + slice;
            c.midAngle = cur + slice * 0.5D;
            cur += slice;
            assignSectorAngles(c);
        }
    }

    private static void collectByDepth(LayoutNode n, Map<Integer, List<LayoutNode>> map) {
        map.computeIfAbsent(n.depth, k -> new ArrayList<>()).add(n);
        for (LayoutNode c : n.children) {
            collectByDepth(c, map);
        }
    }

    private static float[] solveCollisionFreeRingRadii(
            Map<Integer, List<LayoutNode>> byDepth, int maxDepth, float nodeW, float nodeH) {
        float[] radii = new float[maxDepth + 1];
        radii[0] = 0.0F;
        float padX = 14.0F;
        float padY = 12.0F;
        float reqDx = nodeW + padX;
        float reqDy = nodeH + padY;
        float baseRadialStep = (float) Math.hypot(nodeW * 0.55F, nodeH * 0.55F) * 2.0F + 26.0F;

        for (int d = 1; d <= maxDepth; d++) {
            List<LayoutNode> ring = byDepth.getOrDefault(d, List.of());
            ring.sort(Comparator.comparingDouble(n -> n.midAngle));

            float r = radii[d - 1] + baseRadialStep;
            if (d == 1) {
                for (LayoutNode n : ring) {
                    double ux = Math.abs(Math.cos(n.midAngle));
                    double uy = Math.abs(Math.sin(n.midAngle));
                    float need = minRadiusToSeparate(ux, uy, reqDx, reqDy);
                    r = Math.max(r, need);
                }
            }

            int count = ring.size();
            if (count > 1) {
                for (int i = 0; i < count; i++) {
                    double a1 = ring.get(i).midAngle;
                    double c1 = Math.cos(a1);
                    double s1 = Math.sin(a1);
                    int limit = Math.min(count - 1, 12);
                    for (int step = 1; step <= limit; step++) {
                        int j = (i + step) % count;
                        if (j == i) continue;
                        double a2 = ring.get(j).midAngle;
                        double udx = Math.abs(Math.cos(a2) - c1);
                        double udy = Math.abs(Math.sin(a2) - s1);
                        float need = minRadiusToSeparate(udx, udy, reqDx, reqDy);
                        if (Float.isFinite(need)) {
                            r = Math.max(r, need);
                        }
                    }
                }
            }

            List<LayoutNode> prevRing = byDepth.getOrDefault(d - 1, List.of());
            if (d > 1 && !prevRing.isEmpty()) {
                float rPrev = radii[d - 1];
                for (LayoutNode cur : ring) {
                    double cc = Math.cos(cur.midAngle);
                    double ss = Math.sin(cur.midAngle);
                    for (LayoutNode prev : prevRing) {
                        double px = Math.cos(prev.midAngle) * rPrev;
                        double py = Math.sin(prev.midAngle) * rPrev;
                        for (int guard = 0; guard < 40; guard++) {
                            double nx = cc * r;
                            double ny = ss * r;
                            if (Math.abs(nx - px) >= reqDx || Math.abs(ny - py) >= reqDy) {
                                break;
                            }
                            r += 12.0F;
                        }
                    }
                }
            }
            radii[d] = r;
        }
        return radii;
    }

    private static float minRadiusToSeparate(double udx, double udy, float reqDx, float reqDy) {
        float rx = udx > 1e-5D ? (float) (reqDx / udx) : Float.POSITIVE_INFINITY;
        float ry = udy > 1e-5D ? (float) (reqDy / udy) : Float.POSITIVE_INFINITY;
        return Math.min(rx, ry);
    }

    private static float[] rectBorderAnchor(float cx, float cy, float w, float h, float dx, float dy) {
        if (Math.abs(dx) < 1e-4F && Math.abs(dy) < 1e-4F) {
            return new float[]{cx, cy};
        }
        float hw = w * 0.5F + 1.0F;
        float hh = h * 0.5F + 1.0F;
        float tx = Math.abs(dx) > 1e-4F ? hw / Math.abs(dx) : Float.POSITIVE_INFINITY;
        float ty = Math.abs(dy) > 1e-4F ? hh / Math.abs(dy) : Float.POSITIVE_INFINITY;
        float t = Math.min(tx, ty);
        return new float[]{cx + dx * t, cy + dy * t};
    }

    /** 纯算法静态入口：供单元测试直接验证任意树结构的放射布局零重叠与四周辐射分布。 */
    public static RadialLayoutSolution computeRadialLayoutForTest(
            int rootId, Map<Integer, List<Integer>> childrenByParent, float nodeW, float nodeH) {
        int[] nextInst = {1};
        Set<Integer> visited = new HashSet<>();
        Map<Integer, Integer> instToId = new HashMap<>();
        java.util.function.BiFunction<Integer, Integer, LayoutNode> buildWithIds = new java.util.function.BiFunction<>() {
            @Override
            public LayoutNode apply(Integer id, Integer depth) {
                List<Integer> kids = childrenByParent.getOrDefault(id, List.of());
                boolean sec = !visited.add(id);
                int inst = nextInst[0]++;
                instToId.put(inst, id);
                LayoutNode ln = new LayoutNode(null, inst, sec, kids.size());
                ln.depth = depth;
                if (!sec) {
                    for (int k : kids) {
                        ln.children.add(apply(k, depth + 1));
                    }
                }
                return ln;
            }
        };
        LayoutNode root = buildWithIds.apply(rootId, 0);
        computeAngularWeights(root);
        root.startAngle = -Math.PI * 0.5D;
        root.endAngle = Math.PI * 1.5D;
        root.midAngle = -Math.PI * 0.5D;
        assignSectorAngles(root);
        Map<Integer, List<LayoutNode>> byDepth = new TreeMap<>();
        collectByDepth(root, byDepth);
        int maxDepth = byDepth.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        float[] radii = solveCollisionFreeRingRadii(byDepth, maxDepth, nodeW, nodeH);

        List<Float> ringList = new ArrayList<>();
        for (int d = 1; d <= maxDepth; d++) ringList.add(radii[d]);

        root.cx = 0.0F;
        root.cy = 0.0F;
        for (int d = 1; d <= maxDepth; d++) {
            float r = radii[d];
            for (LayoutNode ln : byDepth.getOrDefault(d, List.of())) {
                ln.cx = (float) (Math.cos(ln.midAngle) * r);
                ln.cy = (float) (Math.sin(ln.midAngle) * r);
            }
        }
        List<RadialBox> boxes = new ArrayList<>();
        for (List<LayoutNode> lvl : byDepth.values()) {
            for (LayoutNode ln : lvl) {
                boxes.add(new RadialBox(
                        instToId.getOrDefault(ln.instKey, ln.instKey),
                        ln.depth,
                        ln.cx - nodeW * 0.5F,
                        ln.cy - nodeH * 0.5F,
                        nodeW,
                        nodeH));
            }
        }
        return new RadialLayoutSolution(List.copyOf(boxes), List.copyOf(ringList), 0.0F, 0.0F);
    }

    public int toolbarHeight() {
        return LunyiPlannerPalette.isGlass() ? TOOLBAR_H_GLASS : TOOLBAR_H;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h,
                       int searchBoxRightX, int mouseX, int mouseY) {
        toolbarBtns.clear();
        overlayBtns.clear();
        boolean glass = LunyiPlannerPalette.isGlass();
        int tbH = toolbarHeight();
        int vpY = y + tbH;
        int vpH = Math.max(20, h - tbH);
        this.lastVpX = x;
        this.lastVpY = vpY;
        this.lastVpW = w;
        this.lastVpH = vpH;
        if (!viewInitialized) {
            resetView(w, vpH);
        }

        // 1. 顶部工具栏（液态玻璃模式下进一步精简：仅保留核心筛选、排布与居中，缩放由滚轮直接完成）
        LunyiPlannerPalette.fillGradientF(g, x, y, x + w, y + tbH,
                glass ? LunyiPlannerPalette.subbarBg() : 0xFFF8F1E7, LunyiPlannerPalette.subbarBg());
        LunyiPlannerPalette.drawHairlineH(g, x, y + tbH - LunyiPlannerPalette.hairlineWidth(),
                x + w, LunyiPlannerPalette.borderMain());

        int btnY = y + (glass ? 3 : 5);
        int btnH = glass ? 15 : 16;

        // 先计算右侧视图控制区，确保左/右控件组永不重叠
        int rx = x + w - 6;
        rx = addRightToolBtn(g, font, rx, btnY, btnH, "居中", false, mouseX, mouseY,
                () -> resetView(w, vpH), "居中并自动适配缩放");
        if (!glass) {
            rx = addRightToolBtn(g, font, rx, btnY, btnH, "+", false, mouseX, mouseY,
                    () -> adjustZoom(0.15F, w * 0.5F, vpH * 0.5F), "放大画布");
            String zoomTxt = Math.round(zoom * 100) + "%";
            int zw = font.width(zoomTxt) + 4;
            int leftMinRight = searchBoxRightX + 138;
            if (rx - zw > leftMinRight + 62) {
                rx -= zw;
                g.drawString(font, zoomTxt, rx + 2, btnY + 4, LunyiPlannerPalette.textSecondary(), false);
            }
            rx = addRightToolBtn(g, font, rx, btnY, btnH, "-", false, mouseX, mouseY,
                    () -> adjustZoom(-0.15F, w * 0.5F, vpH * 0.5F), "缩小画布");
            if (rx - 36 > leftMinRight + 32) {
                rx = addRightToolBtn(g, font, rx, btnY, btnH, collapsedNodeIds.isEmpty() ? "折叠" : "展开", false,
                        mouseX, mouseY, this::toggleExpandCollapseAll, "一键展开或折叠所有分支");
            }
        }
        String layoutPref = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        String layoutLbl = glass
                ? switch (layoutPref) {
                    case LAYOUT_RADIAL -> "放射";
                    case LAYOUT_AUTO -> effectiveRadial ? "自动·放射" : "自动·树";
                    default -> "树状";
                }
                : switch (layoutPref) {
                    case LAYOUT_RADIAL -> "✦ 放射";
                    case LAYOUT_AUTO -> effectiveRadial ? "✦ 自动·放射" : "↓ 自动·树状";
                    default -> "↓ 树状";
                };
        int layoutBtnW = font.width(layoutLbl) + 8;
        int minLeftReserve = glass ? (searchBoxRightX + 68) : (searchBoxRightX + 128);
        if (rx - layoutBtnW > minLeftReserve) {
            rx = addRightToolBtn(g, font, rx, btnY, btnH, layoutLbl, effectiveRadial, mouseX, mouseY,
                    this::cycleLayoutMode,
                    "切换合成树排布：自顶向下树状（默认）/ 中心放射 / 自动");
        }

        int leftLimit = rx - 4;
        int fx = searchBoxRightX + 5;

        if (glass) {
            // 液态玻璃精简模式：单个「仅缺料」切换按钮
            boolean missOnly = "missing".equals(filterMode);
            String mLbl = "仅缺料";
            int mw = font.width(mLbl) + 10;
            if (fx + mw <= leftLimit) {
                boolean mHov = LunyiPlannerPalette.inRect(mouseX, mouseY, fx, btnY, mw, btnH);
                LunyiPlannerPalette.drawSoftButton(g, font, fx, btnY, mw, btnH, mLbl, mHov, missOnly, true);
                toolbarBtns.add(new ToolbarBtn(fx, btnY, mw, btnH, () -> {
                    filterMode = missOnly ? "all" : "missing";
                    rebuildLayout();
                    resetView(lastVpW, lastVpH);
                }, "切换是否仅显示缺失/异常材料节点"));
                fx += mw + 4;
            }
        } else {
            // 暖白模式：完整分段筛选组（全部 / 仅缺料）
            String[][] filters = {
                    {"all", "全部"},
                    {"missing", "仅缺料"}
            };
            int segW = 4;
            for (String[] f : filters) segW += font.width(f[1]) + 8;
            if (fx + segW <= leftLimit) {
                LunyiPlannerPalette.drawRoundedCardF(g, fx, btnY - 1, segW, btnH + 2, 5.0F,
                        LunyiPlannerPalette.wellBg(), LunyiPlannerPalette.borderMain());
                int cx = fx + 2;
                for (String[] f : filters) {
                    int bw = font.width(f[1]) + 7;
                    boolean active = f[0].equals(filterMode);
                    boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, cx, btnY, bw, btnH);
                    LunyiPlannerPalette.drawSoftButton(g, font, cx, btnY, bw, btnH, f[1], hover, active, true);
                    String fid = f[0];
                    String tip = "missing".equals(fid)
                            ? "仅缺料：隐藏全部可合成/满足节点，只保留缺少材料"
                            : "显示合成树（配合右侧独立隐藏选项使用）";
                    toolbarBtns.add(new ToolbarBtn(cx, btnY, bw, btnH, () -> {
                        if (!fid.equals(filterMode)) {
                            filterMode = fid;
                            rebuildLayout();
                            resetView(lastVpW, lastVpH);
                        }
                    }, tip));
                    cx += bw + 1;
                }
                fx += segW + 5;
            }

            // 独立「隐藏」选项按钮：暖白模式放在工具栏（液态玻璃模式可在设置中切换）
            String hideMode = sanitizeHideMode(ClientSettings.plannerTreeHideMode);
            boolean hideActive = !HIDE_NONE.equals(hideMode);
            String hideLbl = switch (hideMode) {
                case HIDE_ALL_CRAFTABLE -> "隐:全可合成";
                case HIDE_NONE -> "隐:关";
                default -> "隐:非缺料线";
            };
            int hideW = font.width(hideLbl) + 10;
            if (fx + hideW > leftLimit && hideW > 36) {
                hideLbl = switch (hideMode) {
                    case HIDE_ALL_CRAFTABLE -> "隐可合成";
                    case HIDE_NONE -> "隐:关";
                    default -> "隐非缺线";
                };
                hideW = font.width(hideLbl) + 8;
            }
            if (fx + hideW <= leftLimit + 2) {
                LunyiPlannerPalette.drawHairlineV(g, fx - 3.0F, btnY + 2.0F, btnY + btnH - 2.0F, LunyiPlannerPalette.borderMain());
                boolean hideHover = LunyiPlannerPalette.inRect(mouseX, mouseY, fx, btnY, hideW, btnH);
                if (hideActive) {
                    LunyiPlannerPalette.drawTintedButton(g, font, fx, btnY, hideW, btnH, hideLbl, hideHover,
                            0xFFFFEBD0, 0xFFFDE0B6, 0xFFD97706, 0xFF8C3F05);
                } else {
                    LunyiPlannerPalette.drawSoftButton(g, font, fx, btnY, hideW, btnH, hideLbl, hideHover, false, true);
                }
                String hideTip = switch (hideMode) {
                    case HIDE_ALL_CRAFTABLE -> "当前隐藏模式：隐藏全部可合成（只留缺料节点）· 点击切换为「不隐藏」";
                    case HIDE_NONE -> "当前隐藏模式：不隐藏（显示全部枝干）· 点击切换为「隐藏缺材料连线以外的线」";
                    default -> "当前隐藏模式：隐藏缺材料连线以外的线上的材料（默认）· 点击切换为「隐藏全部可合成」";
                };
                toolbarBtns.add(new ToolbarBtn(fx, btnY, hideW, btnH, this::cycleHideMode, hideTip));
            }
        }
        String hideMode = sanitizeHideMode(ClientSettings.plannerTreeHideMode);

        // 2. 交互画布区域（严格 enableScissor 裁剪）
        g.enableScissor(x, vpY, x + w, vpY + vpH);
        LunyiPlannerPalette.drawDotGrid(g, x, vpY, w, vpH, panX, panY, Math.max(12, Math.round(20 * zoom)));

        // 空状态视图（例如当前规划无缺料时开启了「仅缺料」或「隐藏全部可合成」）
        if (placedNodes.isEmpty()) {
            renderEmptyState(g, font, x, vpY, w, vpH, mouseX, mouseY);
            g.disableScissor();
            return;
        }

        float screenRootX = x + panX + rootCenterX * zoom;
        float screenRootY = vpY + panY + rootCenterY * zoom;

        if (effectiveRadial) {
            for (float ringR : radialRings) {
                LunyiPlannerPalette.drawRingOutline(g, screenRootX, screenRootY, ringR * zoom, LunyiPlannerPalette.ringGuide());
            }
        }

        boolean mouseInVp = LunyiPlannerPalette.inRect(mouseX, mouseY, x, vpY, w, vpH);
        float logicMx = mouseInVp ? (mouseX - x - panX) / zoom : -100000.0F;
        float logicMy = mouseInVp ? (mouseY - vpY - panY) / zoom : -100000.0F;
        PlacedNode hoveredNode = mouseInVp ? findPlacedNodeAt(logicMx, logicMy) : null;
        int hoveredId = hoveredNode != null ? hoveredNode.node().nodeId() : -1;

        String[] terms = PinyinSearch.splitTerms(searchQuery);
        float dashPhase = (Util.getMillis() % 1200L) / 50.0F;

        // 绘制抗锯齿连线（与当前悬停/选中节点相连的边适度加亮）
        for (PlacedEdge e : placedEdges) {
            boolean matched = matchesSearch(e.child(), terms);
            boolean emphasized = hoveredId == e.parentNodeId() || hoveredId == e.child().nodeId()
                    || selectedNodeId == e.parentNodeId() || selectedNodeId == e.child().nodeId();
            var st = LunyiPlannerPalette.forStatus(e.child().status());
            int empAccent = glass ? 0xFF7DD3FC : 0xFFFF9A2E;
            int edgeColor = matched
                    ? (emphasized ? LunyiPlannerPalette.lerpColor(st.edge(), empAccent, 0.30F) : st.edge())
                    : LunyiPlannerPalette.withAlpha(st.edge(), 45);
            boolean alert = onMissingPath.contains(e.child().nodeId()) || e.cycleBack();
            float thickness = emphasized ? (alert ? 2.4F : 1.9F) : (alert ? 2.0F : 1.4F);

            float x1 = x + panX + e.fromX() * zoom;
            float y1 = vpY + panY + e.fromY() * zoom;
            float x2 = x + panX + e.toX() * zoom;
            float y2 = vpY + panY + e.toY() * zoom;
            if (Math.max(x1, x2) < x - 28 || Math.min(x1, x2) > x + w + 28
                    || Math.max(y1, y2) < vpY - 28 || Math.min(y1, y2) > vpY + vpH + 28) {
                continue;
            }
            if (effectiveRadial) {
                LunyiPlannerPalette.drawRadialEdge(g, x1, y1, x2, y2, screenRootX, screenRootY,
                        edgeColor, thickness, st.animated() && matched, dashPhase);
            } else {
                LunyiPlannerPalette.drawBezierEdge(g, x1, y1, x2, y2, edgeColor,
                        thickness, st.animated() && matched, dashPhase);
            }
        }

        // 绘制高精细矢量节点卡片
        g.pose().pushPose();
        g.pose().translate(x + panX, vpY + panY, 0.0F);
        g.pose().scale(zoom, zoom, 1.0F);
        for (PlacedNode pn : placedNodes) {
            float sx = x + panX + pn.x() * zoom;
            float sy = vpY + panY + pn.y() * zoom;
            if (sx + pn.w() * zoom < x - 12 || sx > x + w + 12
                    || sy + pn.h() * zoom < vpY - 12 || sy > vpY + vpH + 12) {
                continue;
            }
            boolean matched = matchesSearch(pn.node(), terms);
            boolean hovered = hoveredNode == pn;
            renderNodeCard(g, font, pn, matched, hovered, logicMx, logicMy);
        }
        g.pose().popPose();
        LunyiPlannerPalette.resetRenderState();

        // 悬浮提示胶囊与图例（抬高 Z 避免被 3D 物品图标穿透）
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 200.0F);
        int topBadgeRight = x + w - 6;
        if (hiddenNodeCount > 0) {
            String hNote = "missing".equals(filterMode)
                    ? ("仅缺料 · 已隐藏 " + hiddenNodeCount + " 项")
                    : (HIDE_ALL_CRAFTABLE.equals(hideMode)
                    ? ("已隐藏 " + hiddenNodeCount + " 项可合成 · 点此显示全部")
                    : ("已隐藏 " + hiddenNodeCount + " 项非缺料线 · 点此显示全部"));
            int nw = Math.min(w - 16, font.width(hNote) + 14);
            int nx = topBadgeRight - nw;
            int ny = vpY + 6;
            boolean hHov = LunyiPlannerPalette.inRect(mouseX, mouseY, nx, ny, nw, 15);
            LunyiPlannerPalette.drawRoundedCardF(g, nx, ny, nw, 15, 7.5F,
                    glass ? (hHov ? 0xCC163B59 : 0xB80E273D) : (hHov ? 0xFFFEEBD2 : 0xF0FFF8EC),
                    hHov ? LunyiPlannerPalette.borderFocus() : (glass ? 0x9938BDF8 : 0xFFD99A4E));
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, hNote, nw - 10),
                    nx + 7, ny + 4, glass ? 0xFFBAE6FD : 0xFF8C4108, false);
            overlayBtns.add(new ToolbarBtn(nx, ny, nw, 15, this::revealAllNodes,
                    "点击取消当前过滤/隐藏，显示完整合成树"));
            topBadgeRight = nx - 5;
        }
        if (snapshot.collapsedLeafCount() > 0) {
            String note = "已折叠 " + snapshot.collapsedLeafCount() + " 个深层叶子";
            int nw = font.width(note) + 12;
            if (topBadgeRight - nw > x + 8) {
                LunyiPlannerPalette.drawRoundedCardF(g, topBadgeRight - nw, vpY + 6, nw, 15, 7.5F,
                        glass ? 0xB80E273D : 0xF0FFF8EC, glass ? 0x8838BDF8 : 0xFFD99A4E);
                g.drawString(font, note, topBadgeRight - nw + 6, vpY + 10, glass ? 0xFFBAE6FD : 0xFF8C4108, false);
            }
        }
        // 液态玻璃极简模式隐藏底部图例栏（暖白模式受设置开关控制）
        if (!glass && ClientSettings.plannerShowTreeLegend) {
            renderLegend(g, font, x + 6, vpY + vpH - 19, w - 12);
        }
        g.pose().popPose();
        g.disableScissor();
    }

    private void renderEmptyState(GuiGraphics g, Font font, int x, int vpY, int w, int vpH, int mouseX, int mouseY) {
        String title = "missing".equals(filterMode)
                ? "✓ 当前规划无缺少材料（全部可合成）"
                : "✓ 全部材料均可合成/满足（已隐藏全部可合成）";
        String sub = "点击下方按钮可查看完整的合成依赖树";
        int cardW = Math.min(w - 24, Math.max(font.width(title), font.width(sub)) + 34);
        int cardH = 62;
        int cx = x + (w - cardW) / 2;
        int cy = vpY + (vpH - cardH) / 2;
        LunyiPlannerPalette.drawElevatedCardF(g, cx, cy, cardW, cardH, 8.0F,
                LunyiPlannerPalette.cardBg(), LunyiPlannerPalette.borderMain());
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, title, cardW - 16),
                cx + (cardW - Math.min(cardW - 16, font.width(title))) / 2, cy + 10, LunyiPlannerPalette.positiveText(), false);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, sub, cardW - 16),
                cx + (cardW - Math.min(cardW - 16, font.width(sub))) / 2, cy + 23, LunyiPlannerPalette.textMuted(), false);

        String btnLbl = "显示完整合成树";
        int bw = font.width(btnLbl) + 18;
        int bx = cx + (cardW - bw) / 2;
        int by = cy + 38;
        boolean hov = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, by, bw, 16);
        LunyiPlannerPalette.drawPrimaryButton(g, font, bx, by, bw, 16, btnLbl, hov, true);
        overlayBtns.add(new ToolbarBtn(bx, by, bw, 16, this::revealAllNodes, "切换为显示全部节点"));
    }

    private void revealAllNodes() {
        filterMode = "all";
        ClientSettings.plannerTreeHideMode = HIDE_NONE;
        ClientSettings.save();
        rebuildLayout();
        resetView(lastVpW, lastVpH);
        onToast.accept("已显示完整合成树（不隐藏分支）");
    }

    private int addRightToolBtn(GuiGraphics g, Font font, int rightX, int y, int h, String label,
                                boolean active, int mouseX, int mouseY, Runnable action, @Nullable String tip) {
        int bw = font.width(label) + 8;
        int bx = rightX - bw;
        boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, y, bw, h);
        LunyiPlannerPalette.drawSoftButton(g, font, bx, y, bw, h, label, hover, active, true);
        toolbarBtns.add(new ToolbarBtn(bx, y, bw, h, action, tip));
        return bx - 3;
    }

    private void renderNodeCard(GuiGraphics g, Font font, PlacedNode pn, boolean matched,
                                boolean hovered, float logicMx, float logicMy) {
        TreeNode n = pn.node();
        var st = LunyiPlannerPalette.forStatus(n.status());
        float fx = pn.x();
        float fy = pn.y();
        float fw = pn.w();
        float fh = pn.h();
        int nx = Math.round(fx);
        int ny = Math.round(fy);
        int nw = Math.round(fw);
        int nh = Math.round(fh);
        boolean glass = LunyiPlannerPalette.isGlass();
        boolean isRoot = pn.depth() == 0 && n.nodeId() == 0;
        boolean selected = n.nodeId() == selectedNodeId;
        boolean compact = ClientSettings.plannerCompactTree || effectiveRadial || glass;

        int alpha = matched ? 255 : 72;
        int cardBg = glass
                ? LunyiPlannerPalette.withAlpha(st.cardBg(), matched ? ((st.cardBg() >>> 24) & 0xFF) : 45)
                : LunyiPlannerPalette.withAlpha(st.cardBg(), alpha);
        int borderColor = selected ? LunyiPlannerPalette.borderFocus()
                : (hovered ? (glass ? 0xFF7DD3FC : 0xFFE08524) : (isRoot ? (glass ? 0xFF38BDF8 : 0xFFC56A12) : st.border()));
        int border = LunyiPlannerPalette.withAlpha(borderColor, matched ? ((borderColor >>> 24) & 0xFF) : 65);

        // 选中/悬停/放射中心光晕
        int glowCol = glass ? 0x38BDF8 : 0xE08524;
        if (isRoot && effectiveRadial && matched) {
            LunyiPlannerPalette.fillRoundedRectF(g, fx - 4.5F, fy - 4.5F, fw + 9.0F, fh + 9.0F, 10.0F, (0x24 << 24) | glowCol);
            LunyiPlannerPalette.fillRoundedRectF(g, fx - 2.2F, fy - 2.2F, fw + 4.4F, fh + 4.4F, 8.2F, (0x44 << 24) | glowCol);
        } else if (selected) {
            LunyiPlannerPalette.fillRoundedRectF(g, fx - 2.6F, fy - 2.6F, fw + 5.2F, fh + 5.2F, 8.4F, (0x34 << 24) | glowCol);
            LunyiPlannerPalette.strokeRoundedRectF(g, fx - 1.2F, fy - 1.2F, fw + 2.4F, fh + 2.4F, 7.2F,
                    LunyiPlannerPalette.borderWidth(), (0xB8 << 24) | glowCol);
        } else if (hovered && matched) {
            LunyiPlannerPalette.fillRoundedRectF(g, fx - 1.8F, fy - 1.8F, fw + 3.6F, fh + 3.6F, 7.8F, (0x24 << 24) | glowCol);
        }

        LunyiPlannerPalette.drawElevatedCardF(g, fx, fy, fw, fh, 6.5F, cardBg, border);
        // 左侧状态强调条
        LunyiPlannerPalette.drawRoundedAccentBar(g, fx + 2.2F, fy + 4.5F, 2.6F, fh - 9.0F,
                LunyiPlannerPalette.withAlpha(st.accent(), alpha));

        // 左侧图标底座槽
        LunyiPlannerPalette.drawRoundedCardF(g, fx + 7.0F, fy + 4.5F, 20.0F, 20.0F, 5.0F,
                LunyiPlannerPalette.withAlpha(glass ? 0x48102236 : 0xFFFFFCF7, matched ? (glass ? 96 : 255) : 50),
                LunyiPlannerPalette.withAlpha(glass ? 0x667CC0EA : 0xFFD9C3A8, matched ? (glass ? 120 : 255) : 50));
        if (matched) {
            LunyiPlannerPalette.drawKeyIcon(g, n.key(), nx + 9, ny + 6, 16);
        }

        // 右上角 JEI 书签星标快捷切换按钮
        boolean jeiOk = PlannerJeiBridge.isAvailable();
        boolean bookmarked = jeiOk && matched && PlannerJeiBridge.isBookmarked(n.key());
        boolean showStar = jeiOk && matched
                && (bookmarked || hovered || isMissingOrError(n));
        int starW = showStar ? 15 : 0;
        if (showStar) {
            int starX = nx + nw - 16;
            int starY = ny + 3;
            boolean starHov = logicMx >= starX && logicMx < starX + 13 && logicMy >= starY && logicMy < starY + 11;
            int sBg = bookmarked ? LunyiPlannerPalette.bookmarkGoldBg()
                    : (starHov ? LunyiPlannerPalette.hoverSoftBg() : (glass ? 0x481B314C : 0xFFF5ECE0));
            int sBd = bookmarked ? LunyiPlannerPalette.bookmarkGold()
                    : (starHov ? LunyiPlannerPalette.borderFocus() : LunyiPlannerPalette.borderMain());
            int sCol = bookmarked ? (glass ? 0xFFFDE047 : 0xFFB45309) : LunyiPlannerPalette.textMuted();
            LunyiPlannerPalette.drawRoundedCardF(g, starX, starY, 13.0F, 11.5F, 3.5F, sBg, sBd);
            g.drawString(font, bookmarked ? "★" : "☆", starX + 3, starY + 2, sCol, false);
        }

        // 名称 + 状态标签
        int textX = nx + 30;
        int textW = nw - 34 - starW;
        String name = n.key().getDisplayName().getString();
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, Math.max(20, textW)),
                textX, ny + 4, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.textPrimary(), alpha), false);

        String badge = isRoot && effectiveRadial ? "✦ 最终目标"
                : (pn.secondaryRef() ? "↗ 已在主支展开" : n.status().displayName());
        int bw = Math.min(nw - 35, font.width(badge) + 8);
        int badgeBg = isRoot && effectiveRadial ? (glass ? 0x66124B6E : 0xFFFFE4B8) : st.badgeBg();
        int badgeTxt = isRoot && effectiveRadial ? (glass ? 0xFFBAE6FD : 0xFF8C3B05) : st.text();
        LunyiPlannerPalette.fillRoundedRectF(g, textX, ny + 14.0F, bw, 9.5F, 4.5F,
                glass ? LunyiPlannerPalette.withAlpha(badgeBg, matched ? 130 : 45) : LunyiPlannerPalette.withAlpha(badgeBg, alpha));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, badge, Math.max(12, bw - 5)),
                textX + 4, ny + 15, LunyiPlannerPalette.withAlpha(badgeTxt, alpha), false);

        // 精细 1 物理像素分隔线与双列核心数值
        LunyiPlannerPalette.drawHairlineH(g, fx + 7.0F, fy + 26.5F, fx + fw - 5.0F,
                LunyiPlannerPalette.withAlpha(glass ? 0x558ECDF8 : 0xFFE0D0BC, matched ? (glass ? 90 : 255) : 40));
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
                rightMetric = "库存足";
            }
            default -> {
                leftMetric = "造 " + QuantityExprParser.formatCompact(n.toCraft());
                rightMetric = n.fromStock().signum() > 0
                        ? "存 " + QuantityExprParser.formatCompact(n.fromStock())
                        : QuantityExprParser.formatCompact(n.craftTimes()) + " 次";
            }
        }
        int rw = font.width(rightMetric);
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, leftMetric, Math.max(24, nw - rw - 16)),
                nx + 7, ny + 29, LunyiPlannerPalette.withAlpha(leftColor, alpha), false);
        g.drawString(font, rightMetric, nx + nw - rw - 5, ny + 29,
                LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.textSecondary(), alpha), false);

        if (!compact && nh >= 50) {
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.patternSummary(), nw - 14),
                    nx + 7, ny + 39, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.textMuted(), alpha), false);
        }

        // 底部微缩三段式满足度进度条（库存 / 合成 / 缺料）
        drawNodeProgressBar(g, n, fx + 7.0F, fy + fh - 4.2F, fw - 12.0F, alpha);

        // 底边居中折叠/展开按钮
        if (pn.childCount() > 0) {
            String btnTxt = pn.collapsed() ? ("+" + pn.childCount()) : "−";
            int cbW = Math.max(18, font.width(btnTxt) + 8);
            int cbX = nx + (nw - cbW) / 2;
            int cbY = ny + nh - 5;
            boolean cbHov = logicMx >= cbX - 2 && logicMx <= cbX + cbW + 2 && logicMy >= cbY - 1 && logicMy <= cbY + 11;
            LunyiPlannerPalette.drawRoundedCardF(g, cbX, cbY, cbW, 10.0F, 5.0F,
                    cbHov ? LunyiPlannerPalette.hoverSoftBg() : (glass ? 0xCC122840 : 0xFFFFFFFF),
                    cbHov ? LunyiPlannerPalette.borderFocus() : LunyiPlannerPalette.borderOuter());
            g.drawString(font, btnTxt, cbX + (cbW - font.width(btnTxt)) / 2, cbY + 1,
                    pn.collapsed() ? LunyiPlannerPalette.accentText() : LunyiPlannerPalette.textPrimary(), false);
        }
    }

    private static void drawNodeProgressBar(GuiGraphics g, TreeNode n, float x, float y, float w, int alpha) {
        float stockF = 0.0F;
        float craftF = 0.0F;
        float missF = 0.0F;
        switch (n.status()) {
            case STOCK, INFINITE, CATALYST -> stockF = 1.0F;
            case ERROR -> missF = 1.0F;
            case MISSING -> {
                float r = ratioFraction(n.fromStock(), n.totalNeed());
                stockF = Math.min(0.92F, r);
                missF = 1.0F - stockF;
            }
            default -> {
                stockF = ratioFraction(n.fromStock(), n.totalNeed());
                craftF = 1.0F - stockF;
            }
        }
        LunyiPlannerPalette.drawMiniRatioBar(g, x, y, w, 2.0F, stockF, craftF, missF, alpha);
    }

    static float ratioFraction(com.dianzhong.lunyi.compat.ae2.planner.HugeCount part,
                               com.dianzhong.lunyi.compat.ae2.planner.HugeCount total) {
        if (part == null || total == null || part.signum() <= 0 || total.signum() <= 0) return 0.0F;
        if (part.compareTo(total) >= 0) return 1.0F;
        if (total.fitsUnsignedPositiveLong()) {
            long denom = total.clampToLong();
            return denom <= 0L ? 0.0F : (float) Math.clamp((double) part.clampToLong() / (double) denom, 0.0D, 1.0D);
        }
        java.math.BigInteger diff = total.estimatedDecimalExponent().subtract(part.estimatedDecimalExponent());
        if (diff.compareTo(java.math.BigInteger.valueOf(4)) > 0) return 0.0F;
        java.math.BigInteger pBig = part.toBigIntegerOrNull(36);
        java.math.BigInteger tBig = total.toBigIntegerOrNull(36);
        if (pBig != null && tBig != null && tBig.signum() > 0) {
            double d = pBig.doubleValue() / tBig.doubleValue();
            if (Double.isFinite(d)) return (float) Math.clamp(d, 0.0D, 1.0D);
        }
        return 0.0F;
    }

    private void renderLegend(GuiGraphics g, Font font, int x, int y, int maxW) {
        String[] labels = {"合成", "库存", "缺料", "∞无限", "循环"};
        int[] colors = {
                LunyiPlannerPalette.ST_CRAFT.accent(),
                LunyiPlannerPalette.ST_STOCK.accent(),
                LunyiPlannerPalette.ST_MISSING.accent(),
                LunyiPlannerPalette.ST_INFINITE.accent(),
                LunyiPlannerPalette.ST_CYCLE.accent()
        };
        int totalW = 10;
        for (String l : labels) totalW += font.width(l) + 12;
        String hint = "· 右键配方 / 中键或A加书签";
        boolean showHint = totalW + font.width(hint) + 8 <= maxW;
        int pillW = Math.min(maxW, totalW + (showHint ? font.width(hint) + 6 : 0));
        LunyiPlannerPalette.drawRoundedCardF(g, x, y, pillW, 15.0F, 7.5F, 0xF2FFFFFF, LunyiPlannerPalette.BORDER_MAIN);
        int cx = x + 6;
        for (int i = 0; i < labels.length; i++) {
            int needW = font.width(labels[i]) + 12;
            if (cx + needW > x + pillW - 4) break;
            LunyiPlannerPalette.fillCircle(g, cx + 3.0F, y + 7.5F, 2.7F, colors[i]);
            g.drawString(font, labels[i], cx + 8, y + 4, LunyiPlannerPalette.TEXT_PRIMARY, false);
            cx += needW;
        }
        if (showHint) {
            g.drawString(font, hint, cx, y + 4, LunyiPlannerPalette.TEXT_MUTED, false);
        }
    }

    private boolean matchesSearch(TreeNode n, String[] terms) {
        if (terms.length > 0) {
            PinyinSearch.Target target = searchIndex.get(n.nodeId());
            if (target == null || !PinyinSearch.matchesAll(target, terms)) {
                return false;
            }
        }
        return true;
    }

    private void cycleLayoutMode() {
        String cur = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        ClientSettings.plannerTreeLayout = switch (cur) {
            case LAYOUT_TOPDOWN -> LAYOUT_RADIAL;
            case LAYOUT_RADIAL -> LAYOUT_AUTO;
            default -> LAYOUT_TOPDOWN;
        };
        ClientSettings.save();
        rebuildLayout();
        resetView(lastVpW, lastVpH);
        String msg = switch (ClientSettings.plannerTreeLayout) {
            case LAYOUT_RADIAL -> "已切换为「中心放射状」合成树（最终产物居中）";
            case LAYOUT_AUTO -> effectiveRadial ? "已切换为「自动布局」（当前大树自动放射）" : "已切换为「自动布局」（当前简洁树状）";
            default -> "已切换为「自顶向下」树状布局";
        };
        onToast.accept(msg);
    }

    private void cycleHideMode() {
        String cur = sanitizeHideMode(ClientSettings.plannerTreeHideMode);
        ClientSettings.plannerTreeHideMode = switch (cur) {
            case HIDE_NON_MISSING_LINES -> HIDE_ALL_CRAFTABLE;
            case HIDE_ALL_CRAFTABLE -> HIDE_NONE;
            default -> HIDE_NON_MISSING_LINES;
        };
        ClientSettings.save();
        // 切换独立隐藏模式时若正处于「仅缺料」，回到「全部」以立即体现所选隐藏策略
        if ("missing".equals(filterMode) && !HIDE_ALL_CRAFTABLE.equals(ClientSettings.plannerTreeHideMode)) {
            filterMode = "all";
        }
        rebuildLayout();
        resetView(lastVpW, lastVpH);
        String msg = switch (ClientSettings.plannerTreeHideMode) {
            case HIDE_ALL_CRAFTABLE -> "隐藏模式：隐藏全部可合成（仅保留缺料/异常节点）";
            case HIDE_NONE -> "隐藏模式：不隐藏（显示完整合成树）";
            default -> "隐藏模式：隐藏缺材料连线以外的线上的材料（默认）";
        };
        onToast.accept(msg);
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
        resetView(lastVpW, lastVpH);
    }

    private void adjustZoom(float delta, float pivotLocalX, float pivotLocalY) {
        float prev = zoom;
        float next = Math.clamp(prev + delta, 0.20F, 2.20F);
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
            for (ToolbarBtn b : overlayBtns) {
                if (LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                    b.action().run();
                    return true;
                }
            }
        }
        int vpY = y + toolbarHeight();
        int vpH = h - toolbarHeight();
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return false;
        }
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);

        if (button == 1 && PlannerJeiBridge.isAvailable()) {
            PlacedNode hit = findPlacedNodeAt(lx, ly);
            if (hit != null) {
                AEKey key = hit.node().key();
                String disp = key.getDisplayName().getString();
                if (Screen.hasShiftDown()) {
                    if (!PlannerJeiBridge.showUses(key)) {
                        onToast.accept("未在 JEI 中找到「" + disp + "」的用途");
                    }
                } else {
                    if (!PlannerJeiBridge.showRecipes(key)) {
                        onToast.accept("未在 JEI 中找到「" + disp + "」的合成配方");
                    }
                }
                return true;
            }
        }

        if (button == 2 && PlannerJeiBridge.isAvailable()) {
            PlacedNode hit = findPlacedNodeAt(lx, ly);
            if (hit != null) {
                toggleSingleBookmarkWithToast(hit.node().key());
                return true;
            }
        }

        if (button == 0) {
            for (int i = placedNodes.size() - 1; i >= 0; i--) {
                PlacedNode pn = placedNodes.get(i);
                if (pn.childCount() > 0) {
                    float cbX = pn.x() + (pn.w() - 26.0F) * 0.5F;
                    float cbY = pn.y() + pn.h() - 6.0F;
                    if (lx >= cbX && lx <= cbX + 26.0F && ly >= cbY && ly <= cbY + 12.0F) {
                        int nid = pn.node().nodeId();
                        if (!collapsedNodeIds.remove(nid)) collapsedNodeIds.add(nid);
                        rebuildLayout();
                        return true;
                    }
                }
                if (lx >= pn.x() && lx <= pn.x() + pn.w() && ly >= pn.y() && ly <= pn.y() + pn.h()) {
                    if (PlannerJeiBridge.isAvailable()) {
                        float starX = pn.x() + pn.w() - 16.0F;
                        float starY = pn.y() + 2.0F;
                        if (lx >= starX && lx <= pn.x() + pn.w() - 1.0F && ly >= starY && ly <= starY + 13.0F) {
                            toggleSingleBookmarkWithToast(pn.node().key());
                            return true;
                        }
                    }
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

    private void toggleSingleBookmarkWithToast(AEKey key) {
        String disp = key.getDisplayName().getString();
        var res = PlannerJeiBridge.toggleBookmark(key);
        switch (res) {
            case ADDED -> onToast.accept("★ 已加入 JEI 书签：「" + disp + "」");
            case REMOVED -> onToast.accept("☆ 已从 JEI 书签移出：「" + disp + "」");
            case UNSUPPORTED -> onToast.accept("当前 JEI 版本暂不支持自动修改书签");
        }
    }

    private @Nullable PlacedNode findPlacedNodeAt(float lx, float ly) {
        for (int i = placedNodes.size() - 1; i >= 0; i--) {
            PlacedNode pn = placedNodes.get(i);
            if (lx >= pn.x() && lx <= pn.x() + pn.w() && ly >= pn.y() && ly <= pn.y() + pn.h()) {
                return pn;
            }
        }
        return null;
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
        int vpY = y + toolbarHeight();
        int vpH = h - toolbarHeight();
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH) || dy == 0) {
            return false;
        }
        adjustZoom(dy > 0 ? 0.12F : -0.12F, (float) (mx - x), (float) (my - vpY));
        return true;
    }

    public @Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + toolbarHeight();
        int vpH = h - toolbarHeight();
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return null;
        }
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);
        PlacedNode hit = findPlacedNodeAt(lx, ly);
        return hit != null ? hit.node() : null;
    }

    public @Nullable PlannerJeiBridge.HoveredKeyBounds hoveredKeyBounds(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + toolbarHeight();
        int vpH = h - toolbarHeight();
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return null;
        }
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);
        PlacedNode hit = findPlacedNodeAt(lx, ly);
        if (hit == null) return null;
        int sx = Math.round(x + panX + hit.x() * zoom);
        int sy = Math.round(vpY + panY + hit.y() * zoom);
        int sw = Math.max(12, Math.round(hit.w() * zoom));
        int sh = Math.max(12, Math.round(hit.h() * zoom));
        return new PlannerJeiBridge.HoveredKeyBounds(hit.node().key(), sx, sy, sw, sh);
    }

    public @Nullable String hoveredTooltip(int mx, int my) {
        for (ToolbarBtn b : toolbarBtns) {
            if (b.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                return b.tooltip();
            }
        }
        for (ToolbarBtn b : overlayBtns) {
            if (b.tooltip() != null && LunyiPlannerPalette.inRect(mx, my, b.x(), b.y(), b.w(), b.h())) {
                return b.tooltip();
            }
        }
        if (LunyiPlannerPalette.inRect(mx, my, lastVpX, lastVpY, lastVpW, lastVpH)) {
            float lx = (float) ((mx - lastVpX - panX) / zoom);
            float ly = (float) ((my - lastVpY - panY) / zoom);
            PlacedNode hit = findPlacedNodeAt(lx, ly);
            if (hit != null) {
                TreeNode n = hit.node();
                if (PlannerJeiBridge.isAvailable()) {
                    float starX = hit.x() + hit.w() - 16.0F;
                    float starY = hit.y() + 2.0F;
                    if (lx >= starX && lx <= hit.x() + hit.w() - 1.0F && ly >= starY && ly <= starY + 13.0F) {
                        return PlannerJeiBridge.isBookmarked(n.key())
                                ? "点击从 JEI 书签移出「" + n.key().getDisplayName().getString() + "」"
                                : "点击加入 JEI 书签：「" + n.key().getDisplayName().getString() + "」";
                    }
                    return n.key().getDisplayName().getString()
                            + " · 左键详情 · 右键JEI配方(Shift用途) · 中键/A 书签";
                }
                return n.key().getDisplayName().getString() + " · 点击查看详情";
            }
        }
        return null;
    }
}
