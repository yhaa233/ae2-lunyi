import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

helper = '''    /** 该物品是否有可用的样板（核心样板或网络样板）。 */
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

if 'private static boolean hasCraftablePattern' not in s:
    marker = '    /** 找一条输入不包含当前链路（避免再次成环）的替代样板。 */'
    if marker in s:
        s = s.replace(marker, helper + marker, 1)
        io.open(p, 'w', encoding='utf-8').write(s)
        print('helper inserted')
    else:
        print('marker missing')
else:
    print('helper already present')
