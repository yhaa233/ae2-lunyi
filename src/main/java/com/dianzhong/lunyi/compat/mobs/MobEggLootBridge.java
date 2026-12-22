package com.dianzhong.lunyi.compat.mobs;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralMobFarmData;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import com.mojang.datafixers.util.Either;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.CompositeEntryBase;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.entries.NestedLootTable;
import net.minecraft.world.level.storage.loot.entries.TagEntry;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jetbrains.annotations.Nullable;

/**
 * 星渊仪「生灵」产线模块的刷怪蛋解析与全掉落物计算桥。
 * <p>
 * 结合两种策略并按生物类型缓存（数据包重载时自动清空缓存，确保 1 tick 满速运转零卡顿）：
 * <ol>
 *   <li><b>静态战利品表递归解析</b>：遍历 {@code LootTable -> LootPool -> LootItem / TagEntry / Composite / NestedLootTable}，
 *       确保包含玩家击杀限定及极低概率稀有掉落（如凋灵骷髅头颅、烈焰棒、恶魂之泪、兔子脚、三叉戟等）；</li>
 *   <li><b>虚拟实体玩家击杀模拟</b>：在内存中创建不加入世界的虚拟实体并模拟高幸运玩家击杀（用完立即 discard），
 *       兼容动态战利品表（如绵羊羊毛色）及全部 NeoForge {@code GlobalLootModifier} / KubeJS {@code LootJS} 模组追加掉落；</li>
 *   <li><b>原版硬编码特殊掉落补齐</b>：如凋灵 {@code minecraft:wither} 的下界之星（原版写在 {@code dropCustomDeathLoot} 而非战利品表 JSON 中）。</li>
 * </ol>
 */
public final class MobEggLootBridge {
    private static final int SIMULATED_ROLLS = 16;
    private static final int MAX_TAG_EXPANSION = 16;
    private static final int MAX_NESTED_DEPTH = 5;

    public record ParsedEgg(
            String eggItemId,
            String entityTypeId,
            String displayName
    ) {}

    public record DropTemplate(ItemStack stack, int baseCount) {}

    public record ProducedItem(ItemStack stack, long amount) {}

    private static final Map<String, List<DropTemplate>> DROP_CACHE = new ConcurrentHashMap<>();

    private static volatile boolean reflectInit;
    private static @Nullable Field lootTablePoolsField;
    private static @Nullable Field lootPoolEntriesField;
    private static @Nullable Field lootItemItemField;
    private static @Nullable Field tagEntryTagField;
    private static @Nullable Field compositeChildrenField;
    private static @Nullable Field nestedContentsField;

    private MobEggLootBridge() {}

    public static void clearCache() {
        DROP_CACHE.clear();
    }

    /** 判断物品是否为星渊仪「生灵」模块可接收的生物刷怪蛋。 */
    public static boolean isAcceptableEgg(@Nullable ItemStack stack) {
        return parseEgg(stack) != null;
    }

    /** 解析刷怪蛋，提取蛋物品 ID、目标生物类型 ID 与生物本地化显示名。 */
    @Nullable
    public static ParsedEgg parseEgg(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof SpawnEggItem egg)) {
            return null;
        }
        ResourceLocation eggRl = BuiltInRegistries.ITEM.getKey(egg);
        if (eggRl == null) {
            return null;
        }
        EntityType<?> entityType;
        try {
            entityType = egg.getType(stack);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to read EntityType from spawn egg {}", stack, t);
            return null;
        }
        if (entityType == null || entityType == EntityType.PLAYER) {
            return null;
        }
        ResourceLocation entityRl = BuiltInRegistries.ENTITY_TYPE.getKey(entityType);
        if (entityRl == null) {
            return null;
        }
        String displayName = entityType.getDescription().getString();
        if (displayName == null || displayName.isEmpty()) {
            displayName = stack.getHoverName().getString();
        }
        return new ParsedEgg(eggRl.toString(), entityRl.toString(), displayName);
    }

    /** 根据蛋物品 ID 与数量重建刷怪蛋物品栈（单次上限自动裁剪至最大堆叠数）。 */
    public static ItemStack createEggStack(String eggItemId, int count) {
        if (eggItemId == null || eggItemId.isEmpty() || count <= 0) {
            return ItemStack.EMPTY;
        }
        ResourceLocation rl = ResourceLocation.tryParse(eggItemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        int clamped = Math.min(count, Math.max(1, item.getDefaultMaxStackSize()));
        return new ItemStack(item, clamped);
    }

    /** 计算一次产线周期中某条生物记录的全部产物。 */
    public static List<ProducedItem> computeCycleOutputs(@Nullable ServerLevel level,
                                                         AstralMobFarmData.MobEntry entry,
                                                         long yieldMult) {
        if (level == null || entry == null || entry.count <= 0 || yieldMult <= 0L) {
            return List.of();
        }
        List<DropTemplate> templates = resolveDrops(level, entry.entityTypeId);
        if (templates.isEmpty()) {
            return List.of();
        }
        long scale = AstralSeedVaultData.saturatingMul(entry.count, yieldMult);
        if (scale <= 0L) {
            return List.of();
        }
        List<ProducedItem> out = new ArrayList<>(templates.size());
        for (DropTemplate tpl : templates) {
            if (tpl.stack().isEmpty() || tpl.baseCount() <= 0) {
                continue;
            }
            long amount = AstralSeedVaultData.saturatingMul(tpl.baseCount(), scale);
            if (amount > 0L) {
                out.add(new ProducedItem(tpl.stack().copyWithCount(1), amount));
            }
        }
        return out;
    }

    /** 生成 UI 悬浮提示用的产物摘要。 */
    public static String formatOutputSummary(@Nullable ServerLevel level, String entityTypeId) {
        if (level == null || entityTypeId == null || entityTypeId.isEmpty()) {
            return "";
        }
        List<DropTemplate> drops = resolveDrops(level, entityTypeId);
        if (drops.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>(Math.min(8, drops.size()));
        int limit = Math.min(8, drops.size());
        for (int i = 0; i < limit; i++) {
            DropTemplate d = drops.get(i);
            String name = d.stack().getHoverName().getString();
            parts.add(d.baseCount() > 1 ? name + "×" + d.baseCount() : name);
        }
        String joined = String.join(", ", parts);
        if (drops.size() > limit) {
            joined += " +" + (drops.size() - limit);
        }
        return joined;
    }

    /** 获取某生物类型的全部稳定产物列表（带服务端会话缓存）。 */
    public static List<DropTemplate> resolveDrops(@Nullable ServerLevel level, @Nullable String entityTypeId) {
        if (level == null || entityTypeId == null || entityTypeId.isEmpty()) {
            return List.of();
        }
        List<DropTemplate> cached = DROP_CACHE.get(entityTypeId);
        if (cached != null) {
            return cached;
        }
        ResourceLocation rl = ResourceLocation.tryParse(entityTypeId);
        if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
            return List.of();
        }
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
        List<DropTemplate> computed = computeDrops(level, type);
        DROP_CACHE.put(entityTypeId, computed);
        return computed;
    }

    private static List<DropTemplate> computeDrops(ServerLevel level, EntityType<?> type) {
        List<DropTemplate> merged = new ArrayList<>();
        Set<ResourceKey<LootTable>> visitedTables = new HashSet<>();

        // 1. 静态解析默认战利品表
        ResourceKey<LootTable> defaultTableKey = type.getDefaultLootTable();
        if (defaultTableKey != null) {
            collectFromTableKey(level, defaultTableKey, visitedTables, merged, 0);
        }

        // 2. 创建虚拟实体（不加入世界），读取动态战利品表并执行玩家击杀模拟以兼容 GLM / LootJS
        Entity virtualEntity = null;
        try {
            virtualEntity = type.create(level);
            if (virtualEntity instanceof LivingEntity living) {
                ResourceKey<LootTable> instanceTableKey = living.getLootTable();
                if (instanceTableKey != null && !visitedTables.contains(instanceTableKey)) {
                    collectFromTableKey(level, instanceTableKey, visitedTables, merged, 0);
                }
                ResourceKey<LootTable> rollKey = instanceTableKey != null ? instanceTableKey : defaultTableKey;
                if (rollKey != null) {
                    sampleSimulatedKills(level, living, rollKey, merged);
                }
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Virtual entity loot simulation skipped for {}", type, t);
        } finally {
            if (virtualEntity != null) {
                try {
                    virtualEntity.discard();
                } catch (Throwable ignored) {
                    // 忽略未加入世界实体的清理异常
                }
            }
        }

        // 3. 补齐原版硬编码在 dropCustomDeathLoot 中的核心掉落（如凋灵下界之星）
        if (type == EntityType.WITHER) {
            mergeDrop(merged, new ItemStack(Items.NETHER_STAR, 1));
        }

        return List.copyOf(merged);
    }

    private static void sampleSimulatedKills(ServerLevel level, LivingEntity living,
                                             ResourceKey<LootTable> tableKey, List<DropTemplate> merged) {
        try {
            LootTable table = level.getServer().reloadableRegistries().getLootTable(tableKey);
            if (table == LootTable.EMPTY) {
                return;
            }
            FakePlayer fakePlayer = null;
            try {
                fakePlayer = FakePlayerFactory.getMinecraft(level);
            } catch (Throwable ignored) {
                fakePlayer = null;
            }
            DamageSource damageSource = fakePlayer != null
                    ? level.damageSources().playerAttack(fakePlayer)
                    : level.damageSources().generic();
            LootParams.Builder builder = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, living)
                    .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .withParameter(LootContextParams.DAMAGE_SOURCE, damageSource)
                    .withLuck(10.0F);
            if (fakePlayer != null) {
                builder.withOptionalParameter(LootContextParams.ATTACKING_ENTITY, fakePlayer)
                        .withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, fakePlayer)
                        .withParameter(LootContextParams.LAST_DAMAGE_PLAYER, fakePlayer);
            }
            LootParams params = builder.create(LootContextParamSets.ENTITY);

            for (int i = 0; i < SIMULATED_ROLLS; i++) {
                List<ItemStack> rolled = table.getRandomItems(params);
                for (ItemStack stack : rolled) {
                    mergeDrop(merged, stack);
                }
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Simulated loot roll skipped for {}", tableKey, t);
        }
    }

    private static void collectFromTableKey(ServerLevel level, ResourceKey<LootTable> key,
                                            Set<ResourceKey<LootTable>> visited,
                                            List<DropTemplate> merged, int depth) {
        if (key == null || depth > MAX_NESTED_DEPTH || !visited.add(key)) {
            return;
        }
        try {
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            if (table != null && table != LootTable.EMPTY) {
                collectFromTable(level, table, visited, merged, depth);
            }
        } catch (Throwable ignored) {
            // 忽略缺失或损坏的战利品表
        }
    }

    private static void collectFromTable(ServerLevel level, LootTable table,
                                         Set<ResourceKey<LootTable>> visited,
                                         List<DropTemplate> merged, int depth) {
        if (table == null || table == LootTable.EMPTY || depth > MAX_NESTED_DEPTH) {
            return;
        }
        initReflection();
        if (lootTablePoolsField == null || lootPoolEntriesField == null) {
            return;
        }
        try {
            Object rawPools = lootTablePoolsField.get(table);
            if (!(rawPools instanceof Collection<?> pools)) {
                return;
            }
            for (Object poolObj : pools) {
                if (!(poolObj instanceof LootPool pool)) {
                    continue;
                }
                Object rawEntries = lootPoolEntriesField.get(pool);
                if (!(rawEntries instanceof List<?> entries)) {
                    continue;
                }
                for (Object entryObj : entries) {
                    if (entryObj instanceof LootPoolEntryContainer entry) {
                        collectFromEntry(level, entry, visited, merged, depth);
                    }
                }
            }
        } catch (Throwable ignored) {
            // 忽略反射异常
        }
    }

    @SuppressWarnings("unchecked")
    private static void collectFromEntry(ServerLevel level, LootPoolEntryContainer entry,
                                         Set<ResourceKey<LootTable>> visited,
                                         List<DropTemplate> merged, int depth) throws Throwable {
        if (entry instanceof LootItem lootItem && lootItemItemField != null) {
            Object raw = lootItemItemField.get(lootItem);
            if (raw instanceof Holder<?> holder && holder.value() instanceof Item item && item != Items.AIR) {
                mergeDrop(merged, new ItemStack(item, 1));
            }
        } else if (entry instanceof TagEntry tagEntry && tagEntryTagField != null) {
            Object rawTag = tagEntryTagField.get(tagEntry);
            if (rawTag instanceof TagKey<?> tagKey) {
                var optTag = BuiltInRegistries.ITEM.getTag((TagKey<Item>) tagKey);
                if (optTag.isPresent()) {
                    int added = 0;
                    for (Holder<Item> holder : optTag.get()) {
                        if (added >= MAX_TAG_EXPANSION) {
                            break;
                        }
                        Item item = holder.value();
                        if (item != Items.AIR) {
                            mergeDrop(merged, new ItemStack(item, 1));
                            added++;
                        }
                    }
                }
            }
        } else if (entry instanceof CompositeEntryBase composite && compositeChildrenField != null) {
            Object rawChildren = compositeChildrenField.get(composite);
            if (rawChildren instanceof List<?> children) {
                for (Object child : children) {
                    if (child instanceof LootPoolEntryContainer c) {
                        collectFromEntry(level, c, visited, merged, depth);
                    }
                }
            }
        } else if (entry instanceof NestedLootTable nested && nestedContentsField != null) {
            Object rawContents = nestedContentsField.get(nested);
            if (rawContents instanceof Either<?, ?> either) {
                if (either.left().isPresent() && either.left().get() instanceof ResourceKey<?> key) {
                    collectFromTableKey(level, (ResourceKey<LootTable>) key, visited, merged, depth + 1);
                } else if (either.right().isPresent() && either.right().get() instanceof LootTable direct) {
                    collectFromTable(level, direct, visited, merged, depth + 1);
                }
            }
        }
    }

    /** 合并产物并去重（过滤空气与刷怪蛋自身，避免无限刷蛋套娃）。 */
    static void mergeDrop(List<DropTemplate> merged, @Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getItem() == Items.AIR
                || stack.getItem() instanceof SpawnEggItem) {
            return;
        }
        int count = Math.max(1, stack.getCount());
        ItemStack unit = stack.copyWithCount(1);
        for (int i = 0; i < merged.size(); i++) {
            DropTemplate existing = merged.get(i);
            if (ItemStack.isSameItemSameComponents(existing.stack(), unit)) {
                if (count > existing.baseCount()) {
                    merged.set(i, new DropTemplate(existing.stack(), count));
                }
                return;
            }
        }
        merged.add(new DropTemplate(unit, count));
    }

    private static void initReflection() {
        if (reflectInit) {
            return;
        }
        reflectInit = true;
        lootTablePoolsField = findField(LootTable.class, "pools", List.class);
        lootPoolEntriesField = findField(LootPool.class, "entries", List.class);
        lootItemItemField = findField(LootItem.class, "item", Holder.class);
        tagEntryTagField = findField(TagEntry.class, "tag", TagKey.class);
        compositeChildrenField = findField(CompositeEntryBase.class, "children", List.class);
        nestedContentsField = findField(NestedLootTable.class, "contents", Either.class);
    }

    @Nullable
    private static Field findField(Class<?> cls, String preferredName, Class<?> expectedType) {
        try {
            Field f = cls.getDeclaredField(preferredName);
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            for (Field f : cls.getDeclaredFields()) {
                if (expectedType.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
            return null;
        }
    }
}
