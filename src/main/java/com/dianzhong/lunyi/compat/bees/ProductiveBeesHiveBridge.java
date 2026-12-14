package com.dianzhong.lunyi.compat.bees;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralBeehiveData;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;
import org.jetbrains.annotations.Nullable;

/**
 * 丰产蜜蜂（Productive Bees）无编译依赖反射桥，供星渊仪无限模拟蜂箱使用：
 * <ol>
 *   <li>识别并解析蜜蜂刷怪蛋与装有蜜蜂的蜜蜂笼（含产量基因与完整实体 NBT）；</li>
 *   <li>支持用空蜜蜂笼 / 坚固蜜蜂笼还原取出带原始基因的蜜蜂；</li>
 *   <li>复用丰产蜜蜂原版 {@code isFlowerBlock / isFlowerItem} 校验共享花库是否满足蜜蜂花条件；</li>
 *   <li>复用原版 {@code BeeHelper.getBeeProduce} 计算单只产出（含基因与蜜脾块升级），
 *       并在解锁自动离心时按 100% 满额产出离心成物品 + 流体直入 ME 网络。</li>
 * </ol>
 */
public final class ProductiveBeesHiveBridge {
    private static final ResourceLocation BEE_TYPE_COMPONENT =
            ResourceLocation.fromNamespaceAndPath("productivebees", "bee_type");
    private static final ResourceLocation CENTRIFUGE_TYPE_ID =
            ResourceLocation.fromNamespaceAndPath("productivebees", "centrifuge");

    public record ParsedBee(
            String beeType,
            String entityTypeId,
            int productivityGene,
            String displayName,
            CompoundTag templateEntityNbt,
            ItemStack returnedEmptyCage
    ) {}

    public record ProducedOutput(
            @Nullable ItemStack item,
            @Nullable FluidStack fluid,
            long amount
    ) {
        public static ProducedOutput ofItem(ItemStack template, long amount) {
            return new ProducedOutput(template.copyWithCount(1), null, amount);
        }

        public static ProducedOutput ofFluid(FluidStack template, long amount) {
            return new ProducedOutput(null, template.copyWithAmount(1), amount);
        }
    }

    private static boolean reflectChecked;
    private static boolean pbLoaded;
    private static Method cageIsFilled;
    private static Method cageGetEntityFromStack;
    private static Method cageCaptureEntity;
    private static Method cageGetBeeType;
    private static Method beeHelperGetBeeProduce;
    private static Class<?> productiveBeeClass;
    private static Method pbGetBeeType;
    private static Method pbGetAttributeValue;
    private static Method pbIsFlowerBlock;
    private static Method pbIsFlowerItem;
    private static Object geneAttrProductivity;
    private static Method geneValueGetValue;
    private static Object beeReloadListenerInstance;
    private static Method beeReloadGetData;

    /** 按维度与蜂种 key 缓存的瞬态蜜蜂实例（用于花校验与产出查询，避免每 tick 创建实体）。 */
    private static final Map<String, Bee> TRANSIENT_BEES = new HashMap<>();

    private ProductiveBeesHiveBridge() {}

    public static boolean isLoaded() {
        init();
        return pbLoaded;
    }

    public static void clearCaches() {
        TRANSIENT_BEES.clear();
    }

    private static void init() {
        if (reflectChecked) {
            return;
        }
        reflectChecked = true;
        pbLoaded = ModList.get() != null && ModList.get().isLoaded("productivebees");
        if (!pbLoaded) {
            return;
        }
        try {
            Class<?> cageCls = Class.forName("cy.jdkdigital.productivebees.common.item.BeeCage");
            cageIsFilled = cageCls.getMethod("isFilled", ItemStack.class);
            cageGetEntityFromStack = cageCls.getMethod("getEntityFromStack", ItemStack.class, Level.class, boolean.class);
            cageCaptureEntity = cageCls.getMethod("captureEntity", Bee.class, ItemStack.class);
            cageGetBeeType = cageCls.getMethod("getBeeType", ItemStack.class);

            Class<?> helperCls = Class.forName("cy.jdkdigital.productivebees.util.BeeHelper");
            beeHelperGetBeeProduce = helperCls.getMethod("getBeeProduce", Level.class, Bee.class, boolean.class, double.class);

            productiveBeeClass = Class.forName("cy.jdkdigital.productivebees.common.entity.bee.ProductiveBee");
            pbGetBeeType = productiveBeeClass.getMethod("getBeeType");
            Class<?> geneAttrCls = Class.forName("cy.jdkdigital.productivebees.util.GeneAttribute");
            pbGetAttributeValue = productiveBeeClass.getMethod("getAttributeValue", geneAttrCls);
            geneAttrProductivity = geneAttrCls.getField("PRODUCTIVITY").get(null);
            Class<?> geneValueCls = Class.forName("cy.jdkdigital.productivebees.util.GeneValue");
            geneValueGetValue = geneValueCls.getMethod("getValue");
            pbIsFlowerBlock = productiveBeeClass.getMethod("isFlowerBlock", BlockState.class);
            pbIsFlowerItem = productiveBeeClass.getMethod("isFlowerItem", ItemStack.class);

            Class<?> reloadCls = Class.forName("cy.jdkdigital.productivebees.setup.BeeReloadListener");
            beeReloadListenerInstance = reloadCls.getField("INSTANCE").get(null);
            beeReloadGetData = reloadCls.getMethod("getData", String.class);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("ProductiveBees hive bridge partial reflection init failed", t);
        }
    }

    /** 是否为可投入蜂箱的蜜蜂物品（装有蜜蜂的蜜蜂笼或蜜蜂刷怪蛋）。 */
    public static boolean isAcceptableBeeInput(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return false;
        }
        if (isFilledBeeCage(stack)) {
            return true;
        }
        if ("minecraft:bee_spawn_egg".equals(id.toString())) {
            return true;
        }
        return "productivebees".equals(id.getNamespace()) && id.getPath().startsWith("spawn_egg_");
    }

    public static boolean isEmptyBeeCage(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"productivebees".equals(id.getNamespace())) {
            return false;
        }
        if (!"bee_cage".equals(id.getPath()) && !"sturdy_bee_cage".equals(id.getPath())) {
            return false;
        }
        return !isFilledBeeCage(stack);
    }

    public static boolean isFilledBeeCage(ItemStack stack) {
        init();
        if (!pbLoaded || cageIsFilled == null || stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"productivebees".equals(id.getNamespace())) {
            return false;
        }
        if (!"bee_cage".equals(id.getPath()) && !"sturdy_bee_cage".equals(id.getPath())) {
            return false;
        }
        try {
            Object res = cageIsFilled.invoke(null, stack);
            return res instanceof Boolean b && b;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 解析蜜蜂刷怪蛋或装蜂笼子；不合法返回 {@code null}。 */
    @Nullable
    public static ParsedBee parseBeeItem(Level level, ItemStack stack) {
        init();
        if (level == null || stack == null || stack.isEmpty()) {
            return null;
        }

        // 1. 装有蜜蜂的蜜蜂笼 / 坚固蜜蜂笼
        if (isFilledBeeCage(stack)) {
            try {
                Object rawBee = cageGetEntityFromStack.invoke(null, stack, level, false);
                if (rawBee instanceof Bee bee) {
                    ParsedBee parsed = extractFromEntity(bee, new ItemStack(stack.getItem(), 1));
                    if (parsed != null) {
                        return parsed;
                    }
                }
            } catch (Throwable t) {
                ae2lunyi.LOGGER.debug("Failed to read Bee from BeeCage", t);
            }
            return null;
        }

        // 2. 刷怪蛋（原版蜜蜂刷怪蛋 + 丰产蜜蜂全部刷怪蛋）
        if (!(stack.getItem() instanceof SpawnEggItem egg)) {
            return null;
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null) {
            return null;
        }
        boolean isBeeEgg = "minecraft:bee_spawn_egg".equals(itemId.toString())
                || ("productivebees".equals(itemId.getNamespace()) && itemId.getPath().startsWith("spawn_egg_"));
        if (!isBeeEgg) {
            return null;
        }
        try {
            EntityType<?> entityType = egg.getType(stack);
            Entity created = entityType.create(level);
            if (!(created instanceof Bee bee)) {
                return null;
            }
            CustomData entityData = stack.get(DataComponents.ENTITY_DATA);
            if (entityData != null && !entityData.isEmpty()) {
                CompoundTag tag = entityData.copyTag();
                tag.remove("UUID");
                bee.load(tag);
            }
            return extractFromEntity(bee, ItemStack.EMPTY);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to parse bee spawn egg {}", itemId, t);
            return null;
        }
    }

    @Nullable
    private static ParsedBee extractFromEntity(Bee bee, ItemStack returnedEmptyCage) {
        ResourceLocation entityRl = BuiltInRegistries.ENTITY_TYPE.getKey(bee.getType());
        if (entityRl == null) {
            return null;
        }
        String entityTypeId = entityRl.toString();
        String beeType = entityTypeId;
        int productivityGene = 0;

        if (productiveBeeClass != null && productiveBeeClass.isInstance(bee)) {
            try {
                Object rawType = pbGetBeeType.invoke(bee);
                if (rawType != null && !rawType.toString().isEmpty()) {
                    beeType = rawType.toString();
                }
            } catch (Throwable ignored) {
                // 使用 entityTypeId
            }
            try {
                Object geneVal = pbGetAttributeValue.invoke(bee, geneAttrProductivity);
                if (geneVal != null && geneValueGetValue != null) {
                    Object rawInt = geneValueGetValue.invoke(geneVal);
                    if (rawInt instanceof Number n) {
                        productivityGene = Math.max(0, Math.min(3, n.intValue()));
                    }
                }
            } catch (Throwable ignored) {
                // 默认普通产量基因
            }
        }

        CompoundTag nbt = new CompoundTag();
        try {
            bee.saveWithoutId(nbt);
            nbt.remove("UUID");
            nbt.remove("Pos");
            nbt.remove("Motion");
            nbt.remove("Rotation");
            nbt.putString("id", entityTypeId);
        } catch (Throwable ignored) {
            // 保留最小 NBT
        }
        String displayName = bee.getDisplayName().getString();
        return new ParsedBee(beeType, entityTypeId, productivityGene, displayName, nbt, returnedEmptyCage);
    }

    /** 用空蜜蜂笼将蜂箱内一条记录还原封装成一只带原始基因的装蜂笼子。 */
    public static ItemStack captureIntoCage(Level level, AstralBeehiveData.BeeEntry entry, ItemStack emptyCage) {
        init();
        if (!pbLoaded || cageCaptureEntity == null || level == null || entry == null || emptyCage.isEmpty()) {
            return ItemStack.EMPTY;
        }
        Bee bee = createBeeEntity(level, entry);
        if (bee == null) {
            return ItemStack.EMPTY;
        }
        try {
            ItemStack filled = emptyCage.copyWithCount(1);
            cageCaptureEntity.invoke(null, bee, filled);
            if (isFilledBeeCage(filled)) {
                return filled;
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to capture bee {} into cage", entry.beeType, t);
        }
        return ItemStack.EMPTY;
    }

    @Nullable
    private static Bee getOrCreateTransientBee(Level level, AstralBeehiveData.BeeEntry entry) {
        String cacheKey = level.dimension().location() + "|" + entry.key;
        Bee cached = TRANSIENT_BEES.get(cacheKey);
        if (cached != null && cached.level() == level) {
            return cached;
        }
        Bee created = createBeeEntity(level, entry);
        if (created != null) {
            TRANSIENT_BEES.put(cacheKey, created);
        }
        return created;
    }

    @Nullable
    private static Bee createBeeEntity(Level level, AstralBeehiveData.BeeEntry entry) {
        ResourceLocation entityRl = ResourceLocation.tryParse(entry.entityTypeId);
        if (entityRl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(entityRl)) {
            return null;
        }
        try {
            Entity created = BuiltInRegistries.ENTITY_TYPE.get(entityRl).create(level);
            if (!(created instanceof Bee bee)) {
                return null;
            }
            if (entry.templateEntityNbt != null && !entry.templateEntityNbt.isEmpty()) {
                CompoundTag copy = entry.templateEntityNbt.copy();
                copy.remove("UUID");
                bee.load(copy);
            } else if ("productivebees:configurable_bee".equals(entry.entityTypeId)) {
                CompoundTag tag = new CompoundTag();
                tag.putString("type", entry.beeType);
                bee.load(tag);
            }
            return bee;
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to instantiate bee entity {}", entry.beeType, t);
            return null;
        }
    }

    /** 校验共享花库中是否存在满足该蜜蜂采蜜需求的花方块/物品/流体。 */
    public static boolean matchesAnyFlower(Level level, AstralBeehiveData.BeeEntry entry, List<ItemStack> flowers) {
        if (level == null || entry == null || flowers == null || flowers.isEmpty()) {
            return false;
        }
        Bee bee = getOrCreateTransientBee(level, entry);
        if (bee == null) {
            return false;
        }
        boolean isPb = productiveBeeClass != null && productiveBeeClass.isInstance(bee);
        for (ItemStack flower : flowers) {
            if (flower == null || flower.isEmpty()) {
                continue;
            }
            if (isPb) {
                try {
                    if (pbIsFlowerItem != null && Boolean.TRUE.equals(pbIsFlowerItem.invoke(bee, flower))) {
                        return true;
                    }
                } catch (Throwable ignored) {
                    // 尝试方块判定
                }
                if (flower.getItem() instanceof BlockItem blockItem) {
                    try {
                        BlockState state = blockItem.getBlock().defaultBlockState();
                        if (pbIsFlowerBlock != null && Boolean.TRUE.equals(pbIsFlowerBlock.invoke(bee, state))) {
                            return true;
                        }
                    } catch (Throwable ignored) {
                        // 忽略
                    }
                }
                if (flower.getItem() instanceof BucketItem bucket) {
                    try {
                        Fluid fluid = bucket.content;
                        if (fluid != null && fluid != Fluids.EMPTY) {
                            BlockState fluidBlock = fluid.defaultFluidState().createLegacyBlock();
                            if (pbIsFlowerBlock != null && Boolean.TRUE.equals(pbIsFlowerBlock.invoke(bee, fluidBlock))) {
                                return true;
                            }
                        }
                    } catch (Throwable ignored) {
                        // 忽略
                    }
                }
            } else {
                // 原版蜜蜂：支持所有 #minecraft:flowers 花方块/物品
                if (flower.is(ItemTags.FLOWERS)) {
                    return true;
                }
                if (flower.getItem() instanceof BlockItem blockItem
                        && blockItem.getBlock().defaultBlockState().is(BlockTags.FLOWERS)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 返回该蜜蜂所需花的简短说明（用于 UI 缺花提示）。 */
    public static String describeRequiredFlower(AstralBeehiveData.BeeEntry entry) {
        init();
        if (entry == null) {
            return "";
        }
        if ("minecraft:bee".equals(entry.beeType)) {
            return "#minecraft:flowers";
        }
        if (pbLoaded && beeReloadListenerInstance != null && beeReloadGetData != null) {
            try {
                Object rawTag = beeReloadGetData.invoke(beeReloadListenerInstance, entry.beeType);
                if (rawTag instanceof CompoundTag data && !data.isEmpty()) {
                    if (data.contains("flowerBlock") && !data.getString("flowerBlock").isEmpty()) {
                        return resolveBlockOrItemName(data.getString("flowerBlock"));
                    }
                    if (data.contains("flowerItem") && !data.getString("flowerItem").isEmpty()) {
                        return resolveBlockOrItemName(data.getString("flowerItem"));
                    }
                    if (data.contains("flowerFluid") && !data.getString("flowerFluid").isEmpty()) {
                        return data.getString("flowerFluid");
                    }
                    if (data.contains("flowerTag") && !data.getString("flowerTag").isEmpty()) {
                        return "#" + data.getString("flowerTag");
                    }
                }
            } catch (Throwable ignored) {
                // 退回默认花提示
            }
        }
        return "#minecraft:flowers";
    }

    private static String resolveBlockOrItemName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl != null) {
            if (BuiltInRegistries.ITEM.containsKey(rl) && BuiltInRegistries.ITEM.get(rl) != Items.AIR) {
                return BuiltInRegistries.ITEM.get(rl).getDescription().getString();
            }
            if (BuiltInRegistries.BLOCK.containsKey(rl)) {
                return BuiltInRegistries.BLOCK.get(rl).getName().getString();
            }
        }
        return id;
    }

    /**
     * 计算一条蜂箱记录在一个产出周期内的全部产物（含只数、蜜蜂基因、研究产量倍率、蜜脾块升级与可选 100% 满额自动离心）。
     */
    public static List<ProducedOutput> computeCycleOutputs(Level level,
                                                           AstralBeehiveData.BeeEntry entry,
                                                           boolean combBlockUnlocked,
                                                           int researchProdMultiplier,
                                                           boolean autoCentrifuge) {
        init();
        if (level == null || entry == null || entry.count <= 0L) {
            return List.of();
        }
        Bee bee = getOrCreateTransientBee(level, entry);
        if (bee == null) {
            return List.of();
        }

        // 1. 取单只蜜蜂的基础产出（复用 Productive Bees 原版 BeeHelper.getBeeProduce，自动兼容所有蜜蜂基因与蜜脾块升级）
        List<ItemStack> singleProduce = new ArrayList<>();
        if (pbLoaded && beeHelperGetBeeProduce != null) {
            try {
                Object raw = beeHelperGetBeeProduce.invoke(null, level, bee, combBlockUnlocked, 1.0D);
                if (raw instanceof List<?> list) {
                    for (Object o : list) {
                        if (o instanceof ItemStack st && !st.isEmpty()) {
                            singleProduce.add(st.copy());
                        }
                    }
                }
            } catch (Throwable t) {
                ae2lunyi.LOGGER.debug("BeeHelper.getBeeProduce failed for {}", entry.beeType, t);
            }
        }
        if (singleProduce.isEmpty() && "minecraft:bee".equals(entry.beeType)) {
            singleProduce.add(new ItemStack(combBlockUnlocked ? Items.HONEYCOMB_BLOCK : Items.HONEYCOMB, 1));
        }
        if (singleProduce.isEmpty()) {
            return List.of();
        }

        // 2. 乘以蜂箱只数 × 研究产量倍率（1X / 2X / 4X / 6X / 10X）
        long totalMult = saturatingMul(entry.count, Math.max(1L, researchProdMultiplier));
        List<ProducedOutput> out = new ArrayList<>();

        for (ItemStack stack : singleProduce) {
            if (stack.isEmpty()) {
                continue;
            }
            ItemStack finalStack = combBlockUnlocked ? upgradeToCombBlockIfPossible(stack) : stack;
            long count = saturatingMul(Math.max(1L, finalStack.getCount()), totalMult);

            if (autoCentrifuge) {
                List<ProducedOutput> centrifuged = centrifugeFullOutput(level, finalStack, count);
                if (!centrifuged.isEmpty()) {
                    out.addAll(centrifuged);
                    continue;
                }
            }
            out.add(ProducedOutput.ofItem(finalStack, count));
        }
        return mergeOutputs(out);
    }

    /** 将单蜜脾升级为对应的蜜脾块（保留 bee_type 组件）；非可转换物品保持原样。 */
    private static ItemStack upgradeToCombBlockIfPossible(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return stack;
        }
        String blockIdStr = switch (id.toString()) {
            case "minecraft:honeycomb" -> "minecraft:honeycomb_block";
            case "productivebees:configurable_honeycomb" -> "productivebees:configurable_comb";
            case "productivebees:honeycomb_ghostly" -> "productivebees:comb_ghostly";
            case "productivebees:honeycomb_milky" -> "productivebees:comb_milky";
            case "productivebees:honeycomb_powdery" -> "productivebees:comb_powdery";
            default -> null;
        };
        if (blockIdStr == null) {
            return stack;
        }
        ResourceLocation blockRl = ResourceLocation.tryParse(blockIdStr);
        if (blockRl == null || !BuiltInRegistries.ITEM.containsKey(blockRl)) {
            return stack;
        }
        Item blockItem = BuiltInRegistries.ITEM.get(blockRl);
        if (blockItem == Items.AIR) {
            return stack;
        }
        ItemStack blockStack = new ItemStack(blockItem, stack.getCount());
        if (!stack.getComponentsPatch().isEmpty()) {
            blockStack.applyComponents(stack.getComponentsPatch());
        }
        return blockStack;
    }

    /**
     * 按 100% 满额产出执行自动离心（单蜜脾 1×、蜜脾块 4×），返回物品与流体全部产物。
     * 找不到对应离心配方时返回空表（调用方回退为直接输出原蜜脾）。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<ProducedOutput> centrifugeFullOutput(Level level, ItemStack combOrBlock, long count) {
        if (count <= 0L) {
            return List.of();
        }
        RecipeType<?> centType = BuiltInRegistries.RECIPE_TYPE.get(CENTRIFUGE_TYPE_ID);
        if (centType == null) {
            return List.of();
        }
        // 先直接匹配（单蜜脾或直接蜜脾块配方），找不到再尝试按蜜脾块 4× 折算为单蜜脾
        long scale = 1L;
        ItemStack probe = combOrBlock.copyWithCount(1);
        RecipeHolder<?> matched = findMatchingCentrifugeRecipe(level, (RecipeType) centType, probe);
        if (matched == null) {
            ItemStack single = combBlockToSingleComb(probe);
            if (!single.isEmpty()) {
                matched = findMatchingCentrifugeRecipe(level, (RecipeType) centType, single);
                scale = 4L;
            }
        }
        if (matched == null) {
            return List.of();
        }

        long totalBatches = saturatingMul(count, scale);
        List<ProducedOutput> results = new ArrayList<>();
        Object recipe = matched.value();

        // 物品产物：全部按 100% 满额（max）产出
        try {
            Object rawOutputs = recipe.getClass().getMethod("getRecipeOutputs").invoke(recipe);
            if (rawOutputs instanceof Map<?, ?> map) {
                for (var entry : map.entrySet()) {
                    if (!(entry.getKey() instanceof ItemStack outStack) || outStack.isEmpty()) {
                        continue;
                    }
                    int max = Math.max(1, outStack.getCount());
                    Object chanced = entry.getValue();
                    if (chanced != null) {
                        try {
                            Object rawMax = chanced.getClass().getMethod("max").invoke(chanced);
                            if (rawMax instanceof Number n && n.intValue() > 0) {
                                max = n.intValue();
                            }
                        } catch (Throwable ignored) {
                            // 使用 stack count
                        }
                    }
                    results.add(ProducedOutput.ofItem(outStack, saturatingMul(totalBatches, max)));
                }
            }
        } catch (Throwable ignored) {
            // 忽略
        }

        // 流体产物：100% 满额产出
        try {
            Object rawFluid = recipe.getClass().getMethod("getFluidOutputs").invoke(recipe);
            if (rawFluid instanceof FluidStack fluid && !fluid.isEmpty() && fluid.getAmount() > 0) {
                results.add(ProducedOutput.ofFluid(fluid, saturatingMul(totalBatches, fluid.getAmount())));
            }
        } catch (Throwable ignored) {
            // 忽略
        }
        return results;
    }

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RecipeHolder<?> findMatchingCentrifugeRecipe(Level level, RecipeType type, ItemStack probe) {
        try {
            var list = level.getRecipeManager().getAllRecipesFor(type);
            for (Object obj : list) {
                if (!(obj instanceof RecipeHolder<?> holder)) {
                    continue;
                }
                Object recipe = holder.value();
                try {
                    Field f = recipe.getClass().getField("ingredient");
                    Object rawIng = f.get(recipe);
                    if (rawIng instanceof Ingredient ing && ing.test(probe)) {
                        return holder;
                    }
                } catch (Throwable ignored) {
                    // 跳过
                }
            }
        } catch (Throwable ignored) {
            // 忽略
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ItemStack combBlockToSingleComb(ItemStack blockStack) {
        if (blockStack.is(Items.HONEYCOMB_BLOCK)) {
            return new ItemStack(Items.HONEYCOMB, 1);
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(blockStack.getItem());
        if (id == null || !"productivebees".equals(id.getNamespace())) {
            return ItemStack.EMPTY;
        }
        String singlePath = switch (id.getPath()) {
            case "configurable_comb" -> "configurable_honeycomb";
            case "comb_ghostly" -> "honeycomb_ghostly";
            case "comb_milky" -> "honeycomb_milky";
            case "comb_powdery" -> "honeycomb_powdery";
            default -> null;
        };
        if (singlePath == null) {
            return ItemStack.EMPTY;
        }
        ResourceLocation singleRl = ResourceLocation.fromNamespaceAndPath("productivebees", singlePath);
        if (!BuiltInRegistries.ITEM.containsKey(singleRl)) {
            return ItemStack.EMPTY;
        }
        ItemStack single = new ItemStack(BuiltInRegistries.ITEM.get(singleRl), 1);
        DataComponentType beeType = BuiltInRegistries.DATA_COMPONENT_TYPE.get(BEE_TYPE_COMPONENT);
        if (beeType != null) {
            Object val = blockStack.get(beeType);
            if (val != null) {
                single.set(beeType, val);
            }
        } else if (!blockStack.getComponentsPatch().isEmpty()) {
            single.applyComponents(blockStack.getComponentsPatch());
        }
        return single;
    }

    private static List<ProducedOutput> mergeOutputs(List<ProducedOutput> raw) {
        if (raw.size() <= 1) {
            return raw;
        }
        List<ProducedOutput> merged = new ArrayList<>(raw.size());
        for (ProducedOutput entry : raw) {
            boolean found = false;
            for (int i = 0; i < merged.size(); i++) {
                ProducedOutput cur = merged.get(i);
                if (entry.item() != null && cur.item() != null
                        && ItemStack.isSameItemSameComponents(entry.item(), cur.item())) {
                    merged.set(i, ProducedOutput.ofItem(cur.item(), saturatingAdd(cur.amount(), entry.amount())));
                    found = true;
                    break;
                }
                if (entry.fluid() != null && cur.fluid() != null
                        && FluidStack.isSameFluidSameComponents(entry.fluid(), cur.fluid())) {
                    merged.set(i, ProducedOutput.ofFluid(cur.fluid(), saturatingAdd(cur.amount(), entry.amount())));
                    found = true;
                    break;
                }
            }
            if (!found) {
                merged.add(entry);
            }
        }
        return merged;
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0L) {
            return Long.MAX_VALUE;
        }
        return r;
    }

    private static long saturatingMul(long a, long b) {
        if (a <= 0L || b <= 0L) {
            return 0L;
        }
        if (a > Long.MAX_VALUE / b) {
            return Long.MAX_VALUE;
        }
        return a * b;
    }
}
