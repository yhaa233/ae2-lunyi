package com.dianzhong.lunyi.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.me.service.CraftingService;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlanner2;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import com.dianzhong.lunyi.compat.ae2.planner.HugeCraftPlan;
import com.dianzhong.lunyi.compat.ae2.planner.MmcrPatterns;
import com.dianzhong.lunyi.compat.ae2.planner.PatternIndex;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Function;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 轮椅合成核心与星渊仪对 AE2TS 精确大数订单（{@code ExactCraftingPlan} / {@code ExactCpuJob}）的
 * 真正无上限适配器：
 * <ul>
 *   <li>全程使用 Lunyi 自研无上限符号精确数 {@link HugeCount} 与 {@link CraftPlanner2#planHuge}，
 *       彻底移除 {@code ExactCount#toBigInteger(20000)} 的 20,000 位限制；</li>
 *   <li>在 {@code TimePlanning#submitExact} 阶段直接由 Lunyi 规划器完成规划，识别虚质相O（含物品/流体/化学品）
 *       的真正无限供应与银河之心的无上限符号存量；</li>
 *   <li>在 {@code ExactCpuJob#submit} / {@code push} / {@code stageReturns} 阶段全链路使用符号运算与
 *       {@link PendingDeliveries#insertHugeDirectly}，{@code 1e100000}、{@code 1e100000000} 乃至
 *       {@code 10^((6.02e23)^(6.02e23))} 均可单 tick 满速合成并瞬时回盘。</li>
 * </ul>
 */
public final class Ae2tsExactOrders {
    private static final HugeCount MAX_NETWORK_PROBE = HugeCount.of(
            BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(1024)));

    private Ae2tsExactOrders() {}

    /**
     * 在 AE2TS {@code TimePlanning#submitExact} 中优先使用 Lunyi 自己的无上限规划器（{@link CraftPlanner2#planHuge}）
     * 进行规划：支持任意位数、支持虚质相O 全种类无限供应（物品/流体/化学品）、支持银河之心超大数存量与自递归/多步循环。
     * 若订单需要外部非轮椅/星渊仪机器，返回 {@code null} 平滑回退给 AE2TS 原规划器。
     */
    public static @Nullable Future<Object> tryPlanWithLunyi(
            @Nullable IGrid grid,
            @Nullable IActionSource source,
            @Nullable Level level,
            @Nullable AEKey output,
            @Nullable Object rawExactAmount,
            @Nullable Map<?, ?> branches
    ) {
        if (grid == null || level == null || output == null || rawExactAmount == null) {
            return null;
        }
        if (branches != null && !branches.isEmpty()) {
            return null;
        }
        if (!hasActiveLunyiHost(grid) || !(grid.getCraftingService() instanceof CraftingService service)) {
            return null;
        }
        PatternIndex index = PatternIndex.fromGridLocalReachable(grid, service, output);
        if (index == null || !index.containsOutput(output)) {
            return null;
        }
        try {
            HugeCount amountHuge = decodeExactCount(rawExactAmount);
            if (amountHuge == null || amountHuge.signum() <= 0) {
                return null;
            }
            IActionSource effectiveSource = source != null ? source : IActionSource.empty();
            MeInfiniteCellBridge.Session cells = MeInfiniteCellBridge.openSession(
                    grid, grid.getStorageService().getInventory(), effectiveSource);
            CraftPlanner2.HugeStockView stockView = cells::queryHugeStock;
            GenericStack display = new GenericStack(output, Math.max(1L, amountHuge.clampToLong()));

            HugeCraftPlan plan = CraftPlanner2.planHuge(
                    display, amountHuge, stockView, index, level, CraftPlanner2.DEFAULT_NODE_LIMIT);

            if (!plan.success()) {
                if (hasExternalAlternative(service, index, output, plan)) {
                    return null;
                }
                if (!plan.errors().isEmpty() || plan.missing().isEmpty()) {
                    return null;
                }
            }

            Object exactPlan = toAe2tsExactPlan(rawExactAmount.getClass(), plan, rawExactAmount);
            if (exactPlan == null) {
                return null;
            }
            return CompletableFuture.completedFuture(exactPlan);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Lunyi huge planner fallback to AE2TS for {}", output, t);
            return null;
        }
    }

    public static ICraftingSubmitResult submit(ICraftingCPU cpu, IGrid grid, Object exactPlan, IActionSource source,
            @Nullable ICraftingRequester requester, Function<ICraftingCPU, ICraftingSubmitResult> submitToAe2ts) {
        if (cpu.isBusy()) return CraftingSubmitResult.CPU_BUSY;
        boolean astral = cpu instanceof AstralCpu;
        if (cpu != (astral ? AstralCpu.pool(grid).available() : WheelchairCpu.pool(grid).available())
                || !grid.getCraftingService().getCpus().contains(cpu)) {
            return CraftingSubmitResult.CPU_OFFLINE;
        }

        SplitCraftingJobs jobs = null;
        Level level = null;
        if (astral) {
            var host = HolographicCoreAeNode.activeJobHost(grid);
            if (host != null) {
                jobs = host.splitJobs();
                level = host.level();
            }
        } else {
            for (var core : grid.getActiveMachines(WheelchairCpuBlockEntity.class)) {
                if (core.getCluster() == null || core.getCluster().isDestroyed()) continue;
                jobs = core.splitJobs();
                level = core.getLevel();
                break;
            }
            if (jobs == null) {
                for (var chair : grid.getActiveMachines(WheelchairProvider.class)) {
                    level = chair.level();
                    break;
                }
            }
        }
        if (level == null) return CraftingSubmitResult.CPU_OFFLINE;

        try {
            var type = exactPlan.getClass();
            var output = (AEKey) type.getMethod("output").invoke(exactPlan);
            var tasks = (Map<?, ?>) type.getMethod("tasks").invoke(exactPlan);
            if ((boolean) type.getMethod("simulation").invoke(exactPlan) || locked(level, output)) {
                return CraftingSubmitResult.INCOMPLETE_PLAN;
            }
            for (var key : tasks.keySet()) {
                for (var stack : ((IPatternDetails) key).getOutputs()) {
                    if (locked(level, stack.what())) return CraftingSubmitResult.INCOMPLETE_PLAN;
                }
            }
            if (requester == null && ((Map<?, ?>) type.getMethod("emitted").invoke(exactPlan)).isEmpty()) {
                var order = Order.read(exactPlan, output, tasks);
                var local = order.tryLocal(grid, level, source, astral);
                if (local != null) return local;
            }
        } catch (ReflectiveOperationException e) {
            ae2lunyi.LOGGER.warn("Wheelchair CPU: cannot decode exact order, using AE2TS dispatch", e);
        }
        // Keep the original ExactCount, schedule, source and requester intact for mixed orders.
        return jobs == null ? CraftingSubmitResult.CPU_OFFLINE : jobs.submitExact(submitToAe2ts);
    }

    private static boolean locked(Level level, AEKey key) {
        return key instanceof AEItemKey item && AstralResearchData.isItemResearchLocked(level, item.getId());
    }

    // Decodes AE2TS ExactCount losslessly into Lunyi HugeCount via compact symbolic encoding (no 20,000-digit cap).
    record Order(AEKey output, HugeCount amount, Map<IPatternDetails, HugeCount> tasks,
                 Map<AEKey, HugeCount> used, Set<?> infinite) {
        static Order read(Object plan, AEKey output, Map<?, ?> tasks) throws ReflectiveOperationException {
            var type = plan.getClass();
            var used = counts(type.getMethod("used").invoke(plan), AEKey.class);
            var infinite = (Set<?>) type.getMethod("infiniteKeys").invoke(plan);
            if (!infinite.isEmpty()) {
                var extra = counts(type.getMethod("infiniteCompletion").invoke(plan), AEKey.class);
                extra.forEach((key, value) -> {
                    if (infinite.contains(key)) used.merge(key, value, HugeCount::add);
                });
            }
            return new Order(output, decode(type.getMethod("amount").invoke(plan)),
                    counts(tasks, IPatternDetails.class), used, infinite);
        }

        private static HugeCount decode(Object count) throws ReflectiveOperationException {
            try {
                String encoded = (String) count.getClass().getMethod("encode").invoke(count);
                return HugeCount.decode(encoded);
            } catch (NoSuchMethodException fallback) {
                BigInteger value = (BigInteger) count.getClass().getMethod("toBigInteger", int.class)
                        .invoke(count, InfiniteCellData.MAX_INLINE_BIGINT_DIGITS);
                return HugeCount.of(value);
            }
        }

        private static <K> Map<K, HugeCount> counts(Object raw, Class<K> keyType) throws ReflectiveOperationException {
            var result = new LinkedHashMap<K, HugeCount>();
            for (var entry : ((Map<?, ?>) raw).entrySet()) {
                result.put(keyType.cast(entry.getKey()), decode(entry.getValue()));
            }
            return result;
        }

        @Nullable ICraftingSubmitResult tryLocal(IGrid grid, Level level, IActionSource source, boolean astral) {
            if (tasks.isEmpty() || !(grid.getCraftingService() instanceof CraftingService service)) return null;
            for (var pattern : tasks.keySet()) {
                boolean local = false;
                for (var provider : service.getProviders(pattern)) {
                    // A decoded workbench recipe can run on the selected core. External processing
                    // patterns still need the physical machine and its return path.
                    if (PatternIndex.isLocalProvider(provider) || pattern instanceof AECraftingPattern) {
                        local = true;
                        break;
                    }
                }
                if (!local) {
                    ae2lunyi.LOGGER.info("Wheelchair CPU: AE2TS dispatch for {} x{}, external pattern {}",
                            output, amount.formatShort(), pattern.getClass().getName());
                    return null;
                }
            }
            var index = PatternIndex.forConfirmedTasks(tasks.keySet(), used.keySet());
            CraftPlanner2.HugeStockView stock = key -> used.getOrDefault(key, HugeCount.ZERO);
            var display = new GenericStack(output, Math.max(1L, amount.clampToLong()));
            var plan = CraftPlanner2.planHuge(display, amount, stock, index, level, CraftPlanner2.DEFAULT_NODE_LIMIT);
            if (!plan.success() || !tasks.equals(plan.patternCrafts())) {
                ae2lunyi.LOGGER.warn("Wheelchair CPU: AE2TS dispatch for {} x{}, cannot reproduce exact tasks, missing={}, errors={}",
                        output, amount.formatShort(), plan.missing().size(), plan.errors());
                return null;
            }
            var cells = MeInfiniteCellBridge.openSession(grid, grid.getStorageService().getInventory(), source);
            for (var entry : plan.baseNeeds().entrySet()) {
                var key = entry.getKey();
                var need = entry.getValue();
                var available = cells.queryHugeStock(key);
                if (available == null || available.compareTo(need) >= 0) continue;
                // Unknown saturated supply fallback probe
                if (infinite.contains(key) && available.compareTo(HugeCount.LONG_MAX) >= 0) {
                    if (need.compareTo(MAX_NETWORK_PROBE) <= 0) continue;
                    ae2lunyi.LOGGER.warn("Wheelchair CPU: AE2TS dispatch for {} x{}, no bulk storage API for {}",
                            output, amount.formatShort(), key);
                    return null;
                }
                return CraftingSubmitResult.missingIngredient(new GenericStack(key,
                        Math.max(1L, need.subtract(available).clampToLong())));
            }
            var result = CraftExecutor.submitPlannedHuge(grid, display, amount, Long.MAX_VALUE, astral, plan, cells, null);
            if (result instanceof SubmitOutcome.Success success) {
                ae2lunyi.LOGGER.info("Wheelchair CPU: exact huge batch queued for {} x{}, patterns={}, inputs={}",
                        output, amount.formatShort(), tasks.size(), plan.baseNeeds().size());
                return CraftingSubmitResult.successful(success.link());
            }
            if (result instanceof SubmitOutcome.MissingMaterials missing) {
                return CraftingSubmitResult.missingIngredient(new GenericStack(missing.item(),
                        Math.max(1L, missing.need() - missing.have())));
            }
            return CraftingSubmitResult.INCOMPLETE_PLAN;
        }
    }

    /**
     * 轮椅/星渊仪子 CPU 执行回退的 AE2TS {@code ExactCpuJob} 结束后（{@code stageReturns}），
     * 直接把任意无上限产物一次性直投到银河之心/黑洞盘/宇宙盘，避免 AE2TS 按每 tick {@code Long.MAX_VALUE} 慢慢吐盘。
     */
    @SuppressWarnings("unchecked")
    public static void drainExactReturns(Object exactJob, Object logic) {
        try {
            Class<?> jobClass = exactJob.getClass();
            ICraftingCPU cpu = (ICraftingCPU) jobClass.getMethod("cpu", Object.class).invoke(null, logic);
            if (!(cpu instanceof SplitCraftingJobs.Cluster child) || !child.ae2lunyi$isJob()) {
                return;
            }
            IGrid grid = (IGrid) jobClass.getMethod("grid", Object.class).invoke(null, logic);
            if (grid == null) {
                return;
            }
            Map<AEKey, Object> inventory = (Map<AEKey, Object>) jobClass.getField("inventory").get(exactJob);
            if (inventory == null || inventory.isEmpty()) {
                return;
            }
            Class<?> countClass = Class.forName("org.ae2ts.ae2ts.crafting.amount.ExactCount", false, jobClass.getClassLoader());
            Method addMethod = jobClass.getMethod("add", Map.class, Object.class, countClass);
            Method encodeMethod = countClass.getMethod("encode");
            Method decodeMethod = countClass.getMethod("decode", String.class);
            boolean moved = false;

            for (var entry : new ArrayList<>(inventory.entrySet())) {
                AEKey key = entry.getKey();
                Object rawCount = entry.getValue();
                if (key == null || rawCount == null) continue;
                HugeCount amount = HugeCount.decode((String) encodeMethod.invoke(rawCount));
                if (amount.compareTo(HugeCount.LONG_MAX) <= 0) {
                    continue;
                }
                HugeCount accepted = PendingDeliveries.insertHugeDirectly(grid, key, amount);
                if (accepted.signum() > 0) {
                    Object neg = decodeMethod.invoke(null, accepted.negate().encode());
                    addMethod.invoke(null, inventory, key, neg);
                    moved = true;
                }
            }
            if (moved) {
                jobClass.getMethod("dirty", Object.class).invoke(null, logic);
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Wheelchair CPU: direct ExactCpuJob return drain skipped", t);
        }
    }

    /**
     * 轮椅/星渊仪子 CPU 执行回退的混合/外部 AE2TS {@code ExactCpuJob} 时，
     * 对其中属于本地核心/工作台的样板执行全程符号 {@link HugeCount} 整批无限速合成，
     * 彻底杜绝超过 20,000 位后退化为每 tick 64 次推送。
     */
    @SuppressWarnings("unchecked")
    public static boolean tryBatchExactPush(Object exactJob, Object logic, IGrid grid, IPatternDetails pattern) {
        try {
            Class<?> jobClass = exactJob.getClass();
            ICraftingCPU cpu = (ICraftingCPU) jobClass.getMethod("cpu", Object.class).invoke(null, logic);
            if (!(cpu instanceof SplitCraftingJobs.Cluster child) || !child.ae2lunyi$isJob()) {
                return false;
            }
            if ((boolean) jobClass.getMethod("ordered").invoke(exactJob)) return false;
            if (jobClass.getField("recovering").getBoolean(exactJob)) return false;
            if (jobClass.getField("dispatchFailed").getBoolean(exactJob)) return false;
            if (grid == null || !(grid.getCraftingService() instanceof CraftingService service)) return false;

            Level level = (Level) jobClass.getMethod("level", Object.class).invoke(null, logic);
            if (level == null || !hasLocalOrCraftingProvider(service, pattern)) return false;
            if (RecipeValidator.check(level, pattern) != RecipeValidator.Check.OK) return false;
            var retained = MmcrPatterns.retained(pattern);
            if (retained != null && !retained.isEmpty()) return false;

            Map<IPatternDetails, Object> tasks = (Map<IPatternDetails, Object>) jobClass.getField("tasks").get(exactJob);
            Object rawTaskCount = tasks.get(pattern);
            if (rawTaskCount == null) return false;

            Class<?> countClass = rawTaskCount.getClass();
            Method encodeMethod = countClass.getMethod("encode");
            Method decodeMethod = countClass.getMethod("decode", String.class);
            HugeCount remainingRuns = HugeCount.decode((String) encodeMethod.invoke(rawTaskCount));
            if (remainingRuns.compareTo(HugeCount.TWO_COUNT) < 0) return false;

            Map<AEKey, Object> inventory = (Map<AEKey, Object>) jobClass.getField("inventory").get(exactJob);
            Set<AEKey> infinite = (Set<AEKey>) jobClass.getField("infinite").get(exactJob);
            IActionSource source = (IActionSource) jobClass.getMethod("source", Object.class).invoke(null, logic);
            var storage = grid.getStorageService().getInventory();

            ListCraftingInventory scratch = new ListCraftingInventory(k -> {});
            Method displayMethod = jobClass.getMethod("display", countClass);
            for (var e : inventory.entrySet()) {
                long disp = (long) displayMethod.invoke(null, e.getValue());
                if (disp > 0L) scratch.list.set(e.getKey(), disp);
            }
            for (AEKey infKey : infinite) {
                if (storage.extract(infKey, Long.MAX_VALUE, Actionable.SIMULATE, source) == Long.MAX_VALUE) {
                    scratch.list.set(infKey, Long.MAX_VALUE);
                }
            }

            KeyCounter outputs = new KeyCounter();
            KeyCounter containers = new KeyCounter();
            KeyCounter[] slots = CraftingCpuHelper.extractPatternInputs(pattern, scratch, level, outputs, containers);
            if (slots == null || outputs.isEmpty()) return false;

            KeyCounter perCraft = new KeyCounter();
            for (KeyCounter slot : slots) {
                perCraft.addAll(slot);
            }
            if (perCraft.isEmpty()) return false;

            MeInfiniteCellBridge.Session cells = MeInfiniteCellBridge.openSession(grid, storage, source);
            HugeCount copies = remainingRuns;
            Map<AEKey, HugeCount> heldByKey = new LinkedHashMap<>();

            for (var entry : perCraft) {
                AEKey inKey = entry.getKey();
                long need = entry.getLongValue();
                if (need <= 0L) return false;
                HugeCount needHuge = HugeCount.of(need);
                long rem = Math.max(0L, containers.get(inKey));

                HugeCount held = readHugeCount(inventory.get(inKey), encodeMethod);
                heldByKey.put(inKey, held);

                if (infinite.contains(inKey)) {
                    HugeCount avail = cells.queryHugeStock(inKey);
                    if (avail == null) {
                        continue; // 真正无限供应（如虚质相O），无上限
                    }
                    HugeCount totalAvail = held.add(avail);
                    if (totalAvail.compareTo(needHuge) < 0) return false;
                    if (rem < need) {
                        long netNeed = need - rem;
                        HugeCount maxRuns = HugeCount.ONE.add(totalAvail.subtract(need).divideFloor(netNeed));
                        copies = copies.min(maxRuns);
                    }
                } else {
                    if (held.compareTo(needHuge) < 0) return false;
                    if (rem < need) {
                        long netNeed = need - rem;
                        HugeCount maxRuns = HugeCount.ONE.add(held.subtract(need).divideFloor(netNeed));
                        copies = copies.min(maxRuns);
                    }
                }
            }
            if (copies.compareTo(HugeCount.TWO_COUNT) < 0) return false;

            // 先事务性从网络提取 infinite 集合里实际需要外部扣料的原料，失败全部回滚
            Map<AEKey, HugeCount> drawnFromNetwork = new LinkedHashMap<>();
            for (var entry : perCraft) {
                AEKey inKey = entry.getKey();
                if (!infinite.contains(inKey)) continue;
                long need = entry.getLongValue();
                long rem = Math.max(0L, containers.get(inKey));
                if (need <= rem) {
                    HugeCount held = heldByKey.getOrDefault(inKey, HugeCount.ZERO);
                    HugeCount needOne = HugeCount.of(need).subtract(held).max(HugeCount.ZERO);
                    if (needOne.signum() > 0) {
                        HugeCount got = cells.extractHuge(inKey, needOne);
                        if (got.signum() > 0) drawnFromNetwork.put(inKey, got);
                        if (got.compareTo(needOne) < 0) {
                            drawnFromNetwork.forEach(cells::rollbackHuge);
                            return false;
                        }
                    }
                    continue;
                }
                HugeCount totalConsume = copies.multiply(need - rem).add(rem);
                HugeCount held = heldByKey.getOrDefault(inKey, HugeCount.ZERO);
                HugeCount needNet = totalConsume.subtract(held).max(HugeCount.ZERO);
                if (needNet.signum() > 0) {
                    HugeCount got = cells.extractHuge(inKey, needNet);
                    if (got.signum() > 0) drawnFromNetwork.put(inKey, got);
                    if (got.compareTo(needNet) < 0) {
                        drawnFromNetwork.forEach(cells::rollbackHuge);
                        return false;
                    }
                }
            }

            Method addMethod = jobClass.getMethod("add", Map.class, Object.class, countClass);
            Method changedMethod = jobClass.getMethod("changed", Object.class, AEKey.class);
            Field remainingField = jobClass.getField("remaining");
            AEKey finalOutput = (AEKey) jobClass.getField("output").get(exactJob);

            for (var entry : perCraft) {
                AEKey inKey = entry.getKey();
                long need = entry.getLongValue();
                long rem = Math.max(0L, containers.get(inKey));
                if (need > rem) {
                    HugeCount totalNet = copies.multiply(need - rem);
                    HugeCount drawn = drawnFromNetwork.getOrDefault(inKey, HugeCount.ZERO);
                    HugeCount fromInv = totalNet.subtract(drawn);
                    if (fromInv.signum() != 0) {
                        addMethod.invoke(null, inventory, inKey, decodeMethod.invoke(null, fromInv.negate().encode()));
                    }
                } else {
                    HugeCount drawn = drawnFromNetwork.getOrDefault(inKey, HugeCount.ZERO);
                    if (drawn.signum() > 0) {
                        addMethod.invoke(null, inventory, inKey, decodeMethod.invoke(null, drawn.encode()));
                    }
                }
                changedMethod.invoke(null, logic, inKey);
            }

            for (var entry : containers) {
                AEKey remKey = entry.getKey();
                long rem = entry.getLongValue();
                long need = perCraft.get(remKey);
                if (rem > need) {
                    HugeCount netAdd = copies.multiply(rem - need);
                    addMethod.invoke(null, inventory, remKey, decodeMethod.invoke(null, netAdd.encode()));
                    changedMethod.invoke(null, logic, remKey);
                }
            }

            Object curRemaining = remainingField.get(exactJob);
            Method subtractMethod = countClass.getMethod("subtract", countClass);
            Method minMethod = countClass.getMethod("min", countClass);
            for (var entry : outputs) {
                AEKey outKey = entry.getKey();
                long perOut = entry.getLongValue();
                if (perOut <= 0L) continue;
                HugeCount produced = copies.multiply(perOut);
                Object prodCount = decodeMethod.invoke(null, produced.encode());
                addMethod.invoke(null, inventory, outKey, prodCount);
                if (outKey.equals(finalOutput)) {
                    Object dec = minMethod.invoke(prodCount, curRemaining);
                    curRemaining = subtractMethod.invoke(curRemaining, dec);
                }
                changedMethod.invoke(null, logic, outKey);
            }
            remainingField.set(exactJob, curRemaining);

            addMethod.invoke(null, tasks, pattern, decodeMethod.invoke(null, copies.negate().encode()));

            Method isZeroMethod = countClass.getMethod("isZero");
            if (!(boolean) isZeroMethod.invoke(curRemaining)) {
                long dispRem = (long) displayMethod.invoke(null, curRemaining);
                jobClass.getMethod("updateOutput", Object.class, GenericStack.class)
                        .invoke(null, logic, new GenericStack(finalOutput, Math.max(1L, dispRem)));
            }
            Field revField = jobClass.getField("revision");
            revField.setLong(exactJob, revField.getLong(exactJob) + 1L);
            jobClass.getMethod("dirty", Object.class).invoke(null, logic);
            return true;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Wheelchair CPU: ExactCpuJob batch push skipped", t);
            return false;
        }
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private static boolean hasActiveLunyiHost(IGrid grid) {
        if (HolographicCoreAeNode.hasActiveAstralCore(grid)) {
            return true;
        }
        if (!Config.WHEELCHAIR_CPU_ENABLED.get()) {
            return false;
        }
        return !grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()
                || !grid.getMachines(WheelchairProvider.class).isEmpty();
    }

    private static boolean hasExternalAlternative(CraftingService service, PatternIndex index,
                                                  AEKey target, HugeCraftPlan plan) {
        if (!plan.errors().isEmpty()) {
            for (var err : plan.errors()) {
                if (hasExternalProviderOrEmitter(service, index, err.item())) {
                    return true;
                }
            }
            if (hasExternalProviderOrEmitter(service, index, target)) {
                return true;
            }
        }
        for (var m : plan.missing()) {
            if (hasExternalProviderOrEmitter(service, index, m.item())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasExternalProviderOrEmitter(CraftingService service, PatternIndex index, AEKey key) {
        if (key == null) return false;
        if (service.canEmitFor(key)) return true;
        var craftPatterns = service.getCraftingFor(key);
        if (!craftPatterns.isEmpty() && !index.containsOutput(key)) {
            return true;
        }
        for (IPatternDetails pattern : craftPatterns) {
            for (ICraftingProvider provider : service.getProviders(pattern)) {
                if (!PatternIndex.isLocalProvider(provider)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable Object toAe2tsExactPlan(Class<?> exactCountClass, HugeCraftPlan plan, Object rawAmount)
            throws ReflectiveOperationException {
        Method decodeMethod = exactCountClass.getMethod("decode", String.class);
        Class<?> planClass = Class.forName(
                "org.ae2ts.ae2ts.crafting.amount.ExactCraftingPlan", false, exactCountClass.getClassLoader());
        Constructor<?> ctor = planClass.getConstructor(
                AEKey.class, exactCountClass, exactCountClass,
                Map.class, Map.class, Map.class, Map.class, Map.class,
                boolean.class, Map.class, Set.class);

        Map<AEKey, Object> used = new LinkedHashMap<>();
        Map<AEKey, Object> missing = new LinkedHashMap<>();
        Map<AEKey, Object> emitted = new LinkedHashMap<>();
        Map<IPatternDetails, Object> tasks = new LinkedHashMap<>();
        Map<AEKey, Object> surplus = new LinkedHashMap<>();
        Map<AEKey, Object> infiniteCompletion = new LinkedHashMap<>();
        Set<AEKey> infiniteKeys = new LinkedHashSet<>();

        HugeCount bytesEst = HugeCount.ONE;
        Map<AEKey, HugeCount> missingByKey = new LinkedHashMap<>();
        for (HugeCraftPlan.Missing m : plan.missing()) {
            HugeCount shortage = m.need().subtract(m.have()).max(HugeCount.ONE);
            missingByKey.merge(m.item(), shortage, HugeCount::add);
            if (m.have().signum() > 0) {
                used.put(m.item(), decodeMethod.invoke(null, m.have().encode()));
            }
            bytesEst = bytesEst.add(shortage);
        }
        for (var e : missingByKey.entrySet()) {
            missing.put(e.getKey(), decodeMethod.invoke(null, e.getValue().encode()));
        }

        for (var e : plan.baseNeeds().entrySet()) {
            AEKey key = e.getKey();
            HugeCount need = e.getValue();
            if (need == null || need.signum() <= 0 || missingByKey.containsKey(key)) continue;
            bytesEst = bytesEst.add(need);
            if (plan.infiniteNeeds().contains(key)) {
                infiniteKeys.add(key);
                HugeCount shown = need.min(HugeCount.LONG_MAX);
                used.put(key, decodeMethod.invoke(null, shown.encode()));
                HugeCount extra = need.subtract(shown);
                if (extra.signum() > 0) {
                    infiniteCompletion.put(key, decodeMethod.invoke(null, extra.encode()));
                }
            } else {
                used.put(key, decodeMethod.invoke(null, need.encode()));
            }
        }

        for (var e : plan.patternCrafts().entrySet()) {
            HugeCount count = e.getValue();
            if (count == null || count.signum() <= 0) continue;
            tasks.put(e.getKey(), decodeMethod.invoke(null, count.encode()));
            bytesEst = bytesEst.add(count);
        }

        AEKey targetKey = plan.target().what();
        for (var e : plan.deliveries().entrySet()) {
            HugeCount amt = e.getValue();
            if (amt == null || amt.signum() <= 0) continue;
            if (targetKey.equals(e.getKey())) {
                amt = amt.subtract(plan.requestedAmount());
            }
            if (amt.signum() > 0) {
                surplus.put(e.getKey(), decodeMethod.invoke(null, amt.encode()));
            }
        }

        Object bytesCount = decodeMethod.invoke(null, bytesEst.encode());
        return ctor.newInstance(
                targetKey, rawAmount, bytesCount,
                used, missing, emitted, tasks, surplus,
                false, infiniteCompletion, infiniteKeys);
    }

    private static @Nullable HugeCount decodeExactCount(Object rawCount) {
        try {
            String encoded = (String) rawCount.getClass().getMethod("encode").invoke(rawCount);
            return HugeCount.decode(encoded);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HugeCount readHugeCount(@Nullable Object rawCount, Method encodeMethod) throws ReflectiveOperationException {
        if (rawCount == null) return HugeCount.ZERO;
        return HugeCount.decode((String) encodeMethod.invoke(rawCount));
    }

    private static boolean hasLocalOrCraftingProvider(CraftingService service, IPatternDetails pattern) {
        for (var provider : service.getProviders(pattern)) {
            if (PatternIndex.isLocalProvider(provider) || pattern instanceof AECraftingPattern) {
                if (!provider.isBusy()) return true;
            }
        }
        return false;
    }
}
