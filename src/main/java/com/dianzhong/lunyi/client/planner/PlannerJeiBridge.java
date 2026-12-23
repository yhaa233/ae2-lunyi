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

    /** 打开该物品或流体的 JEI 用途视图（相当于按 U 键）。 */
    public static boolean showUses(AEKey key) {
        if (!isAvailable() || key == null) return false;
        try {
            return JeiImpl.showUses(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isBookmarkKey(int keyCode, int scanCode) {
        if (isAvailable()) {
            try {
                Boolean match = JeiImpl.matchesKey(0, keyCode, scanCode);
                if (match != null) return match;
            } catch (Throwable ignored) {}
        }
        return keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_A;
    }

    public static boolean isRecipeKey(int keyCode, int scanCode) {
        if (isAvailable()) {
            try {
                Boolean match = JeiImpl.matchesKey(1, keyCode, scanCode);
                if (match != null) return match;
            } catch (Throwable ignored) {}
        }
        return keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_R;
    }

    public static boolean isUsesKey(int keyCode, int scanCode) {
        if (isAvailable()) {
            try {
                Boolean match = JeiImpl.matchesKey(2, keyCode, scanCode);
                if (match != null) return match;
            } catch (Throwable ignored) {}
        }
        return keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_U;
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
            return showFocus(key, mezz.jei.api.recipe.RecipeIngredientRole.OUTPUT);
        }

        private static boolean showUses(AEKey key) {
            return showFocus(key, mezz.jei.api.recipe.RecipeIngredientRole.INPUT);
        }

        private static boolean showFocus(AEKey key, mezz.jei.api.recipe.RecipeIngredientRole role) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return false;
            var mgr = runtime.getIngredientManager();
            var typed = toTyped(mgr, key);
            if (typed == null) return false;
            var focus = runtime.getJeiHelpers().getFocusFactory().createFocus(role, typed);
            runtime.getRecipesGui().show(focus);
            return true;
        }

        private static Boolean matchesKey(int kind, int keyCode, int scanCode) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return null;
            var km = runtime.getKeyMappings();
            if (km == null) return null;
            var mapping = switch (kind) {
                case 0 -> km.getBookmark();
                case 1 -> km.getShowRecipe();
                default -> km.getShowUses();
            };
            if (mapping == null || mapping.isUnbound()) return null;
            var key = com.mojang.blaze3d.platform.InputConstants.getKey(keyCode, scanCode);
            return mapping.isActiveAndMatches(key);
        }

        private static int bookmarkKeys(List<AEKey> keys) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return 0;
            var overlay = runtime.getBookmarkOverlay();
            var mgr = runtime.getIngredientManager();
            int added = 0;

            // 优先走 JEI 19.x 的 BookmarkOverlay#getBookmarkList() + BookmarkFactory#create + BookmarkList#add
            Object bookmarkList = null;
            Object bookmarkFactory = null;
            java.lang.reflect.Method createBookmark = null;
            java.lang.reflect.Method addBookmark = null;
            java.lang.reflect.Method containsBookmark = null;
            try {
                var getList = overlay.getClass().getMethod("getBookmarkList");
                bookmarkList = getList.invoke(overlay);
                if (bookmarkList != null) {
                    var factoryField = bookmarkList.getClass().getDeclaredField("bookmarkFactory");
                    factoryField.setAccessible(true);
                    bookmarkFactory = factoryField.get(bookmarkList);
                    if (bookmarkFactory != null) {
                        createBookmark = bookmarkFactory.getClass().getMethod(
                                "create", mezz.jei.api.ingredients.ITypedIngredient.class);
                    }
                    for (var m : bookmarkList.getClass().getMethods()) {
                        if (m.getParameterCount() == 1) {
                            if ("add".equals(m.getName())) addBookmark = m;
                            else if ("contains".equals(m.getName())) containsBookmark = m;
                        }
                    }
                }
            } catch (Throwable ignored) {}

            // 兼容其他 JEI 版本可能直接暴露在 overlay 上的单参 add/toggle 方法
            java.lang.reflect.Method directAddMethod = null;
            if (bookmarkList == null || bookmarkFactory == null || createBookmark == null || addBookmark == null) {
                for (var m : overlay.getClass().getMethods()) {
                    if ((m.getName().contains("add") || m.getName().contains("toggle"))
                            && m.getParameterCount() == 1
                            && m.getParameterTypes()[0].isAssignableFrom(mezz.jei.api.ingredients.ITypedIngredient.class)) {
                        directAddMethod = m;
                        break;
                    }
                }
            }

            for (AEKey key : keys) {
                var typed = toTyped(mgr, key);
                if (typed == null) continue;
                if (bookmarkList != null && bookmarkFactory != null && createBookmark != null && addBookmark != null) {
                    try {
                        Object bookmark = createBookmark.invoke(bookmarkFactory, typed);
                        if (bookmark != null) {
                            boolean already = containsBookmark != null
                                    && Boolean.TRUE.equals(containsBookmark.invoke(bookmarkList, bookmark));
                            if (already || Boolean.TRUE.equals(addBookmark.invoke(bookmarkList, bookmark))) {
                                added++;
                                continue;
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                if (directAddMethod != null) {
                    try {
                        directAddMethod.invoke(overlay, typed);
                        added++;
                    } catch (Throwable ignored) {}
                }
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
