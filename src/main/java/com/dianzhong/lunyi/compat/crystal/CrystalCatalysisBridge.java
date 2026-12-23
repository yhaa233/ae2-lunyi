package com.dianzhong.lunyi.compat.crystal;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralCatalysisData;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BuddingAmethystBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import org.jetbrains.annotations.Nullable;

/**
 * 水晶催化（免水、免闪电）支持表、AE2 及其附属母岩动态匹配器与 AE2 闪电科技（{@code ae2lt}）动态反射桥。
 * <p>
 * <ul>
 *   <li>内置覆盖原版紫水晶块、AE2 赛特斯石英块 / 福鲁伊克斯块 / 物质聚合器、AE2LT 过载水晶块、
 *       Just Dire Things 时间水晶块、ExtendedAE 恩特罗块、ExtendedAE Plus 晶格块、
 *       NeoEcoAE 盈能水晶块 / 盈能福鲁伊克斯块、NeoEcoPrototype 格雷特水晶块、AppGen 余烬块、
 *       AE2TS 时空/光辉水晶块、AE2 GVT 悖论/引力/反引力块、AppliedAS 星辉福鲁伊克斯/流明水晶块、
 *       Oritech 通量石块及 AE2CS 各类水晶块；</li>
 *   <li>动态扫描 AE2 本体及所有 AE2 附属模组的母岩（{@code budding} / {@code mother_rock} /
 *       {@link BuddingAmethystBlock} 子类）与晶簇（{@code _cluster} / {@link AmethystClusterBlock}），
 *       解析母岩产出的水晶类资源，并结合 {@link RecipeManager} 合成表（2×2 / 3×3 压缩与拆解配方）及同命名空间块命名规则，
 *       自动匹配所有由该类水晶合成的水晶块；</li>
 *   <li>安装 {@code ae2lt} 时，同时从服务端/客户端 {@link RecipeManager} 动态读取 {@code ae2lt:crystal_catalyzer}
 *       中的水晶块配方与母岩采集配方，自动兼容整合包魔改与新增附属水晶块；</li>
 *   <li>无编译期强依赖，客户端与服务端使用同一套注册表 + 配方匹配逻辑，确保 JEI 与催化仓完全一致。</li>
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

    private static final Set<String> KNOWN_AE2_NAMESPACES = Set.of(
            "ae2", "appeng", "extendedae", "extendedae_plus", "advanced_ae",
            "megacells", "neoecoae", "neoecoprototype", "appgen", "appflux",
            "appmek", "appliedas", "data_energistics", "ae2lt", "ae2cs",
            "ae2ts", "ae2_gvt", "ae2omnicells", "ae2ltpp", "ae2mm", "ae2things",
            "bigger_ae2", "apprep", "arseng", "soulplied_energistics", "appex"
    );

    private static final Set<String> NON_AE2_EXCLUDED_NAMESPACES = Set.of(
            "minecraft", "neoforge", "c", "forge", "justdynathings", "geore",
            "farmersdelight", "avaritia_delight", "occultism", "enderio",
            "productivebees", "productivebeesgenesis", "mysticalagriculture",
            "oritech", "oritechthings", "create", "mekanism", "mekanismtools",
            "mekmm", "exdeorum", "allthecompressed", "irons_spellbooks",
            "ars_nouveau", "useless_mod", "logisticsnetworks", "botania",
            "the_bumblezone", "industrialforegoing"
    );

    private static final Set<String> AE2_CORE_DEPENDENCY_IDS = Set.of(
            "ae2", "extendedae", "neoecoae", "ae2lt", "advanced_ae", "megacells"
    );

    private static final String[] MOTHER_ROCK_STRIP_TOKENS = {
            "entropy_increased", "entropy_reduced", "almost_flawless", "fully_dim",
            "flawless", "flawed", "chipped", "damaged", "cracked", "perfect",
            "sparkling", "faded", "lustreless", "fully", "mostly", "half", "hardly",
            "budding", "mother", "rock", "block", "small", "medium", "large", "bud", "cluster"
    };

    /** 内置水晶块 → 对应水晶候选列表（按顺序取第一个实际存在于注册表中的产出 ID）。 */
    private static final Map<String, List<String>> BUILTIN_PAIR_CANDIDATES = buildBuiltinPairCandidates();

    private static volatile @Nullable RecipeManager cachedManager;
    private static volatile Map<String, String> cachedDynamicPairs = Map.of();
    private static volatile @Nullable Map<String, String> cachedRegistryOnlyMotherRockPairs;

    private CrystalCatalysisBridge() {}

    private static Map<String, List<String>> buildBuiltinPairCandidates() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        // AE2 本体
        map.put("ae2:quartz_block", List.of("ae2:certus_quartz_crystal"));
        map.put("ae2:fluix_block", List.of("ae2:fluix_crystal"));
        // AE2 物质聚合（默认产出奇点，可在星渊仪内切换物质球）
        map.put(AstralCatalysisData.ITEM_CONDENSER, List.of(AstralCatalysisData.ITEM_SINGULARITY));
        // 原版紫水晶
        map.put("minecraft:amethyst_block", List.of("minecraft:amethyst_shard"));
        // AE2 闪电科技
        map.put("ae2lt:overload_crystal_block", List.of("ae2lt:overload_crystal"));
        // Just Dire Things 时间水晶
        map.put("justdirethings:time_crystal_block", List.of("justdirethings:time_crystal"));
        // ExtendedAE & ExtendedAE Plus
        map.put("extendedae:entro_block", List.of("extendedae:entro_crystal"));
        map.put("extendedae_plus:lattra_crystal_block", List.of("extendedae_plus:lattra_crystal"));
        // NeoEcoAE & NeoEcoPrototype
        map.put("neoecoae:energized_crystal_block", List.of("neoecoae:energized_crystal"));
        map.put("neoecoae:energized_fluix_crystal_block", List.of("neoecoae:energized_fluix_crystal"));
        map.put("neoecoprototype:grette_crystal_block", List.of("neoecoprototype:grette_crystal"));
        // Applied Generators 余烬水晶
        map.put("appgen:ember_block", List.of("appgen:ember_crystal"));
        // AE2TS 时空/光辉水晶
        map.put("ae2ts:time_crystal_block", List.of("ae2ts:time_crystal"));
        map.put("ae2ts:spatial_crystal_block", List.of("ae2ts:spatial_crystal"));
        map.put("ae2ts:lux_crystal_block", List.of("ae2ts:lux_crystal"));
        // AE2 GVT 悖论 / 引力 / 反引力水晶
        map.put("ae2_gvt:paradox_block", List.of("ae2_gvt:paradox_crystal"));
        map.put("ae2_gvt:gravity_block", List.of("ae2_gvt:gravity_crystal"));
        map.put("ae2_gvt:antigravity_block", List.of("ae2_gvt:antigravity_crystal"));
        // Applied Astral Sorcery
        map.put("appliedas:astral_fluix_block", List.of("appliedas:astral_fluix_crystal"));
        map.put("appliedas:lumen_crystal_block", List.of("appliedas:lumen_crystal"));
        // Data Energistics
        map.put("data_energistics:data_crystal_block", List.of("data_energistics:data_crystal"));
        // Oritech 通量石
        map.put("oritech:fluxite_block", List.of("oritech:fluxite"));
        // AE2 Crystal Science 水晶块（兼容新旧版本的 *_crystal 与 purified_* 物品 ID）
        map.put("ae2cs:ender_quartz_block", List.of("ae2cs:ender_quartz_crystal", "ae2cs:purified_ender_quartz"));
        map.put("ae2cs:link_crystal_block", List.of("ae2cs:link_crystal", "ae2cs:purified_link_crystal"));
        map.put("ae2cs:meteor_crystal_block", List.of("ae2cs:meteor_crystal", "ae2cs:purified_meteor_crystal"));
        map.put("ae2cs:quantum_crystal_block", List.of("ae2cs:quantum_crystal", "ae2cs:purified_quantum_crystal"));
        map.put("ae2cs:redstone_crystal_block", List.of("ae2cs:redstone_crystal", "ae2cs:purified_redstone_crystal"));
        map.put("ae2cs:resonating_crystal_block", List.of("ae2cs:resonating_crystal", "ae2cs:purified_resonating_crystal"));
        map.put("ae2cs:irradiated_crystal_block", List.of("ae2cs:irradiated_crystal", "ae2cs:purified_irradiated_crystal"));
        map.put("ae2cs:rose_quartz_block", List.of("ae2cs:rose_quartz_crystal", "ae2cs:purified_rose_quartz"));
        map.put("ae2cs:charged_certus_quartz_block", List.of("ae2:charged_certus_quartz_crystal"));
        map.put("ae2cs:charged_overload_crystal_block", List.of("ae2lt:charged_overload_crystal", "ae2lt:overload_crystal"));
        return Map.copyOf(map);
    }

    public static void clearCaches() {
        cachedManager = null;
        cachedDynamicPairs = Map.of();
        cachedRegistryOnlyMotherRockPairs = null;
    }

    /** 只要当前整合包中存在任意一种可催化水晶块（原版紫水晶块默认即存在），催化模块即可用。 */
    public static boolean isAvailable() {
        for (var entry : BUILTIN_PAIR_CANDIDATES.entrySet()) {
            if (itemExists(entry.getKey()) && firstExisting(entry.getValue()) != null) {
                return true;
            }
        }
        return !registryOnlyMotherRockPairs().isEmpty();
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
        List<String> builtinCandidates = BUILTIN_PAIR_CANDIDATES.get(blockItemId);
        if (builtinCandidates != null) {
            String hit = firstExisting(builtinCandidates);
            if (hit != null) {
                return hit;
            }
        }
        if (AstralCatalysisData.ITEM_CONDENSER.equals(blockItemId)
                && itemExists(AstralCatalysisData.ITEM_MATTER_BALL)) {
            return AstralCatalysisData.ITEM_MATTER_BALL;
        }
        if (level != null) {
            Map<String, String> dynamic = dynamicPairs(level);
            String found = dynamic.get(blockItemId);
            if (found != null && itemExists(found)) {
                return found;
            }
        } else {
            String regFound = registryOnlyMotherRockPairs().get(blockItemId);
            if (regFound != null && itemExists(regFound)) {
                return regFound;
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
        for (var entry : BUILTIN_PAIR_CANDIDATES.entrySet()) {
            if (!itemExists(entry.getKey())) {
                continue;
            }
            String outId = firstExisting(entry.getValue());
            if (outId != null) {
                merged.put(entry.getKey(), outId);
            }
        }
        Map<String, String> dynamic = level != null ? dynamicPairs(level) : registryOnlyMotherRockPairs();
        for (var entry : dynamic.entrySet()) {
            if (itemExists(entry.getKey()) && itemExists(entry.getValue())) {
                merged.putIfAbsent(entry.getKey(), entry.getValue());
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

    private static Map<String, String> registryOnlyMotherRockPairs() {
        Map<String, String> cached = cachedRegistryOnlyMotherRockPairs;
        if (cached != null) {
            return cached;
        }
        Map<String, String> found = new LinkedHashMap<>();
        Set<String> crystals = discoverAe2MotherRockCrystals(Set.of());
        matchCrystalBlocksByNaming(crystals, found);
        Map<String, String> immutable = Map.copyOf(found);
        cachedRegistryOnlyMotherRockPairs = immutable;
        return immutable;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, String> dynamicPairs(Level level) {
        RecipeManager manager = level.getRecipeManager();
        if (manager == null) {
            return registryOnlyMotherRockPairs();
        }
        if (cachedManager == manager) {
            return cachedDynamicPairs;
        }
        Map<String, String> found = new LinkedHashMap<>();
        Set<String> extraMotherRockHarvestClusters = new LinkedHashSet<>();

        // 1. AE2LT 水晶催化器动态配方（含水晶块模式 + 母岩采集晶簇）
        if (ModList.get() != null && ModList.get().isLoaded("ae2lt")) {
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
                        extractAe2ltCrystalRecipe(recipe, found, extraMotherRockHarvestClusters);
                    }
                }
            } catch (Throwable t) {
                ae2lunyi.LOGGER.debug("Failed to scan AE2LT crystal catalyzer recipes", t);
            }
        }

        // 2. AE2 及其附属母岩 / 晶簇动态发现 → 通过合成表（2×2 / 3×3 / 拆解）与命名规则匹配对应的水晶块
        try {
            Set<String> motherRockCrystals = discoverAe2MotherRockCrystals(extraMotherRockHarvestClusters);
            if (!motherRockCrystals.isEmpty()) {
                matchCrystalBlocksFromCraftingRecipes(level, manager, motherRockCrystals, found);
                matchCrystalBlocksByNaming(motherRockCrystals, found);
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to dynamically match AE2 addon mother-rock crystal blocks", t);
        }

        Map<String, String> immutable = Map.copyOf(found);
        cachedDynamicPairs = immutable;
        cachedManager = manager;
        return immutable;
    }

    /**
     * 扫描注册表中所有 AE2 及 AE2 附属模组的母岩与成熟晶簇方块，推断它们产出的水晶类资源物品 ID。
     */
    private static Set<String> discoverAe2MotherRockCrystals(Set<String> extraClusterIds) {
        Set<String> crystals = new LinkedHashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(block);
            if (rl == null || !isAe2OrAddonNamespace(rl.getNamespace())) {
                continue;
            }
            if (block instanceof CropBlock || block instanceof BushBlock) {
                continue;
            }
            if (!isMotherRockOrClusterBlock(block, rl.getPath())) {
                continue;
            }
            resolveCrystalsForMotherRock(rl.getNamespace(), rl.getPath(), CrystalCatalysisBridge::itemExists,
                    CrystalCatalysisBridge::isCrystalResourceItemId, crystals);
        }
        for (String clusterId : extraClusterIds) {
            ResourceLocation rl = ResourceLocation.tryParse(clusterId);
            if (rl != null && isAe2OrAddonNamespace(rl.getNamespace())) {
                resolveCrystalsForMotherRock(rl.getNamespace(), rl.getPath(), CrystalCatalysisBridge::itemExists,
                        CrystalCatalysisBridge::isCrystalResourceItemId, crystals);
            }
        }
        return crystals;
    }

    /** 包内可见纯函数：根据母岩/晶簇命名空间与路径解析对应的水晶物品 ID，便于单元测试验证所有附属命名规范。 */
    public static List<String> resolveCrystalsForMotherRock(
            String namespace,
            String blockPath,
            Predicate<String> existsCheck,
            Predicate<String> crystalItemCheck) {
        Set<String> out = new LinkedHashSet<>();
        resolveCrystalsForMotherRock(namespace, blockPath, existsCheck, crystalItemCheck, out);
        return List.copyOf(out);
    }

    private static void resolveCrystalsForMotherRock(
            String namespace,
            String blockPath,
            Predicate<String> existsCheck,
            Predicate<String> crystalItemCheck,
            Set<String> out) {
        String stem = extractMotherRockStem(blockPath);
        if (stem.isEmpty()) {
            return;
        }
        List<String> candidates = new ArrayList<>();
        // 若词干已包含 crystal/quartz/shard/gem，直接作为候选
        if (stem.endsWith("_crystal") || stem.endsWith("_quartz") || stem.endsWith("_shard") || stem.endsWith("_gem")) {
            candidates.add(namespace + ":" + stem);
        }
        candidates.add(namespace + ":" + stem + "_crystal");
        candidates.add(namespace + ":" + stem);
        candidates.add(namespace + ":" + stem + "_shard");
        candidates.add(namespace + ":" + stem + "_gem");
        candidates.add(namespace + ":certus_" + stem + "_crystal");
        candidates.add(namespace + ":purified_" + stem);
        if (!stem.endsWith("_crystal")) {
            candidates.add(namespace + ":purified_" + stem + "_crystal");
        }
        if ("quartz".equals(stem) && "ae2".equals(namespace)) {
            candidates.add("ae2:certus_quartz_crystal");
        }
        if (stem.equals("nether_quartz")) {
            candidates.add("minecraft:quartz");
        }
        for (String cand : candidates) {
            if (existsCheck.test(cand) && crystalItemCheck.test(cand)) {
                out.add(cand);
                return;
            }
        }
    }

    /**
     * 从 AE2 / 附属母岩或晶簇路径中剥离品阶、受损状态与母岩/晶簇词缀，得到核心水晶词干。
     * <p>例如：
     * <ul>
     *   <li>{@code entropy_increased_flawless_time_crystal_mother_rock} → {@code time_crystal}</li>
     *   <li>{@code flawless_spatial_crystal_mother_rock} → {@code spatial_crystal}</li>
     *   <li>{@code sparkling_lux_mother_rock} → {@code lux}</li>
     *   <li>{@code almost_flawless_budding_paradox} → {@code paradox}</li>
     *   <li>{@code lattra_budding_fully} → {@code lattra}</li>
     *   <li>{@code flawless_budding_grette} → {@code grette}</li>
     *   <li>{@code budding_ember_flawless} → {@code ember}</li>
     *   <li>{@code flawless_budding_quartz} → {@code quartz}</li>
     * </ul>
     */
    public static String extractMotherRockStem(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "";
        }
        String s = rawPath.toLowerCase(Locale.ROOT);
        for (String multi : new String[]{"entropy_increased_", "entropy_reduced_", "almost_flawless_", "fully_dim_"}) {
            s = s.replace(multi, "");
        }
        s = s.replace("_mother_rock", "").replace("mother_rock_", "");
        String[] parts = s.split("_");
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (isStripToken(part)) {
                continue;
            }
            kept.add(part);
        }
        return String.join("_", kept);
    }

    private static boolean isStripToken(String token) {
        for (String t : MOTHER_ROCK_STRIP_TOKENS) {
            if (t.equals(token)) {
                return true;
            }
        }
        return false;
    }

    /** 结合原版工作台合成表（2×2 / 3×3 水晶合成块，以及 1 块拆解为 4/9 水晶）自动匹配母岩水晶块。 */
    private static void matchCrystalBlocksFromCraftingRecipes(
            Level level,
            RecipeManager manager,
            Set<String> motherRockCrystals,
            Map<String, String> out) {
        Map<Item, String> crystalItems = new LinkedHashMap<>();
        for (String crystalId : motherRockCrystals) {
            Item item = lookupItemRaw(crystalId);
            if (item != null && item != Items.AIR && !(item instanceof BlockItem)) {
                crystalItems.put(item, crystalId);
            }
        }
        if (crystalItems.isEmpty()) {
            return;
        }
        var registries = level.registryAccess();
        for (RecipeHolder<CraftingRecipe> holder : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            ItemStack result;
            try {
                result = recipe.getResultItem(registries);
            } catch (Throwable ignored) {
                continue;
            }
            if (result == null || result.isEmpty()) {
                continue;
            }
            var ingredients = recipe.getIngredients();
            List<Ingredient> nonEmpty = new ArrayList<>();
            for (Ingredient ing : ingredients) {
                if (ing != null && !ing.isEmpty()) {
                    nonEmpty.add(ing);
                }
            }
            if (nonEmpty.isEmpty()) {
                continue;
            }

            // 情况 A：4 个（2×2）或 9 个（3×3）同种母岩水晶 → 1 个水晶块
            if (result.getCount() == 1 && result.getItem() instanceof BlockItem
                    && (nonEmpty.size() == 4 || nonEmpty.size() == 9)) {
                ResourceLocation blockRl = BuiltInRegistries.ITEM.getKey(result.getItem());
                if (blockRl != null && isEligibleCrystalBlockId(blockRl)) {
                    String matchedCrystal = findUniformCrystalForIngredients(nonEmpty, crystalItems);
                    if (matchedCrystal != null && !blockRl.toString().equals(matchedCrystal)) {
                        out.putIfAbsent(blockRl.toString(), matchedCrystal);
                    }
                }
                continue;
            }

            // 情况 B：1 个水晶块 → 4 个或 9 个母岩水晶（兼容非工作台压缩、但提供工作台拆解的附属）
            if (nonEmpty.size() == 1 && (result.getCount() == 4 || result.getCount() == 9)) {
                String crystalId = crystalItems.get(result.getItem());
                if (crystalId != null) {
                    for (ItemStack inStack : nonEmpty.getFirst().getItems()) {
                        if (inStack.isEmpty() || !(inStack.getItem() instanceof BlockItem)) {
                            continue;
                        }
                        ResourceLocation blockRl = BuiltInRegistries.ITEM.getKey(inStack.getItem());
                        if (blockRl != null && isEligibleCrystalBlockId(blockRl)
                                && !blockRl.toString().equals(crystalId)) {
                            out.putIfAbsent(blockRl.toString(), crystalId);
                        }
                    }
                }
            }
        }
    }

    @Nullable
    private static String findUniformCrystalForIngredients(List<Ingredient> nonEmpty, Map<Item, String> crystalItems) {
        // 避免把“用方块压缩为更高级压缩块”的配方误判为水晶压缩
        for (Ingredient ing : nonEmpty) {
            ItemStack[] opts = ing.getItems();
            if (opts.length == 0) {
                return null;
            }
            boolean hasNonBlock = false;
            for (ItemStack opt : opts) {
                if (!opt.isEmpty() && !(opt.getItem() instanceof BlockItem)) {
                    hasNonBlock = true;
                    break;
                }
            }
            if (!hasNonBlock) {
                return null;
            }
        }
        for (var entry : crystalItems.entrySet()) {
            ItemStack probe = new ItemStack(entry.getKey());
            boolean allMatch = true;
            for (Ingredient ing : nonEmpty) {
                if (!ing.test(probe)) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** 同命名空间水晶块命名回退（兼容如 neoecoprototype:grette_crystal_block 等未注册工作台压缩配方的附属块）。 */
    private static void matchCrystalBlocksByNaming(Collection<String> motherRockCrystals, Map<String, String> out) {
        matchCrystalBlocksByNaming(
                motherRockCrystals,
                id -> {
                    Item item = lookupItemRaw(id);
                    return item instanceof BlockItem;
                },
                out);
    }

    /** 包内可见纯函数：根据母岩水晶 ID 推断同命名空间的水晶块 ID，便于单元测试。 */
    public static void matchCrystalBlocksByNaming(
            Collection<String> motherRockCrystals,
            Predicate<String> blockItemExists,
            Map<String, String> out) {
        for (String crystalId : motherRockCrystals) {
            ResourceLocation rl = ResourceLocation.tryParse(crystalId);
            if (rl == null) {
                continue;
            }
            String ns = rl.getNamespace();
            String path = rl.getPath();
            String base = path;
            for (String prefix : new String[]{"purified_", "certus_"}) {
                if (base.startsWith(prefix)) {
                    base = base.substring(prefix.length());
                }
            }
            String root = base;
            for (String suffix : new String[]{"_crystal", "_shard", "_gem"}) {
                if (root.endsWith(suffix)) {
                    root = root.substring(0, root.length() - suffix.length());
                    break;
                }
            }
            List<String> blockCandidates = List.of(
                    ns + ":" + path + "_block",
                    ns + ":" + base + "_block",
                    ns + ":" + root + "_crystal_block",
                    ns + ":" + root + "_block"
            );
            for (String cand : blockCandidates) {
                ResourceLocation blockRl = ResourceLocation.tryParse(cand);
                if (blockRl != null && isEligibleCrystalBlockId(blockRl)
                        && !cand.equals(crystalId)
                        && blockItemExists.test(cand)) {
                    out.putIfAbsent(cand, crystalId);
                    break;
                }
            }
        }
    }

    /** 判断命名空间是否属于 AE2 本体或 AE2 附属模组。 */
    public static boolean isAe2OrAddonNamespace(String namespace) {
        if (namespace == null || namespace.isEmpty()) {
            return false;
        }
        String ns = namespace.toLowerCase(Locale.ROOT);
        if (NON_AE2_EXCLUDED_NAMESPACES.contains(ns)) {
            return false;
        }
        if (KNOWN_AE2_NAMESPACES.contains(ns)
                || ns.startsWith("ae2")
                || ns.startsWith("applied")
                || ns.startsWith("appeng")
                || ns.startsWith("extendedae")
                || ns.startsWith("neoeco")) {
            return true;
        }
        ModList modList = ModList.get();
        if (modList == null) {
            return false;
        }
        var containerOpt = modList.getModContainerById(ns);
        if (containerOpt.isEmpty()) {
            return false;
        }
        for (IModInfo.ModVersion dep : containerOpt.get().getModInfo().getDependencies()) {
            if (dep.getType() == IModInfo.DependencyType.REQUIRED
                    && AE2_CORE_DEPENDENCY_IDS.contains(dep.getModId().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMotherRockOrClusterBlock(Block block, String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.contains("budding") || lower.contains("mother_rock")) {
            return true;
        }
        if (block instanceof BuddingAmethystBlock) {
            return true;
        }
        String clsName = block.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        if (clsName.contains("budding") || clsName.contains("motherrock")) {
            return true;
        }
        // 成熟晶簇（排除 small/medium/large 未成熟晶芽）
        if (lower.endsWith("_cluster") && !lower.contains("_bud")) {
            return true;
        }
        return block instanceof AmethystClusterBlock && !lower.contains("bud");
    }

    /** 过滤掉母岩本身、晶芽/晶簇、多倍压缩块与纯装饰变体，仅保留标准水晶块。 */
    public static boolean isEligibleCrystalBlockId(ResourceLocation blockRl) {
        if (blockRl == null) {
            return false;
        }
        String ns = blockRl.getNamespace().toLowerCase(Locale.ROOT);
        if ("allthecompressed".equals(ns) || "compressium".equals(ns)) {
            return false;
        }
        String path = blockRl.getPath().toLowerCase(Locale.ROOT);
        if (path.contains("budding") || path.contains("mother_rock")
                || path.contains("cluster") || path.contains("_bud") || path.startsWith("bud_")
                || path.contains("polished_") || path.contains("_polished")
                || path.contains("cut_") || path.contains("chiseled_")
                || path.contains("pillar") || path.contains("bricks") || path.contains("brick")
                || path.contains("slab") || path.contains("stairs") || path.contains("wall")
                || path.contains("lamp") || path.contains("glass") || path.contains("pane")
                || path.contains("_ore") || path.startsWith("ore_")
                || path.contains("casing") || path.contains("frame") || path.contains("machine")
                || path.contains("controller") || path.contains("interface") || path.contains("provider")
                || path.contains("chamber") || path.contains("unit") || path.contains("cable")
                || path.contains("compressed") || path.matches(".*_[1-9]x$")) {
            return false;
        }
        return path.contains("block");
    }

    private static boolean isCrystalResourceItemId(String id) {
        Item item = lookupItemRaw(id);
        if (item == null || item == Items.AIR || item instanceof BlockItem) {
            return false;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && isCrystalResourcePath(rl.getPath());
    }

    public static boolean isCrystalResourcePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return false;
        }
        String path = rawPath.toLowerCase(Locale.ROOT);
        if (path.contains("seed") || path.contains("dust") || path.contains("bud")
                || path.contains("cluster") || path.contains("block") || path.contains("ore")
                || path.contains("ingot") || path.contains("nugget") || path.contains("plate")
                || path.contains("gear") || path.contains("press") || path.contains("processor")
                || path.contains("cell") || path.contains("housing") || path.contains("component")
                || path.contains("sword") || path.contains("pickaxe") || path.contains("axe")
                || path.contains("shovel") || path.contains("hoe") || path.contains("helmet")
                || path.contains("chestplate") || path.contains("leggings") || path.contains("boots")
                || path.contains("bucket") || path.contains("card") || path.contains("cable")) {
            return false;
        }
        return path.contains("crystal") || path.contains("quartz") || path.contains("shard")
                || path.contains("gem") || path.contains("fluix") || path.contains("fluxite")
                || path.contains("amethyst") || path.contains("purified");
    }

    private static void extractAe2ltCrystalRecipe(
            Object recipe,
            Map<String, String> out,
            Set<String> extraMotherRockHarvestClusters) {
        try {
            Class<?> cls = recipe.getClass();
            Method modeMethod = cls.getMethod("mode");
            Object mode = modeMethod.invoke(recipe);
            if (mode == null || !"CRYSTAL".equals(mode.toString())) {
                return;
            }
            Method outputSpecMethod = cls.getMethod("outputSpec");
            Object outputSpec = outputSpecMethod.invoke(recipe);
            if (outputSpec == null) {
                return;
            }
            // 母岩采集类配方：提取 harvestBlock 晶簇，交由母岩匹配器反推水晶与水晶块
            if (AE2LT_HARVEST_OUTPUT_CLASS.equals(outputSpec.getClass().getName())) {
                String harvestId = readHarvestBlockId(outputSpec);
                if (harvestId != null && !harvestId.isEmpty()) {
                    extraMotherRockHarvestClusters.add(harvestId);
                }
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

    @Nullable
    private static String readHarvestBlockId(Object harvestOutput) {
        for (String methodName : new String[]{"harvestBlock", "getHarvestBlock", "block"}) {
            try {
                Method m = harvestOutput.getClass().getMethod(methodName);
                Object val = m.invoke(harvestOutput);
                if (val instanceof Block b) {
                    ResourceLocation rl = BuiltInRegistries.BLOCK.getKey(b);
                    return rl != null ? rl.toString() : null;
                }
                if (val instanceof ResourceLocation rl) {
                    return rl.toString();
                }
                if (val instanceof String s && !s.isEmpty()) {
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    @Nullable
    private static String firstExisting(List<String> candidates) {
        for (String id : candidates) {
            if (itemExists(id)) {
                return id;
            }
        }
        return null;
    }

    @Nullable
    private static Item lookupItemRaw(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return null;
        }
        return BuiltInRegistries.ITEM.get(rl);
    }

    private static ItemStack createItemStack(String itemId, int count) {
        if (itemId == null || itemId.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        Item item = lookupItemRaw(itemId);
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, Math.min(count, Math.max(1, item.getDefaultMaxStackSize())));
    }

    private static boolean itemExists(String id) {
        Item item = lookupItemRaw(id);
        return item != null && item != Items.AIR;
    }
}
