import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

# 修复被写成字面 \n 的地方
s = s.replace(
    'import com.dianzhong.lunyi.ae2lunyi;\\nimport com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;',
    'import com.dianzhong.lunyi.ae2lunyi;\nimport com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner;')

s = s.replace(
    "    public static final ThreadLocal<String> MISSING_INFO = ThreadLocal.withInitial(() -> null);\\n\\n"
    "    /** 规划失败（明细已发给客户端）。 */\\n"
    "    public static final ThreadLocal<Boolean> PLAN_FAILED = ThreadLocal.withInitial(() -> false);",
    "    public static final ThreadLocal<String> MISSING_INFO = ThreadLocal.withInitial(() -> null);\n\n"
    "    /** 规划失败（明细已发给客户端）。 */\n"
    "    public static final ThreadLocal<Boolean> PLAN_FAILED = ThreadLocal.withInitial(() -> false);")

# publishPlan 里 null/String 的写法修正
s = s.replace('need.have(), \\"\\"));', 'need.have(), ""));')

io.open(p, 'w', encoding='utf-8').write(s)
print('repaired literals')
print('literal-backslash remaining:', '\\\\n' in s)
