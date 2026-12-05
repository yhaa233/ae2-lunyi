import io

# 1) 规划器：顶层目标不抵扣库存（每次下单额外生产 N 个）
p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\planner\CraftPlanner.java'
s = io.open(p, encoding='utf-8').read()

old = """            // 1. 先用库存：够多少扣多少，剩下的才展开
            long have = stock.count(what);
            long fromStock = Math.min(have, amount);
            long remaining = amount - fromStock;
            if (fromStock > 0) {
                baseNeeds.merge(what, fromStock, Long::sum);
            }
            if (remaining <= 0) {
                return true;
            }"""

new = """            // 1. 中间材料先用库存；顶层目标不抵扣（下单 N 个就额外做 N 个）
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

assert old in s, 'planner anchor missing'
s = s.replace(old, new, 1)
io.open(p, 'w', encoding='utf-8').write(s)
print('planner: target no longer uses stock')

# 2) perform：记录插入结果与插入后的库存，便于确认物品是否真的进网
p2 = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s2 = io.open(p2, encoding='utf-8').read()

old2 = """                long inserted = insertIntoNetwork(grid, storage, out.what(), want, source);
                if (inserted < want) {
                    ae2lunyi.LOGGER.warn("Wheelchair CPU: could only insert {} of {}", inserted, want);
                }"""
new2 = """                long inserted = insertIntoNetwork(grid, storage, out.what(), want, source);
                long now = storage.extract(out.what(), Long.MAX_VALUE / 4, Actionable.SIMULATE, source);
                ae2lunyi.LOGGER.info("Wheelchair CPU: inserted {} of {} {}, storage now {}",
                        inserted, want, out.what(), now);
                if (inserted < want) {
                    ae2lunyi.LOGGER.warn("Wheelchair CPU: could only insert {} of {}", inserted, want);
                }"""

if old2 in s2:
    s2 = s2.replace(old2, new2, 1)
    io.open(p2, 'w', encoding='utf-8').write(s2)
    print('insert logging added')
else:
    print('insert anchor missing')
