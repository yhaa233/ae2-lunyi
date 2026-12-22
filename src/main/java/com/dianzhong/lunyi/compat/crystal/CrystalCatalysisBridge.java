package com.dianzhong.lunyi.compat.crystal;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralCatalysisData;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 水晶催化（免水、免闪电）支持表与 AE2 闪电科技（{@code ae2lt}）动态反射桥。
 * <p>
 * <ul>
 *   <li>内置覆盖原版紫水晶块、AE2 赛特斯石英块 / 福鲁伊克斯块、AE2LT 过载水晶块、Just Dire Things 时间水晶块、
 *       ExtendedAE 恩特罗块、NeoEcoAE 盈能水晶块 / 盈能福鲁伊克斯块、AppGen 余烬块、Oritech 通量石块及 AE2CS 各类水晶块；</li>
 *   <li>安装 {@code ae2lt} 时，同时从服务端/客户端 {@link RecipeManager} 动态读取 {@code ae2lt:crystal_catalyzer}
 *       中所有非母岩（水晶块 → 水晶）模式配方，自动兼容整合包魔改与新增附属水晶块；</li>
 *   <li>无编译期强依赖，缺失可选模组时安全按注册表存在性过滤。</li>
 * </ul>
 */
public final class CrystalCatalysisBridge {
    public record CatalysisPair(String blockItemId, String crystalItemId) {}

    public record ParsedCrystalBlock(
            String blockItemId,
            String crystalItemId,
            String displayName
    ) {}

    private static final ResourceLocation AE2LT_CATALYZER_TYPE_ID =
            ResourceLocation.fromNamespaceAndPath("ae2lt", "crystal_catalyzer");
    private static final String AE2LT_CATALYZER_RECIPE_CLASS =
            "com.moakiee.ae2lt.machine.crystalcatalyzer.recipe.CrystalCatalyzerRecipe";
    private static final String AE2LT_HARVEST_OUTPUT_CLASS =
            "com.moakiee.ae2lt.machine.crystalcatalyzer.recipe.CrystalHarvestOutput";

    /** 内置水晶块 → 对应水晶映射（对齐 AE2LT 水晶催化器支持清单及常见母岩衍生水晶块）。 */
    private static final Map<String, String> BUILTIN_PAIRS = buildBuiltinPairs();

    private static volatile @Nullable RecipeManager cachedManager;
    private static volatile Map<String, String> cachedDynamicPairs = Map.of();

    private CrystalCatalysisBridge() {}

    private static Map<String, String> buildBuiltinPairs() {
        Map<String, String> map = new LinkedHashMap<>();
        // AE2 本体
        map.put("ae2:quartz_block", "ae2:certus_quartz_crystal");
        map.put("ae2:fluix_block", "ae2:fluix_crystal");
        // AE2 物质聚合（默认产出奇点，可在星渊仪内切换物质球）
        map.put(AstralCatalysisData.ITEM_CONDENSER, AstralCatalysisData.ITEM_SINGULARITY);
        // 原版紫水晶
        map.put("minecraft:amethyst_block", "minecraft:amethyst_shard");
        // AE2 闪电科技
        map.put("ae2lt:overload_crystal_block", "ae2lt:overload_crystal");
        // Just Dire Things 时间水晶
        map.put("justdirethings:time_crystal_block", "justdirethings:time_crystal");
        // ExtendedAE 恩特罗水晶
        map.put("extendedae:entro_block", "extendedae:entro_crystal");
        // NeoEcoAE 盈能水晶
        map.put("neoecoae:energized_crystal_block", "neoecoae:energized_crystal");
        map.put("neoecoae:energized_fluix_crystal_block", "neoecoae:energized_fluix_crystal");
        // Applied Generators 余烬水晶
        map.put("appgen:ember_block", "appgen:ember_crystal");
        // Oritech 通量石
        map.put("oritech:fluxite_block", "oritech:fluxite");
        // AE2 Crystal Science 水晶块
        map.put("ae2cs:ender_quartz_block", "ae2cs:ender_quartz_crystal");
        map.put("ae2cs:link_crystal_block", "ae2cs:link_crystal");
        map.put("ae2cs:meteor_crystal_block", "ae2cs:meteor_crystal");
        map.put("ae2cs:quantum_crystal_block", "ae2cs:quantum_crystal");
        map.put("ae2cs:redstone_crystal_block", "ae2cs:redstone_crystal");
        map.put("ae2cs:resonating_crystal_block", "ae2cs:resonating_crystal");
        map.put("ae2cs:irradiated_crystal_block", "ae2cs:irradiated_crystal");
        map.put("ae2cs:rose_quartz_block", "ae2cs:rose_quartz_crystal");
        map.put("ae2cs:charged_certus_quartz_block", "ae2:charged_certus_quartz_crystal");
        return Map.copyOf(map);
    }

    public static void clearCaches() {
        cachedManager = null;
        cachedDynamicPairs = Map.of();
    }

    /** 只要当前整合包中存在任意一种可催化水晶块（原版紫水晶块默认即存在），催化模块即可用。 */
    public static boolean isAvailable() {
        for (var entry : BUILTIN_PAIRS.entrySet()) {
            if (itemExists(entry.getKey()) && itemExists(entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** 检查 AE2 闪电科技（{@code ae2lt}）与闪电坍缩矩阵物品是否可用。 */
    public static boolean isAe2ltLoaded() {
        return ModList.get() != null
                && ModList.get().isLoaded("ae2lt")
                && itemExists(AstralCatalysisData.ITEM_COLLAPSE_MATRIX);
    }

    /** 检查 AE2 催生器（{@code ae2:growth_accelerator}）是否注册。 */
    public static boolean isAcceleratorPresent() {
        return itemExists(AstralCatalysisData.ITEM_ACCELERATOR);
    }

    /** 判断方块 ID 是否为支持奇点/物质球切换的 AE2 物质聚合器。 */
    public static boolean isMatterCondenser(@Nullable String blockItemId) {
        return AstralCatalysisData.ITEM_CONDENSER.equals(blockItemId);
    }

    /** 当前环境中物质聚合器是否同时存在奇点与物质球两种可切换产物。 */
    public static boolean isMatterCondenserToggleable() {
        return itemExists(AstralCatalysisData.ITEM_CONDENSER)
                && itemExists(AstralCatalysisData.ITEM_SINGULARITY)
                && itemExists(AstralCatalysisData.ITEM_MATTER_BALL);
    }

    /** 判断物品是否为可放入星渊仪催化仓的水晶块或物质聚合器。 */
    public static boolean isAcceptableCrystalBlock(@Nullable Level level, ItemStack stack) {
        return parseCrystalBlock(level, stack) != null;
    }

    /** 解析水晶块，返回块 ID、产出水晶 ID 与显示名；不支持时返回 {@code null}。 */
    @Nullable
    public static ParsedCrystalBlock parseCrystalBlock(@Nullable Level level, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();
        ResourceLocation blockRl = BuiltInRegistries.ITEM.getKey(item);
        if (blockRl == null || item == Items.AIR) {
            return null;
        }
        String blockId = blockRl.toString();
        String crystalId = resolveCrystalId(level, blockId);
        if (crystalId == null || !itemExists(crystalId)) {
            return null;
        }
        return new ParsedCrystalBlock(blockId, crystalId, stack.getHoverName().getString());
    }

    @Nullable
    public static String resolveCrystalId(@Nullable Level level, String blockItemId) {
        if (blockItemId == null || blockItemId.isEmpty()) {
            return null;
        }
        String builtin = BUILTIN_PAIRS.get(blockItemId);
        if (builtin != null && itemExists(builtin)) {
            return builtin;
        }
        if (AstralCatalysisData.ITEM_CONDENSER.equals(blockItemId)
                && itemExists(AstralCatalysisData.ITEM_MATTER_BALL)) {
            return AstralCatalysisData.ITEM_MATTER_BALL;
        }
        if (level != null) {
            Map<String, String> dynamic = dynamicAe2ltPairs(level);
            String found = dynamic.get(blockItemId);
            if (found != null && itemExists(found)) {
                return found;
            }
        }
        return null;
    }

    /** 解析已存入条目对应的产出模板（数量 = 1）。 */
    public static ItemStack resolveCrystalTemplate(@Nullable Level level, AstralCatalysisData.CrystalEntry entry) {
        if (entry == null) {
            return ItemStack.EMPTY;
        }
        if (entry.isMatterCondenser()) {
            String targetId = entry.effectiveOutputId();
            ItemStack st = createItemStack(targetId, 1);
            if (!st.isEmpty()) {
                entry.crystalItemId = targetId;
                return st;
            }
            String fallbackId = entry.outputMatterBall
                    ? AstralCatalysisData.ITEM_SINGULARITY
                    : AstralCatalysisData.ITEM_MATTER_BALL;
            ItemStack fb = createItemStack(fallbackId, 1);
            if (!fb.isEmpty()) {
                entry.crystalItemId = fallbackId;
                return fb;
            }
            return ItemStack.EMPTY;
        }
        if (entry.crystalItemId != null && !entry.crystalItemId.isEmpty()) {
            ItemStack st = createItemStack(entry.crystalItemId, 1);
            if (!st.isEmpty()) {
                return st;
            }
        }
        String resolved = resolveCrystalId(level, entry.blockItemId);
        if (resolved != null) {
            entry.crystalItemId = resolved;
            return createItemStack(resolved, 1);
        }
        return ItemStack.EMPTY;
    }

    /** 根据方块 ID 构造返还给玩家的水晶块物品栈。 */
    public static ItemStack createBlockStack(String blockItemId, int count) {
        return createItemStack(blockItemId, count);
    }

    /** 列出当前环境中所有可用的水晶催化配方（供 JEI 展示使用）。 */
    public static List<CatalysisPair> allSupportedRecipes(@Nullable Level level) {
        Map<String, String> merged = new LinkedHashMap<>();
        for (var entry : BUILTIN_PAIRS.entrySet()) {
            if (itemExists(entry.getKey()) && itemExists(entry.getValue())) {
                merged.put(entry.getKey(), entry.getValue());
            }
        }
        if (level != null) {
            for (var entry : dynamicAe2ltPairs(level).entrySet()) {
                if (itemExists(entry.getKey()) && itemExists(entry.getValue())) {
                    merged.putIfAbsent(entry.getKey(), entry.getValue());
                }
            }
        }
        List<CatalysisPair> list = new ArrayList<>(merged.size() + 1);
        for (var entry : merged.entrySet()) {
            list.add(new CatalysisPair(entry.getKey(), entry.getValue()));
            if (AstralCatalysisData.ITEM_CONDENSER.equals(entry.getKey())
                    && !AstralCatalysisData.ITEM_MATTER_BALL.equals(entry.getValue())
                    && itemExists(AstralCatalysisData.ITEM_MATTER_BALL)) {
                list.add(new CatalysisPair(AstralCatalysisData.ITEM_CONDENSER, AstralCatalysisData.ITEM_MATTER_BALL));
            }
        }
        if (!merged.containsKey(AstralCatalysisData.ITEM_CONDENSER)
                && itemExists(AstralCatalysisData.ITEM_CONDENSER)
                && itemExists(AstralCatalysisData.ITEM_MATTER_BALL)) {
            list.add(new CatalysisPair(AstralCatalysisData.ITEM_CONDENSER, AstralCatalysisData.ITEM_MATTER_BALL));
        }
        return List.copyOf(list);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, String> dynamicAe2ltPairs(Level level) {
        if (ModList.get() == null || !ModList.get().isLoaded("ae2lt")) {
            return Map.of();
        }
        RecipeManager manager = level.getRecipeManager();
        if (manager == null) {
            return Map.of();
        }
        if (cachedManager == manager) {
            return cachedDynamicPairs;
        }
        Map<String, String> found = new LinkedHashMap<>();
        try {
            RecipeType<?> type = BuiltInRegistries.RECIPE_TYPE.get(AE2LT_CATALYZER_TYPE_ID);
            if (type != null) {
                var holders = manager.getAllRecipesFor((RecipeType) type);
                for (Object rawHolder : holders) {
                    if (!(rawHolder instanceof RecipeHolder<?> holder)) {
                        continue;
                    }
                    Object recipe = holder.value();
                    if (!AE2LT_CATALYZER_RECIPE_CLASS.equals(recipe.getClass().getName())) {
                        continue;
                    }
                    extractAe2ltCrystalBlockRecipe(recipe, found);
                }
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to scan AE2LT crystal catalyzer recipes", t);
        }
        cachedDynamicPairs = Map.copyOf(found);
        cachedManager = manager;
        return cachedDynamicPairs;
    }

    private static void extractAe2ltCrystalBlockRecipe(Object recipe, Map<String, String> out) {
        try {
            Class<?> cls = recipe.getClass();
            Method modeMethod = cls.getMethod("mode");
            Object mode = modeMethod.invoke(recipe);
            if (mode == null || !"CRYSTAL".equals(mode.toString())) {
                return;
            }
            Method outputSpecMethod = cls.getMethod("outputSpec");
            Object outputSpec = outputSpecMethod.invoke(recipe);
            if (outputSpec == null || AE2LT_HARVEST_OUTPUT_CLASS.equals(outputSpec.getClass().getName())) {
                // 排除母岩采集类配方（budding / mother_rock），仅收集水晶块催化配方
                return;
            }
            Method outTemplateMethod = cls.getMethod("getOutputTemplate");
            Object rawOut = outTemplateMethod.invoke(recipe);
            if (!(rawOut instanceof ItemStack outStack) || outStack.isEmpty()) {
                return;
            }
            ResourceLocation outRl = BuiltInRegistries.ITEM.getKey(outStack.getItem());
            if (outRl == null || outStack.getItem() == Items.AIR) {
                return;
            }
            Method catalystMethod = cls.getMethod("catalyst");
            Object rawCat = catalystMethod.invoke(recipe);
            if (!(rawCat instanceof Optional<?> opt) || opt.isEmpty() || !(opt.get() instanceof Ingredient ing)) {
                return;
            }
            for (ItemStack catStack : ing.getItems()) {
                if (catStack.isEmpty() || !(catStack.getItem() instanceof BlockItem)) {
                    continue;
                }
                ResourceLocation catRl = BuiltInRegistries.ITEM.getKey(catStack.getItem());
                if (catRl == null) {
                    continue;
                }
                String path = catRl.getPath().toLowerCase(Locale.ROOT);
                if (path.contains("budding") || path.contains("mother_rock")) {
                    continue;
                }
                if (catRl.equals(outRl)) {
                    continue;
                }
                out.putIfAbsent(catRl.toString(), outRl.toString());
            }
        } catch (Throwable ignored) {
            // 忽略不同版本反射差异
        }
    }

    private static ItemStack createItemStack(String itemId, int count) {
        if (itemId == null || itemId.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, Math.min(count, Math.max(1, item.getDefaultMaxStackSize())));
    }

    private static boolean itemExists(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) && BuiltInRegistries.ITEM.get(rl) != Items.AIR;
    }
}
