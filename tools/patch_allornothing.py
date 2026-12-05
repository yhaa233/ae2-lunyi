import io

# ---------- 1) 规划器：库存要么全用，要么完全不用 ----------
p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\planner\CraftPlanner.java'
s = io.open(p, encoding='utf-8').read()

old = """            // 1. 中间材料先用库存；顶层目标不抵扣（下单 N 个就额外做 N 个）
            long remaining = amount;
            if (depth > 0) {
                long have = stock.count(what);
                long fromStock = Math.min(have, amount);
                if (fromStock > 0) {
                    baseNeeds.merge(what, fromStock, Long::sum);
                }
                remaining = amount - fromStock;
            }
            if (remaining <= 0) {
                return true;
            }"""

new = """            // 1. 库存要么足够、整份直接用；不够就完全自己重做，不用零散库存
            long have = stock.count(what);
            if (have >= amount) {
                baseNeeds.merge(what, amount, Long::sum);
                return true;
            }
            long remaining = amount;"""

assert old in s, 'planner anchor missing'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8').write(s)
print('planner: all-or-nothing stock')

# ---------- 2) 删除旧的展开逻辑 ----------
p2 = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
src = io.open(p2, encoding='utf-8').read()


def remove_method(text, signature):
    """按大括号配对删除整个方法（含前面紧邻的 javadoc/注解）。"""
    idx = text.find(signature)
    if idx < 0:
        return text, False
    # 向前吞掉注释/注解
    start = idx
    lines_before = text[:idx].split('\n')
    i = len(lines_before) - 1
    while i >= 0:
        prev = lines_before[i].strip()
        if prev.startswith('//') or prev.startswith('*') or prev.startswith('/*') or prev.startswith('@'):
            start -= (len(lines_before[i]) + 1)
            i -= 1
        else:
            break
    # 找到方法体的结束
    brace = text.index('{', idx)
    depth = 0
    end = brace
    while end < len(text):
        if text[end] == '{':
            depth += 1
        elif text[end] == '}':
            depth -= 1
            if depth == 0:
                end += 1
                break
        end += 1
    return text[:start] + text[end:], True


for sig in (
        'private static boolean expand(IGrid grid, Level level, AEKey what, long amount,',
        'private static boolean hasCraftablePattern(IGrid grid, Map<AEKey, IPatternDetails> byOutput, AEKey what)',
        'private static IPatternDetails findNonCyclicAlternative(',
):
    src, ok = remove_method(src, sig)
    print(('removed ' if ok else 'missing ') + sig[:60])

io.open(p2, 'w', encoding='utf-8').write(src)
print('cleanup done')
