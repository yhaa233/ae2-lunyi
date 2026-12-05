import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

start = s.index("        Map<AEKey, Long> baseNeeds = new HashMap<>();")
end_marker = "        long finalCrafts = crafts;"
end = s.index(end_marker)

new = '''        // ------------------------------------------------------------------
        // 规划阶段：CraftPlanner 纯计算，得出基础材料 / 余量 / 缺口 / 校验错误
        // ------------------------------------------------------------------
        Level plannerLevel = level;
        long want = crafts * perCraft;
        CraftPlanner.Plan plan = CraftPlanner.plan(
                output.what(),
                want,
                what -> storage.extract(what, Long.MAX_VALUE / 4, Actionable.SIMULATE, source),
                what -> {
                    java.util.List<IPatternDetails> candidates = new ArrayList<>();
                    IPatternDetails own = byOutput.get(what);
                    if (own != null) {
                        candidates.add(own);
                    }
                    if (craftingService != null) {
                        try {
                            var found = craftingService.getCraftingFor(what);
                            if (found != null) {
                                for (IPatternDetails candidate : found) {
                                    if (!candidates.contains(candidate)) {
                                        candidates.add(candidate);
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                            // 查询失败按没有样板处理
                        }
                    }
                    return candidates;
                },
                (pattern, item) -> {
                    Check check = isRealRecipe(plannerLevel, pattern);
                    return switch (check) {
                        case OK -> CraftPlanner.Validation.ok();
                        case STALE -> new CraftPlanner.Validation(CraftPlanner.Verdict.STALE,
                                "配方已变化，请重新编码");
                        case FORGED -> new CraftPlanner.Validation(CraftPlanner.Verdict.FORGED,
                                "不是真实配方");
                        case UNKNOWN -> new CraftPlanner.Validation(CraftPlanner.Verdict.UNKNOWN,
                                "无法校验该配方");
                    };
                });

        if (!plan.success()) {
            ae2lunyi.LOGGER.info("Wheelchair CPU: plan failed for {} x{} ({} missing, {} errors)",
                    output.what(), want, plan.missing().size(), plan.errors().size());
            publishPlan(output, want, plan);
            PLAN_FAILED.set(true);
            return false;
        }

        Map<AEKey, Long> baseNeeds = plan.baseNeeds();
        for (Map.Entry<AEKey, Long> need : baseNeeds.entrySet()) {
            storage.extract(need.getKey(), need.getValue(), Actionable.MODULATE, source);
        }

'''

s = s[:start] + new + s[end:]

# 追加发布方法 + 标记
marker = "    private static long insertIntoNetwork(IGrid grid, MEStorage storage,"
helper = '''    /** 把规划失败明细发给下单的玩家，由客户端打开 AE2 风格的规划界面。 */
    private static void publishPlan(GenericStack output, long want, CraftPlanner.Plan plan) {
        try {
            java.util.List<com.dianzhong.lunyi.network.CraftPlanPayload.Entry> entries = new ArrayList<>();
            for (CraftPlanner.Need need : plan.missing()) {
                entries.add(new com.dianzhong.lunyi.network.CraftPlanPayload.Entry(
                        String.valueOf(need.what().getId()), need.amount(), need.have(), \"\"));
            }
            for (CraftPlanner.PlanError error : plan.errors()) {
                entries.add(new com.dianzhong.lunyi.network.CraftPlanPayload.Entry(
                        String.valueOf(error.what().getId()), 1L, 0L, error.reason()));
            }
            if (entries.isEmpty()) {
                return;
            }
            var payload = new com.dianzhong.lunyi.network.CraftPlanPayload(
                    String.valueOf(output.what().getId()), want, entries);
            for (var player : net.neoforged.neoforge.server.ServerLifecycleHooks
                    .getCurrentServer().getPlayerList().getPlayers()) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Wheelchair CPU: failed to publish the crafting plan", t);
        }
    }

'''
if 'publishPlan' not in s:
    s = s.replace(marker, helper + marker, 1)

if 'PLAN_FAILED' not in s:
    s = s.replace("    public static final ThreadLocal<String> MISSING_INFO = ThreadLocal.withInitial(() -> null);",
                  "    public static final ThreadLocal<String> MISSING_INFO = ThreadLocal.withInitial(() -> null);\\n\\n"
                  "    /** 规划失败（明细已发给客户端）。 */\\n"
                  "    public static final ThreadLocal<Boolean> PLAN_FAILED = ThreadLocal.withInitial(() -> false);")

s = s.replace("        MISSING_INFO.set(null);", "        MISSING_INFO.set(null);\n        PLAN_FAILED.set(false);", 1)

# import
if 'import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;' not in s:
    s = s.replace("import com.dianzhong.lunyi.ae2lunyi;",
                  "import com.dianzhong.lunyi.ae2lunyi;\\nimport com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;", 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('perform rewritten with planner')
