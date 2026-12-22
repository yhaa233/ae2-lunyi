package com.dianzhong.lunyi.item;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.CompositeEntryBase;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.entries.NestedLootTable;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄」斩首（掉落生物头颅）与捕捉（掉落生物刷怪蛋）的通用解析工具。
 * <ul>
 *   <li>斩首：覆盖原版 6 种头颅、玩家头颅与各类模组独立头颅（按同命名空间/跨命名空间注册表头颅物品 + 战利品表头颅自动识别，不为无头颅生物伪造假头）；</li>
 *   <li>捕捉：优先保留生物实体的 {@code getPickResult()} 刷怪蛋（兼容丰产蜜蜂等带 NBT 变体的刷怪蛋），
 *       回退到 {@link SpawnEggItem#byId} / {@link DeferredSpawnEggItem#byId} 及注册表扫描，无视 Boss 黑名单。</li>
 * </ul>
 */
public final class ScepterMobDrops {
    private static final TagKey<Item> TAG_C_HEADS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "heads"));
    private static final TagKey<Item> TAG_C_SKULLS =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("c", "skulls"));

    private static final Map<EntityType<?>, Item> HEAD_CACHE = new ConcurrentHashMap<>();
    private static final Map<EntityType<?>, Item> EGG_CACHE = new ConcurrentHashMap<>();
    private static volatile @Nullable Map<String, Item> crossNamespaceHeadIndex;
    private static volatile @Nullable Map<EntityType<?>, Item> registryEggIndex;

    private static volatile boolean lootReflectInit;
    private static @Nullable Field lootTablePoolsField;
    private static @Nullable Field lootPoolEntriesField;
    private static @Nullable Field lootItemItemField;
    private static @Nullable Field compositeChildrenField;
    private static @Nullable Field nestedContentsField;

    private ScepterMobDrops() {}

    /** 重载数据包/测试重置时清空缓存。 */
    public static void clearCache() {
        HEAD_CACHE.clear();
        EGG_CACHE.clear();
        crossNamespaceHeadIndex = null;
        registryEggIndex = null;
    }

    /** 解析目标生物对应的头颅物品；若该生物不存在对应头颅物品，返回 {@link ItemStack#EMPTY}。 */
    public static ItemStack resolveHead(@Nullable LivingEntity target) {
        if (target == null) {
            return ItemStack.EMPTY;
        }
        if (target instanceof Player player) {
            ItemStack head = new ItemStack(Items.PLAYER_HEAD);
            head.set(DataComponents.PROFILE, new ResolvableProfile(player.getGameProfile()));
            return head;
        }
        ServerLevel serverLevel = target.level() instanceof ServerLevel sl ? sl : null;
        Item item = resolveHeadItem(target.getType(), serverLevel);
        return (item == null || item == Items.AIR) ? ItemStack.EMPTY : new ItemStack(item, 1);
    }

    /** 按生物类型解析头颅物品（带缓存，未找到返回 {@link Items#AIR}）。 */
    public static Item resolveHeadItem(@Nullable EntityType<?> type, @Nullable ServerLevel level) {
        if (type == null) {
            return Items.AIR;
        }
        Item cached = HEAD_CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        Item resolved = computeHeadItem(type, level);
        if (resolved != Items.AIR || level != null) {
            HEAD_CACHE.put(type, resolved);
        }
        return resolved;
    }

    private static Item computeHeadItem(EntityType<?> type, @Nullable ServerLevel level) {
        if (type == EntityType.SKELETON) return Items.SKELETON_SKULL;
        if (type == EntityType.WITHER_SKELETON) return Items.WITHER_SKELETON_SKULL;
        if (type == EntityType.ZOMBIE) return Items.ZOMBIE_HEAD;
        if (type == EntityType.CREEPER) return Items.CREEPER_HEAD;
        if (type == EntityType.PIGLIN) return Items.PIGLIN_HEAD;
        if (type == EntityType.ENDER_DRAGON) return Items.DRAGON_HEAD;

        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if (entityId != null) {
            String ns = entityId.getNamespace();
            String path = entityId.getPath();

            Item sameNs = findByPath(ns, path + "_head", path + "_skull");
            if (sameNs != Items.AIR) {
                return sameNs;
            }
            Item sameNsTrophy = BuiltInRegistries.ITEM.getOptional(
                    ResourceLocation.fromNamespaceAndPath(ns, path + "_trophy")).orElse(Items.AIR);
            if (sameNsTrophy != Items.AIR && isHeadLikeItem(sameNsTrophy)) {
                return sameNsTrophy;
            }

            Item crossNs = getCrossNamespaceHeadIndex().get(path);
            if (crossNs != null && crossNs != Items.AIR) {
                return crossNs;
            }
        }

        if (level != null) {
            Item fromLoot = findHeadInLootTable(type, level);
            if (fromLoot != Items.AIR) {
                return fromLoot;
            }
        }
        return Items.AIR;
    }

    private static Item findByPath(String namespace, String... paths) {
        for (String p : paths) {
            ResourceLocation rl = ResourceLocation.tryBuild(namespace, p);
            if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
                continue;
            }
            Item item = BuiltInRegistries.ITEM.get(rl);
            if (item != Items.AIR && isHeadLikeItem(item)) {
                return item;
            }
        }
        return Items.AIR;
    }

    private static Map<String, Item> getCrossNamespaceHeadIndex() {
        Map<String, Item> idx = crossNamespaceHeadIndex;
        if (idx != null) {
            return idx;
        }
        Map<String, Item> built = new HashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || !isHeadLikeItem(item)) {
                continue;
            }
            ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
            if (rl == null) {
                continue;
            }
            String path = rl.getPath().toLowerCase(Locale.ROOT);
            String entityKey = null;
            if (path.endsWith("_head") && path.length() > 5) {
                entityKey = path.substring(0, path.length() - 5);
            } else if (path.endsWith("_skull") && path.length() > 6) {
                entityKey = path.substring(0, path.length() - 6);
            }
            if (entityKey != null && !entityKey.isEmpty()) {
                Item prev = built.get(entityKey);
                if (prev == null || (!(Block.byItem(prev) instanceof AbstractSkullBlock)
                        && Block.byItem(item) instanceof AbstractSkullBlock)) {
                    built.put(entityKey, item);
                }
            }
        }
        crossNamespaceHeadIndex = built;
        return built;
    }

    /** 判断物品是否为头颅/颅骨类独立物品（不含普通装备或杂项）。 */
    @SuppressWarnings("deprecation")
    public static boolean isHeadLikeItem(@Nullable Item item) {
        if (item == null || item == Items.AIR) {
            return false;
        }
        if (item == Items.PLAYER_HEAD || item == Items.SKELETON_SKULL || item == Items.WITHER_SKELETON_SKULL
                || item == Items.ZOMBIE_HEAD || item == Items.CREEPER_HEAD
                || item == Items.PIGLIN_HEAD || item == Items.DRAGON_HEAD) {
            return true;
        }
        if (Block.byItem(item) instanceof AbstractSkullBlock) {
            return true;
        }
        try {
            var holder = item.builtInRegistryHolder();
            if (holder.is(ItemTags.SKULLS) || holder.is(TAG_C_HEADS) || holder.is(TAG_C_SKULLS)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 单元测试环境可能未绑定完整标签
        }
        ResourceLocation rl = BuiltInRegistries.ITEM.getKey(item);
        if (rl != null) {
            String path = rl.getPath().toLowerCase(Locale.ROOT);
            return path.endsWith("_head") || path.endsWith("_skull");
        }
        return false;
    }

    /** 解析目标生物对应的刷怪蛋；若不存在对应刷怪蛋则返回 {@link ItemStack#EMPTY}。 */
    public static ItemStack resolveSpawnEgg(@Nullable LivingEntity target) {
        if (target == null || target instanceof Player) {
            return ItemStack.EMPTY;
        }
        try {
            ItemStack picked = target.getPickResult();
            if (picked != null && !picked.isEmpty() && picked.getItem() instanceof SpawnEggItem) {
                return picked.copyWithCount(1);
            }
        } catch (Throwable ignored) {
            // 某些自定义实体在死亡态调用 getPickResult 可能抛异常，平滑回退
        }
        Item egg = resolveSpawnEggItem(target.getType());
        return (egg == null || egg == Items.AIR) ? ItemStack.EMPTY : new ItemStack(egg, 1);
    }

    /** 按生物类型解析刷怪蛋物品（无视黑名单，覆盖原版与全部 NeoForge 模组刷怪蛋）。 */
    public static Item resolveSpawnEggItem(@Nullable EntityType<?> type) {
        if (type == null || type == EntityType.PLAYER) {
            return Items.AIR;
        }
        Item cached = EGG_CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        Item found = SpawnEggItem.byId(type);
        if (found == null) {
            found = DeferredSpawnEggItem.byId(type);
        }
        if (found == null) {
            found = getRegistryEggIndex().get(type);
        }
        Item result = found != null ? found : Items.AIR;
        EGG_CACHE.put(type, result);
        return result;
    }

    private static Map<EntityType<?>, Item> getRegistryEggIndex() {
        Map<EntityType<?>, Item> idx = registryEggIndex;
        if (idx != null) {
            return idx;
        }
        Map<EntityType<?>, Item> built = new HashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (!(item instanceof SpawnEggItem egg)) {
                continue;
            }
            try {
                EntityType<?> entityType = egg.getType(new ItemStack(item));
                if (entityType != null) {
                    built.putIfAbsent(entityType, item);
                }
            } catch (Throwable ignored) {
                // 跳过需要特定组件才能读取类型的特殊蛋
            }
        }
        registryEggIndex = built;
        return built;
    }

    private static Item findHeadInLootTable(EntityType<?> type, ServerLevel level) {
        ResourceKey<LootTable> tableKey = type.getDefaultLootTable();
        if (tableKey == null) {
            return Items.AIR;
        }
        try {
            var registries = level.getServer().reloadableRegistries();
            LootTable table = registries.getLootTable(tableKey);
            if (table == LootTable.EMPTY) {
                return Items.AIR;
            }
            return scanTableForHead(table, level, 0);
        } catch (Throwable ignored) {
            return Items.AIR;
        }
    }

    @SuppressWarnings("unchecked")
    private static Item scanTableForHead(LootTable table, ServerLevel level, int depth) {
        if (table == null || table == LootTable.EMPTY || depth > 4) {
            return Items.AIR;
        }
        initLootReflection();
        if (lootTablePoolsField == null || lootPoolEntriesField == null) {
            return Items.AIR;
        }
        try {
            Object rawPools = lootTablePoolsField.get(table);
            if (!(rawPools instanceof Collection<?> pools)) {
                return Items.AIR;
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
                        Item found = scanEntryForHead(entry, level, depth);
                        if (found != Items.AIR) {
                            return found;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 忽略反射失败
        }
        return Items.AIR;
    }

    @SuppressWarnings("unchecked")
    private static Item scanEntryForHead(LootPoolEntryContainer entry, ServerLevel level, int depth) throws Throwable {
        if (entry instanceof LootItem lootItem && lootItemItemField != null) {
            Object raw = lootItemItemField.get(lootItem);
            if (raw instanceof net.minecraft.core.Holder<?> holder && holder.value() instanceof Item item) {
                if (item != Items.AIR && isHeadLikeItem(item)) {
                    return item;
                }
            }
        } else if (entry instanceof CompositeEntryBase composite && compositeChildrenField != null) {
            Object rawChildren = compositeChildrenField.get(composite);
            if (rawChildren instanceof List<?> children) {
                for (Object child : children) {
                    if (child instanceof LootPoolEntryContainer c) {
                        Item found = scanEntryForHead(c, level, depth);
                        if (found != Items.AIR) {
                            return found;
                        }
                    }
                }
            }
        } else if (entry instanceof NestedLootTable nested && nestedContentsField != null) {
            Object rawContents = nestedContentsField.get(nested);
            if (rawContents instanceof com.mojang.datafixers.util.Either<?, ?> either) {
                LootTable sub = null;
                if (either.left().isPresent() && either.left().get() instanceof ResourceKey<?> key) {
                    sub = level.getServer().reloadableRegistries().getLootTable((ResourceKey<LootTable>) key);
                } else if (either.right().isPresent() && either.right().get() instanceof LootTable direct) {
                    sub = direct;
                }
                if (sub != null) {
                    return scanTableForHead(sub, level, depth + 1);
                }
            }
        }
        return Items.AIR;
    }

    private static void initLootReflection() {
        if (lootReflectInit) {
            return;
        }
        lootReflectInit = true;
        lootTablePoolsField = findField(LootTable.class, "pools", List.class);
        lootPoolEntriesField = findField(LootPool.class, "entries", List.class);
        lootItemItemField = findField(LootItem.class, "item", net.minecraft.core.Holder.class);
        compositeChildrenField = findField(CompositeEntryBase.class, "children", List.class);
        nestedContentsField = findField(NestedLootTable.class, "contents", com.mojang.datafixers.util.Either.class);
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
