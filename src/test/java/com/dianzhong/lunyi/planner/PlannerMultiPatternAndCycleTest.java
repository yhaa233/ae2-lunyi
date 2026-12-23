package com.dianzhong.lunyi.planner;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.client.planner.LunyiAmountScreen;
import com.dianzhong.lunyi.client.planner.LunyiPlannerClientHooks;
import com.dianzhong.lunyi.client.planner.LunyiPlannerScreen;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.network.LunyiOrderResultPayload;
import net.minecraft.client.Minecraft;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 玩家实机视角回归测试：
 * <ul>
 *   <li>陨石粉 ↔ 陨石块 + 无限陨石精华 → 陨石块（原版 AE2 取货逻辑 + 死循环自动逃逸）</li>
 *   <li>多候选样板冲突回溯（现货优先 / 有限库存切换 / 两跳无限来源 / 全缺料干净报缺）</li>
 *   <li>无限中间产物短路与合成树节点状态正确性</li>
 *   <li>替换输入（Substitution）无限/现货优先选择</li>
 *   <li>下单成功后自动切回终端界面（而非直接退出到游戏）</li>
 * </ul>
 */
class PlannerMultiPatternAndCycleTest {

    private static AEKey key(String name) {
        return mock(AEKey.class, name);
    }

    private static IPatternDetails pattern(AEKey out, long outAmt, Object... inPairs) {
        IPatternDetails pat = mock(IPatternDetails.class, "pat_" + out + "_" + System.nanoTime());
        int count = inPairs.length / 2;
        IPatternDetails.IInput[] inputs = new IPatternDetails.IInput[count];
        for (int i = 0; i < count; i++) {
            AEKey inKey = (AEKey) inPairs[i * 2];
            long inAmt = ((Number) inPairs[i * 2 + 1]).longValue();
            IPatternDetails.IInput input = mock(IPatternDetails.IInput.class);
            when(input.getPossibleInputs()).thenReturn(new GenericStack[]{new GenericStack(inKey, inAmt)});
            when(input.getMultiplier()).thenReturn(1L);
            inputs[i] = input;
        }
        List<GenericStack> outs = List.of(new GenericStack(out, outAmt));
        when(pat.getInputs()).thenReturn(inputs);
        when(pat.getOutputs()).thenReturn(outs);
        when(pat.getPrimaryOutput()).thenReturn(outs.getFirst());
        return pat;
    }

    private static IPatternDetails substitutionPattern(AEKey out, long outAmt, AEKey... options) {
        IPatternDetails pat = mock(IPatternDetails.class, "sub_" + out);
        IPatternDetails.IInput input = mock(IPatternDetails.IInput.class);
        GenericStack[] stacks = new GenericStack[options.length];
        for (int i = 0; i < options.length; i++) {
            stacks[i] = new GenericStack(options[i], 1L);
        }
        when(input.getPossibleInputs()).thenReturn(stacks);
        when(input.getMultiplier()).thenReturn(1L);
        when(input.isValid(any(), any())).thenReturn(true);
        List<GenericStack> outs = List.of(new GenericStack(out, outAmt));
        when(pat.getInputs()).thenReturn(new IPatternDetails.IInput[]{input});
        when(pat.getOutputs()).thenReturn(outs);
        when(pat.getPrimaryOutput()).thenReturn(outs.getFirst());
        return pat;
    }

    private static PatternIndex buildIndex(Map<AEKey, List<IPatternDetails>> byOut) {
        Map<AEKey, List<PatternIndex.Candidate>> table = new LinkedHashMap<>();
        byOut.forEach((out, pats) -> {
            List<PatternIndex.Candidate> list = new ArrayList<>();
            for (IPatternDetails p : pats) {
                long yield = p.getOutputs().getFirst().amount();
                list.add(new PatternIndex.Candidate(p, out, yield, true));
            }
            table.put(out, list);
        });
        return PatternIndex.ofCandidates(table);
    }

    @Test
    void userExactMeteorScenario_InfiniteEssence_BothPatternOrders() {
        AEKey skyDust = key("sky_dust");
        AEKey skyBlock = key("sky_stone_block");
        AEKey skyEssence = key("sky_stone_essence");
        AEKey processor = key("meteor_processor");

        // 三张核心样板：陨石粉 -> 陨石块、陨石精华 -> 陨石块、陨石块 -> 陨石粉
        IPatternDetails dustToBlock = pattern(skyBlock, 1, skyDust, 1);
        IPatternDetails essenceToBlock = pattern(skyBlock, 4, skyEssence, 4);
        IPatternDetails blockToDust = pattern(skyDust, 1, skyBlock, 1);
        IPatternDetails craftProcessor = pattern(processor, 1, skyBlock, 2, skyDust, 3);

        for (boolean cyclicFirst : new boolean[]{true, false}) {
            Map<AEKey, List<IPatternDetails>> map = new LinkedHashMap<>();
            map.put(skyBlock, cyclicFirst
                    ? List.of(dustToBlock, essenceToBlock)
                    : List.of(essenceToBlock, dustToBlock));
            map.put(skyDust, List.of(blockToDust));
            map.put(processor, List.of(craftProcessor));
            PatternIndex index = buildIndex(map);

            // 陨石精华无限供应（返回 null），陨石粉 0 库存
            CraftPlanner2.BigStockView bigInf = k -> k.equals(skyEssence) ? null : BigInteger.ZERO;
            CraftPlanner2.HugeStockView hugeInf = k -> k.equals(skyEssence) ? null : HugeCount.ZERO;

            // 1. 下单 100 陨石粉：应自动匹配 陨石精华(无限) -> 陨石块 -> 陨石粉
            CraftPlan dustPlan = CraftPlanner2.plan(
                    new GenericStack(skyDust, 100), 100, bigInf, index, null);
            assertTrue(dustPlan.success(), "cyclicFirst=" + cyclicFirst + " 下单陨石粉不应判为死循环，errors=" + dustPlan.errors());
            assertTrue(dustPlan.errors().isEmpty());
            assertTrue(dustPlan.patternCrafts().containsKey(essenceToBlock));
            assertTrue(dustPlan.patternCrafts().containsKey(blockToDust));
            assertFalse(dustPlan.patternCrafts().containsKey(dustToBlock));
            assertTrue(dustPlan.infiniteNeeds().contains(skyEssence));

            // 2. 下单 100 陨石块（即使仓库里恰好有 50 有限陨石粉，也不应消耗有限陨石粉，直接用无限精华）
            CraftPlanner2.BigStockView withPartialDust = k -> {
                if (k.equals(skyEssence)) return null;
                if (k.equals(skyDust)) return BigInteger.valueOf(50L);
                return BigInteger.ZERO;
            };
            CraftPlan blockPlan = CraftPlanner2.plan(
                    new GenericStack(skyBlock, 100), 100, withPartialDust, index, null);
            assertTrue(blockPlan.success(), "cyclicFirst=" + cyclicFirst + " 下单陨石块应成功");
            assertTrue(blockPlan.patternCrafts().containsKey(essenceToBlock));
            assertFalse(blockPlan.patternCrafts().containsKey(dustToBlock));
            assertFalse(blockPlan.baseNeeds().containsKey(skyDust));

            // 3. 超大数（1e50）陨石粉 + 合成树快照：readyToStart = true，且陨石精华节点显示为 INFINITE
            HugeCount hugeAmt = HugeCount.powerOfTen(50L);
            CraftPlanner2.PlanHugeWithTreeResult treeRes = CraftPlanner2.planHugeWithTree(
                    1L, new GenericStack(skyDust, 1), hugeAmt, hugeAmt,
                    hugeInf, index, null, CraftPlanner2.DEFAULT_NODE_LIMIT,
                    false, "星渊仪 · 在线", List.of());
            assertTrue(treeRes.plan().success(), "1e50 陨石粉应规划成功");
            assertTrue(treeRes.snapshot().readyToStart(), "合成树应允许直接下单");
            assertTrue(treeRes.snapshot().nodes().stream()
                    .noneMatch(n -> n.status() == CraftTreeSnapshot.NodeStatus.ERROR
                            || n.status() == CraftTreeSnapshot.NodeStatus.MISSING),
                    "不应出现死循环诊断报错或红色缺料节点");
            CraftTreeSnapshot.TreeNode essenceNode = treeRes.snapshot().nodes().stream()
                    .filter(n -> n.key().equals(skyEssence))
                    .findFirst()
                    .orElseThrow();
            assertEquals(CraftTreeSnapshot.NodeStatus.INFINITE, essenceNode.status());

            // 4. 最大可造量查询：陨石粉与陨石块均应立即识别为无限（unlimited = true）
            CraftPlanner2.MaxCraftableEstimate estDust = CraftPlanner2.estimateMaxCraftableHuge(
                    new GenericStack(skyDust, 1), hugeInf, index, null);
            assertTrue(estDust.unlimited(), "无限陨石精华支撑的陨石粉最大可造量应为无限");
            CraftPlanner2.MaxCraftableEstimate estBlock = CraftPlanner2.estimateMaxCraftableHuge(
                    new GenericStack(skyBlock, 1), hugeInf, index, null);
            assertTrue(estBlock.unlimited(), "无限陨石精华支撑的陨石块最大可造量应为无限");

            // 5. 下游复合产物同时需要陨石块和陨石粉
            CraftPlan procPlan = CraftPlanner2.plan(
                    new GenericStack(processor, 20), 20, bigInf, index, null);
            assertTrue(procPlan.success(), "同时需求陨石块与陨石粉的复合产物应规划成功");
            assertTrue(procPlan.errors().isEmpty());

            // 6. 旧版 CraftPlanner 兼容验证
            interface LegacyBigStock extends CraftPlanner.StockView, CraftPlanner2.BigStockView {
                @Override
                default long count(AEKey what) {
                    BigInteger b = countBig(what);
                    return b == null ? Long.MAX_VALUE : b.longValue();
                }
            }
            LegacyBigStock legacyInf = k -> k.equals(skyEssence) ? null : BigInteger.ZERO;
            CraftPlanner.Plan legacyDust = CraftPlanner.plan(
                    skyDust, 10, legacyInf,
                    k -> map.getOrDefault(k, List.of()),
                    (p, item) -> CraftPlanner.Validation.ok());
            assertTrue(legacyDust.success(), "旧版 CraftPlanner 下单陨石粉也应成功");
            CraftPlanner.Plan legacyBlock = CraftPlanner.plan(
                    skyBlock, 10, legacyInf,
                    k -> map.getOrDefault(k, List.of()),
                    (p, item) -> CraftPlanner.Validation.ok());
            assertTrue(legacyBlock.success(), "旧版 CraftPlanner 下单陨石块也应成功");
        }
    }

    @Test
    void meteorScenario_FiniteStockEssenceAndTwoHopInfiniteEssence() {
        AEKey skyDust = key("sky_dust");
        AEKey skyBlock = key("sky_stone_block");
        AEKey skyEssence = key("sky_stone_essence");
        AEKey primalSource = key("primal_source");

        IPatternDetails dustToBlock = pattern(skyBlock, 1, skyDust, 1);
        IPatternDetails essenceToBlock = pattern(skyBlock, 1, skyEssence, 1);
        IPatternDetails blockToDust = pattern(skyDust, 1, skyBlock, 1);
        IPatternDetails sourceToEssence = pattern(skyEssence, 1, primalSource, 1);

        // 死循环样板排在前面
        Map<AEKey, List<IPatternDetails>> map = new LinkedHashMap<>();
        map.put(skyBlock, List.of(dustToBlock, essenceToBlock));
        map.put(skyDust, List.of(blockToDust));
        PatternIndex indexFinite = buildIndex(map);

        // 场景 A：陨石精华不是无限元件，而是农场攒下的 10,000 有限库存；陨石粉仅有 10 个（不够 100）
        CraftPlanner2.BigStockView finiteStock = k -> {
            if (k.equals(skyEssence)) return BigInteger.valueOf(10_000L);
            if (k.equals(skyDust)) return BigInteger.valueOf(10L);
            return BigInteger.ZERO;
        };
        CraftPlan pBlock = CraftPlanner2.plan(new GenericStack(skyBlock, 100), 100, finiteStock, indexFinite, null);
        assertTrue(pBlock.success(), "有限陨石精华库存应通过回溯逃离死循环并成功");
        assertEquals(100L, pBlock.baseNeeds().get(skyEssence));

        CraftPlan pDust = CraftPlanner2.plan(new GenericStack(skyDust, 100), 100, finiteStock, indexFinite, null);
        assertTrue(pDust.success(), "有限陨石精华库存下单陨石粉应成功");
        assertEquals(100L, pDust.baseNeeds().get(skyEssence));

        // 场景 B：陨石精华本身库存为 0，需要两跳合成 源质(无限) -> 陨石精华 -> 陨石块 -> 陨石粉
        map.put(skyEssence, List.of(sourceToEssence));
        PatternIndex indexTwoHop = buildIndex(map);
        CraftPlanner2.HugeStockView twoHopInf = k -> k.equals(primalSource) ? null : HugeCount.ZERO;

        HugeCraftPlan twoHopBlock = CraftPlanner2.planHuge(
                new GenericStack(skyBlock, 1), HugeCount.of(1000L), twoHopInf, indexTwoHop, null,
                CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(twoHopBlock.success(), "两跳无限源质下单陨石块应自动回溯成功");
        assertTrue(twoHopBlock.infiniteNeeds().contains(primalSource));

        HugeCraftPlan twoHopDust = CraftPlanner2.planHuge(
                new GenericStack(skyDust, 1), HugeCount.of(1000L), twoHopInf, indexTwoHop, null,
                CraftPlanner2.DEFAULT_NODE_LIMIT);
        assertTrue(twoHopDust.success(), "两跳无限源质下单陨石粉应自动回溯成功");
        assertTrue(twoHopDust.infiniteNeeds().contains(primalSource));
    }

    @Test
    void meteorScenario_AllOutOfStock_ReportsCleanMissingInsteadOfCycleError() {
        AEKey skyDust = key("sky_dust");
        AEKey skyBlock = key("sky_stone_block");
        AEKey skyEssence = key("sky_stone_essence");

        IPatternDetails dustToBlock = pattern(skyBlock, 1, skyDust, 1);
        IPatternDetails essenceToBlock = pattern(skyBlock, 1, skyEssence, 1);
        IPatternDetails blockToDust = pattern(skyDust, 1, skyBlock, 1);

        Map<AEKey, List<IPatternDetails>> map = new LinkedHashMap<>();
        map.put(skyBlock, List.of(dustToBlock, essenceToBlock));
        map.put(skyDust, List.of(blockToDust));
        PatternIndex index = buildIndex(map);

        CraftPlan plan = CraftPlanner2.plan(
                new GenericStack(skyBlock, 10), 10, k -> 0L, index, null);
        assertFalse(plan.success());
        assertTrue(plan.errors().isEmpty(), "存在可行无环备选样板时，即使缺料也不应报死循环错误，实际=" + plan.errors());
        assertEquals(1, plan.missing().size());
        assertEquals(skyEssence, plan.missing().get(0).item());
        assertEquals(10L, plan.missing().get(0).need());
    }

    @Test
    void vanillaAe2StyleFallback_SwitchesToAbundantAlternativeAndMaxCraftableIsAccurate() {
        AEKey gear = key("gear");
        AEKey iron = key("iron");
        AEKey gold = key("gold");
        AEKey diamond = key("diamond");

        IPatternDetails pIron = pattern(gear, 1, iron, 1);
        IPatternDetails pGold = pattern(gear, 1, gold, 1);
        IPatternDetails pDiamond = pattern(gear, 1, diamond, 1);

        PatternIndex index = buildIndex(Map.of(gear, List.of(pIron, pGold, pDiamond)));
        Map<AEKey, Long> inv = Map.of(iron, 5L, gold, 50L, diamond, 500L);
        CraftPlanner2.HugeStockView hugeStock = k -> HugeCount.of(inv.getOrDefault(k, 0L));

        // 1. 下单 5：优先走第一条铁样板
        CraftPlan p5 = CraftPlanner2.plan(new GenericStack(gear, 5), 5, k -> inv.getOrDefault(k, 0L), index, null);
        assertTrue(p5.success());
        assertEquals(5L, p5.baseNeeds().get(iron));

        // 2. 下单 40：铁不够 -> 回溯切换到金样板
        CraftPlan p40 = CraftPlanner2.plan(new GenericStack(gear, 40), 40, k -> inv.getOrDefault(k, 0L), index, null);
        assertTrue(p40.success());
        assertEquals(40L, p40.baseNeeds().get(gold));

        // 3. 下单 200：铁与金都不够 -> 回溯切换到钻石样板
        CraftPlan p200 = CraftPlanner2.plan(new GenericStack(gear, 200), 200, k -> inv.getOrDefault(k, 0L), index, null);
        assertTrue(p200.success());
        assertEquals(200L, p200.baseNeeds().get(diamond));

        // 4. 下单 600：三条均不足 -> 挑缺口最小的钻石样板（缺 100 而非缺 595）
        CraftPlan p600 = CraftPlanner2.plan(new GenericStack(gear, 600), 600, k -> inv.getOrDefault(k, 0L), index, null);
        assertFalse(p600.success());
        assertEquals(diamond, p600.missing().get(0).item());
        assertEquals(500L, p600.missing().get(0).have());
        assertEquals(600L, p600.missing().get(0).need());

        // 5. 最大可造量估算：应看到备选样板，估出 500 而非被第一条铁样板卡死在 5
        CraftPlanner2.MaxCraftableEstimate est = CraftPlanner2.estimateMaxCraftableHuge(
                new GenericStack(gear, 1), hugeStock, index, null);
        assertFalse(est.unlimited());
        assertEquals(HugeCount.of(500L), est.amount());
    }

    @Test
    void multiHopDeadCycleEscapeAndMultiBranchBacktracking() {
        // 1. 三节点死循环 A -> B -> C -> A，其中 B 有无限替代来源 E
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey c = key("c");
        AEKey e = key("infinite_e");
        Map<AEKey, List<IPatternDetails>> cycMap = new LinkedHashMap<>();
        cycMap.put(a, List.of(pattern(a, 1, b, 1)));
        cycMap.put(b, List.of(pattern(b, 1, c, 1), pattern(b, 1, e, 1)));
        cycMap.put(c, List.of(pattern(c, 1, a, 1)));
        PatternIndex cycIdx = buildIndex(cycMap);
        CraftPlanner2.BigStockView infE = k -> k.equals(e) ? null : BigInteger.ZERO;

        assertTrue(CraftPlanner2.plan(new GenericStack(a, 10), 10, infE, cycIdx, null).success());
        assertTrue(CraftPlanner2.plan(new GenericStack(b, 10), 10, infE, cycIdx, null).success());
        assertTrue(CraftPlanner2.plan(new GenericStack(c, 10), 10, infE, cycIdx, null).success());

        // 2. 间接死循环逃逸：T 有 T1(用 X) 与 T2(用无限 E)，而 X <-> Y 是无解死循环
        AEKey t = key("target_t");
        AEKey x = key("dead_x");
        AEKey y = key("dead_y");
        Map<AEKey, List<IPatternDetails>> indMap = new LinkedHashMap<>();
        indMap.put(t, List.of(pattern(t, 1, x, 1), pattern(t, 1, e, 1)));
        indMap.put(x, List.of(pattern(x, 1, y, 1)));
        indMap.put(y, List.of(pattern(y, 1, x, 1)));
        CraftPlan indPlan = CraftPlanner2.plan(new GenericStack(t, 5), 5, infE, buildIndex(indMap), null);
        assertTrue(indPlan.success(), "应沿死循环节点向上回溯至祖先 T 并切换到 T2");
        assertTrue(indPlan.infiniteNeeds().contains(e));

        // 3. 多分支独立回溯：top 需要 left + right，两边第一条样板均缺料，第二条可用
        AEKey top = key("top");
        AEKey left = key("left");
        AEKey right = key("right");
        AEKey miss1 = key("miss1");
        AEKey miss2 = key("miss2");
        AEKey ok1 = key("ok1");
        AEKey ok2 = key("ok2");
        Map<AEKey, List<IPatternDetails>> multiMap = new LinkedHashMap<>();
        multiMap.put(top, List.of(pattern(top, 1, left, 1, right, 1)));
        multiMap.put(left, List.of(pattern(left, 1, miss1, 1), pattern(left, 1, ok1, 1)));
        multiMap.put(right, List.of(pattern(right, 1, miss2, 1), pattern(right, 1, ok2, 1)));
        Map<AEKey, Long> inv = Map.of(ok1, 10L, ok2, 10L);

        CraftPlan multiPlan = CraftPlanner2.plan(
                new GenericStack(top, 5), 5, k -> inv.getOrDefault(k, 0L), buildIndex(multiMap), null);
        assertTrue(multiPlan.success(), "多分支独立缺料应逐一自动回溯切换");
        assertEquals(5L, multiPlan.baseNeeds().get(ok1));
        assertEquals(5L, multiPlan.baseNeeds().get(ok2));
    }

    @Test
    void infiniteIntermediateShortCircuitsBrokenSubtreeAndStockLeafHasNoFalseError() {
        // 1. 无限中间产物 mid 下方挂着死循环样板，应直接作为无限叶子短路
        AEKey top = key("top");
        AEKey mid = key("mid_infinite");
        AEKey brokenA = key("broken_a");
        AEKey brokenB = key("broken_b");

        Map<AEKey, List<IPatternDetails>> map = new LinkedHashMap<>();
        map.put(top, List.of(pattern(top, 1, mid, 2)));
        map.put(mid, List.of(pattern(mid, 1, brokenA, 1)));
        map.put(brokenA, List.of(pattern(brokenA, 1, brokenB, 1)));
        map.put(brokenB, List.of(pattern(brokenB, 1, brokenA, 1)));

        CraftPlanner2.HugeStockView infMid = k -> k.equals(mid) ? null : HugeCount.ZERO;
        CraftPlanner2.PlanHugeWithTreeResult res = CraftPlanner2.planHugeWithTree(
                2L, new GenericStack(top, 10), HugeCount.of(10L), HugeCount.of(10L),
                infMid, buildIndex(map), null, CraftPlanner2.DEFAULT_NODE_LIMIT,
                false, "星渊仪 · 在线", List.of());
        assertTrue(res.plan().success());
        assertTrue(res.snapshot().readyToStart());
        assertTrue(res.snapshot().nodes().stream()
                .noneMatch(n -> n.status() == CraftTreeSnapshot.NodeStatus.ERROR));
        CraftTreeSnapshot.TreeNode midNode = res.snapshot().nodes().stream()
                .filter(n -> n.key().equals(mid))
                .findFirst()
                .orElseThrow();
        assertEquals(CraftTreeSnapshot.NodeStatus.INFINITE, midNode.status());

        // 2. 非无限但现货足够覆盖“仅有死循环样板”的子原料时，合成树节点应标为 STOCK 而非红色 ERROR
        AEKey target = key("target");
        AEKey stockedPart = key("stocked_part");
        Map<AEKey, List<IPatternDetails>> stockMap = new LinkedHashMap<>();
        stockMap.put(target, List.of(pattern(target, 1, stockedPart, 1)));
        stockMap.put(stockedPart, List.of(pattern(stockedPart, 1, target, 1)));

        CraftPlanner2.HugeStockView hasStock = k -> k.equals(stockedPart) ? HugeCount.of(20L) : HugeCount.ZERO;
        CraftPlanner2.PlanHugeWithTreeResult stockRes = CraftPlanner2.planHugeWithTree(
                3L, new GenericStack(target, 5), HugeCount.of(5L), HugeCount.of(5L),
                hasStock, buildIndex(stockMap), null, CraftPlanner2.DEFAULT_NODE_LIMIT,
                false, "星渊仪 · 在线", List.of());
        assertTrue(stockRes.plan().success());
        CraftTreeSnapshot.TreeNode partNode = stockRes.snapshot().nodes().stream()
                .filter(n -> n.key().equals(stockedPart))
                .findFirst()
                .orElseThrow();
        assertEquals(CraftTreeSnapshot.NodeStatus.STOCK, partNode.status(),
                "现货已完全满足的节点不应因下层循环样板被误标为红色 ERROR");
    }

    @Test
    void substitutionInputPrefersInfiniteThenHighestStockOverEmptyPrimary() {
        AEKey stick = key("stick");
        AEKey oak = key("oak_planks");
        AEKey spruce = key("spruce_planks");
        AEKey birch = key("birch_planks");

        IPatternDetails subPat = substitutionPattern(stick, 4, oak, spruce, birch);
        IGrid grid = mock(IGrid.class);
        CraftingService service = mock(CraftingService.class);
        when(service.getCraftingFor(stick)).thenReturn(List.of(subPat));
        when(service.getCraftingFor(oak)).thenReturn(List.of());
        when(service.getCraftingFor(spruce)).thenReturn(List.of());
        when(service.getCraftingFor(birch)).thenReturn(List.of());
        when(service.getProviders(subPat)).thenReturn(List.of());

        PatternIndex idx = PatternIndex.fromGridAllReachable(grid, service, stick);
        assertNotNull(idx);

        // 1. birch 无限供应，oak 为 0 -> 应选 birch
        CraftPlanner2.BigStockView birchInf = k -> k.equals(birch) ? null : BigInteger.ZERO;
        CraftPlan pInf = CraftPlanner2.plan(new GenericStack(stick, 8), 8, birchInf, idx, null);
        assertTrue(pInf.success());
        assertTrue(pInf.infiniteNeeds().contains(birch));

        // 2. oak 为 0，spruce 有 100 现货，birch 有 10 现货 -> 应选现货最高的 spruce
        Map<AEKey, Long> inv = new HashMap<>();
        inv.put(spruce, 100L);
        inv.put(birch, 10L);
        CraftPlan pStock = CraftPlanner2.plan(
                new GenericStack(stick, 8), 8, k -> inv.getOrDefault(k, 0L), idx, null);
        assertTrue(pStock.success());
        assertEquals(2L, pStock.baseNeeds().get(spruce));
    }

    @Test
    void orderResultWithCloseFlagReturnsToTerminalInsteadOfClosingToWorld() {
        Minecraft mc = mock(Minecraft.class);
        LunyiPlannerScreen plannerScreen = mock(LunyiPlannerScreen.class);
        LunyiAmountScreen amountScreen = mock(LunyiAmountScreen.class);

        try (var mcStatic = mockStatic(Minecraft.class)) {
            mcStatic.when(Minecraft::getInstance).thenReturn(mc);

            // 1. 从合成规划页下单成功：调用 returnToTerminal()，不调用 closeBackToGame()
            mc.screen = plannerScreen;
            LunyiPlannerClientHooks.onOrderResult(new LunyiOrderResultPayload(true, true, "已提交合成"));
            verify(plannerScreen).returnToTerminal();
            verify(plannerScreen, never()).closeBackToGame();

            // 2. 从数量输入页（Shift+Enter 一键下单）成功：同样调用 returnToTerminal()
            mc.screen = amountScreen;
            LunyiPlannerClientHooks.onOrderResult(new LunyiOrderResultPayload(true, true, "已提交合成"));
            verify(amountScreen).returnToTerminal();
            verify(amountScreen, never()).closeBackToGame();

            // 3. 下单失败时不切屏，仅弹 Toast
            mc.screen = plannerScreen;
            LunyiPlannerClientHooks.onOrderResult(new LunyiOrderResultPayload(false, false, "材料不足"));
            verify(plannerScreen).showToast("材料不足", true);
            verify(plannerScreen, times(1)).returnToTerminal();
        }
    }
}
