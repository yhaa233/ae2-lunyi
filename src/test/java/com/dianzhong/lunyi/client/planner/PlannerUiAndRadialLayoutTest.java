package com.dianzhong.lunyi.client.planner;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 轮椅规划器 UI 排版、JEI 留边边距与中心放射状合成树布局的纯算法回归测试。
 */
class PlannerUiAndRadialLayoutTest {

    @Test
    void jeiSideGutterReservesComfortableRoomForBookmarksAndIngredientsAtAllScales() {
        // 1920x1080 GUI Scale 3 (640px 逻辑宽)：左右各留 108px（5 列 JEI），中间 424px
        int g640 = ResizablePanelHelper.computeSideGutter(640, true, true);
        assertTrue(g640 >= 100 && g640 <= 120, "640px 屏幕应留出足够 JEI 边距，实际=" + g640);
        assertTrue(640 - g640 * 2 >= 400, "640px 屏幕中间窗口应保持足够可读宽度");

        // GUI Scale 4 (480px 逻辑宽)：左右仍可见 4 列 JEI 书签与物品列表
        int g480 = ResizablePanelHelper.computeSideGutter(480, true, true);
        assertTrue(g480 >= 76, "480px 屏幕也应可见 JEI 侧栏，实际=" + g480);
        assertTrue(480 - g480 * 2 >= 300);

        // GUI Scale 2 (960px 逻辑宽)：宽裕边距
        int g960 = ResizablePanelHelper.computeSideGutter(960, true, true);
        assertTrue(g960 >= 140);

        // 关闭 JEI 留边（宽屏模式）或未装 JEI 时回到极窄外边距
        assertEquals(8, ResizablePanelHelper.computeSideGutter(640, true, false));
        assertEquals(8, ResizablePanelHelper.computeSideGutter(640, false, true));
    }

    @Test
    void radialLayoutCentersFinalItemRadiatesAllFourQuadrantsAndHasZeroOverlap() {
        // 构造一个 4 层、43 节点的复杂终局合成树（模拟大型 AE2 / 科技合成）
        Map<Integer, List<Integer>> tree = new LinkedHashMap<>();
        int nextId = 1;
        List<Integer> depth1 = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            depth1.add(nextId++);
        }
        tree.put(0, depth1);

        List<Integer> depth2 = new ArrayList<>();
        for (int p : depth1) {
            List<Integer> kids = new ArrayList<>();
            for (int j = 0; j < 3; j++) {
                int c = nextId++;
                kids.add(c);
                depth2.add(c);
            }
            tree.put(p, kids);
        }

        for (int i = 0; i < depth2.size(); i++) {
            if (i % 2 == 0) {
                tree.put(depth2.get(i), List.of(nextId++, nextId++));
            }
        }

        float nodeW = 126.0F;
        float nodeH = 46.0F;
        var sol = CraftingTreeCanvas.computeRadialLayoutForTest(0, tree, nodeW, nodeH);

        assertEquals(43, sol.boxes().size(), "应完整放置所有 43 个节点");
        assertEquals(3, sol.ringRadii().size(), "应生成 3 个同心深度环");
        assertTrue(sol.ringRadii().get(0) < sol.ringRadii().get(1));
        assertTrue(sol.ringRadii().get(1) < sol.ringRadii().get(2));

        // 1. 最终产物（根节点 0）位于圆心 (0, 0)
        var rootBox = sol.boxes().stream().filter(b -> b.nodeId() == 0).findFirst().orElseThrow();
        assertEquals(0.0F, rootBox.x() + rootBox.w() * 0.5F, 0.01F);
        assertEquals(0.0F, rootBox.y() + rootBox.h() * 0.5F, 0.01F);

        // 2. 子节点向四个象限均匀辐射（不再局限在正下方）
        boolean q1 = false, q2 = false, q3 = false, q4 = false;
        for (var b : sol.boxes()) {
            if (b.depth() == 0) continue;
            float cx = b.x() + b.w() * 0.5F;
            float cy = b.y() + b.h() * 0.5F;
            if (cx > 10 && cy > 10) q1 = true;
            if (cx < -10 && cy > 10) q2 = true;
            if (cx < -10 && cy < -10) q3 = true;
            if (cx > 10 && cy < -10) q4 = true;
        }
        assertTrue(q1 && q2 && q3 && q4, "放射布局必须将材料辐射到全部四个象限");

        // 3. 严格零重叠校验：任意两张卡片矩形绝不相交
        var boxes = sol.boxes();
        for (int i = 0; i < boxes.size(); i++) {
            var a = boxes.get(i);
            for (int j = i + 1; j < boxes.size(); j++) {
                var b = boxes.get(j);
                boolean overlapX = a.x() < b.x() + b.w() && a.x() + a.w() > b.x();
                boolean overlapY = a.y() < b.y() + b.h() && a.y() + a.h() > b.y();
                assertFalse(overlapX && overlapY,
                        "放射布局节点发生重叠: node " + a.nodeId() + " (d=" + a.depth() + ") 与 node "
                                + b.nodeId() + " (d=" + b.depth() + ")");
            }
        }
    }

    @Test
    void radialLayoutHandlesWideSingleLayerStarburstWithoutOverlap() {
        // 极端宽树：1 个终极配方直接需要 16 种原材料
        Map<Integer, List<Integer>> tree = new LinkedHashMap<>();
        List<Integer> kids = new ArrayList<>();
        for (int i = 1; i <= 16; i++) kids.add(i);
        tree.put(0, kids);

        var sol = CraftingTreeCanvas.computeRadialLayoutForTest(0, tree, 126.0F, 46.0F);
        assertEquals(17, sol.boxes().size());
        var boxes = sol.boxes();
        for (int i = 0; i < boxes.size(); i++) {
            var a = boxes.get(i);
            for (int j = i + 1; j < boxes.size(); j++) {
                var b = boxes.get(j);
                boolean overlapX = a.x() < b.x() + b.w() && a.x() + a.w() > b.x();
                boolean overlapY = a.y() < b.y() + b.h() && a.y() + a.h() > b.y();
                assertFalse(overlapX && overlapY, "16 原料放射星环不应重叠: " + a + " vs " + b);
            }
        }
    }
}
