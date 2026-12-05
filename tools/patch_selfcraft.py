import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

start = s.index("        boolean allCraftable = true;")
end_marker = "        for (Map.Entry<AEKey, Long> need : baseNeeds.entrySet()) {\n            storage.extract(need.getKey(), need.getValue(), Actionable.MODULATE, source);\n        }"
end = s.index(end_marker)

new_block = '''        // 缺的材料由轮椅自己补齐：把“被当成原料、但其实有样板”的项重新展开，
        // 全部在本地算完，不交回 AE2（避免原版流程逐个合成）。
        for (int pass = 0; pass < 3; pass++) {
            java.util.List<AEKey> retry = new ArrayList<>();
            for (Map.Entry<AEKey, Long> need : baseNeeds.entrySet()) {
                long have = storage.extract(need.getKey(), need.getValue(), Actionable.SIMULATE, source);
                if (have < need.getValue() && hasCraftablePattern(grid, byOutput, need.getKey())) {
                    retry.add(need.getKey());
                }
            }
            if (retry.isEmpty()) {
                break;
            }
            boolean progressed = false;
            for (AEKey key : retry) {
                Long amount = baseNeeds.remove(key);
                if (amount == null) {
                    continue;
                }
                Set<AEKey> freshPath = new HashSet<>();
                if (expand(grid, level, key, amount, byOutput, craftingService, storage, source,
                        baseNeeds, freshPath, 0)) {
                    progressed = true;
                    ae2lunyi.LOGGER.info("Wheelchair CPU: crafted missing {} x{} internally", key, amount);
                } else {
                    baseNeeds.merge(key, amount, Long::sum);
                }
            }
            if (!progressed) {
                break;
            }
        }

        for (Map.Entry<AEKey, Long> need : baseNeeds.entrySet()) {
            long have = storage.extract(need.getKey(), need.getValue(), Actionable.SIMULATE, source);
            if (have < need.getValue()) {
                String info = need.getKey() + "（需要 " + need.getValue() + "，现有 " + have + "）";
                ae2lunyi.LOGGER.info("Wheelchair CPU: not enough {} (need {}, have {})",
                        need.getKey(), need.getValue(), have);
                MISSING_INFO.set(info);
                return false;
            }
        }
'''

s = s[:start] + new_block + s[end:]

helper = '''
    /** 该物品是否有可用的样板（核心样板或网络样板）。 */
    private static boolean hasCraftablePattern(IGrid grid, Map<AEKey, IPatternDetails> byOutput, AEKey what) {
        if (byOutput.containsKey(what)) {
            return true;
        }
        try {
            var crafting = grid.getCraftingService();
            if (crafting != null) {
                var found = crafting.getCraftingFor(what);
                if (found != null) {
                    for (IPatternDetails ignored : found) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 查询失败按“没有样板”处理
        }
        return false;
    }

'''

marker = "    /** 找一条输入不包含当前链路（避免再次成环）的替代样板。 */"
if 'hasCraftablePattern' not in s:
    if marker in s:
        s = s.replace(marker, helper + marker, 1)
    else:
        print('helper marker missing')

io.open(p, 'w', encoding='utf-8').write(s)
print('self-craft patch applied')
