package com.dianzhong.lunyi.compat.ae2;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 兼容 AE2 Crafting Tree (ae2ct) 与 AE2LT 大数合成计划 (BigCraftingPlan) 等非原版 {@link ICraftingPlan}。
 * <p>
 * 当下单数量超过 {@code Integer.MAX_VALUE}（2,147,483,647）时，ae2lt 会在
 * {@code CraftingPlanSummary#fromJob} 的 {@code HEAD} 直接返回 {@code BigCraftingPlan#summary()}，
 * 跳过 ae2ct 注入在 {@code TAIL} 的 {@code buildEX}，导致 {@code CraftingPlanSummary} 上由 ae2ct
 * 注入的 {@code jobs} 字段保持为 {@code null}。随后发包执行 {@code CraftingPlanSummary#write} 时，
 * ae2ct 直接调用 {@code this.jobs.write(buffer)} 触发空指针并导致 Netty 断开连接（踢人）。
 * <p>
 * 这里在发现 {@code jobs == null} 时补一个合法的空 {@code RecipeHelper}（仅含目标产物与空配方列表），
 * 严格保持 ae2ct 原有网络包格式，无需修改客户端即可正常解包，且不影响 ≤21 亿时的原版合成树显示。
 */
public final class Ae2ctPlanSummaryCompat {

    private static final String INTERFACE_NAME = "com.neuvillette.ae2ct.api.ICraftingPlanSummary";
    private static final String HELPER_NAME = "com.neuvillette.ae2ct.api.RecipeHelper";

    private static volatile boolean initialized;
    private static volatile @Nullable Bridge bridge;
    private static final AtomicBoolean LOGGED_PATCH = new AtomicBoolean();
    private static final AtomicBoolean LOGGED_ERROR = new AtomicBoolean();

    private Ae2ctPlanSummaryCompat() {}

    public static void ensureJobsPopulated(CraftingPlanSummary summary, @Nullable ICraftingPlan plan) {
        if (summary == null) {
            return;
        }
        Bridge resolved = resolveBridge();
        if (resolved == null) {
            return;
        }
        ensureJobsPopulated(summary, plan, resolved);
    }

    static boolean ensureJobsPopulated(CraftingPlanSummary summary, @Nullable ICraftingPlan plan, Bridge resolved) {
        if (summary == null || resolved == null || !resolved.isSupported(summary)) {
            return false;
        }
        try {
            if (resolved.getJob(summary) != null) {
                return false;
            }
            GenericStack output = resolveFallbackOutput(summary, plan);
            Object emptyHelper = resolved.newRecipeHelper(output, new ArrayList<>());
            resolved.setJob(summary, emptyHelper);
            if (LOGGED_PATCH.compareAndSet(false, true)) {
                ae2lunyi.LOGGER.info(
                        "Populated fallback ae2ct RecipeHelper for CraftingPlanSummary with null jobs (target={})",
                        output
                );
            }
            return true;
        } catch (Throwable t) {
            if (LOGGED_ERROR.compareAndSet(false, true)) {
                ae2lunyi.LOGGER.warn("Failed to populate fallback ae2ct RecipeHelper", t);
            }
            return false;
        }
    }

    static GenericStack resolveFallbackOutput(CraftingPlanSummary summary, @Nullable ICraftingPlan plan) {
        if (plan != null) {
            try {
                GenericStack finalOutput = plan.finalOutput();
                if (finalOutput != null && finalOutput.what() != null) {
                    long amt = finalOutput.amount() > 0 ? finalOutput.amount() : 1L;
                    return amt == finalOutput.amount()
                            ? finalOutput
                            : new GenericStack(finalOutput.what(), amt);
                }
            } catch (Throwable ignored) {
                // Fall through to entries-based resolution
            }
        }

        List<CraftingPlanSummaryEntry> entries = summary.getEntries();
        if (entries != null && !entries.isEmpty()) {
            CraftingPlanSummaryEntry firstValid = null;
            for (CraftingPlanSummaryEntry entry : entries) {
                if (entry == null || entry.getWhat() == null) {
                    continue;
                }
                if (firstValid == null) {
                    firstValid = entry;
                }
                if (entry.getCraftAmount() > 0) {
                    return new GenericStack(entry.getWhat(), entry.getCraftAmount());
                }
            }
            if (firstValid != null) {
                long amt = firstValid.getMissingAmount() > 0
                        ? firstValid.getMissingAmount()
                        : Math.max(1L, firstValid.getStoredAmount());
                return new GenericStack(firstValid.getWhat(), amt);
            }
        }

        return new GenericStack(AEItemKey.of(Items.BARRIER), 1L);
    }

    private static @Nullable Bridge resolveBridge() {
        if (!initialized) {
            synchronized (Ae2ctPlanSummaryCompat.class) {
                if (!initialized) {
                    bridge = createReflectionBridge();
                    initialized = true;
                }
            }
        }
        return bridge;
    }

    private static @Nullable Bridge createReflectionBridge() {
        try {
            ClassLoader cl = Ae2ctPlanSummaryCompat.class.getClassLoader();
            Class<?> iface = Class.forName(INTERFACE_NAME, false, cl);
            Class<?> helperClass = Class.forName(HELPER_NAME, false, cl);
            Method getJob = iface.getMethod("getJob");
            Method setJob = iface.getMethod("setJob", helperClass);
            Constructor<?> ctor = helperClass.getConstructor(GenericStack.class, List.class);
            return new ReflectionBridge(iface, getJob, setJob, ctor);
        } catch (Throwable t) {
            return null;
        }
    }

    interface Bridge {
        boolean isSupported(Object summary);

        @Nullable Object getJob(Object summary) throws Exception;

        void setJob(Object summary, Object helper) throws Exception;

        Object newRecipeHelper(GenericStack output, List<?> recipes) throws Exception;
    }

    private static final class ReflectionBridge implements Bridge {
        private final Class<?> iface;
        private final Method getJob;
        private final Method setJob;
        private final Constructor<?> ctor;

        private ReflectionBridge(Class<?> iface, Method getJob, Method setJob, Constructor<?> ctor) {
            this.iface = iface;
            this.getJob = getJob;
            this.setJob = setJob;
            this.ctor = ctor;
        }

        @Override
        public boolean isSupported(Object summary) {
            return iface.isInstance(summary);
        }

        @Override
        public @Nullable Object getJob(Object summary) throws Exception {
            return getJob.invoke(summary);
        }

        @Override
        public void setJob(Object summary, Object helper) throws Exception {
            setJob.invoke(summary, helper);
        }

        @Override
        public Object newRecipeHelper(GenericStack output, List<?> recipes) throws Exception {
            return ctor.newInstance(output, recipes);
        }
    }
}
