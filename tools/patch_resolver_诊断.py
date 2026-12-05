import io

p = r'E:\lunyi\src\main\java\com\dianzhong\lunyi\compat\ae2\WheelchairCpu.java'
s = io.open(p, encoding='utf-8').read()

old = """                    if (candidates.isEmpty()) {
                        // 兜底：直接扫描网络里的样板供应器（核心/供应器不一定出现在 getCraftingFor 里）"""
new = """                    if (candidates.isEmpty()) {
                        ae2lunyi.LOGGER.info(
                                "resolver: {} not in byOutput/service, scanning providers then", what);
                        // 兜底：直接扫描网络里的样板供应器（核心/供应器不一定出现在 getCraftingFor 里）"""
if old in s:
    s = s.replace(old, new, 1)
    print('resolver diagnostics added')

old2 = """                        } catch (Throwable ignored) {
                            // 扫描失败保持为空
                        }
                    }
                    return candidates;"""
new2 = """                        } catch (Throwable ignored) {
                            // 扫描失败保持为空
                        }
                        if (candidates.isEmpty()) {
                            ae2lunyi.LOGGER.info(\"resolver: still nothing for {}\", what);
                        }
                    }
                    return candidates;"""
if old2 in s:
    s = s.replace(old2, new2, 1)
    print('resolver result diagnostics added')

io.open(p, 'w', encoding='utf-8').write(s)
