package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralResearchData;
import com.dianzhong.lunyi.compat.CreatIdCompat;
import com.dianzhong.lunyi.compat.ae2.planner.Ae2EntropyPatterns;
import com.dianzhong.lunyi.compat.ae2.planner.Ae2csGrowthPatterns;
import com.dianzhong.lunyi.network.AstralJeiRecipesPayload;
import com.dianzhong.lunyi.recipe.ResearchLockedShapedRecipe;
import com.dianzhong.lunyi.registry.ModItems;

import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IIngredientManager;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端星渊仪 JEI 配方同步与动态注入管理器。
 * <p>
 * 解决两类时序与环境问题：
 * <ol>
 *   <li>单机/局域网主机：JEI 的 {@code registerRecipes} 常早于 {@code ServerStartedEvent} 中 {@code creat-id}
 *       完成配方索引扫描；本类在 {@code onRuntimeAvailable} 与客户端 tick 里检测索引就绪后动态注入 JEI。</li>
 *   <li>多人联机远程客户端：服务端通过 {@link AstralJeiRecipesPayload} 发送 GZIP 压缩字节分片，
 *       客户端重组解压后动态注册进 JEI。</li>
 * </ol>
 */
public final class AstralJeiSync {
    private static volatile IJeiRuntime activeRuntime;
    private static volatile IIngredientManager ingredientManager;

    private static List<AstralJeiRecipe> cachedMultiblock = List.of();
    private static List<AstralJeiRecipe> cachedNormal = List.of();
    private static boolean hasCache;
    private static boolean hasCreatIdSnapshot;
    private static long lastCreatIdRevision = -1L;
    private static boolean fromRemotePayload;

    private static boolean registeredDuringPluginInit;
    private static IJeiRuntime pushedRuntime;
    private static List<AstralJeiRecipe> pushedMultiblock = List.of();
    private static List<AstralJeiRecipe> pushedNormal = List.of();

    private static int activeStreamId = -1;
    private static byte[][] streamChunks;
    private static int receivedChunks;
    private static int tickCooldown;

    private static MultiblockStructureJeiCategory.StructureRecipe prismMultiblockRecipe;
    private static final Map<RecipeType<?>, List<?>> hiddenStargateRecipes = new LinkedHashMap<>();
    private static boolean prismBuilderIngredientHidden;
    private static Boolean lastAppliedStargateUnlocked;

    private AstralJeiSync() {}

    public static void setPrismMultiblockRecipe(MultiblockStructureJeiCategory.StructureRecipe recipe) {
        prismMultiblockRecipe = recipe;
    }

    public static void setIngredientManager(IIngredientManager manager) {
        if (manager != null) {
            ingredientManager = manager;
        }
    }

    /**
     * 供 {@link JeiFallbackPlugin#registerRecipes} 调用：如果此时配方已就绪则直接返回，
     * 否则返回空列表，待索引完成或联机数据包到达后由 {@link #tryPopulateAndPush()} 动态补注入。
     */
    public static List<AstralJeiRecipe> initialRecipes(boolean multiblock) {
        if (!fromRemotePayload && !hasCreatIdSnapshot && CreatIdCompat.usable()) {
            loadFromSplit(AstralJeiRecipe.split(CreatIdCompat.exportAll()), false);
            hasCreatIdSnapshot = true;
            lastCreatIdRevision = CreatIdCompat.revision();
        } else if (!hasCache && !fromRemotePayload) {
            List<AstralJeiRecipe> extras = collectExtraNormalRecipes();
            if (!extras.isEmpty()) {
                loadFromSplit(new AstralJeiRecipe.SplitResult(List.of(), extras), false);
            }
        }
        if (!hasCache) {
            return List.of();
        }
        registeredDuringPluginInit = true;
        return multiblock ? cachedMultiblock : cachedNormal;
    }

    public static void onRuntimeAvailable(IJeiRuntime runtime) {
        activeRuntime = runtime;
        AstralJeiCategory.invalidateTitleCache();
        if (runtime != null) {
            ingredientManager = runtime.getIngredientManager();
        }
        if (registeredDuringPluginInit) {
            pushedRuntime = runtime;
            pushedMultiblock = cachedMultiblock;
            pushedNormal = cachedNormal;
            registeredDuringPluginInit = false;
            ae2lunyi.LOGGER.info("Astral JEI categories initialized: {} multiblock, {} normal recipes",
                    pushedMultiblock.size(), pushedNormal.size());
            syncResearchVisibility(true);
            return;
        }
        tryPopulateAndPush();
        syncResearchVisibility(true);
    }

    public static void onRuntimeUnavailable() {
        activeRuntime = null;
        pushedRuntime = null;
        pushedMultiblock = List.of();
        pushedNormal = List.of();
        registeredDuringPluginInit = false;
        hiddenStargateRecipes.clear();
        prismBuilderIngredientHidden = false;
        lastAppliedStargateUnlocked = null;
        AstralJeiCategory.invalidateTitleCache();
        if (!fromRemotePayload) {
            // /reload 重建 JEI 运行时时丢弃本地旧缓存，以便重新读取 creat-id 最新索引
            hasCache = false;
            hasCreatIdSnapshot = false;
            lastCreatIdRevision = -1L;
            cachedMultiblock = List.of();
            cachedNormal = List.of();
        }
    }

    /** 客户端每 tick 轻量轮询（已推送后直接 O(1) 返回）。 */
    public static void clientTick() {
        IJeiRuntime runtime = activeRuntime;
        if (runtime == null) {
            return;
        }
        boolean waitingForCreatId = !fromRemotePayload && (!hasCreatIdSnapshot
                || (CreatIdCompat.usable() && CreatIdCompat.revision() != lastCreatIdRevision));
        if (pushedRuntime == runtime && !waitingForCreatId) {
            return;
        }
        if (++tickCooldown < 10) {
            return;
        }
        tickCooldown = 0;
        tryPopulateAndPush();
    }

    /** 接收服务端发来的 GZIP 压缩字节分片（仅多人联机远程客户端）。 */
    public static void acceptPayload(AstralJeiRecipesPayload payload) {
        if (payload == null || payload.totalChunks() <= 0 || payload.totalChunks() > 4096) {
            return;
        }
        int idx = payload.chunkIndex();
        if (idx < 0 || idx >= payload.totalChunks()) {
            return;
        }
        if (payload.streamId() != activeStreamId || streamChunks == null
                || streamChunks.length != payload.totalChunks()) {
            activeStreamId = payload.streamId();
            streamChunks = new byte[payload.totalChunks()][];
            receivedChunks = 0;
        }
        if (streamChunks[idx] == null) {
            receivedChunks++;
        }
        streamChunks[idx] = payload.data();

        if (receivedChunks >= streamChunks.length) {
            byte[][] finished = streamChunks;
            streamChunks = null;
            receivedChunks = 0;
            try {
                ByteArrayOutputStream merged = new ByteArrayOutputStream();
                for (byte[] part : finished) {
                    if (part != null && part.length > 0) {
                        merged.write(part);
                    }
                }
                AstralJeiRecipe.SplitResult split = AstralJeiRecipesPayload.decompress(merged.toByteArray());
                loadFromSplit(split, true);
                pushToActiveRuntime(true);
            } catch (Throwable t) {
                ae2lunyi.LOGGER.warn("Failed to decompress Astral JEI recipe sync stream", t);
            }
        }
    }

    /** 退出世界 / 断开连接时清空全部状态。 */
    public static void clear() {
        activeStreamId = -1;
        streamChunks = null;
        receivedChunks = 0;
        cachedMultiblock = List.of();
        cachedNormal = List.of();
        hasCache = false;
        hasCreatIdSnapshot = false;
        lastCreatIdRevision = -1L;
        fromRemotePayload = false;
        registeredDuringPluginInit = false;
        pushedRuntime = null;
        pushedMultiblock = List.of();
        pushedNormal = List.of();
        hiddenStargateRecipes.clear();
        prismBuilderIngredientHidden = false;
        lastAppliedStargateUnlocked = null;
        tickCooldown = 0;
        AstralJeiCategory.invalidateTitleCache();
    }

    /**
     * 根据当前客户端「星门跃迁」研究解锁状态，实时在 JEI 全分类中隐藏或恢复星霓穹仪相关条目与配方
     * （覆盖原版工作台、机械动力自动合成、星渊仪普通/多方块配方及多方块结构预览等所有外部模组分类）。
     */
    public static void syncResearchVisibility() {
        syncResearchVisibility(false);
    }

    private static void syncResearchVisibility(boolean force) {
        IJeiRuntime runtime = activeRuntime;
        if (runtime == null) {
            return;
        }
        boolean unlocked = AstralResearchData.isClientStargateUnlocked();
        if (!force && lastAppliedStargateUnlocked != null && lastAppliedStargateUnlocked == unlocked) {
            return;
        }
        try {
            IRecipeManager recipeManager = runtime.getRecipeManager();
            IIngredientManager ingManager = runtime.getIngredientManager();
            ItemStack prismBuilder = ModItems.PRISM_BUILDER.isBound()
                    ? new ItemStack(ModItems.PRISM_BUILDER.get())
                    : ItemStack.EMPTY;
            IFocus<ItemStack> outputFocus = !prismBuilder.isEmpty()
                    ? runtime.getJeiHelpers().getFocusFactory()
                            .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, prismBuilder)
                    : null;

            if (!unlocked) {
                // 先在全部分类中隐藏所有产出 prism_builder 的配方（含机械动力自动合成、原版合成等外部模组）
                if (outputFocus != null) {
                    recipeManager.createRecipeCategoryLookup()
                            .includeHidden()
                            .limitFocus(List.of(outputFocus))
                            .get()
                            .forEach(cat -> hideCategoryByFocus(recipeManager, cat.getRecipeType(), outputFocus));
                }
                List<RecipeHolder<CraftingRecipe>> toHideCrafting = recipeManager
                        .createRecipeLookup(RecipeTypes.CRAFTING)
                        .includeHidden()
                        .get()
                        .filter(AstralJeiSync::isStargateLockedCraftingRecipe)
                        .toList();
                if (!toHideCrafting.isEmpty()) {
                    recordAndHide(recipeManager, RecipeTypes.CRAFTING, toHideCrafting);
                }
                if (prismMultiblockRecipe != null) {
                    recordAndHide(recipeManager, MultiblockStructureJeiCategory.TYPE, List.of(prismMultiblockRecipe));
                }
                hideStargateAstralRecipes(recipeManager);

                if (!prismBuilderIngredientHidden && !prismBuilder.isEmpty()) {
                    ingManager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, List.of(prismBuilder));
                    prismBuilderIngredientHidden = true;
                }
            } else {
                if (prismBuilderIngredientHidden && !prismBuilder.isEmpty()) {
                    ingManager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, List.of(prismBuilder));
                    prismBuilderIngredientHidden = false;
                }
                for (var entry : hiddenStargateRecipes.entrySet()) {
                    unhideTyped(recipeManager, entry.getKey(), entry.getValue());
                }
                hiddenStargateRecipes.clear();
                // 兜底：对全部分类中可能仍处于隐藏状态的 prism_builder 配方统一恢复
                if (outputFocus != null) {
                    recipeManager.createRecipeCategoryLookup()
                            .includeHidden()
                            .limitFocus(List.of(outputFocus))
                            .get()
                            .forEach(cat -> unhideCategoryByFocus(recipeManager, cat.getRecipeType(), outputFocus));
                }
                if (prismMultiblockRecipe != null) {
                    recipeManager.unhideRecipes(MultiblockStructureJeiCategory.TYPE, List.of(prismMultiblockRecipe));
                }
            }
            lastAppliedStargateUnlocked = unlocked;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to sync Stargate Warp JEI visibility", t);
        }
    }

    private static <T> void hideCategoryByFocus(IRecipeManager manager, RecipeType<T> type, IFocus<ItemStack> focus) {
        List<T> matched = manager.createRecipeLookup(type)
                .limitFocus(List.of(focus))
                .includeHidden()
                .get()
                .toList();
        if (!matched.isEmpty()) {
            recordAndHide(manager, type, matched);
        }
    }

    private static <T> void unhideCategoryByFocus(IRecipeManager manager, RecipeType<T> type, IFocus<ItemStack> focus) {
        List<T> matched = manager.createRecipeLookup(type)
                .limitFocus(List.of(focus))
                .includeHidden()
                .get()
                .toList();
        if (!matched.isEmpty()) {
            manager.unhideRecipes(type, matched);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void recordAndHide(IRecipeManager manager, RecipeType<T> type, List<T> recipes) {
        manager.hideRecipes(type, recipes);
        List<T> existing = (List<T>) hiddenStargateRecipes.get(type);
        if (existing == null) {
            hiddenStargateRecipes.put(type, new ArrayList<>(recipes));
        } else {
            for (T r : recipes) {
                if (!existing.contains(r)) {
                    existing.add(r);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void unhideTyped(IRecipeManager manager, RecipeType<T> type, List<?> recipes) {
        if (recipes != null && !recipes.isEmpty()) {
            manager.unhideRecipes(type, (List<T>) recipes);
        }
    }

    private static void hideStargateAstralRecipes(IRecipeManager recipeManager) {
        List<AstralJeiRecipe> lockedNormal = pushedNormal.stream()
                .filter(AstralJeiSync::outputsPrismBuilder)
                .toList();
        if (!lockedNormal.isEmpty()) {
            recordAndHide(recipeManager, AstralJeiCategory.NORMAL_TYPE, lockedNormal);
        }
        List<AstralJeiRecipe> lockedMultiblock = pushedMultiblock.stream()
                .filter(AstralJeiSync::outputsPrismBuilder)
                .toList();
        if (!lockedMultiblock.isEmpty()) {
            recordAndHide(recipeManager, AstralJeiCategory.MULTIBLOCK_TYPE, lockedMultiblock);
        }
    }

    private static boolean isStargateLockedCraftingRecipe(RecipeHolder<CraftingRecipe> holder) {
        if (holder == null) {
            return false;
        }
        if (holder.value() instanceof ResearchLockedShapedRecipe locked
                && AstralResearchData.RESEARCH_STARGATE_WARP.equals(locked.researchId())) {
            return true;
        }
        return AstralResearchData.PRISM_BUILDER_ID.equals(holder.id());
    }

    private static boolean outputsPrismBuilder(AstralJeiRecipe recipe) {
        if (recipe == null) {
            return false;
        }
        String target = AstralResearchData.PRISM_BUILDER_ID.toString();
        for (var out : recipe.outputs()) {
            if (target.equals(out.id())) {
                return true;
            }
        }
        return false;
    }

    private static void tryPopulateAndPush() {
        if (!fromRemotePayload && CreatIdCompat.usable()
                && (!hasCreatIdSnapshot || CreatIdCompat.revision() != lastCreatIdRevision)) {
            loadFromSplit(AstralJeiRecipe.split(CreatIdCompat.exportAll()), false);
            hasCreatIdSnapshot = true;
            lastCreatIdRevision = CreatIdCompat.revision();
            pushToActiveRuntime(true);
            return;
        }
        if (!hasCache && !fromRemotePayload) {
            List<AstralJeiRecipe> extras = collectExtraNormalRecipes();
            if (!extras.isEmpty()) {
                loadFromSplit(new AstralJeiRecipe.SplitResult(List.of(), extras), false);
            } else {
                return;
            }
        }
        if (hasCache) {
            pushToActiveRuntime(false);
        }
    }

    private static void loadFromSplit(AstralJeiRecipe.SplitResult split, boolean remote) {
        IIngredientManager manager = activeRuntime != null
                ? activeRuntime.getIngredientManager()
                : ingredientManager;
        cachedMultiblock = filterDisplayable(split.multiblock(), manager);
        cachedNormal = filterDisplayable(
                appendAe2csGrowthRecipes(expandCombBlockCentrifugeRecipes(split.normal())), manager);
        hasCache = true;
        fromRemotePayload = remote;
    }

    /** 将 AE2 Crystal Science 晶体催生仓与 AE2 熵变机械臂配方合并进星渊仪普通配方列表。 */
    static List<AstralJeiRecipe> appendAe2csGrowthRecipes(List<AstralJeiRecipe> normal) {
        return appendExtraRecipes(normal, collectExtraNormalRecipes());
    }

    private static List<AstralJeiRecipe> collectExtraNormalRecipes() {
        List<AstralJeiRecipe> ae2cs = Ae2csGrowthPatterns.collectJeiRecipes();
        List<AstralJeiRecipe> entropy = List.of();
        try {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.level != null) {
                entropy = Ae2EntropyPatterns.collectJeiRecipes(mc.level);
            }
        } catch (Throwable ignored) {
            // 无客户端运行时（如单元测试）跳过
        }
        return appendExtraRecipes(ae2cs, entropy);
    }

    static List<AstralJeiRecipe> appendExtraRecipes(List<AstralJeiRecipe> base, List<AstralJeiRecipe> extra) {
        if (extra == null || extra.isEmpty()) {
            return base;
        }
        List<AstralJeiRecipe> merged = new ArrayList<>(base.size() + extra.size());
        java.util.Set<String> seen = new java.util.HashSet<>(base.size() + extra.size());
        for (AstralJeiRecipe recipe : base) {
            if (seen.add(recipe.id())) {
                merged.add(recipe);
            }
        }
        for (AstralJeiRecipe recipe : extra) {
            if (seen.add(recipe.id())) {
                merged.add(recipe);
            }
        }
        return List.copyOf(merged);
    }

    /**
     * 为丰产蜜蜂单蜜脾离心机配方自动衍生对应的「蜜脾块 → 4× 产物」加热离心机配方，
     * 与 {@code ProductiveBeesCentrifugePatterns} 的 4 倍执行规则和 JEI 加热离心机一致。
     */
    private static List<AstralJeiRecipe> expandCombBlockCentrifugeRecipes(List<AstralJeiRecipe> normal) {
        if (normal.isEmpty()) {
            return normal;
        }
        List<AstralJeiRecipe> expanded = new ArrayList<>(normal.size() + 256);
        for (AstralJeiRecipe recipe : normal) {
            expanded.add(recipe);
            if (!"productivebees:centrifuge".equals(recipe.type()) || recipe.inputs().size() != 1) {
                continue;
            }
            var slot = recipe.inputs().getFirst();
            if (slot.ids().size() != 1 || slot.amount() != 1L) {
                continue;
            }
            String blockId = AstralJeiCategory.singleCombToBlockId(slot.ids().getFirst());
            if (blockId == null) {
                continue;
            }
            List<AstralJeiRecipe.OutputEntry> scaledOutputs = new ArrayList<>(recipe.outputs().size());
            for (var out : recipe.outputs()) {
                long scaled = out.amount() > Long.MAX_VALUE / 4L ? Long.MAX_VALUE : out.amount() * 4L;
                scaledOutputs.add(new AstralJeiRecipe.OutputEntry(out.id(), scaled));
            }
            expanded.add(new AstralJeiRecipe(
                    recipe.id() + AstralJeiCategory.COMB_BLOCK_SUFFIX,
                    "productivebees:block_centrifuge",
                    List.of(new AstralJeiRecipe.SlotEntry(List.of(blockId), 1L)),
                    List.copyOf(scaledOutputs),
                    false));
        }
        return expanded;
    }

    private static List<AstralJeiRecipe> filterDisplayable(List<AstralJeiRecipe> source,
                                                           IIngredientManager manager) {
        if (source.isEmpty()) {
            return List.of();
        }
        List<AstralJeiRecipe> out = new ArrayList<>(source.size());
        for (AstralJeiRecipe recipe : source) {
            if (AstralJeiCategory.isDisplayable(recipe, manager)) {
                out.add(recipe);
            }
        }
        return List.copyOf(out);
    }

    private static void pushToActiveRuntime(boolean replaceExisting) {
        IJeiRuntime runtime = activeRuntime;
        if (runtime == null || !hasCache) {
            return;
        }
        if (!replaceExisting && pushedRuntime == runtime) {
            return;
        }
        try {
            IRecipeManager manager = runtime.getRecipeManager();
            boolean sameRuntime = pushedRuntime == runtime;
            syncCategoryRecipes(manager, AstralJeiCategory.MULTIBLOCK_TYPE, pushedMultiblock, cachedMultiblock, sameRuntime);
            syncCategoryRecipes(manager, AstralJeiCategory.NORMAL_TYPE, pushedNormal, cachedNormal, sameRuntime);
            pushedRuntime = runtime;
            pushedMultiblock = cachedMultiblock;
            pushedNormal = cachedNormal;
            if (!AstralResearchData.isClientStargateUnlocked()) {
                hideStargateAstralRecipes(manager);
            }
            ae2lunyi.LOGGER.info("Astral JEI categories populated: {} multiblock, {} normal recipes (remote={})",
                    pushedMultiblock.size(), pushedNormal.size(), fromRemotePayload);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to dynamically populate Astral JEI recipes", t);
        }
    }

    /**
     * 增量同步 JEI 分类中的星渊仪配方：
     * {@link AstralJeiRecipe} 为值相等 {@code record}，若先全量 {@code hideRecipes} 再 {@code addRecipes}，
     * 所有未变化的配方会因命中 JEI 的隐藏集合而永久消失。改为只隐藏失效/旧版条目、只追加并解除隐藏新增/变更条目。
     */
    static void syncCategoryRecipes(
            IRecipeManager manager,
            RecipeType<AstralJeiRecipe> type,
            List<AstralJeiRecipe> previous,
            List<AstralJeiRecipe> next,
            boolean sameRuntime
    ) {
        if (!sameRuntime) {
            if (!next.isEmpty()) {
                manager.addRecipes(type, next);
            }
            return;
        }
        java.util.Set<AstralJeiRecipe> nextSet = new java.util.HashSet<>(next);
        java.util.Set<AstralJeiRecipe> prevSet = new java.util.HashSet<>(previous);
        List<AstralJeiRecipe> toHide = new ArrayList<>();
        for (AstralJeiRecipe oldRecipe : previous) {
            if (!nextSet.contains(oldRecipe)) {
                toHide.add(oldRecipe);
            }
        }
        if (!toHide.isEmpty()) {
            manager.hideRecipes(type, toHide);
        }
        List<AstralJeiRecipe> toAdd = new ArrayList<>();
        for (AstralJeiRecipe newRecipe : next) {
            if (!prevSet.contains(newRecipe)) {
                toAdd.add(newRecipe);
            }
        }
        if (!toAdd.isEmpty()) {
            manager.addRecipes(type, toAdd);
            manager.unhideRecipes(type, toAdd);
        }
    }
}
