import io

# 1) 注册 CraftPlanPayload（服务端 → 客户端）
p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\network\ModNetwork.java'
s = io.open(p, encoding='utf-8').read()
if 'CraftPlanPayload' not in s:
    anchor = '        event.registrar("1")\n                .playToServer(com.dianzhong.lunyi.network.ToggleFlightPayload.TYPE,'
    add = '''        event.registrar("1")
                .playToClient(com.dianzhong.lunyi.network.CraftPlanPayload.TYPE,
                        com.dianzhong.lunyi.network.CraftPlanPayload.STREAM_CODEC,
                        (payload, context) -> context.enqueueWork(() -> {
                            if (net.neoforged.fml.loading.FMLEnvironment.dist
                                    == net.neoforged.api.distmarker.Dist.CLIENT) {
                                net.minecraft.client.Minecraft.getInstance().setScreen(
                                        new com.dianzhong.lunyi.client.CraftPlanScreen(payload));
                            }
                        }))
'''
    if anchor in s:
        s = s.replace(anchor, add + anchor, 1)
        io.open(p, 'w', encoding='utf-8').write(s)
        print('payload registered')
    else:
        print('network anchor missing')

# 2) mixin：规划失败时静默取消（明细已在客户端界面显示）
p2 = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\mixin\CraftingSubmitMixin.java'
s2 = io.open(p2, encoding='utf-8').read()
if 'PLAN_FAILED' not in s2:
    anchor2 = '            // 材料不足：直接告诉玩家缺什么，并取消任务（不再转交 AE2 走原版流程）'
    add2 = '''            // 规划失败：明细已由服务端发包、客户端弹出规划界面，这里静默取消
            if (Boolean.TRUE.equals(WheelchairCpu.PLAN_FAILED.get())) {
                cir.setReturnValue(CraftingSubmitResult.CPU_TOO_SMALL);
                return;
            }

'''
    if anchor2 in s2:
        s2 = s2.replace(anchor2, add2 + anchor2, 1)
        io.open(p2, 'w', encoding='utf-8').write(s2)
        print('mixin patched')
    else:
        print('mixin anchor missing')
