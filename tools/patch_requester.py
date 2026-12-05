import io

# 1) WheelchairCpu：记录下单者，只发给他 + 失败时打印缺料摘要
p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

anchor = '    /** 规划失败（明细已发给客户端）。 */'
if 'REQUESTER' not in s:
    s = s.replace(anchor,
                  '    /** 当前下单的玩家（只把规划界面发给他）。 */\n'
                  '    public static final ThreadLocal<net.minecraft.world.entity.player.Player> REQUESTER =\n'
                  '            new ThreadLocal<>();\n\n' + anchor, 1)

# 失败时打印摘要
s = s.replace(
    'ae2lunyi.LOGGER.info("Wheelchair CPU: plan failed for {} x{} ({} missing, {} errors)",\n'
    '                    output.what(), totalItems, plan.missing().size(), plan.errors().size());',
    'ae2lunyi.LOGGER.info("Wheelchair CPU: plan failed for {} x{} ({} missing, {} errors)",\n'
    '                    output.what(), totalItems, plan.missing().size(), plan.errors().size());\n'
    '            for (CraftPlanner.Need need : plan.missing()) {\n'
    '                ae2lunyi.LOGGER.info("  missing {} need {} have {}",\n'
    '                        need.what(), need.amount(), need.have());\n'
    '            }\n'
    '            for (CraftPlanner.PlanError error : plan.errors()) {\n'
    '                ae2lunyi.LOGGER.info("  error {}: {}", error.what(), error.reason());\n'
    '            }')

# publishPlan 只发给下单者
s = s.replace(
    '            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();\n'
    '            if (server == null) {\n'
    '                return;\n'
    '            }\n'
    '            for (var player : server.getPlayerList().getPlayers()) {\n'
    '                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);\n'
    '            }',
    '            var player = REQUESTER.get();\n'
    '            if (player != null) {\n'
    '                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);\n'
    '            } else {\n'
    '                ae2lunyi.LOGGER.warn("Wheelchair CPU: no requester to show the plan to");\n'
    '            }')

io.open(p, 'w', encoding='utf-8').write(s)
print('cpu: requester + diagnostics')

# 2) mixin：调用 perform 前设置下单者
p2 = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\mixin\CraftingSubmitMixin.java'
s2 = io.open(p2, encoding='utf-8').read()
old = '            if (WheelchairCpu.perform(this.grid, plan.finalOutput())) {'
new = ('            WheelchairCpu.REQUESTER.set(src.player().orElse(null));\n'
       '            if (WheelchairCpu.perform(this.grid, plan.finalOutput())) {')
if 'REQUESTER.set' not in s2:
    assert old in s2, 'perform call anchor missing'
    s2 = s2.replace(old, new, 1)
    io.open(p2, 'w', encoding='utf-8').write(s2)
    print('mixin: requester set')
