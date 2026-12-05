import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

# 1) 定义 PLAN_FAILED
if 'public static final ThreadLocal<Boolean> PLAN_FAILED' not in s:
    anchor = '    public static final ThreadLocal<String> MISSING_INFO = ThreadLocal.withInitial(() -> null);'
    s = s.replace(anchor,
                  anchor + '\n\n'
                  '    /** 规划失败（明细已发给客户端）。 */\n'
                  '    public static final ThreadLocal<Boolean> PLAN_FAILED = ThreadLocal.withInitial(() -> false);', 1)

# 2) 重命名冲突变量
s = s.replace('        long want = crafts * perCraft;', '        long totalItems = crafts * perCraft;')
s = s.replace('                want,\n                what -> storage.extract', '                totalItems,\n                what -> storage.extract')
s = s.replace('publishPlan(output, want, plan);', 'publishPlan(output, totalItems, plan);')
s = s.replace('output.what(), want, plan.missing().size()', 'output.what(), totalItems, plan.missing().size()')

# 3) 插入 publishPlan
if 'private static void publishPlan' not in s:
    marker = '    private static long insertIntoNetwork(IGrid grid, MEStorage storage,'
    helper = '''    /** 把规划失败明细发给玩家，由客户端打开 AE2 风格的规划界面。 */
    private static void publishPlan(GenericStack output, long want, CraftPlanner.Plan plan) {
        try {
            java.util.List<com.dianzhong.lunyi.network.CraftPlanPayload.Entry> entries = new ArrayList<>();
            for (CraftPlanner.Need need : plan.missing()) {
                entries.add(new com.dianzhong.lunyi.network.CraftPlanPayload.Entry(
                        String.valueOf(need.what().getId()), need.amount(), need.have(), ""));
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
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            for (var player : server.getPlayerList().getPlayers()) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Wheelchair CPU: failed to publish the crafting plan", t);
        }
    }

'''
    s = s.replace(marker, helper + marker, 1)

io.open(p, 'w', encoding='utf-8').write(s)
print('repaired')
