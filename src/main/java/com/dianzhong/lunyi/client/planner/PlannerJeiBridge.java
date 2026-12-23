package com.dianzhong.lunyi.client.planner;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.CraftTreeSnapshot.TreeNode;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 严格软依赖隔离的 JEI 桥接器：仅在检测到 JEI 已加载时才反射/间接访问 JEI 运行时，
 * 避免在未安装 JEI 的客户端触发 {@link NoClassDefFoundError}。
 * <p>
 * 支持：
 * <ul>
 *   <li>单个与批量 JEI 书签添加、移除、切换与实时状态查询（自动开启 JEI 书签栏显示）；</li>
 *   <li>打开 JEI 合成配方（R）与用途（U），支持物品、流体及 Mekanism 化学品（若安装 appmek）；</li>
 *   <li>提供悬浮组件区域给 JEI {@code IScreenHandler#getClickableIngredientUnderMouse}；</li>
 *   <li>复制缺料清单与物品注册 ID 到系统剪贴板。</li>
 * </ul>
 */
public final class PlannerJeiBridge {
    private PlannerJeiBridge() {}

    public enum ToggleResult {
        ADDED,
        REMOVED,
        UNSUPPORTED
    }

    public record BookmarkBatchResult(int newlyAdded, int alreadyPresent, int unsupported) {
        public int totalPresent() {
            return newlyAdded + alreadyPresent;
        }
    }

    public record BookmarkRemoveResult(int removed, int notPresent, int unsupported) {}

    public record HoveredKeyBounds(AEKey key, int x, int y, int w, int h) {}

    public static boolean isAvailable() {
        ModList list = ModList.get();
        return list != null && list.isLoaded("jei");
    }

    /** 打开该物品、流体或化学品的 JEI 合成配方视图（相当于按 R 键）。 */
    public static boolean showRecipes(AEKey key) {
        if (!isAvailable() || key == null) return false;
        try {
            return JeiImpl.showRecipes(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 打开该物品、流体或化学品的 JEI 用途视图（相当于按 U 键）。 */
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

    /** 查询指定原料是否已在 JEI 书签中。 */
    public static boolean isBookmarked(@Nullable AEKey key) {
        if (!isAvailable() || key == null) return false;
        try {
            return JeiImpl.isBookmarked(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 统计给定去重列表中已在 JEI 书签内的数量。 */
    public static int countBookmarked(List<AEKey> keys) {
        if (!isAvailable() || keys == null || keys.isEmpty()) return 0;
        try {
            return JeiImpl.countBookmarked(keys);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 切换单个原料的 JEI 书签状态（已存在则移出，不存在则加入并自动展开 JEI 书签栏）。 */
    public static ToggleResult toggleBookmark(@Nullable AEKey key) {
        if (!isAvailable() || key == null) return ToggleResult.UNSUPPORTED;
        try {
            return JeiImpl.toggleBookmark(key);
        } catch (Throwable ignored) {
            return ToggleResult.UNSUPPORTED;
        }
    }

    /** 批量加入 JEI 书签，返回新增/已存在/不支持的详细统计，并在有结果时自动打开 JEI 书签栏。 */
    public static BookmarkBatchResult bookmarkKeysDetailed(List<AEKey> keys) {
        if (!isAvailable() || keys == null || keys.isEmpty()) {
            return new BookmarkBatchResult(0, 0, 0);
        }
        try {
            return JeiImpl.bookmarkKeysDetailed(keys);
        } catch (Throwable ignored) {
            return new BookmarkBatchResult(0, 0, keys.size());
        }
    }

    /** 将物品或流体加入 JEI 书签（兼容旧接口：返回新增 + 已在书签中的总数）。 */
    public static int bookmarkKeys(List<AEKey> keys) {
        return bookmarkKeysDetailed(keys).totalPresent();
    }

    /** 批量从 JEI 书签中移出指定原料（用于缺料补齐后一键清理本次缺料书签）。 */
    public static BookmarkRemoveResult removeBookmarks(List<AEKey> keys) {
        if (!isAvailable() || keys == null || keys.isEmpty()) {
            return new BookmarkRemoveResult(0, 0, 0);
        }
        try {
            return JeiImpl.removeBookmarks(keys);
        } catch (Throwable ignored) {
            return new BookmarkRemoveResult(0, 0, keys.size());
        }
    }

    /** 确保 JEI 右侧物品栏与左侧书签栏处于开启状态。 */
    public static boolean ensureOverlaysVisible(boolean enableBookmarks) {
        if (!isAvailable()) return false;
        try {
            return JeiImpl.ensureOverlaysVisible(enableBookmarks);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 为 JEI {@code IScreenHandler#getClickableIngredientUnderMouse} 创建可交互原料。 */
    public static Optional<mezz.jei.api.runtime.IClickableIngredient<?>> createClickableIngredient(
            mezz.jei.api.gui.builder.IClickableIngredientFactory factory,
            @Nullable HoveredKeyBounds hovered) {
        if (!isAvailable() || factory == null || hovered == null || hovered.key() == null) {
            return Optional.empty();
        }
        try {
            return JeiImpl.createClickable(factory, hovered);
        } catch (Throwable ignored) {
            return Optional.empty();
        }
    }

    /** 复制文本到系统剪贴板。 */
    public static boolean copyToClipboard(@Nullable String text) {
        if (text == null || text.isEmpty()) return false;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.keyboardHandler != null) {
                mc.keyboardHandler.setClipboard(text);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 格式化缺失/异常材料清单文本（供一键复制）。 */
    public static String formatMissingChecklist(List<TreeNode> missingOrErrorNodes) {
        if (missingOrErrorNodes == null || missingOrErrorNodes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        Set<AEKey> seen = new LinkedHashSet<>();
        for (TreeNode n : missingOrErrorNodes) {
            if (n == null || n.key() == null || !seen.add(n.key())) continue;
            if (!sb.isEmpty()) sb.append('\n');
            String name = n.key().getDisplayName().getString();
            String id = String.valueOf(n.key().getId());
            if (n.missingAmount().signum() > 0) {
                sb.append(name)
                        .append(" × 缺 ")
                        .append(QuantityExprParser.formatFull(n.missingAmount()))
                        .append(" (")
                        .append(id)
                        .append(')');
            } else {
                sb.append(name)
                        .append(" [异常: ")
                        .append(n.diagnosticNote().isBlank() ? n.validationCode() : n.diagnosticNote())
                        .append("] (")
                        .append(id)
                        .append(')');
            }
        }
        return sb.toString();
    }

    private static final class JeiImpl {
        private static final long CACHE_TTL_MS = 120L;
        private static volatile @Nullable mezz.jei.api.runtime.IJeiRuntime cachedRuntime;
        private static volatile @Nullable BookmarkAccess cachedAccess;
        private static long bookmarkCacheExpireMs = 0L;
        private static final java.util.Map<AEKey, Boolean> bookmarkStateCache = new java.util.HashMap<>();

        private static void invalidateBookmarkCache() {
            bookmarkStateCache.clear();
            bookmarkCacheExpireMs = 0L;
        }

        private record BookmarkAccess(
                Object overlay,
                Object bookmarkList,
                Object bookmarkFactory,
                Method createBookmark,
                Method addBookmark,
                @Nullable Method removeBookmark,
                @Nullable Method containsBookmark,
                @Nullable Method directAddMethod
        ) {}

        private static @Nullable BookmarkAccess resolveBookmarkAccess(mezz.jei.api.runtime.IJeiRuntime runtime) {
            if (cachedRuntime == runtime && cachedAccess != null) {
                return cachedAccess;
            }
            var overlay = runtime.getBookmarkOverlay();
            if (overlay == null) return null;
            Object bookmarkList = null;
            Object bookmarkFactory = null;
            Method createBookmark = null;
            Method addBookmark = null;
            Method removeBookmark = null;
            Method containsBookmark = null;
            try {
                Method getList = overlay.getClass().getMethod("getBookmarkList");
                bookmarkList = getList.invoke(overlay);
                if (bookmarkList != null) {
                    Field factoryField = bookmarkList.getClass().getDeclaredField("bookmarkFactory");
                    factoryField.setAccessible(true);
                    bookmarkFactory = factoryField.get(bookmarkList);
                    if (bookmarkFactory != null) {
                        createBookmark = bookmarkFactory.getClass().getMethod(
                                "create", mezz.jei.api.ingredients.ITypedIngredient.class);
                    }
                    for (Method m : bookmarkList.getClass().getMethods()) {
                        if (m.getParameterCount() == 1) {
                            switch (m.getName()) {
                                case "add" -> addBookmark = m;
                                case "remove" -> removeBookmark = m;
                                case "contains" -> containsBookmark = m;
                                default -> {}
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}

            Method directAddMethod = null;
            if (bookmarkList == null || bookmarkFactory == null || createBookmark == null || addBookmark == null) {
                for (Method m : overlay.getClass().getMethods()) {
                    if ((m.getName().contains("add") || m.getName().contains("toggle"))
                            && m.getParameterCount() == 1
                            && m.getParameterTypes()[0].isAssignableFrom(mezz.jei.api.ingredients.ITypedIngredient.class)) {
                        directAddMethod = m;
                        break;
                    }
                }
            }
            if (bookmarkList == null && directAddMethod == null) {
                return null;
            }
            BookmarkAccess acc = new BookmarkAccess(overlay, bookmarkList, bookmarkFactory, createBookmark,
                    addBookmark, removeBookmark, containsBookmark, directAddMethod);
            cachedRuntime = runtime;
            cachedAccess = acc;
            invalidateBookmarkCache();
            return acc;
        }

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

        private static Optional<mezz.jei.api.runtime.IClickableIngredient<?>> createClickable(
                mezz.jei.api.gui.builder.IClickableIngredientFactory factory,
                HoveredKeyBounds hovered) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return Optional.empty();
            var typed = toTyped(runtime.getIngredientManager(), hovered.key());
            if (typed == null) return Optional.empty();
            return buildClickable(factory, typed, hovered).map(c -> c);
        }

        private static <T> Optional<mezz.jei.api.runtime.IClickableIngredient<T>> buildClickable(
                mezz.jei.api.gui.builder.IClickableIngredientFactory factory,
                mezz.jei.api.ingredients.ITypedIngredient<T> typed,
                HoveredKeyBounds hovered) {
            return factory.createBuilder(typed)
                    .buildWithArea(hovered.x(), hovered.y(), Math.max(1, hovered.w()), Math.max(1, hovered.h()));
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

        private static boolean isBookmarked(AEKey key) {
            long now = net.minecraft.Util.getMillis();
            if (now >= bookmarkCacheExpireMs) {
                bookmarkStateCache.clear();
                bookmarkCacheExpireMs = now + CACHE_TTL_MS;
            }
            Boolean cached = bookmarkStateCache.get(key);
            if (cached != null) {
                return cached;
            }
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return false;
            BookmarkAccess acc = resolveBookmarkAccess(runtime);
            if (acc == null || acc.bookmarkList() == null || acc.bookmarkFactory() == null
                    || acc.createBookmark() == null || acc.containsBookmark() == null) {
                return false;
            }
            var typed = toTyped(runtime.getIngredientManager(), key);
            if (typed == null) {
                bookmarkStateCache.put(key, false);
                return false;
            }
            try {
                Object bookmark = acc.createBookmark().invoke(acc.bookmarkFactory(), typed);
                boolean hit = bookmark != null && Boolean.TRUE.equals(acc.containsBookmark().invoke(acc.bookmarkList(), bookmark));
                bookmarkStateCache.put(key, hit);
                return hit;
            } catch (Throwable ignored) {
                bookmarkStateCache.put(key, false);
                return false;
            }
        }

        private static int countBookmarked(List<AEKey> keys) {
            int count = 0;
            Set<AEKey> unique = new LinkedHashSet<>(keys);
            for (AEKey key : unique) {
                if (isBookmarked(key)) {
                    count++;
                }
            }
            return count;
        }

        private static ToggleResult toggleBookmark(AEKey key) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return ToggleResult.UNSUPPORTED;
            BookmarkAccess acc = resolveBookmarkAccess(runtime);
            if (acc == null) return ToggleResult.UNSUPPORTED;
            var typed = toTyped(runtime.getIngredientManager(), key);
            if (typed == null) return ToggleResult.UNSUPPORTED;

            if (acc.bookmarkList() != null && acc.bookmarkFactory() != null && acc.createBookmark() != null) {
                try {
                    Object bookmark = acc.createBookmark().invoke(acc.bookmarkFactory(), typed);
                    if (bookmark != null) {
                        boolean present = acc.containsBookmark() != null
                                && Boolean.TRUE.equals(acc.containsBookmark().invoke(acc.bookmarkList(), bookmark));
                        if (present && acc.removeBookmark() != null) {
                            if (Boolean.TRUE.equals(acc.removeBookmark().invoke(acc.bookmarkList(), bookmark))) {
                                invalidateBookmarkCache();
                                return ToggleResult.REMOVED;
                            }
                        } else if (!present && acc.addBookmark() != null) {
                            if (Boolean.TRUE.equals(acc.addBookmark().invoke(acc.bookmarkList(), bookmark))) {
                                ensureBookmarkOverlayVisible(acc.overlay(), true);
                                invalidateBookmarkCache();
                                return ToggleResult.ADDED;
                            }
                        }
                    }
                } catch (Throwable ignored) {}
            }
            if (acc.directAddMethod() != null) {
                try {
                    acc.directAddMethod().invoke(acc.overlay(), typed);
                    ensureBookmarkOverlayVisible(acc.overlay(), true);
                    invalidateBookmarkCache();
                    return ToggleResult.ADDED;
                } catch (Throwable ignored) {}
            }
            return ToggleResult.UNSUPPORTED;
        }

        private static BookmarkBatchResult bookmarkKeysDetailed(List<AEKey> keys) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return new BookmarkBatchResult(0, 0, keys.size());
            BookmarkAccess acc = resolveBookmarkAccess(runtime);
            if (acc == null) return new BookmarkBatchResult(0, 0, keys.size());

            var mgr = runtime.getIngredientManager();
            int newlyAdded = 0;
            int alreadyPresent = 0;
            int unsupported = 0;
            Set<AEKey> unique = new LinkedHashSet<>(keys);

            for (AEKey key : unique) {
                var typed = toTyped(mgr, key);
                if (typed == null) {
                    unsupported++;
                    continue;
                }
                if (acc.bookmarkList() != null && acc.bookmarkFactory() != null
                        && acc.createBookmark() != null && acc.addBookmark() != null) {
                    try {
                        Object bookmark = acc.createBookmark().invoke(acc.bookmarkFactory(), typed);
                        if (bookmark != null) {
                            boolean already = acc.containsBookmark() != null
                                    && Boolean.TRUE.equals(acc.containsBookmark().invoke(acc.bookmarkList(), bookmark));
                            if (already) {
                                alreadyPresent++;
                                continue;
                            }
                            if (Boolean.TRUE.equals(acc.addBookmark().invoke(acc.bookmarkList(), bookmark))) {
                                newlyAdded++;
                                continue;
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                if (acc.directAddMethod() != null) {
                    try {
                        acc.directAddMethod().invoke(acc.overlay(), typed);
                        newlyAdded++;
                        continue;
                    } catch (Throwable ignored) {}
                }
                unsupported++;
            }
            if (newlyAdded > 0 || alreadyPresent > 0) {
                ensureBookmarkOverlayVisible(acc.overlay(), true);
                invalidateBookmarkCache();
            }
            return new BookmarkBatchResult(newlyAdded, alreadyPresent, unsupported);
        }

        private static BookmarkRemoveResult removeBookmarks(List<AEKey> keys) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return new BookmarkRemoveResult(0, 0, keys.size());
            BookmarkAccess acc = resolveBookmarkAccess(runtime);
            if (acc == null || acc.bookmarkList() == null || acc.bookmarkFactory() == null
                    || acc.createBookmark() == null || acc.removeBookmark() == null) {
                return new BookmarkRemoveResult(0, 0, keys.size());
            }
            var mgr = runtime.getIngredientManager();
            int removed = 0;
            int notPresent = 0;
            int unsupported = 0;
            Set<AEKey> unique = new LinkedHashSet<>(keys);
            for (AEKey key : unique) {
                var typed = toTyped(mgr, key);
                if (typed == null) {
                    unsupported++;
                    continue;
                }
                try {
                    Object bookmark = acc.createBookmark().invoke(acc.bookmarkFactory(), typed);
                    if (bookmark == null) {
                        unsupported++;
                        continue;
                    }
                    if (Boolean.TRUE.equals(acc.removeBookmark().invoke(acc.bookmarkList(), bookmark))) {
                        removed++;
                    } else {
                        notPresent++;
                    }
                } catch (Throwable ignored) {
                    unsupported++;
                }
            }
            if (removed > 0) {
                invalidateBookmarkCache();
            }
            return new BookmarkRemoveResult(removed, notPresent, unsupported);
        }

        private static boolean ensureOverlaysVisible(boolean enableBookmarks) {
            mezz.jei.api.runtime.IJeiRuntime runtime = com.dianzhong.lunyi.compat.jei.JeiRuntimeHolder.get();
            if (runtime == null) return false;
            return ensureBookmarkOverlayVisible(runtime.getBookmarkOverlay(), enableBookmarks);
        }

        private static boolean ensureBookmarkOverlayVisible(@Nullable Object overlay, boolean enableBookmarks) {
            if (overlay == null) return false;
            try {
                Field f = overlay.getClass().getDeclaredField("toggleState");
                f.setAccessible(true);
                Object toggleState = f.get(overlay);
                if (toggleState == null) return false;
                boolean changed = false;
                try {
                    Method isOverlay = toggleState.getClass().getMethod("isOverlayEnabled");
                    if (Boolean.FALSE.equals(isOverlay.invoke(toggleState))) {
                        toggleState.getClass().getMethod("setOverlayEnabled", boolean.class).invoke(toggleState, true);
                        changed = true;
                    }
                } catch (Throwable ignored) {}
                if (enableBookmarks) {
                    try {
                        Method isBm = toggleState.getClass().getMethod("isBookmarkEnabled");
                        if (Boolean.FALSE.equals(isBm.invoke(toggleState))) {
                            toggleState.getClass().getMethod("setBookmarkEnabled", boolean.class).invoke(toggleState, true);
                            changed = true;
                        }
                    } catch (Throwable ignored) {}
                }
                return changed;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @SuppressWarnings({"deprecation", "unchecked"})
        private static @Nullable mezz.jei.api.ingredients.ITypedIngredient<?> toTyped(
                mezz.jei.api.runtime.IIngredientManager mgr, AEKey key) {
            if (key instanceof AEItemKey itemKey) {
                return mgr.createTypedIngredient(mezz.jei.api.constants.VanillaTypes.ITEM_STACK, itemKey.toStack())
                        .orElse(null);
            }
            if (key instanceof AEFluidKey fluidKey) {
                return mgr.createTypedIngredient(fluidKey.toStack(1000)).orElse(null);
            }
            // 软兼容 MekanismKey（Applied Mekanistics 化学品）等其他 AEKey 类型
            try {
                Method getStack = key.getClass().getMethod("getStack");
                Object nativeStack = getStack.invoke(key);
                if (nativeStack != null) {
                    return mgr.createTypedIngredient(nativeStack).orElse(null);
                }
            } catch (Throwable ignored) {}
            return null;
        }
    }
}
