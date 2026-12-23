package com.dianzhong.lunyi.compat.ae2.planner;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.client.planner.QuantityExprParser;

import java.util.*;

/**
 * 从 {@link CraftGraph.BuildResult} 与无上限 {@link HugeCraftPlan} 构造客户端交互式合成树快照
 * ({@link CraftTreeSnapshot})，全程保持 {@link HugeCount} 无损精度，并在展示层自动切换科学计数法。
 */
final class CraftTreeBuilder {
    private CraftTreeBuilder() {}

    static CraftTreeSnapshot buildHuge(
            long planId,
            GenericStack target,
            HugeCount requestedAmount,
            HugeCount netCraftAmount,
            HugeCount maxCraftableEstimate,
            long computeTimeMicros,
            boolean externalFallbackSuggested,
            String hostLabel,
            CraftGraph.BuildResult graph,
            HugeCraftPlan plan,
            CraftPlanner2.StockView stockView,
            List<CraftTreeSnapshot.CpuOption> cpuOptions
    ) {
        List<CraftGraph.Node> gNodes = graph.nodes();
        Map<AEKey, CraftGraph.Node> nodeByKey = new LinkedHashMap<>(gNodes.size() * 2);
        for (CraftGraph.Node n : gNodes) {
            nodeByKey.put(n.item(), n);
        }

        Map<AEKey, HugeCraftPlan.Missing> missingByKey = new HashMap<>();
        for (HugeCraftPlan.Missing m : plan.missing()) {
            missingByKey.putIfAbsent(m.item(), m);
        }
        Map<AEKey, String> errorByKey = new HashMap<>();
        for (CraftPlan.PlanError e : plan.errors()) {
            errorByKey.putIfAbsent(e.item(), e.reason());
        }
        Set<AEKey> infiniteNeeds = plan.infiniteNeeds();
        Map<AEKey, HugeCount> craftCounts = plan.craftCounts();
        Map<AEKey, HugeCount> baseNeeds = plan.baseNeeds();
        Map<AEKey, HugeCount> deliveries = plan.deliveries();

        Set<AEKey> catalystKeys = new HashSet<>();
        for (CraftGraph.Node n : gNodes) {
            catalystKeys.addAll(n.retained().keySet());
            if (n.seedRecipe() != null) {
                catalystKeys.addAll(n.seedRecipe().retained().keySet());
            }
        }

        Map<AEKey, Integer> idByKey = new LinkedHashMap<>();
        Map<AEKey, Integer> depthByKey = new HashMap<>();
        List<AEKey> bfsOrder = new ArrayList<>();
        Deque<AEKey> queue = new ArrayDeque<>();
        AEKey rootKey = target.what();
        idByKey.put(rootKey, 0);
        depthByKey.put(rootKey, 0);
        bfsOrder.add(rootKey);
        queue.add(rootKey);

        while (!queue.isEmpty()) {
            AEKey cur = queue.poll();
            int curDepth = depthByKey.getOrDefault(cur, 0);
            CraftGraph.Node gn = nodeByKey.get(cur);
            if (gn == null) continue;
            for (CraftGraph.InputEdge e : gn.inputs()) {
                if (!idByKey.containsKey(e.item())) {
                    idByKey.put(e.item(), bfsOrder.size());
                    depthByKey.put(e.item(), curDepth + 1);
                    bfsOrder.add(e.item());
                    queue.add(e.item());
                }
            }
            if (gn.seedRecipe() != null) {
                for (CraftGraph.InputEdge e : gn.seedRecipe().inputs()) {
                    if (!idByKey.containsKey(e.item())) {
                        idByKey.put(e.item(), bfsOrder.size());
                        depthByKey.put(e.item(), curDepth + 1);
                        bfsOrder.add(e.item());
                        queue.add(e.item());
                    }
                }
            }
            for (AEKey cat : gn.retained().keySet()) {
                if (!idByKey.containsKey(cat)) {
                    idByKey.put(cat, bfsOrder.size());
                    depthByKey.put(cat, curDepth + 1);
                    bfsOrder.add(cat);
                    queue.add(cat);
                }
            }
        }

        Map<AEKey, HugeCount> totalNeedByKey = new LinkedHashMap<>();
        totalNeedByKey.put(rootKey, netCraftAmount);
        List<CraftTreeSnapshot.TreeEdge> allEdges = new ArrayList<>();

        for (AEKey cur : bfsOrder) {
            CraftGraph.Node gn = nodeByKey.get(cur);
            if (gn == null) continue;
            int parentId = idByKey.get(cur);
            HugeCount crafts = craftCounts.getOrDefault(cur, HugeCount.ZERO);

            for (CraftGraph.InputEdge e : gn.inputs()) {
                Integer childId = idByKey.get(e.item());
                if (childId == null) continue;
                HugeCount flow = crafts.signum() > 0
                        ? crafts.multiply(e.amountPerCraft())
                        : HugeCount.of(e.amountPerCraft());
                allEdges.add(new CraftTreeSnapshot.TreeEdge(parentId, childId, flow, false, false));
                totalNeedByKey.merge(e.item(), flow, HugeCount::add);
            }
            for (CraftGraph.InputEdge back : gn.cycleBackEdges()) {
                Integer backId = idByKey.get(back.item());
                if (backId != null) {
                    HugeCount flow = crafts.signum() > 0
                            ? crafts.multiply(back.amountPerCraft())
                            : HugeCount.of(back.amountPerCraft());
                    allEdges.add(new CraftTreeSnapshot.TreeEdge(parentId, backId, flow, true, false));
                }
            }
            for (Map.Entry<AEKey, Long> ret : gn.retained().entrySet()) {
                Integer catId = idByKey.get(ret.getKey());
                if (catId != null) {
                    HugeCount qty = HugeCount.of(ret.getValue());
                    allEdges.add(new CraftTreeSnapshot.TreeEdge(parentId, catId, qty, false, true));
                    totalNeedByKey.merge(ret.getKey(), qty, HugeCount::max);
                }
            }
        }

        Set<Integer> keepIds = new LinkedHashSet<>();
        int collapsedLeaves = 0;
        if (bfsOrder.size() <= CraftTreeSnapshot.MAX_SYNC_NODES) {
            for (int i = 0; i < bfsOrder.size(); i++) keepIds.add(i);
        } else {
            for (int i = 0; i < bfsOrder.size(); i++) {
                AEKey k = bfsOrder.get(i);
                int depth = depthByKey.getOrDefault(k, 0);
                boolean critical = depth <= 5
                        || missingByKey.containsKey(k)
                        || errorByKey.containsKey(k)
                        || graph.cycleByMember().containsKey(k)
                        || (nodeByKey.get(k) != null && nodeByKey.get(k).isSelfRecursive());
                if (critical && keepIds.size() < CraftTreeSnapshot.MAX_SYNC_NODES) {
                    keepIds.add(i);
                } else if (keepIds.size() < CraftTreeSnapshot.MAX_SYNC_NODES - 64 && depth <= 7) {
                    keepIds.add(i);
                } else {
                    collapsedLeaves++;
                }
            }
        }

        List<CraftTreeSnapshot.TreeNode> outNodes = new ArrayList<>(keepIds.size());
        CraftPlanner2.HugeStockView hugeStock = stockView instanceof CraftPlanner2.HugeStockView h ? h : null;
        CraftPlanner2.BigStockView bigStock = stockView instanceof CraftPlanner2.BigStockView b ? b : null;

        for (int nodeId : keepIds) {
            AEKey key = bfsOrder.get(nodeId);
            CraftGraph.Node gn = nodeByKey.get(key);
            HugeCount crafts = craftCounts.getOrDefault(key, HugeCount.ZERO);
            long yieldPerCraft = gn != null ? Math.max(1L, gn.perCraftYield()) : 1L;
            HugeCount toCraft = crafts.multiply(yieldPerCraft);
            boolean pureSelfRecursive = gn != null && gn.isSelfRecursive() && !graph.cycleByMember().containsKey(key);
            if (pureSelfRecursive) {
                long netPer = Math.max(1L, gn.perCraftYield() - gn.selfInputPerCraft());
                toCraft = crafts.multiply(netPer);
            }
            HugeCount need = totalNeedByKey.getOrDefault(key, toCraft.max(HugeCount.ONE));
            HugeCount fromStock = baseNeeds.getOrDefault(key, HugeCount.ZERO);
            HugeCount missingAmt = HugeCount.ZERO;
            String rawErr = errorByKey.get(key);
            if (rawErr == null && gn != null && gn.rejectReason() != null && missingByKey.containsKey(key)) {
                rawErr = gn.rejectReason();
            }

            boolean isInfinite = infiniteNeeds.contains(key);
            if (!isInfinite && !key.equals(rootKey)) {
                if (hugeStock != null && hugeStock.countHuge(key) == null) {
                    isInfinite = true;
                } else if (hugeStock == null && bigStock != null && bigStock.countBig(key) == null) {
                    isInfinite = true;
                }
            }
            boolean isCycle = (gn != null && gn.isSelfRecursive()) || graph.cycleByMember().containsKey(key);
            boolean isCatalyst = catalystKeys.contains(key) && crafts.signum() == 0 && !key.equals(rootKey);

            HugeCraftPlan.Missing missEntry = missingByKey.get(key);
            if (missEntry != null) {
                HugeCount mNeed = missEntry.need() == null ? HugeCount.ZERO : missEntry.need();
                HugeCount mHave = missEntry.have() == null ? HugeCount.ZERO : missEntry.have().max(HugeCount.ZERO);
                missingAmt = mNeed.compareTo(mHave) > 0 ? mNeed.subtract(mHave) : HugeCount.ONE;
                fromStock = mHave;
                need = need.max(mNeed);
            }

            HugeCount surplus = HugeCount.ZERO;
            if (deliveries.containsKey(key)) {
                HugeCount deliv = deliveries.get(key);
                if (deliv != null) {
                    surplus = key.equals(rootKey)
                            ? (deliv.compareTo(netCraftAmount) > 0 ? deliv.subtract(netCraftAmount) : HugeCount.ZERO)
                            : deliv;
                }
            } else if (toCraft.compareTo(need) > 0 && !isCycle) {
                surplus = toCraft.subtract(need);
            }

            CraftTreeSnapshot.NodeStatus status;
            String validationCode = "OK";
            String diagnosticNote = "";
            if (rawErr != null && !rawErr.isBlank()) {
                status = CraftTreeSnapshot.NodeStatus.ERROR;
                validationCode = PlannerDiagnostics.classifyReason(rawErr);
                diagnosticNote = PlannerDiagnostics.humanizeReason(rawErr);
            } else if (missingAmt.signum() > 0) {
                status = CraftTreeSnapshot.NodeStatus.MISSING;
                diagnosticNote = "还需要 " + QuantityExprParser.formatFull(missingAmt)
                        + "（当前可用 " + QuantityExprParser.formatFull(fromStock) + "）";
            } else if (isInfinite) {
                status = CraftTreeSnapshot.NodeStatus.INFINITE;
                fromStock = need;
                diagnosticNote = "由 ME 网络无限元件直接提供，无需额外消耗。";
            } else if (isCycle) {
                status = CraftTreeSnapshot.NodeStatus.CYCLE;
                if (pureSelfRecursive) {
                    long netGain = gn.perCraftYield() - gn.selfInputPerCraft();
                    diagnosticNote = "每次投入 " + gn.selfInputPerCraft() + " 份可产出 " + gn.perCraftYield()
                            + " 份（净增 +" + netGain + "），规划器会自动借用启动种子并在完成后归还。";
                } else {
                    diagnosticNote = "多步循环增殖节点，已按最优宏观轮次自动快速求解。";
                }
            } else if (isCatalyst) {
                status = CraftTreeSnapshot.NodeStatus.CATALYST;
                diagnosticNote = "复用型工具/催化剂，整笔订单只需借用 1 份，合成完成后原样保留。";
            } else if (crafts.signum() > 0 || key.equals(rootKey)) {
                status = CraftTreeSnapshot.NodeStatus.CRAFT;
            } else {
                status = CraftTreeSnapshot.NodeStatus.STOCK;
            }

            String providerLabel = isInfinite ? "无限供应元件"
                    : (gn != null && gn.pattern() != null
                        ? (gn.fromCore() ? hostLabel : "外部样板供应器")
                        : "ME 网络库存");
            String patternSummary;
            if (status == CraftTreeSnapshot.NodeStatus.ERROR) {
                patternSummary = PlannerDiagnostics.validationBadge(validationCode);
            } else if (isInfinite) {
                patternSummary = "无限元件直供";
            } else if (pureSelfRecursive) {
                patternSummary = "自增殖：" + gn.selfInputPerCraft() + " → " + gn.perCraftYield();
            } else if (graph.cycleByMember().containsKey(key)) {
                patternSummary = "多步增殖循环";
            } else if (isCatalyst) {
                patternSummary = "催化剂（不消耗）";
            } else if (gn != null && gn.pattern() != null) {
                patternSummary = PlannerDiagnostics.friendlyPatternType(gn.pattern().getClass().getSimpleName());
            } else {
                patternSummary = missingAmt.signum() > 0 ? "缺少基础材料" : "直接提取库存";
            }

            outNodes.add(new CraftTreeSnapshot.TreeNode(
                    nodeId, key, status, need, fromStock, toCraft, crafts, missingAmt, surplus,
                    yieldPerCraft, providerLabel, patternSummary, validationCode, diagnosticNote
            ));
        }

        List<CraftTreeSnapshot.TreeEdge> outEdges = new ArrayList<>();
        for (CraftTreeSnapshot.TreeEdge e : allEdges) {
            if (keepIds.contains(e.parentNodeId()) && keepIds.contains(e.childNodeId())) {
                outEdges.add(e);
            }
        }

        List<CraftTreeSnapshot.CycleSummary> cycles = new ArrayList<>();
        for (CraftGraph.Node gn : gNodes) {
            if (!gn.isSelfRecursive() || graph.cycleByMember().containsKey(gn.item())) continue;
            Integer nid = idByKey.get(gn.item());
            if (nid == null) continue;
            HugeCount rounds = craftCounts.getOrDefault(gn.item(), HugeCount.ZERO);
            long net = gn.perCraftYield() - gn.selfInputPerCraft();
            String name = gn.item().getDisplayName().getString();
            String formula = gn.selfInputPerCraft() + " × " + name + " + 辅料 → "
                    + gn.perCraftYield() + " × " + name + "（单次净增 +" + net + "）";
            String seedNote = gn.seedRecipe() != null
                    ? "库存不足时自动通过非循环种子配方起跳，全程无需手动垫料。"
                    : "自动从库存借用 " + gn.selfInputPerCraft() + " 份作为启动种子，完工后全额归还。";
            cycles.add(new CraftTreeSnapshot.CycleSummary(
                    List.of(nid), formula, HugeCount.of(gn.selfInputPerCraft()), rounds, seedNote));
        }
        for (CraftGraph.CycleGroup cg : graph.cycles()) {
            List<Integer> memberIds = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            HugeCount rounds = HugeCount.ZERO;
            HugeCount borrowedSeed = HugeCount.ZERO;
            for (int i = 0; i < cg.members().size(); i++) {
                AEKey m = cg.members().get(i);
                Integer id = idByKey.get(m);
                if (id != null) memberIds.add(id);
                if (i > 0) sb.append(" ⇄ ");
                sb.append(m.getDisplayName().getString());
                rounds = rounds.max(craftCounts.getOrDefault(m, HugeCount.ZERO));
                HugeCount bn = baseNeeds.get(m);
                if (bn != null && bn.signum() > 0) {
                    borrowedSeed = borrowedSeed.add(bn);
                }
            }
            if (borrowedSeed.signum() <= 0) {
                borrowedSeed = HugeCount.of(cg.minSeedEstimate());
            }
            cycles.add(new CraftTreeSnapshot.CycleSummary(
                    List.copyOf(memberIds),
                    "多步增殖闭环：" + sb,
                    borrowedSeed,
                    rounds,
                    "规划器已自动计算最小启动种子并一次性快速结算，不会卡顿。"
            ));
        }

        List<CraftTreeSnapshot.ByproductEntry> byproducts = new ArrayList<>();
        Set<AEKey> sideOutputKeys = new HashSet<>();
        for (CraftGraph.Node gn : gNodes) {
            sideOutputKeys.addAll(gn.sideOutputs().keySet());
        }
        for (Map.Entry<AEKey, HugeCount> e : deliveries.entrySet()) {
            AEKey k = e.getKey();
            HugeCount amt = e.getValue();
            if (amt == null || amt.signum() <= 0) continue;
            if (k.equals(rootKey)) {
                if (amt.compareTo(netCraftAmount) > 0) {
                    byproducts.add(new CraftTreeSnapshot.ByproductEntry(k, amt.subtract(netCraftAmount), true));
                }
            } else {
                byproducts.add(new CraftTreeSnapshot.ByproductEntry(k, amt, !sideOutputKeys.contains(k)));
            }
        }

        HugeCount estBytes = HugeCount.of(Math.max(16L, outNodes.size() * 64L));
        for (HugeCount v : baseNeeds.values()) {
            if (v != null && v.signum() > 0) estBytes = estBytes.add(v);
        }
        for (HugeCount v : craftCounts.values()) {
            if (v != null && v.signum() > 0) estBytes = estBytes.add(v);
        }

        return new CraftTreeSnapshot(
                planId,
                rootKey,
                requestedAmount,
                netCraftAmount,
                maxCraftableEstimate == null || maxCraftableEstimate.signum() < 0 ? HugeCount.ZERO : maxCraftableEstimate,
                estBytes,
                computeTimeMicros,
                plan.success() && netCraftAmount.signum() > 0,
                plan.hasCycleOrRecursion(),
                externalFallbackSuggested,
                collapsedLeaves,
                hostLabel,
                List.copyOf(outNodes),
                List.copyOf(outEdges),
                List.copyOf(cycles),
                List.copyOf(byproducts),
                List.copyOf(cpuOptions)
        );
    }
}
