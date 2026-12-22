package com.dianzhong.lunyi.compat.seeds;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AzaleaBlock;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CaveVinesBlock;
import net.minecraft.world.level.block.CaveVinesPlantBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.MangrovePropaguleBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TorchflowerCropBlock;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.HugeFungusConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.HugeMushroomFeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.CompositeEntryBase;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.entries.NestedLootTable;
import net.minecraft.world.level.storage.loot.entries.TagEntry;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊种子库通用可生长物识别与产物解析引擎。
 * <p>
 * 统一兼容：
 * <ol>
 *   <li>神秘农业种子（含附属与自定义种子，委托 {@link MysticalAgricultureBridge}）；</li>
 *   <li>原版与模组树苗、下界菌、蘑菇（静态解析 {@link TreeGrower} / {@link TreeConfiguration} 与注册名兜底）；</li>
 *   <li>瓜茎类作物（{@link StemBlock}）；</li>
 *   <li>原版与模组农作物种子及无性繁殖植物（静态遍历成熟方块战利品表，零世界放置污染）。</li>
 * </ol>
 */
public final class GrowableSeedBridge {
    public record ParsedGrowable(
            String seedItemId,
            String primaryItemId,
            String displayName,
            boolean defaultOutputSeed,
            boolean selfToggleable
    ) {}

    public record ResolvedOutputs(
            List<ItemStack> primaryOutputs,
            ItemStack selfOutput,
            boolean selfToggleable,
            boolean defaultOutputSeed
    ) {
        public static final ResolvedOutputs EMPTY = new ResolvedOutputs(List.of(), ItemStack.EMPTY, false, false);

        public boolean isValid() {
            return !primaryOutputs.isEmpty();
        }

        public String primaryItemId() {
            if (primaryOutputs.isEmpty()) {
                return "";
            }
            ResourceLocation rl = BuiltInRegistries.ITEM.getKey(primaryOutputs.getFirst().getItem());
            return rl != null ? rl.toString() : "";
        }

        public String formatOutputSummary(boolean outputSeedEnabled) {
            List<String> names = new ArrayList<>(primaryOutputs.size() + 1);
            for (ItemStack stack : primaryOutputs) {
                if (!stack.isEmpty()) {
                    names.add(stack.getHoverName().getString());
                }
            }
            if (selfToggleable && outputSeedEnabled && !selfOutput.isEmpty()) {
                String selfName = selfOutput.getHoverName().getString();
                if (!names.contains(selfName)) {
                    names.add(selfName);
                }
            }
            return String.join("、", names);
        }
    }

    private static final TagKey<Item> C_SEEDS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("c", "seeds"));
    private static final TagKey<Item> C_SAPLINGS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("c", "saplings"));

    private static final ConcurrentHashMap<ResourceLocation, Optional<ResolvedOutputs>> CACHE = new ConcurrentHashMap<>();

    // Cached reflection handles (Mojang official names in NeoForge 1.21.1)
    private static final Field SAPLING_GROWER_FIELD = findField(SaplingBlock.class, "treeGrower");
    private static final Field GROWER_TREE_FIELD = findField(TreeGrower.class, "tree");
    private static final Field GROWER_MEGA_FIELD = findField(TreeGrower.class, "megaTree");
    private static final Field GROWER_SEC_TREE_FIELD = findField(TreeGrower.class, "secondaryTree");
    private static final Field GROWER_SEC_MEGA_FIELD = findField(TreeGrower.class, "secondaryMegaTree");
    private static final Field STEM_FRUIT_FIELD = findField(StemBlock.class, "fruit");
    private static final Field FUNGUS_FEATURE_FIELD = findField(FungusBlock.class, "feature");
    private static final Field MUSHROOM_FEATURE_FIELD = findField(MushroomBlock.class, "feature");
    private static final Field LOOT_TABLE_POOLS_FIELD = findField(LootTable.class, "pools");
    private static final Field LOOT_POOL_ENTRIES_FIELD = findField(LootPool.class, "entries");
    private static final Field LOOT_ITEM_FIELD = findField(LootItem.class, "item");
    private static final Field COMPOSITE_CHILDREN_FIELD = findField(CompositeEntryBase.class, "children");
    private static final Field NESTED_CONTENTS_FIELD = findField(NestedLootTable.class, "contents");
    private static final Field TAG_ENTRY_TAG_FIELD = findField(TagEntry.class, "tag");

    private GrowableSeedBridge() {}

    public static void clearCaches() {
        CACHE.clear();
    }

    /** 双端一致的快速放行判断（槽位、Shift-点击、一键导入）。 */
    public static boolean isAcceptableSeed(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.is(Items.AIR)) {
            return false;
        }
        if (MysticalAgricultureBridge.isAcceptableSeed(stack)) {
            return true;
        }
        if (stack.is(ItemTags.SAPLINGS) || stack.is(C_SAPLINGS)
                || stack.is(C_SEEDS) || stack.is(ItemTags.VILLAGER_PLANTABLE_SEEDS)) {
            return true;
        }
        Item item = stack.getItem();
        if (item instanceof BlockItem bi) {
            return isKnownGrowableBlock(bi.getBlock());
        }
        return false;
    }

    private static boolean isKnownGrowableBlock(Block block) {
        return block instanceof SaplingBlock
                || block instanceof MangrovePropaguleBlock
                || block instanceof AzaleaBlock
                || block instanceof FungusBlock
                || block instanceof MushroomBlock
                || block instanceof StemBlock
                || block instanceof CropBlock
                || block instanceof NetherWartBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof CocoaBlock
                || block instanceof PitcherCropBlock
                || block instanceof TorchflowerCropBlock
                || block instanceof SugarCaneBlock
                || block instanceof CactusBlock
                || block instanceof BambooStalkBlock
                || block instanceof BambooSaplingBlock
                || block instanceof KelpBlock
                || block instanceof ChorusFlowerBlock
                || block instanceof CaveVinesBlock
                || block instanceof CaveVinesPlantBlock;
    }

    /** 服务端入库解析：校验该可生长物能解析出有效产物，返回入库元数据。 */
    @Nullable
    public static ParsedGrowable parseGrowable(@Nullable ServerLevel level, @Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.is(Items.AIR)) {
            return null;
        }
        // 优先级 1：神秘农业种子
        MysticalAgricultureBridge.ParsedSeed ma = MysticalAgricultureBridge.parseSeed(stack);
        if (ma != null) {
            return new ParsedGrowable(ma.seedItemId(), ma.essenceItemId(), ma.displayName(), false, true);
        }
        if (!isAcceptableSeed(stack)) {
            return null;
        }
        Item item = stack.getItem();
        ResourceLocation seedRl = BuiltInRegistries.ITEM.getKey(item);
        if (seedRl == null || item == Items.AIR) {
            return null;
        }
        ResolvedOutputs resolved = resolveItemOutputs(level, item, seedRl);
        if (!resolved.isValid()) {
            return null;
        }
        return new ParsedGrowable(
                seedRl.toString(),
                resolved.primaryItemId(),
                stack.getHoverName().getString(),
                resolved.defaultOutputSeed(),
                resolved.selfToggleable());
    }

    /** 根据已存条目解析全部主产物与自身种子信息（含旧存档神秘农业条目兼容）。 */
    public static ResolvedOutputs resolveOutputs(@Nullable ServerLevel level,
                                                 @Nullable AstralSeedVaultData.SeedEntry entry) {
        if (entry == null || entry.seedItemId == null || entry.seedItemId.isEmpty()) {
            return ResolvedOutputs.EMPTY;
        }
        ResourceLocation seedRl = ResourceLocation.tryParse(entry.seedItemId);
        if (seedRl == null || !BuiltInRegistries.ITEM.containsKey(seedRl)) {
            ItemStack fallback = MysticalAgricultureBridge.resolveEssenceTemplate(entry);
            return fallback.isEmpty()
                    ? ResolvedOutputs.EMPTY
                    : new ResolvedOutputs(List.of(fallback), ItemStack.EMPTY, false, false);
        }
        Item seedItem = BuiltInRegistries.ITEM.get(seedRl);
        if (seedItem == Items.AIR) {
            return ResolvedOutputs.EMPTY;
        }
        // 优先委托神秘农业桥接
        if (MysticalAgricultureBridge.isLoaded() && MysticalAgricultureBridge.isAcceptableSeed(new ItemStack(seedItem))) {
            ItemStack essence = MysticalAgricultureBridge.resolveEssenceTemplate(entry);
            if (!essence.isEmpty()) {
                return new ResolvedOutputs(List.of(essence), new ItemStack(seedItem, 1), true, false);
            }
        }
        ResolvedOutputs resolved = resolveItemOutputs(level, seedItem, seedRl);
        if (resolved.isValid()) {
            if (entry.essenceItemId == null || entry.essenceItemId.isEmpty()) {
                entry.essenceItemId = resolved.primaryItemId();
            }
            return resolved;
        }
        // 兜底：若条目保存了旧版 essenceItemId（例如神秘农业临时卸载或自定义配置）
        ItemStack legacy = MysticalAgricultureBridge.resolveEssenceTemplate(entry);
        if (!legacy.isEmpty()) {
            return new ResolvedOutputs(List.of(legacy), new ItemStack(seedItem, 1), true, false);
        }
        return ResolvedOutputs.EMPTY;
    }

    public static ItemStack createSeedStack(String seedItemId, int count) {
        return MysticalAgricultureBridge.createSeedStack(seedItemId, count);
    }

    private static ResolvedOutputs resolveItemOutputs(@Nullable ServerLevel level, Item seedItem,
                                                      ResourceLocation seedRl) {
        if (level != null) {
            Optional<ResolvedOutputs> cached = CACHE.get(seedRl);
            if (cached != null) {
                return cached.orElse(ResolvedOutputs.EMPTY);
            }
        }
        ResolvedOutputs computed = computeItemOutputs(level, seedItem, seedRl);
        if (level != null) {
            CACHE.put(seedRl, computed.isValid() ? Optional.of(computed) : Optional.empty());
        }
        return computed;
    }

    private static ResolvedOutputs computeItemOutputs(@Nullable ServerLevel level, Item seedItem,
                                                      ResourceLocation seedRl) {
        ItemStack seedStack = new ItemStack(seedItem, 1);

        // 1. 神秘农业（已在调用处检查，但防御性再保底）
        MysticalAgricultureBridge.ParsedSeed ma = MysticalAgricultureBridge.parseSeed(seedStack);
        if (ma != null) {
            ResourceLocation essRl = ResourceLocation.tryParse(ma.essenceItemId());
            if (essRl != null && BuiltInRegistries.ITEM.containsKey(essRl)) {
                Item ess = BuiltInRegistries.ITEM.get(essRl);
                if (ess != Items.AIR) {
                    return new ResolvedOutputs(List.of(new ItemStack(ess, 1)), seedStack, true, false);
                }
            }
        }

        Block block = seedItem instanceof BlockItem bi ? bi.getBlock() : null;

        // 2. 树苗 / 下界菌 / 蘑菇
        if (isSaplingOrFungus(seedStack, block)) {
            List<Item> primaries = resolveSaplingOrFungusPrimaries(level, seedItem, seedRl, block);
            if (!primaries.isEmpty()) {
                return new ResolvedOutputs(toStacks(primaries), seedStack, true, true);
            }
            return ResolvedOutputs.EMPTY;
        }

        // 3. 瓜茎类作物（南瓜/西瓜/模组 StemBlock）
        if (block instanceof StemBlock stem) {
            List<Item> primaries = resolveStemPrimaries(stem);
            if (!primaries.isEmpty()) {
                return new ResolvedOutputs(toStacks(primaries), seedStack, true, true);
            }
        }

        // 4. 特殊植物（紫颂花产出紫颂果；竹笋产出竹子；无性繁殖作物以自身为主产物）
        if (block instanceof ChorusFlowerBlock) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.CHORUS_FRUIT, 1)), seedStack, true, true);
        }
        if (block instanceof BambooSaplingBlock) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.BAMBOO, 1)), seedStack, true, true);
        }
        if (isVegetativeSelfPrimary(block)) {
            return new ResolvedOutputs(List.of(seedStack), ItemStack.EMPTY, false, false);
        }

        // 5. 常规种子与农作物：静态解析方块战利品表
        if (block != null && level != null && level.getServer() != null) {
            LootTable table = level.getServer().reloadableRegistries().getLootTable(block.getLootTable());
            if (table != null && table != LootTable.EMPTY) {
                Set<Item> allDrops = new LinkedHashSet<>();
                collectLootTableItems(level, table, allDrops, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
                allDrops.remove(Items.AIR);
                allDrops.remove(Items.POISONOUS_POTATO);

                boolean containsSelf = allDrops.remove(seedItem);
                if (!allDrops.isEmpty()) {
                    return new ResolvedOutputs(toStacks(allDrops), seedStack, true, true);
                }
                if (containsSelf) {
                    return new ResolvedOutputs(List.of(seedStack), ItemStack.EMPTY, false, false);
                }
            }
        }

        // 6. 离线/无战利品表兜底（如单元测试或自定义无战利品表方块）
        return resolveStaticFallback(seedItem, seedRl, block);
    }

    private static boolean isSaplingOrFungus(ItemStack stack, @Nullable Block block) {
        return stack.is(ItemTags.SAPLINGS) || stack.is(C_SAPLINGS)
                || block instanceof SaplingBlock
                || block instanceof MangrovePropaguleBlock
                || block instanceof AzaleaBlock
                || block instanceof FungusBlock
                || block instanceof MushroomBlock;
    }

    private static boolean isVegetativeSelfPrimary(@Nullable Block block) {
        return block instanceof SugarCaneBlock
                || block instanceof CactusBlock
                || block instanceof BambooStalkBlock
                || block instanceof KelpBlock
                || block instanceof NetherWartBlock
                || block instanceof SweetBerryBushBlock
                || block instanceof CocoaBlock
                || block instanceof CaveVinesBlock
                || block instanceof CaveVinesPlantBlock;
    }

    private static List<Item> resolveSaplingOrFungusPrimaries(@Nullable ServerLevel level, Item seedItem,
                                                              ResourceLocation seedRl, @Nullable Block block) {
        Set<Item> outputs = new LinkedHashSet<>();
        if (level != null) {
            Registry<ConfiguredFeature<?, ?>> features = level.registryAccess()
                    .registryOrThrow(Registries.CONFIGURED_FEATURE);

            if (block instanceof SaplingBlock sapling) {
                TreeGrower grower = readField(SAPLING_GROWER_FIELD, sapling, TreeGrower.class);
                extractTreeGrowerOutputs(level, features, grower, seedItem, outputs);
            } else if (block instanceof AzaleaBlock) {
                extractTreeGrowerOutputs(level, features, TreeGrower.AZALEA, seedItem, outputs);
            } else if (block instanceof FungusBlock fungus) {
                @SuppressWarnings("unchecked")
                ResourceKey<ConfiguredFeature<?, ?>> fk = (ResourceKey<ConfiguredFeature<?, ?>>)
                        readField(FUNGUS_FEATURE_FIELD, fungus, ResourceKey.class);
                if (fk != null) {
                    ConfiguredFeature<?, ?> cf = features.get(fk);
                    if (cf != null && cf.config() instanceof HugeFungusConfiguration hfc) {
                        addValidBlockItem(outputs, hfc.stemState.getBlock(), seedItem);
                        addValidBlockItem(outputs, hfc.hatState.getBlock(), seedItem);
                    }
                }
            } else if (block instanceof MushroomBlock mushroom) {
                @SuppressWarnings("unchecked")
                ResourceKey<ConfiguredFeature<?, ?>> mk = (ResourceKey<ConfiguredFeature<?, ?>>)
                        readField(MUSHROOM_FEATURE_FIELD, mushroom, ResourceKey.class);
                if (mk != null) {
                    ConfiguredFeature<?, ?> cf = features.get(mk);
                    if (cf != null && cf.config() instanceof HugeMushroomFeatureConfiguration hmc) {
                        RandomSource rng = RandomSource.create(0L);
                        addValidBlockItem(outputs, hmc.capProvider.getState(rng, BlockPos.ZERO).getBlock(), seedItem);
                        addValidBlockItem(outputs, hmc.stemProvider.getState(rng, BlockPos.ZERO).getBlock(), seedItem);
                    }
                }
            }
        }

        // 注册名兜底：覆盖自定义 Feature 或无 ServerLevel 情况
        if (outputs.isEmpty()) {
            resolveSaplingNameFallback(seedRl, seedItem, outputs);
        }
        return List.copyOf(outputs);
    }

    private static void extractTreeGrowerOutputs(ServerLevel level,
                                                 Registry<ConfiguredFeature<?, ?>> features,
                                                 @Nullable TreeGrower grower,
                                                 Item seedItem,
                                                 Set<Item> outputs) {
        if (grower == null) {
            return;
        }
        Field[] keyFields = {GROWER_TREE_FIELD, GROWER_MEGA_FIELD, GROWER_SEC_TREE_FIELD, GROWER_SEC_MEGA_FIELD};
        RandomSource rng = RandomSource.create(0L);
        for (Field f : keyFields) {
            Optional<?> opt = readField(f, grower, Optional.class);
            if (opt == null || opt.isEmpty()) {
                continue;
            }
            if (!(opt.get() instanceof ResourceKey<?> rawKey)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            ResourceKey<ConfiguredFeature<?, ?>> key = (ResourceKey<ConfiguredFeature<?, ?>>) rawKey;
            ConfiguredFeature<?, ?> cf = features.get(key);
            if (cf != null && cf.config() instanceof TreeConfiguration tc) {
                Block trunk = tc.trunkProvider.getState(rng, BlockPos.ZERO).getBlock();
                addValidBlockItem(outputs, trunk, seedItem);

                Block foliage = tc.foliageProvider.getState(rng, BlockPos.ZERO).getBlock();
                if (level.getServer() != null) {
                    LootTable leavesTable = level.getServer().reloadableRegistries().getLootTable(foliage.getLootTable());
                    if (leavesTable != null && leavesTable != LootTable.EMPTY) {
                        Set<Item> leafDrops = new LinkedHashSet<>();
                        collectLootTableItems(level, leavesTable, leafDrops,
                                Collections.newSetFromMap(new IdentityHashMap<>()), 0);
                        leafDrops.remove(Items.AIR);
                        leafDrops.remove(seedItem);
                        leafDrops.remove(foliage.asItem());
                        leafDrops.remove(Items.STICK);
                        outputs.addAll(leafDrops);
                    }
                }
                if (!outputs.isEmpty()) {
                    return;
                }
            }
        }
    }

    private static void resolveSaplingNameFallback(ResourceLocation seedRl, Item seedItem, Set<Item> outputs) {
        String ns = seedRl.getNamespace();
        String path = seedRl.getPath();

        if ("minecraft".equals(ns)) {
            if ("azalea".equals(path) || "flowering_azalea".equals(path)) {
                outputs.add(Items.OAK_LOG);
                return;
            }
            if ("red_mushroom".equals(path)) {
                outputs.add(Items.RED_MUSHROOM_BLOCK);
                return;
            }
            if ("brown_mushroom".equals(path)) {
                outputs.add(Items.BROWN_MUSHROOM_BLOCK);
                return;
            }
        }

        String stem = null;
        if (path.endsWith("_sapling")) {
            stem = path.substring(0, path.length() - "_sapling".length());
        } else if (path.endsWith("_propagule")) {
            stem = path.substring(0, path.length() - "_propagule".length());
        } else if (path.endsWith("_fungus")) {
            stem = path.substring(0, path.length() - "_fungus".length());
        } else if (path.endsWith("_mushroom")) {
            stem = path.substring(0, path.length() - "_mushroom".length());
        }
        if (stem == null || stem.isEmpty()) {
            return;
        }
        String[] suffixes = {"_log", "_stem", "_wood", "_mushroom_block"};
        for (String suffix : suffixes) {
            ResourceLocation candidate = ResourceLocation.fromNamespaceAndPath(ns, stem + suffix);
            if (BuiltInRegistries.ITEM.containsKey(candidate)) {
                Item found = BuiltInRegistries.ITEM.get(candidate);
                if (found != Items.AIR && found != seedItem) {
                    outputs.add(found);
                    return;
                }
            }
        }
    }

    private static List<Item> resolveStemPrimaries(StemBlock stem) {
        @SuppressWarnings("unchecked")
        ResourceKey<Block> fruitKey = (ResourceKey<Block>) readField(STEM_FRUIT_FIELD, stem, ResourceKey.class);
        if (fruitKey != null && BuiltInRegistries.BLOCK.containsKey(fruitKey.location())) {
            Block fruit = BuiltInRegistries.BLOCK.get(fruitKey.location());
            Item fruitItem = fruit.asItem();
            if (fruitItem != Items.AIR) {
                return List.of(fruitItem);
            }
        }
        return List.of();
    }

    private static ResolvedOutputs resolveStaticFallback(Item seedItem, ResourceLocation seedRl, @Nullable Block block) {
        ItemStack seedStack = new ItemStack(seedItem, 1);
        if (seedItem == Items.WHEAT_SEEDS) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.WHEAT, 1)), seedStack, true, true);
        }
        if (seedItem == Items.BEETROOT_SEEDS) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.BEETROOT, 1)), seedStack, true, true);
        }
        if (seedItem == Items.TORCHFLOWER_SEEDS) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.TORCHFLOWER, 1)), seedStack, true, true);
        }
        if (seedItem == Items.PITCHER_POD) {
            return new ResolvedOutputs(List.of(new ItemStack(Items.PITCHER_PLANT, 1)), seedStack, true, true);
        }
        if (seedItem == Items.CARROT || seedItem == Items.POTATO) {
            return new ResolvedOutputs(List.of(seedStack), ItemStack.EMPTY, false, false);
        }
        // 模组种子按注册名兜底：mod:xxx_seeds / mod:xxx_seed -> mod:xxx
        String path = seedRl.getPath();
        String base = null;
        if (path.endsWith("_seeds")) {
            base = path.substring(0, path.length() - "_seeds".length());
        } else if (path.endsWith("_seed")) {
            base = path.substring(0, path.length() - "_seed".length());
        }
        if (base != null && !base.isEmpty()) {
            ResourceLocation cropRl = ResourceLocation.fromNamespaceAndPath(seedRl.getNamespace(), base);
            if (BuiltInRegistries.ITEM.containsKey(cropRl)) {
                Item crop = BuiltInRegistries.ITEM.get(cropRl);
                if (crop != Items.AIR && crop != seedItem) {
                    return new ResolvedOutputs(List.of(new ItemStack(crop, 1)), seedStack, true, true);
                }
            }
        }
        if (block instanceof CropBlock) {
            return new ResolvedOutputs(List.of(seedStack), ItemStack.EMPTY, false, false);
        }
        return ResolvedOutputs.EMPTY;
    }

    private static void collectLootTableItems(ServerLevel level, LootTable table, Set<Item> out,
                                              Set<LootTable> visited, int depth) {
        if (table == null || table == LootTable.EMPTY || depth > 6 || !visited.add(table)) {
            return;
        }
        List<?> pools = readField(LOOT_TABLE_POOLS_FIELD, table, List.class);
        if (pools == null) {
            return;
        }
        for (Object poolObj : pools) {
            if (!(poolObj instanceof LootPool pool)) {
                continue;
            }
            List<?> entries = readField(LOOT_POOL_ENTRIES_FIELD, pool, List.class);
            if (entries == null) {
                continue;
            }
            for (Object entryObj : entries) {
                if (entryObj instanceof LootPoolEntryContainer container) {
                    collectLootEntry(level, container, out, visited, depth + 1);
                }
            }
        }
    }

    private static void collectLootEntry(ServerLevel level, LootPoolEntryContainer entry, Set<Item> out,
                                         Set<LootTable> visited, int depth) {
        if (entry == null || depth > 8) {
            return;
        }
        if (entry instanceof LootItem lootItem) {
            Holder<?> holder = readField(LOOT_ITEM_FIELD, lootItem, Holder.class);
            if (holder != null && holder.value() instanceof Item item && item != Items.AIR) {
                out.add(item);
            }
            return;
        }
        if (entry instanceof CompositeEntryBase composite) {
            List<?> children = readField(COMPOSITE_CHILDREN_FIELD, composite, List.class);
            if (children != null) {
                for (Object child : children) {
                    if (child instanceof LootPoolEntryContainer c) {
                        collectLootEntry(level, c, out, visited, depth + 1);
                    }
                }
            }
            return;
        }
        if (entry instanceof NestedLootTable nested) {
            Either<?, ?> either = readField(NESTED_CONTENTS_FIELD, nested, Either.class);
            if (either != null) {
                either.ifLeft(left -> {
                    if (left instanceof ResourceKey<?> rawKey && level.getServer() != null) {
                        @SuppressWarnings("unchecked")
                        ResourceKey<LootTable> key = (ResourceKey<LootTable>) rawKey;
                        LootTable sub = level.getServer().reloadableRegistries().getLootTable(key);
                        collectLootTableItems(level, sub, out, visited, depth + 1);
                    }
                });
                either.ifRight(right -> {
                    if (right instanceof LootTable sub) {
                        collectLootTableItems(level, sub, out, visited, depth + 1);
                    }
                });
            }
            return;
        }
        if (entry instanceof TagEntry tagEntry) {
            @SuppressWarnings("unchecked")
            TagKey<Item> tagKey = (TagKey<Item>) readField(TAG_ENTRY_TAG_FIELD, tagEntry, TagKey.class);
            if (tagKey != null) {
                BuiltInRegistries.ITEM.getTag(tagKey).ifPresent(named -> {
                    int limit = 4;
                    for (Holder<Item> h : named) {
                        Item it = h.value();
                        if (it != Items.AIR) {
                            out.add(it);
                            if (--limit <= 0) {
                                break;
                            }
                        }
                    }
                });
            }
        }
    }

    private static void addValidBlockItem(Set<Item> out, @Nullable Block block, Item seedItem) {
        if (block == null) {
            return;
        }
        Item item = block.asItem();
        if (item != Items.AIR && item != seedItem) {
            out.add(item);
        }
    }

    private static List<ItemStack> toStacks(Iterable<Item> items) {
        List<ItemStack> stacks = new ArrayList<>();
        for (Item item : items) {
            if (item != null && item != Items.AIR) {
                stacks.add(new ItemStack(item, 1));
            }
        }
        return List.copyOf(stacks);
    }

    @Nullable
    private static Field findField(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("GrowableSeedBridge could not access {}.{}", owner.getSimpleName(), name, t);
            return null;
        }
    }

    @Nullable
    private static <T> T readField(@Nullable Field field, Object target, Class<T> type) {
        if (field == null || target == null) {
            return null;
        }
        try {
            Object v = field.get(target);
            return type.isInstance(v) ? type.cast(v) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
