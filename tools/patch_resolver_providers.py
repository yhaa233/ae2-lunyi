import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

# 1) 建索引时把全部产物都映射上（副产物排在前面也不会漏）
old = """            var outs = details.getOutputs();
            if (!outs.isEmpty()) {
                byOutput.putIfAbsent(outs.get(0).what(), details);
            }"""
new = """            for (GenericStack out : details.getOutputs()) {
                byOutput.putIfAbsent(out.what(), details);
            }"""
if old in s:
    s = s.replace(old, new, 1)
    print('index all outputs')

# 2) 规划器的解析器：getCraftingFor 找不到时，直接扫描网络里的样板供应器
old2 = """                        } catch (Throwable ignored) {
                            // 查询失败按没有样板处理
                        }
                    }
                    return candidates;
                },"""
new2 = """                        } catch (Throwable ignored) {
                            // 查询失败按没有样板处理
                        }
                    }
                    if (candidates.isEmpty()) {
                        // 兜底：直接扫描网络里的样板供应器（核心/供应器不一定出现在 getCraftingFor 里）
                        try {
                            for (ICraftingProvider provider : grid.getMachines(ICraftingProvider.class)) {
                                for (IPatternDetails details : provider.getAvailablePatterns()) {
                                    for (GenericStack out : details.getOutputs()) {
                                        if (out.what().equals(what)) {
                                            candidates.add(details);
                                            break;
                                        }
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                            // 扫描失败保持为空
                        }
                    }
                    return candidates;
                },"""
if old2 in s:
    s = s.replace(old2, new2, 1)
    print('resolver provider scan')

io.open(p, 'w', encoding='utf-8').write(s)
