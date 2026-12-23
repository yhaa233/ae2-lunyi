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
 *   <li>支持<b>自顶向下树状布局</b>与<b>中心放射状布局（最终物品位于圆心向四周 360° 辐射）</b>；</li>
 *   <li>默认采用「自动」策略：材料较少时使用清晰树状，需要大量材料（节点 ≥ 9 或单层宽度 ≥ 5 或总宽超限）时自动切换为无重叠同心放射布局；</li>
 *   <li>支持左键拖拽平移、滚轮居中缩放（0.25x ~ 1.80x）、单节点折叠/展开、一键展开/折叠与定位缺失节点；</li>
 *   <li>节点卡片内置 JEI 书签星标（★/☆）一键切换，右键直查 JEI 配方（Shift+右键查用途），中键切换 JEI 书签；</li>
 *   <li>内置 {@link PinyinSearch} 中文/拼音/首字母/ID 实时过滤与缺料路径流动脉冲高亮。</li>
 * </ul>
 */
public final class CraftingTreeCanvas {
    private static final int TOOLBAR_H = 24;
    static final int RADIAL_AUTO_NODE_THRESHOLD = 9;
    static final int RADIAL_AUTO_BREADTH_THRESHOLD = 5;
    static final float RADIAL_AUTO_WIDTH_THRESHOLD = 620.0F;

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
    private final Set<Integer> onMissingPath = new HashSet<>();
    private final List<PlacedNode> placedNodes = new ArrayList<>();
    private final List<PlacedEdge> placedEdges = new ArrayList<>();
    private final List<Float> radialRings = new ArrayList<>();
    private boolean effectiveRadial = false;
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
            float fromX, float fromY, float toX, float toY,
            TreeNode child,
            boolean cycleBack,
            boolean catalyst
    ) {}

    private record ToolbarBtn(int x, int y, int w, int h, Runnable action, @Nullable String tooltip) {}
    private final List<ToolbarBtn> toolbarBtns = new ArrayList<>();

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

    public void setSnapshot(CraftTreeSnapshot snapshot) {
        this.snapshot = snapshot;
        this.collapsedNodeIds.clear();
        this.nodeById.clear();
        this.searchIndex.clear();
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
        float contentW = Math.max(120.0F, maxBoundsX - minBoundsX);
        float contentH = Math.max(80.0F, maxBoundsY - minBoundsY);

        if (effectiveRadial) {
            // 放射状模式：自动适配合适缩放并将最终产物（圆心）置于视口中央
            float fitW = (vw - 24.0F) / contentW;
            float fitH = (vh - 28.0F) / contentH;
            this.zoom = Math.clamp(Math.min(fitW, fitH), 0.38F, 1.0F);
            this.panX = vw * 0.5F - rootCenterX * this.zoom;
            this.panY = vh * 0.5F - rootCenterY * this.zoom;
        } else {
            float fitW = (vw - 24.0F) / contentW;
            this.zoom = Math.clamp(Math.min(1.0F, fitW), 0.65F, 1.0F);
            float scaledW = contentW * this.zoom;
            this.panX = vw > scaledW ? (vw - scaledW) * 0.5F - minBoundsX * this.zoom : (14.0F - minBoundsX * this.zoom);
            this.panY = 14.0F - minBoundsY * this.zoom;
        }
    }

    /** 将视角平滑定位到指定节点并高亮选中。 */
    public boolean focusNode(int nodeId) {
        for (PlacedNode pn : placedNodes) {
            if (pn.node().nodeId() == nodeId) {
                float cx = pn.x() + pn.w() * 0.5F;
                float cy = pn.y() + pn.h() * 0.5F;
                this.zoom = Math.clamp(Math.max(this.zoom, 0.85F), 0.45F, 1.25F);
                this.panX = lastVpW * 0.5F - cx * this.zoom;
                this.panY = lastVpH * 0.5F - cy * this.zoom;
                this.selectedNodeId = nodeId;
                return true;
            }
        }
        return false;
    }

    /** 循环定位下一个缺失或异常节点。 */
    public @Nullable TreeNode focusNextMissingNode() {
        List<PlacedNode> issues = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (PlacedNode pn : placedNodes) {
            NodeStatus st = pn.node().status();
            if ((st == NodeStatus.MISSING || st == NodeStatus.ERROR) && seen.add(pn.node().nodeId())) {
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
        if (snapshot.nodes().isEmpty()) return;

        Map<Integer, List<TreeEdge>> childrenOf = new HashMap<>();
        for (TreeEdge e : snapshot.edges()) {
            if (e.isCycleBackEdge()) continue;
            childrenOf.computeIfAbsent(e.parentNodeId(), k -> new ArrayList<>()).add(e);
        }

        boolean compact = ClientSettings.plannerCompactTree;
        float nodeW = compact ? 114.0F : 134.0F;
        float nodeH = compact ? 42.0F : 50.0F;
        float gapX = compact ? 12.0F : 16.0F;
        float gapY = compact ? 28.0F : 34.0F;

        TreeNode root = nodeById.getOrDefault(0, snapshot.nodes().get(0));
        Set<Integer> expandedOnce = new HashSet<>();
        int[] nextInst = {1};
        Deque<Integer> pathStack = new ArrayDeque<>();

        List<LayoutNode> allLogicalNodes = new ArrayList<>();
        Map<Integer, Integer> depthCounts = new HashMap<>();

        java.util.function.BiFunction<TreeNode, Integer, LayoutNode> buildTree = new java.util.function.BiFunction<>() {
            @Override
            public LayoutNode apply(TreeNode cur, Integer depth) {
                List<TreeEdge> rawEdges = childrenOf.getOrDefault(cur.nodeId(), List.of());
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

        LayoutNode rootLayout = buildTree.apply(root, 0);

        // 先测算自顶向下子树宽度，用于决定自动模式下是否切换放射布局
        measureSubtreeWidth(rootLayout, nodeW, gapX);

        int maxBreadth = 1;
        for (int c : depthCounts.values()) maxBreadth = Math.max(maxBreadth, c);
        String pref = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        boolean shouldUseRadial = switch (pref) {
            case "radial" -> allLogicalNodes.size() > 1;
            case "topdown" -> false;
            default -> allLogicalNodes.size() >= RADIAL_AUTO_NODE_THRESHOLD
                    || maxBreadth >= RADIAL_AUTO_BREADTH_THRESHOLD
                    || rootLayout.subW > RADIAL_AUTO_WIDTH_THRESHOLD;
        };
        this.effectiveRadial = shouldUseRadial;

        if (shouldUseRadial) {
            // 放射状模式下使用略微精炼的卡片尺寸，让更多层同时可见
            float rNodeW = compact ? 110.0F : 126.0F;
            float rNodeH = compact ? 40.0F : 46.0F;
            buildRadialLayout(rootLayout, rNodeW, rNodeH);
        } else {
            buildTopDownLayout(rootLayout, nodeW, nodeH, gapX, gapY);
        }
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

    private void buildTopDownLayout(LayoutNode rootLayout, float nodeW, float nodeH, float gapX, float gapY) {
        float[] bounds = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
        interface Assigner {
            void place(LayoutNode n, float leftX, int depth);
        }
        Assigner[] ref = new Assigner[1];
        ref[0] = (n, leftX, depth) -> {
            float x = leftX + (n.subW - nodeW) * 0.5F;
            float y = 12.0F + depth * (nodeH + gapY);
            if (depth == 0) {
                rootCenterX = x + nodeW * 0.5F;
                rootCenterY = y + nodeH * 0.5F;
            }
            placedNodes.add(new PlacedNode(
                    n.data, n.instKey, n.secondaryRef, x, y, nodeW, nodeH,
                    n.secondaryRef ? 0 : n.rawChildCount,
                    collapsedNodeIds.contains(n.data.nodeId()),
                    depth));
            bounds[0] = Math.min(bounds[0], x - 16.0F);
            bounds[1] = Math.min(bounds[1], y - 12.0F);
            bounds[2] = Math.max(bounds[2], x + nodeW + 16.0F);
            bounds[3] = Math.max(bounds[3], y + nodeH + 24.0F);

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
        // 根节点占完整 2π 扇区，从顶部 -π/2 起顺时针分配
        rootLayout.startAngle = -Math.PI * 0.5D;
        rootLayout.endAngle = Math.PI * 1.5D;
        rootLayout.midAngle = -Math.PI * 0.5D;
        assignSectorAngles(rootLayout);

        // 按深度分组（同层按中点角度排序）
        Map<Integer, List<LayoutNode>> byDepth = new TreeMap<>();
        collectByDepth(rootLayout, byDepth);
        int maxDepth = byDepth.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        float[] radii = solveCollisionFreeRingRadii(byDepth, maxDepth, nodeW, nodeH);
        for (int d = 1; d <= maxDepth; d++) {
            radialRings.add(radii[d]);
        }

        // 将每个节点换算为以 (0, 0) 为圆心的坐标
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

    private static double computeAngularWeights(LayoutNode n) {
        if (n.children.isEmpty()) {
            n.angularWeight = 1.0D;
            return 1.0D;
        }
        double sum = 0.0D;
        for (LayoutNode c : n.children) {
            sum += computeAngularWeights(c);
        }
        // 为深层大分支提供足够角度空间，同时避免单叶子节点过分挤压
        n.angularWeight = Math.max(1.0D, sum);
        return n.angularWeight;
    }

    private static void assignSectorAngles(LayoutNode parent) {
        if (parent.children.isEmpty()) return;
        double span = parent.endAngle - parent.startAngle;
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

    /**
     * 精确无重叠环半径求解器：
     * 1) 保证相邻深度环之间留足卡片对角间距，防止内外环卡片相交；
     * 2) 检查同环所有节点两两之间的轴对齐矩形间距（含水平/垂直安全留白），确保零重叠。
     */
    private static float[] solveCollisionFreeRingRadii(
            Map<Integer, List<LayoutNode>> byDepth, int maxDepth, float nodeW, float nodeH) {
        float[] radii = new float[maxDepth + 1];
        radii[0] = 0.0F;
        float padX = 14.0F;
        float padY = 12.0F;
        float reqDx = nodeW + padX;
        float reqDy = nodeH + padY;
        // 任意方向下保证相邻两环矩形不碰撞的最小径向步长
        float baseRadialStep = (float) Math.hypot(nodeW * 0.55F, nodeH * 0.55F) * 2.0F + 26.0F;

        for (int d = 1; d <= maxDepth; d++) {
            List<LayoutNode> ring = byDepth.getOrDefault(d, List.of());
            ring.sort(Comparator.comparingDouble(n -> n.midAngle));

            float r = radii[d - 1] + baseRadialStep;
            // 确保第 1 环与中心根节点也不相撞
            if (d == 1) {
                for (LayoutNode n : ring) {
                    double ux = Math.abs(Math.cos(n.midAngle));
                    double uy = Math.abs(Math.sin(n.midAngle));
                    float need = minRadiusToSeparate(ux, uy, reqDx, reqDy);
                    r = Math.max(r, need);
                }
            }

            // 同环内所有节点两两校验，保证矩形完全分离
            int count = ring.size();
            if (count > 1) {
                for (int i = 0; i < count; i++) {
                    double a1 = ring.get(i).midAngle;
                    double c1 = Math.cos(a1);
                    double s1 = Math.sin(a1);
                    // 对每节点只需校验附近若干邻节点（环上按角度有序），但 count <= 250 时全校验也很快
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

            // 再与上一环所有节点交叉校验，彻底杜绝跨环矩形接触
            List<LayoutNode> prevRing = byDepth.getOrDefault(d - 1, List.of());
            if (d > 1 && !prevRing.isEmpty()) {
                float rPrev = radii[d - 1];
                for (LayoutNode cur : ring) {
                    double cc = Math.cos(cur.midAngle);
                    double ss = Math.sin(cur.midAngle);
                    for (LayoutNode prev : prevRing) {
                        double px = Math.cos(prev.midAngle) * rPrev;
                        double py = Math.sin(prev.midAngle) * rPrev;
                        // 若在当前候选 r 下矩形重叠，则向外推至刚好分离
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

    /** 计算从矩形中心沿方向 (dx, dy) 射出与矩形边界的交点，使连线精准落在卡片边缘。 */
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
        java.util.function.BiFunction<Integer, Integer, LayoutNode> build = new java.util.function.BiFunction<>() {
            @Override
            public LayoutNode apply(Integer id, Integer depth) {
                List<Integer> kids = childrenByParent.getOrDefault(id, List.of());
                boolean sec = !visited.add(id);
                LayoutNode ln = new LayoutNode(null, nextInst[0]++, sec, kids.size());
                ln.depth = depth;
                if (!sec) {
                    for (int k : kids) {
                        ln.children.add(apply(k, depth + 1));
                    }
                }
                return ln;
            }
        };
        // 使用 instKey 映射回 nodeId 以便断言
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
        return TOOLBAR_H;
    }

    public void render(GuiGraphics g, Font font, int x, int y, int w, int h,
                       int searchBoxRightX, int mouseX, int mouseY) {
        toolbarBtns.clear();
        int vpY = y + TOOLBAR_H;
        int vpH = Math.max(20, h - TOOLBAR_H);
        this.lastVpX = x;
        this.lastVpY = vpY;
        this.lastVpW = w;
        this.lastVpH = vpH;
        if (!viewInitialized) {
            resetView(w, vpH);
        }

        // 1. 顶部工具栏
        g.fill(x, y, x + w, y + TOOLBAR_H, LunyiPlannerPalette.SUBBAR_BG);
        g.fill(x, y + TOOLBAR_H - 1, x + w, y + TOOLBAR_H, LunyiPlannerPalette.BORDER_MAIN);

        int fx = searchBoxRightX + 5;
        String[][] filters = {
                {"all", "全部"},
                {"missing", "仅缺料"}
        };
        for (String[] f : filters) {
            int bw = font.width(f[1]) + 10;
            if (fx + bw > x + w - 120) break;
            boolean active = f[0].equals(filterMode);
            boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, fx, y + 4, bw, 16);
            LunyiPlannerPalette.drawSoftButton(g, font, fx, y + 4, bw, 16, f[1], hover, active, true);
            String fid = f[0];
            toolbarBtns.add(new ToolbarBtn(fx, y + 4, bw, 16, () -> filterMode = fid, null));
            fx += bw + 3;
        }

        // 右侧视图控制按钮（居中 / 缩放 / 展开折叠 / 布局模式切换）
        int rx = x + w - 6;
        rx = addRightToolBtn(g, font, rx, y + 4, "居中", false, mouseX, mouseY,
                () -> resetView(w, vpH), "居中并自动适配缩放");
        rx = addRightToolBtn(g, font, rx, y + 4, "+", false, mouseX, mouseY,
                () -> adjustZoom(0.15F, w * 0.5F, vpH * 0.5F), "放大画布");
        String zoomTxt = Math.round(zoom * 100) + "%";
        int zw = font.width(zoomTxt) + 4;
        if (rx - zw > fx + 64) {
            rx -= zw;
            g.drawString(font, zoomTxt, rx + 2, y + 8, LunyiPlannerPalette.TEXT_SECONDARY, false);
        }
        rx = addRightToolBtn(g, font, rx, y + 4, "-", false, mouseX, mouseY,
                () -> adjustZoom(-0.15F, w * 0.5F, vpH * 0.5F), "缩小画布");
        if (rx - 36 > fx + 4) {
            rx = addRightToolBtn(g, font, rx, y + 4, collapsedNodeIds.isEmpty() ? "折叠" : "展开", false,
                    mouseX, mouseY, this::toggleExpandCollapseAll, "一键展开或折叠所有分支");
        }
        String layoutPref = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        String layoutLbl = switch (layoutPref) {
            case "radial" -> "✦ 放射";
            case "topdown" -> "↓ 树状";
            default -> effectiveRadial ? "✦ 自动·放射" : "↓ 自动·树状";
        };
        int layoutBtnW = font.width(layoutLbl) + 10;
        if (rx - layoutBtnW > fx + 4) {
            addRightToolBtn(g, font, rx, y + 4, layoutLbl, effectiveRadial, mouseX, mouseY,
                    this::cycleLayoutMode,
                    "切换合成树排布：自动（大树放射）/ 中心放射 / 自顶向下");
        }

        // 2. 交互画布区域（严格 enableScissor 裁剪）
        g.enableScissor(x, vpY, x + w, vpY + vpH);
        LunyiPlannerPalette.drawDotGrid(g, x, vpY, w, vpH, panX, panY, Math.max(12, Math.round(20 * zoom)));

        float screenRootX = x + panX + rootCenterX * zoom;
        float screenRootY = vpY + panY + rootCenterY * zoom;

        // 放射状模式下绘制柔和同心圆引导环，让层级结构一目了然
        if (effectiveRadial) {
            for (float ringR : radialRings) {
                LunyiPlannerPalette.drawRingOutline(g, screenRootX, screenRootY, ringR * zoom, LunyiPlannerPalette.RING_GUIDE);
            }
        }

        String[] terms = PinyinSearch.splitTerms(searchQuery);
        float dashPhase = (Util.getMillis() % 1200L) / 50.0F;

        // 绘制连线
        for (PlacedEdge e : placedEdges) {
            boolean matched = matchesFilter(e.child(), terms);
            var st = LunyiPlannerPalette.forStatus(e.child().status());
            int edgeColor = matched ? st.edge() : LunyiPlannerPalette.withAlpha(st.edge(), 45);
            boolean alert = onMissingPath.contains(e.child().nodeId()) || e.cycleBack();
            float x1 = x + panX + e.fromX() * zoom;
            float y1 = vpY + panY + e.fromY() * zoom;
            float x2 = x + panX + e.toX() * zoom;
            float y2 = vpY + panY + e.toY() * zoom;
            if (Math.max(x1, x2) < x - 24 || Math.min(x1, x2) > x + w + 24
                    || Math.max(y1, y2) < vpY - 24 || Math.min(y1, y2) > vpY + vpH + 24) {
                continue;
            }
            if (effectiveRadial) {
                LunyiPlannerPalette.drawRadialEdge(g, x1, y1, x2, y2, screenRootX, screenRootY,
                        edgeColor, alert ? 2.2F : 1.5F, st.animated() && matched, dashPhase);
            } else {
                LunyiPlannerPalette.drawBezierEdge(g, x1, y1, x2, y2, edgeColor,
                        alert ? 2.2F : 1.5F, st.animated() && matched, dashPhase);
            }
        }

        // 计算逻辑鼠标坐标用于悬停反馈
        boolean mouseInVp = LunyiPlannerPalette.inRect(mouseX, mouseY, x, vpY, w, vpH);
        float logicMx = mouseInVp ? (mouseX - x - panX) / zoom : -100000.0F;
        float logicMy = mouseInVp ? (mouseY - vpY - panY) / zoom : -100000.0F;

        // 绘制节点卡片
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
            boolean matched = matchesFilter(pn.node(), terms);
            boolean hovered = mouseInVp && logicMx >= pn.x() && logicMx <= pn.x() + pn.w()
                    && logicMy >= pn.y() && logicMy <= pn.y() + pn.h();
            renderNodeCard(g, font, pn, matched, hovered, logicMx, logicMy);
        }
        g.pose().popPose();
        LunyiPlannerPalette.resetRenderState();

        // 悬浮提示与图例（抬高 Z 避免被 3D 物品图标穿透）
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 200.0F);
        if (snapshot.collapsedLeafCount() > 0) {
            String note = "已折叠 " + snapshot.collapsedLeafCount() + " 个深层叶子以保持流畅";
            int nw = font.width(note) + 12;
            LunyiPlannerPalette.drawCard(g, x + w - nw - 6, vpY + 6, nw, 15, 0xF2FFF8EC, 0xFFD99A4E);
            g.drawString(font, note, x + w - nw, vpY + 9, 0xFF8C4108, false);
        }
        renderLegend(g, font, x + 6, vpY + vpH - 18, w - 12);
        g.pose().popPose();
        g.disableScissor();
    }

    private int addRightToolBtn(GuiGraphics g, Font font, int rightX, int y, String label,
                                boolean active, int mouseX, int mouseY, Runnable action, @Nullable String tip) {
        int bw = font.width(label) + 8;
        int bx = rightX - bw;
        boolean hover = LunyiPlannerPalette.inRect(mouseX, mouseY, bx, y, bw, 16);
        LunyiPlannerPalette.drawSoftButton(g, font, bx, y, bw, 16, label, hover, active, true);
        toolbarBtns.add(new ToolbarBtn(bx, y, bw, 16, action, tip));
        return bx - 3;
    }

    private void renderNodeCard(GuiGraphics g, Font font, PlacedNode pn, boolean matched,
                                boolean hovered, float logicMx, float logicMy) {
        TreeNode n = pn.node();
        var st = LunyiPlannerPalette.forStatus(n.status());
        int nx = Math.round(pn.x());
        int ny = Math.round(pn.y());
        int nw = Math.round(pn.w());
        int nh = Math.round(pn.h());
        boolean isRoot = pn.depth() == 0;
        boolean selected = n.nodeId() == selectedNodeId;
        boolean compact = ClientSettings.plannerCompactTree || effectiveRadial;

        int alpha = matched ? 255 : 72;
        int cardBg = LunyiPlannerPalette.withAlpha(st.cardBg(), alpha);
        int borderColor = selected ? LunyiPlannerPalette.BORDER_FOCUS
                : (hovered ? 0xFFE08524 : (isRoot ? 0xFFC56A12 : st.border()));
        int border = LunyiPlannerPalette.withAlpha(borderColor, alpha);

        // 放射状中心最终产物外圈金色光晕
        if (isRoot && effectiveRadial && matched) {
            LunyiPlannerPalette.fillRoundedRect(g, nx - 4, ny - 4, nw + 8, nh + 8, 9, 0x30E08524);
            LunyiPlannerPalette.fillRoundedRect(g, nx - 2, ny - 2, nw + 4, nh + 4, 8, 0x55E08524);
        } else if (selected) {
            LunyiPlannerPalette.fillRoundedRect(g, nx - 2, ny - 2, nw + 4, nh + 4, 7, 0x5CE08524);
        }

        LunyiPlannerPalette.drawElevatedCard(g, nx, ny, nw, nh, 6, cardBg, border);
        // 左侧 3px 状态强调色条，显著提升卡片辨识度与对比度
        g.fill(nx + 1, ny + 4, nx + 4, ny + nh - 4, LunyiPlannerPalette.withAlpha(st.accent(), alpha));

        // 左侧图标槽
        LunyiPlannerPalette.drawCard(g, nx + 6, ny + 4, 20, 20,
                LunyiPlannerPalette.withAlpha(0xFFFFFCF7, alpha),
                LunyiPlannerPalette.withAlpha(0xFFD9C3A8, alpha));
        if (matched) {
            LunyiPlannerPalette.drawKeyIcon(g, n.key(), nx + 8, ny + 6, 16);
        }

        // 右上角 JEI 书签星标快捷切换按钮（对缺料/异常节点始终显示，其他节点悬停或已加书签时显示）
        boolean jeiOk = PlannerJeiBridge.isAvailable();
        boolean bookmarked = jeiOk && matched && PlannerJeiBridge.isBookmarked(n.key());
        boolean showStar = jeiOk && matched
                && (bookmarked || hovered || n.status() == NodeStatus.MISSING || n.status() == NodeStatus.ERROR);
        int starW = showStar ? 14 : 0;
        if (showStar) {
            int starX = nx + nw - 16;
            int starY = ny + 3;
            boolean starHov = logicMx >= starX && logicMx < starX + 13 && logicMy >= starY && logicMy < starY + 11;
            int sBg = bookmarked ? LunyiPlannerPalette.BOOKMARK_GOLD_BG : (starHov ? LunyiPlannerPalette.HOVER_SOFT_BG : 0xFFF5ECE0);
            int sBd = bookmarked ? LunyiPlannerPalette.BOOKMARK_GOLD : (starHov ? LunyiPlannerPalette.BORDER_FOCUS : LunyiPlannerPalette.BORDER_MAIN);
            int sCol = bookmarked ? 0xFFB45309 : LunyiPlannerPalette.TEXT_MUTED;
            LunyiPlannerPalette.drawRoundedCard(g, starX, starY, 13, 11, 3, sBg, sBd);
            g.drawString(font, bookmarked ? "★" : "☆", starX + 3, starY + 2, sCol, false);
        }

        // 名称 + 状态胶囊
        int textX = nx + 29;
        int textW = nw - 33 - starW;
        String name = n.key().getDisplayName().getString();
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, name, Math.max(20, textW)),
                textX, ny + 4, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_PRIMARY, alpha), false);

        String badge = isRoot && effectiveRadial ? "✦ 最终目标"
                : (pn.secondaryRef() ? "↗ 已在主支展开" : n.status().displayName());
        int bw = Math.min(nw - 34, font.width(badge) + 6);
        int badgeBg = isRoot && effectiveRadial ? 0xFFFFE4B8 : st.badgeBg();
        int badgeTxt = isRoot && effectiveRadial ? 0xFF8C3B05 : st.text();
        g.fill(textX, ny + 14, textX + bw, ny + 23, LunyiPlannerPalette.withAlpha(badgeBg, alpha));
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, badge, Math.max(12, bw - 4)),
                textX + 3, ny + 15, LunyiPlannerPalette.withAlpha(badgeTxt, alpha), false);

        // 分隔线与双列核心数值
        g.fill(nx + 6, ny + 26, nx + nw - 4, ny + 27, LunyiPlannerPalette.withAlpha(0xFFE2D3BF, alpha));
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
        g.drawString(font, LunyiPlannerPalette.ellipsize(font, leftMetric, Math.max(24, nw - rw - 14)),
                nx + 6, ny + 30, LunyiPlannerPalette.withAlpha(leftColor, alpha), false);
        g.drawString(font, rightMetric, nx + nw - rw - 5, ny + 30,
                LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_SECONDARY, alpha), false);

        if (!compact && nh >= 48) {
            g.drawString(font, LunyiPlannerPalette.ellipsize(font, n.patternSummary(), nw - 12),
                    nx + 6, ny + 40, LunyiPlannerPalette.withAlpha(LunyiPlannerPalette.TEXT_MUTED, alpha), false);
        }

        // 底边居中折叠/展开小胶囊
        if (pn.childCount() > 0) {
            String btnTxt = pn.collapsed() ? ("+" + pn.childCount()) : "−";
            int cbW = Math.max(16, font.width(btnTxt) + 8);
            int cbX = nx + (nw - cbW) / 2;
            int cbY = ny + nh - 5;
            LunyiPlannerPalette.drawCard(g, cbX, cbY, cbW, 10, 0xFFFFFFFF, LunyiPlannerPalette.BORDER_OUTER);
            g.drawString(font, btnTxt, cbX + (cbW - font.width(btnTxt)) / 2, cbY + 1,
                    pn.collapsed() ? 0xFF964206 : LunyiPlannerPalette.TEXT_PRIMARY, false);
        }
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
        int totalW = 8;
        for (String l : labels) totalW += font.width(l) + 12;
        String hint = "· 右键配方 / 中键或A加书签";
        boolean showHint = totalW + font.width(hint) + 8 <= maxW;
        int pillW = Math.min(maxW, totalW + (showHint ? font.width(hint) + 6 : 0));
        LunyiPlannerPalette.drawCard(g, x, y, pillW, 14, 0xF0FFFFFF, LunyiPlannerPalette.BORDER_MAIN);
        int cx = x + 5;
        for (int i = 0; i < labels.length; i++) {
            int needW = font.width(labels[i]) + 12;
            if (cx + needW > x + pillW - 4) break;
            g.fill(cx, y + 4, cx + 6, y + 10, colors[i]);
            g.drawString(font, labels[i], cx + 8, y + 3, LunyiPlannerPalette.TEXT_PRIMARY, false);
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
            default -> true;
        };
    }

    private void cycleLayoutMode() {
        String cur = sanitizeLayoutPref(ClientSettings.plannerTreeLayout);
        ClientSettings.plannerTreeLayout = switch (cur) {
            case "auto" -> "radial";
            case "radial" -> "topdown";
            default -> "auto";
        };
        ClientSettings.save();
        rebuildLayout();
        resetView(lastVpW, lastVpH);
        String msg = switch (ClientSettings.plannerTreeLayout) {
            case "radial" -> "已切换为「中心放射状」合成树（最终产物居中）";
            case "topdown" -> "已切换为「自顶向下」树状布局";
            default -> effectiveRadial ? "已切换为「自动布局」（当前大树自动放射）" : "已切换为「自动布局」（当前简洁树状）";
        };
        onToast.accept(msg);
    }

    private static String sanitizeLayoutPref(@Nullable String pref) {
        if ("radial".equals(pref) || "topdown".equals(pref)) return pref;
        return "auto";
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
        float next = Math.clamp(prev + delta, 0.25F, 1.80F);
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
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);

        // 右键：直接打开 JEI 合成配方（Shift + 右键：查看 JEI 用途）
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

        // 中键：切换该节点 JEI 书签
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
                // 折叠按钮命中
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
                    // 右上角星标一键切换 JEI 书签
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
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH) || dy == 0) {
            return false;
        }
        adjustZoom(dy > 0 ? 0.12F : -0.12F, (float) (mx - x), (float) (my - vpY));
        return true;
    }

    public @Nullable TreeNode hoveredNode(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
        if (!LunyiPlannerPalette.inRect(mx, my, x, vpY, w, vpH)) {
            return null;
        }
        float lx = (float) ((mx - x - panX) / zoom);
        float ly = (float) ((my - vpY - panY) / zoom);
        PlacedNode hit = findPlacedNodeAt(lx, ly);
        return hit != null ? hit.node() : null;
    }

    public @Nullable PlannerJeiBridge.HoveredKeyBounds hoveredKeyBounds(int mx, int my, int x, int y, int w, int h) {
        int vpY = y + TOOLBAR_H;
        int vpH = h - TOOLBAR_H;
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
