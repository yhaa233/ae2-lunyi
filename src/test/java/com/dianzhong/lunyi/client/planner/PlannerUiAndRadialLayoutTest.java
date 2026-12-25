package com.dianzhong.lunyi.client.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.networking.IGrid;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.client.ClientSettings;
import com.dianzhong.lunyi.compat.ae2.HolographicCoreAeNode;
import com.dianzhong.lunyi.compat.ae2.LunyiCraftAmountMenu;
import com.dianzhong.lunyi.compat.ae2.LunyiPlannerSessionManager;
import com.dianzhong.lunyi.compat.ae2.WheelchairProvider;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void plannerTreeDefaultsToTopDownAndHidesNonMissingLines() {
        assertEquals(CraftingTreeCanvas.LAYOUT_TOPDOWN, ClientSettings.plannerTreeLayout);
        assertEquals(CraftingTreeCanvas.LAYOUT_TOPDOWN, CraftingTreeCanvas.sanitizeLayoutPref(null));
        assertEquals(CraftingTreeCanvas.LAYOUT_TOPDOWN, CraftingTreeCanvas.sanitizeLayoutPref("invalid"));
        assertEquals(CraftingTreeCanvas.LAYOUT_RADIAL, CraftingTreeCanvas.sanitizeLayoutPref("radial"));
        assertEquals(CraftingTreeCanvas.LAYOUT_AUTO, CraftingTreeCanvas.sanitizeLayoutPref("auto"));

        assertEquals(CraftingTreeCanvas.HIDE_NON_MISSING_LINES, ClientSettings.plannerTreeHideMode);
        assertEquals(CraftingTreeCanvas.HIDE_NON_MISSING_LINES, CraftingTreeCanvas.sanitizeHideMode(null));
        assertEquals(CraftingTreeCanvas.HIDE_NON_MISSING_LINES, CraftingTreeCanvas.sanitizeHideMode("unknown"));
        assertEquals(CraftingTreeCanvas.HIDE_ALL_CRAFTABLE, CraftingTreeCanvas.sanitizeHideMode("all_craftable"));
        assertEquals(CraftingTreeCanvas.HIDE_NONE, CraftingTreeCanvas.sanitizeHideMode("none"));
    }

    @Test
    void visibilityRulesMatchMissingOnlyAndHideModes() {
        // 模拟合成树：0(根,CRAFT) -> 1(SubA,CRAFT)->2(铁,STOCK), 0 -> 3(SubB,CRAFT)->[4(红石,STOCK), 5(下界合金,MISSING)]
        Set<Integer> allIds = new LinkedHashSet<>(List.of(0, 1, 2, 3, 4, 5));
        Set<Integer> missingIds = new LinkedHashSet<>(List.of(5));
        Set<Integer> missingPathIds = new LinkedHashSet<>(List.of(0, 3, 5));

        // 1. 「仅缺料」必须隐藏全部可合成节点（含缺料链上的中间可合成节点 0、3），只保留缺少材料 5
        assertEquals(Set.of(5), CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, missingIds, missingPathIds, "missing", CraftingTreeCanvas.HIDE_NON_MISSING_LINES));
        assertEquals(Set.of(5), CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, missingIds, missingPathIds, "missing", CraftingTreeCanvas.HIDE_NONE));

        // 2. 独立隐藏选项默认「隐藏缺材料连线以外的线上的材料」：只保留 0 -> 3 -> 5，隐藏 1、2、4
        assertEquals(Set.of(0, 3, 5), CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, missingIds, missingPathIds, "all", CraftingTreeCanvas.HIDE_NON_MISSING_LINES));

        // 3. 独立隐藏选项「隐藏全部可合成」：隐藏全部可合成与库存满足节点，仅保留 5
        assertEquals(Set.of(5), CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, missingIds, missingPathIds, "all", CraftingTreeCanvas.HIDE_ALL_CRAFTABLE));

        // 4. 独立隐藏选项「不隐藏」：保留全部节点
        assertEquals(allIds, CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, missingIds, missingPathIds, "all", CraftingTreeCanvas.HIDE_NONE));

        // 5. 当没有任何缺料（已可立即合成）时，「隐藏非缺料线」不隐藏完整合成树，而「仅缺料」与「隐藏全部可合成」返回空集
        assertEquals(allIds, CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, Set.of(), Set.of(), "all", CraftingTreeCanvas.HIDE_NON_MISSING_LINES));
        assertTrue(CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, Set.of(), Set.of(), "missing", CraftingTreeCanvas.HIDE_NON_MISSING_LINES).isEmpty());
        assertTrue(CraftingTreeCanvas.computeVisibleNodeIds(
                allIds, Set.of(), Set.of(), "all", CraftingTreeCanvas.HIDE_ALL_CRAFTABLE).isEmpty());
    }

    @Test
    void ratioFractionHandlesNormalAndHugeCountsSafely() {
        assertEquals(0.0F, CraftingTreeCanvas.ratioFraction(HugeCount.ZERO, HugeCount.of(100)), 0.0001F);
        assertEquals(0.25F, CraftingTreeCanvas.ratioFraction(HugeCount.of(25), HugeCount.of(100)), 0.0001F);
        assertEquals(1.0F, CraftingTreeCanvas.ratioFraction(HugeCount.of(150), HugeCount.of(100)), 0.0001F);
        assertEquals(0.0F, CraftingTreeCanvas.ratioFraction(HugeCount.of(10), HugeCount.powerOfTen(100)), 0.0001F);
    }

    @Test
    void vectorQuadSignedAreaMatchesGuiFrontFacingWinding() {
        // 与 GuiGraphics.fill(minX,minY -> minX,maxY -> maxX,maxY -> maxX,minY) 一致：屏幕 Y 向下时正面面积为负
        assertTrue(LunyiPlannerPalette.signedQuadArea2(0, 0, 0, 10, 20, 10, 20, 0) < 0.0F);
        // 向下连线的主线芯 (lx0,ly0)->(lx1,ly1)->(rx1,ry1)->(rx0,ry0) 必须为正面
        assertTrue(LunyiPlannerPalette.signedQuadArea2(-1, 0, -1, 10, 1, 10, 1, 0) < 0.0F);
        // 反向绕序会被 signedQuadArea2 > 0 识别并自动翻转
        assertTrue(LunyiPlannerPalette.signedQuadArea2(-1, 0, 1, 0, 1, 10, -1, 10) > 0.0F);
    }

    @Test
    void radialLayoutSpiralsSingleBranchChainDistinctlyFromTopDown() {
        // 模拟默认「隐藏非缺料线」下的单条缺料链：0 -> 1 -> 2 -> 3
        Map<Integer, List<Integer>> chain = new LinkedHashMap<>();
        chain.put(0, List.of(1));
        chain.put(1, List.of(2));
        chain.put(2, List.of(3));

        var sol = CraftingTreeCanvas.computeRadialLayoutForTest(0, chain, 130.0F, 48.0F);
        assertEquals(4, sol.boxes().size());
        assertEquals(3, sol.ringRadii().size());
        // 不应退化为 x 全部为 0 的竖直一列（与树状雷同）
        boolean hasHorizontalOffset = sol.boxes().stream()
                .filter(b -> b.depth() > 0)
                .anyMatch(b -> Math.abs(b.x() + b.w() * 0.5F) > 40.0F);
        assertTrue(hasHorizontalOffset, "单条缺料链在放射模式下应沿同心轨道展开，而非垂直堆叠");

        // 零重叠校验
        var boxes = sol.boxes();
        for (int i = 0; i < boxes.size(); i++) {
            var a = boxes.get(i);
            for (int j = i + 1; j < boxes.size(); j++) {
                var b = boxes.get(j);
                boolean overlapX = a.x() < b.x() + b.w() && a.x() + a.w() > b.x();
                boolean overlapY = a.y() < b.y() + b.h() && a.y() + a.h() > b.y();
                assertFalse(overlapX && overlapY, "单链放射布局不应重叠: " + a + " vs " + b);
            }
        }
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

    @Test
    void plannerUiStyleSwitchesCleanlyBetweenWarmAndGlassAndMigratesLegacyVanilla() {
        String oldStyle = ClientSettings.plannerUiStyle;
        boolean oldUse = ClientSettings.useLunyiPlannerUi;
        try {
            ClientSettings.plannerUiStyle = ClientSettings.PLANNER_STYLE_WARM;
            ClientSettings.useLunyiPlannerUi = true;
            assertTrue(ClientSettings.isLunyiPlannerEnabled());
            assertFalse(ClientSettings.isLiquidGlassStyle());
            assertEquals(7.0F, LunyiPlannerPalette.effectiveRadius(7.0F), 0.001F);

            ClientSettings.plannerUiStyle = ClientSettings.PLANNER_STYLE_GLASS;
            assertTrue(ClientSettings.isLunyiPlannerEnabled());
            assertTrue(ClientSettings.isLiquidGlassStyle());
            assertEquals(0.0F, LunyiPlannerPalette.effectiveRadius(7.0F), 0.001F);
            assertNotEquals(LunyiPlannerPalette.ST_CRAFT.cardBg(),
                    LunyiPlannerPalette.forStatus(com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.NodeStatus.CRAFT).cardBg());

            // 旧版配置中的 vanilla 不再关闭轮椅规划器接管，自动回落为暖白风格
            assertEquals(ClientSettings.PLANNER_STYLE_WARM,
                    ClientSettings.sanitizePlannerUiStyle(ClientSettings.PLANNER_STYLE_VANILLA));
            ClientSettings.plannerUiStyle = ClientSettings.PLANNER_STYLE_VANILLA;
            assertTrue(ClientSettings.isLunyiPlannerEnabled());
            assertFalse(ClientSettings.isLiquidGlassStyle());
            assertEquals("暖白圆角界面", ClientSettings.plannerUiStyleLabel());
        } finally {
            ClientSettings.plannerUiStyle = oldStyle;
            ClientSettings.useLunyiPlannerUi = oldUse;
        }
    }

    @Test
    void footerCtaDefaultsToDisabledInsufficientMaterialsAndOnlyPromptsDerateWithShift() {
        // 1. 缺料且未按住 Shift：默认显示禁用态「材料不足」，不允许下单也不提示降额
        var defMissing = LunyiPlannerScreen.resolveFooterCta(false, false, HugeCount.of(61), false, false);
        assertEquals(LunyiPlannerScreen.FooterActionKind.DISABLED, defMissing.kind());
        assertEquals("材料不足", defMissing.label());
        assertFalse(defMissing.enabled());
        assertNull(defMissing.tooltip());

        // 2. 缺料且按住 Shift 且最大可造 > 0：提示并允许「降额至 61」
        var shiftDerate = LunyiPlannerScreen.resolveFooterCta(false, false, HugeCount.of(61), true, false);
        assertEquals(LunyiPlannerScreen.FooterActionKind.REDUCE, shiftDerate.kind());
        assertEquals("降额至 61", shiftDerate.label());
        assertTrue(shiftDerate.enabled());
        assertNotNull(shiftDerate.tooltip());

        // 3. 缺料但最大可造为 0：即使按住 Shift 也保持禁用态「材料不足」
        var zeroCraftable = LunyiPlannerScreen.resolveFooterCta(false, false, HugeCount.ZERO, true, true);
        assertEquals(LunyiPlannerScreen.FooterActionKind.DISABLED, zeroCraftable.kind());
        assertEquals("材料不足", zeroCraftable.label());
        assertFalse(zeroCraftable.enabled());

        // 4. 材料齐全时：暖白显示「确认并开始合成」，液态玻璃显示「开始合成」
        var readyWarm = LunyiPlannerScreen.resolveFooterCta(true, false, HugeCount.of(61), false, false);
        assertEquals(LunyiPlannerScreen.FooterActionKind.START, readyWarm.kind());
        assertEquals("确认并开始合成", readyWarm.label());
        assertTrue(readyWarm.enabled());

        var readyGlass = LunyiPlannerScreen.resolveFooterCta(true, false, HugeCount.of(61), false, true);
        assertEquals(LunyiPlannerScreen.FooterActionKind.START, readyGlass.kind());
        assertEquals("开始合成", readyGlass.label());
        assertTrue(readyGlass.enabled());

        // 5. 提交中：禁用并显示「提交中…」
        var submitting = LunyiPlannerScreen.resolveFooterCta(true, true, HugeCount.of(61), true, false);
        assertEquals(LunyiPlannerScreen.FooterActionKind.DISABLED, submitting.kind());
        assertEquals("提交中…", submitting.label());
        assertFalse(submitting.enabled());
    }

    @Test
    void plannerTakeoverRequiresWheelchairCoreOrFormedAstralProjectorInNetwork() {
        assertFalse(LunyiPlannerSessionManager.hasPlannerTakeoverHost((IGrid) null));

        // 1. 普通 AE2 网络（既无轮椅合成核心也无星渊仪）：不接管
        IGrid plainGrid = mock(IGrid.class);
        when(plainGrid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of());
        when(plainGrid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of());
        assertFalse(LunyiPlannerSessionManager.hasPlannerTakeoverHost(plainGrid));

        // 2. 仅有随身轮椅实体或未成型全息核心：不接管
        IGrid entityOnlyGrid = mock(IGrid.class);
        HolographicCoreAeNode unformedAstral = mock(HolographicCoreAeNode.class);
        when(unformedAstral.isIntegrated()).thenReturn(false);
        WheelchairProvider parkedChair = mock(WheelchairProvider.class);
        when(entityOnlyGrid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of(unformedAstral));
        when(entityOnlyGrid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of());
        when(entityOnlyGrid.getMachines(WheelchairProvider.class)).thenReturn(Set.of(parkedChair));
        assertFalse(LunyiPlannerSessionManager.hasPlannerTakeoverHost(entityOnlyGrid));

        // 3. 网络存在轮椅合成核心：允许接管
        IGrid coreGrid = mock(IGrid.class);
        WheelchairCpuBlockEntity core = mock(WheelchairCpuBlockEntity.class);
        when(coreGrid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of());
        when(coreGrid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of(core));
        assertTrue(LunyiPlannerSessionManager.hasPlannerTakeoverHost(coreGrid));

        // 4. 网络存在已成型星渊仪：允许接管
        IGrid astralGrid = mock(IGrid.class);
        HolographicCoreAeNode formedAstral = mock(HolographicCoreAeNode.class);
        when(formedAstral.isIntegrated()).thenReturn(true);
        when(astralGrid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of(formedAstral));
        when(astralGrid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of());
        assertTrue(LunyiPlannerSessionManager.hasPlannerTakeoverHost(astralGrid));
    }

    @Test
    void overlayHookRouteDecisionRespectsSyncedTakeoverState() {
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.WAIT,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_PENDING, true));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.PASS_THROUGH,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_DENIED, true));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.WAIT,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_ALLOWED, false));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.OPEN_LUNYI,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_ALLOWED, true));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.PASS_THROUGH,
                LunyiPlannerOverlayHooks.decideRoute(false, false, LunyiCraftAmountMenu.TAKEOVER_ALLOWED, true));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.PASS_THROUGH,
                LunyiPlannerOverlayHooks.decideRoute(true, true, LunyiCraftAmountMenu.TAKEOVER_ALLOWED, true));
        // 补全下单（directAutoCraft = true）期间保持 WAIT，由服务端直接推送 LunyiPlanSnapshotPayload 打开规划确认页
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.WAIT,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_ALLOWED, true, true));
        assertEquals(LunyiPlannerOverlayHooks.RouteDecision.PASS_THROUGH,
                LunyiPlannerOverlayHooks.decideRoute(true, false, LunyiCraftAmountMenu.TAKEOVER_DENIED, true, true));
    }

    @Test
    void autoCraftListNormalizesSlotsAndRefusesNetworksWithoutTakeoverHost() {
        var glass = appeng.api.stacks.AEItemKey.of(net.minecraft.world.item.Items.GLASS);
        var iron = appeng.api.stacks.AEItemKey.of(net.minecraft.world.item.Items.IRON_INGOT);
        var entries = List.of(
                new appeng.helpers.ICraftingGridMenu.AutoCraftEntry(glass, List.of(0, 2)),
                new appeng.helpers.ICraftingGridMenu.AutoCraftEntry(iron, List.of()),
                new appeng.helpers.ICraftingGridMenu.AutoCraftEntry(iron, List.of(1, 3, 5))
        );
        var normalized = LunyiPlannerSessionManager.normalizeAutoCraftList(entries);
        assertEquals(2, normalized.size());
        assertEquals(glass, normalized.get(0).what());
        assertEquals(2L, normalized.get(0).amount());
        assertEquals(iron, normalized.get(1).what());
        assertEquals(3L, normalized.get(1).amount());

        // 无轮椅合成核心且无已成型星渊仪的网络不接管补全下单
        IGrid plainGrid = mock(IGrid.class);
        when(plainGrid.getMachines(HolographicCoreAeNode.class)).thenReturn(Set.of());
        when(plainGrid.getMachines(WheelchairCpuBlockEntity.class)).thenReturn(Set.of());
        var node = mock(appeng.api.networking.IGridNode.class);
        when(node.isActive()).thenReturn(true);
        when(node.getGrid()).thenReturn(plainGrid);
        var host = mock(appeng.api.networking.security.IActionHost.class);
        when(host.getActionableNode()).thenReturn(node);
        var player = mock(net.minecraft.server.level.ServerPlayer.class);
        var locator = mock(appeng.menu.locator.MenuHostLocator.class);

        assertFalse(LunyiPlannerSessionManager.tryHandleAutoCraftList(host, player, locator, entries));
    }

    @Test
    void wheelchairPlannerMixinsHoldHighestPriorityOverThirdPartyPlanners() throws Exception {
        int ecoPriority = 1100;
        String[] mixinResources = {
                "com/dianzhong/lunyi/mixin/CraftConfirmLongAmountMixin.class",
                "com/dianzhong/lunyi/mixin/CraftAmountPlannerTakeoverMixin.class",
                "com/dianzhong/lunyi/mixin/CraftingServiceMixin.class",
                "com/dianzhong/lunyi/mixin/CraftingSubmitMixin.class"
        };
        for (String res : mixinResources) {
            try (var in = getClass().getClassLoader().getResourceAsStream(res)) {
                assertNotNull(in, "Missing compiled mixin class: " + res);
                var node = new org.objectweb.asm.tree.ClassNode();
                new org.objectweb.asm.ClassReader(in).accept(node, org.objectweb.asm.ClassReader.SKIP_CODE);
                Integer priority = null;
                if (node.invisibleAnnotations != null) {
                    for (var ann : node.invisibleAnnotations) {
                        if ("Lorg/spongepowered/asm/mixin/Mixin;".equals(ann.desc) && ann.values != null) {
                            for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                                if ("priority".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof Integer p) {
                                    priority = p;
                                }
                            }
                        }
                    }
                }
                assertNotNull(priority, res + " must declare explicit @Mixin(priority = ...)");
                assertTrue(priority > ecoPriority, res + " priority (" + priority + ") must beat ECO (" + ecoPriority + ")");
            }
        }
    }
}
