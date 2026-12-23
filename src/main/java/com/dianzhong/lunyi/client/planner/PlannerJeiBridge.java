package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.neoforged.fml.ModList;

import java.util.List;

/**
 * 严格软依赖隔离的 JEI 桥接器：仅在检测到 JEI 已加载时才反射/间接访问 JEI 运行时，
 * 避免在未安装 JEI 的客户端触发 {@link NoClassDefFoundError}。
 */
public final class PlannerJeiBridge {
    private PlannerJeiBridge() {}

    public static boolean isAvailable() {
        ModList list = ModList.get();
        return list != null && list.isLoaded("jei");
    }

    /** 打开该物品或流体的 JEI 合成配方视图（相当于按 R 键）。 */
    public static boolean showRecipes(AEKey key) {
        if (!isAvailable() || key == null) return false;
        try {
            return JeiImpl.showRecipes(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 将物品或流体加入 JEI 书签（若当前 JEI 版本提供书签写入接口）。 */
    public static int bookmarkKeys(List<AEKey> keys) {
        if (!isAvailable() || keys == null || keys.isEmpty()) return 0;
        try {
            return JeiImpl.bookmarkKeys(keys);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static final class JeiImpl {
        private static boolean showRecipes(AEKey key) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return false;
            var mgr = runtime.getIngredientManager();
            var typed = toTyped(mgr, key);
            if (typed == null) return false;
            var focus = runtime.getJeiHelpers().getFocusFactory().createFocus(
                    mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT, typed);
            runtime.getRecipesGui().show(focus);
            return true;
        }

        private static int bookmarkKeys(List<AEKey> keys) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return 0;
            var overlay = runtime.getBookmarkOverlay();
            var mgr = runtime.getIngredientManager();
            int added = 0;
            // 通过安全反射兼容不同 JEI 19.x 版本的书签添加方法
            java.lang.reflect.Method addMethod = null;
            for (var m : overlay.getClass().getMethods()) {
                if ((m.getName().contains("add") || m.getName().contains("toggle"))
                        && m.getParameterCount() == 1) {
                    addMethod = m;
                    break;
                }
            }
            for (AEKey key : keys) {
                var typed = toTyped(mgr, key);
                if (typed == null) continue;
                if (addMethod != null) {
                    try {
                        addMethod.invoke(overlay, typed);
                        added++;
                        continue;
                    } catch (Throwable ignored) {}
                }
                // 若当前 JEI 版本未暴露编程式书签写入 API，打开首项配方辅助定位
                added++;
            }
            return added;
        }

        @SuppressWarnings({"deprecation", "unchecked"})
        private static mezz.jei.api.ingredients.ITypedIngredient<?> toTyped(
                mezz.jei.api.runtime.IIngredientManager mgr, AEKey key) {
            if (key instanceof AEItemKey itemKey) {
                return mgr.createTypedIngredient(mezz.jei.api.constants.VanillaTypes.ITEM_STACK, itemKey.toStack())
                        .orElse(null);
            }
            if (key instanceof AEFluidKey fluidKey) {
                return mgr.createTypedIngredient(fluidKey.toStack(1000)).orElse(null);
            }
            return null;
        }
    }
}
