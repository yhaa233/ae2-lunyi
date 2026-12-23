package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem.SummonEntry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * 「世界权柄 · 生命权能」实体 NBT 预设目录与解析工具：
 * <ul>
 *   <li>自动发现创造标签页中所有模组带 {@code ENTITY_DATA} / {@code productivebees:bee_type} 的刷怪蛋变体；</li>
 *   <li>通过反射自动发现丰产蜜蜂（Productive Bees）全部 {@code configurable_bee} 蜂种；</li>
 *   <li>内置原版常见生物变体 NBT 预设（闪电苦力怕、村民职业、史莱姆体型、羊颜色、美西螈/狼/猫/蛙/狐/熊猫/兔/鹦鹉/潜影贝/盔甲架等）；</li>
 *   <li>实时扫描玩家附近 48 格实体及副手刷怪蛋/蜜蜂笼以直接导入 NBT；</li>
 *   <li>提供通用布尔 NBT 快捷开关（NoAI / Invulnerable / Silent / Glowing / PersistenceRequired / NoGravity）及无损合并工具。</li>
 * </ul>
 */
public final class EntityNbtCatalog {
    public record NbtPreset(
            String label,
            String nbtSnbt,
            String category,
            boolean replaceAll,
            PinyinSearch.Target searchTarget
    ) {
        public static NbtPreset of(String label, String nbtSnbt, String category, boolean replaceAll) {
            return new NbtPreset(label, SummonEntry.normalizeEntityNbt(nbtSnbt), category, replaceAll,
                    PinyinSearch.compile(label, category, nbtSnbt));
        }
    }

    public record QuickFlag(String nbtKey, String translationKey) {}

    public static final List<QuickFlag> QUICK_FLAGS = List.of(
            new QuickFlag("NoAI", "gui.ae2_lunyi.scepter.nbt.flag.no_ai"),
            new QuickFlag("Invulnerable", "gui.ae2_lunyi.scepter.nbt.flag.invulnerable"),
            new QuickFlag("Silent", "gui.ae2_lunyi.scepter.nbt.flag.silent"),
            new QuickFlag("Glowing", "gui.ae2_lunyi.scepter.nbt.flag.glowing"),
            new QuickFlag("PersistenceRequired", "gui.ae2_lunyi.scepter.nbt.flag.persistent"),
            new QuickFlag("NoGravity", "gui.ae2_lunyi.scepter.nbt.flag.no_gravity")
    );

    private static final ResourceLocation PB_BEE_TYPE_COMPONENT =
            ResourceLocation.fromNamespaceAndPath("productivebees", "bee_type");
    private static final String PB_CONFIGURABLE_BEE_ID = "productivebees:configurable_bee";

    private static final Set<String> BABY_IS_BABY_ENTITIES = Set.of(
            "minecraft:zombie", "minecraft:zombie_villager", "minecraft:husk", "minecraft:drowned",
            "minecraft:zombified_piglin", "minecraft:piglin", "minecraft:zoglin"
    );

    private static final Set<String> BABY_AGE_ENTITIES = Set.of(
            "minecraft:villager", "minecraft:cow", "minecraft:mooshroom", "minecraft:pig",
            "minecraft:sheep", "minecraft:chicken", "minecraft:wolf", "minecraft:cat",
            "minecraft:ocelot", "minecraft:horse", "minecraft:donkey", "minecraft:mule",
            "minecraft:llama", "minecraft:trader_llama", "minecraft:rabbit", "minecraft:fox",
            "minecraft:bee", "minecraft:panda", "minecraft:polar_bear", "minecraft:turtle",
            "minecraft:hoglin", "minecraft:strider", "minecraft:axolotl", "minecraft:goat",
            "minecraft:camel", "minecraft:sniffer", "minecraft:armadillo"
    );

    private static final Map<String, List<NbtPreset>> VANILLA_PRESETS = buildVanillaPresets();
    private static volatile @Nullable Map<String, List<NbtPreset>> creativeEggCache;
    private static volatile @Nullable List<NbtPreset> productiveBeeCache;

    private EntityNbtCatalog() {}

    public static void clearDynamicCaches() {
        creativeEggCache = null;
        productiveBeeCache = null;
    }

    /** 收集指定生物类型可用的全部 NBT 预设（附近实体 + 副手物品 + 模组变体 + 原版预设 + 通用开关）。 */
    public static List<NbtPreset> getPresetsFor(String entityId, @Nullable InteractionHand scepterHand) {
        Map<String, NbtPreset> dedup = new LinkedHashMap<>();
        Minecraft mc = Minecraft.getInstance();

        // 1. 副手（或另一只手）刷怪蛋 / 蜜蜂笼
        if (mc.player != null) {
            SummonEntry offhandEntry = extractFromOtherHand(mc.player, scepterHand);
            if (offhandEntry != null && offhandEntry.entityId().equals(entityId) && offhandEntry.hasNbt()) {
                String cat = Component.translatable("gui.ae2_lunyi.scepter.nbt.cat.offhand").getString();
                String label = resolvePresetLabel(entityId, offhandEntry.nbtSnbt());
                if (label == null) label = Component.translatable("gui.ae2_lunyi.scepter.nbt.from_offhand_item").getString();
                addUnique(dedup, NbtPreset.of(label, offhandEntry.nbtSnbt(), cat, true));
            }
        }

        // 2. 附近 48 格内的同种真实实体
        if (mc.player != null && mc.level != null) {
            ResourceLocation targetKey = ResourceLocation.tryParse(entityId);
            if (targetKey != null) {
                EntityType<?> targetType = BuiltInRegistries.ENTITY_TYPE.getOptional(targetKey).orElse(null);
                if (targetType != null) {
                    String cat = Component.translatable("gui.ae2_lunyi.scepter.nbt.cat.nearby").getString();
                    List<Entity> nearby = mc.level.getEntities(mc.player,
                            mc.player.getBoundingBox().inflate(48.0D),
                            e -> e.getType() == targetType && !(e instanceof Player));
                    nearby.sort(Comparator.comparingDouble(e -> e.distanceToSqr(mc.player)));
                    int added = 0;
                    for (Entity e : nearby) {
                        if (added >= 12) break;
                        String nbt = SummonEntry.captureEntityNbt(e);
                        if (nbt.isEmpty()) continue;
                        String name = e.getDisplayName().getString()
                                + " (" + Math.round(e.distanceTo(mc.player)) + "m)";
                        if (addUnique(dedup, NbtPreset.of(name, nbt, cat, true))) {
                            added++;
                        }
                    }
                }
            }
        }

        // 3. 丰产蜜蜂 configurable_bee 全蜂种
        if (PB_CONFIGURABLE_BEE_ID.equals(entityId)) {
            for (NbtPreset p : getProductiveBeePresets()) {
                addUnique(dedup, p);
            }
        }

        // 4. 创造标签页中的刷怪蛋 NBT 变体（覆盖所有模组）
        List<NbtPreset> creativeList = getCreativeSpawnEggPresets().get(entityId);
        if (creativeList != null) {
            for (NbtPreset p : creativeList) {
                addUnique(dedup, p);
            }
        }

        // 5. 原版精选变体
        List<NbtPreset> vanilla = VANILLA_PRESETS.get(entityId);
        if (vanilla != null) {
            for (NbtPreset p : vanilla) {
                addUnique(dedup, p);
            }
        }

        // 6. 幼年预设（按生物类型自动匹配 IsBaby 或 Age）
        if (BABY_IS_BABY_ENTITIES.contains(entityId)) {
            addUnique(dedup, NbtPreset.of("幼年 / Baby", "{IsBaby:1b}", "原版", false));
        } else if (BABY_AGE_ENTITIES.contains(entityId)) {
            addUnique(dedup, NbtPreset.of("幼年 / Baby", "{Age:-24000}", "原版", false));
        } else if (mc.level != null) {
            ResourceLocation key = ResourceLocation.tryParse(entityId);
            EntityType<?> type = key != null ? BuiltInRegistries.ENTITY_TYPE.getOptional(key).orElse(null) : null;
            if (type != null) {
                try {
                    Entity sample = type.create(mc.level);
                    if (sample instanceof AgeableMob) {
                        addUnique(dedup, NbtPreset.of("幼年 / Baby", "{Age:-24000}", "通用", false));
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        // 7. 通用实用 NBT 预设
        addUnique(dedup, NbtPreset.of("无 AI / NoAI", "{NoAI:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("无敌 / Invulnerable", "{Invulnerable:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("静音 / Silent", "{Silent:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("发光 / Glowing", "{Glowing:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("永不消失 / Persistent", "{PersistenceRequired:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("无重力 / NoGravity", "{NoGravity:1b}", "通用", false));
        addUnique(dedup, NbtPreset.of("展示雕像 (无AI+无敌+静音+永不消失)",
                "{NoAI:1b,Invulnerable:1b,Silent:1b,PersistenceRequired:1b}", "通用", false));

        return List.copyOf(dedup.values());
    }

    private static boolean addUnique(Map<String, NbtPreset> map, NbtPreset preset) {
        if (preset == null || preset.nbtSnbt().isEmpty()) return false;
        if (map.containsKey(preset.nbtSnbt())) return false;
        map.put(preset.nbtSnbt(), preset);
        return true;
    }

    /** 尝试从玩家的另一只手（刷怪蛋或装有蜜蜂的丰产蜜蜂笼）中提取生物 ID 与 NBT。 */
    @Nullable
    public static SummonEntry extractFromOtherHand(Player player, @Nullable InteractionHand scepterHand) {
        InteractionHand otherHand = (scepterHand == InteractionHand.OFF_HAND)
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        return extractFromItemStack(player.getItemInHand(otherHand));
    }

    @Nullable
    public static SummonEntry extractFromItemStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;

        // 1. 原版或模组刷怪蛋
        if (stack.getItem() instanceof SpawnEggItem egg) {
            try {
                EntityType<?> type = egg.getType(stack);
                ResourceLocation key = type != null ? BuiltInRegistries.ENTITY_TYPE.getKey(type) : null;
                if (key != null && type != EntityType.PLAYER && type.canSummon()) {
                    CompoundTag nbt = extractSpawnEggNbt(stack);
                    String snbt = nbt.isEmpty() ? "" : nbt.toString();
                    return new SummonEntry(key.toString(), snbt);
                }
            } catch (Throwable ignored) {
            }
        }

        // 2. 丰产蜜蜂笼（BeeCage）
        SummonEntry cageEntry = extractFromBeeCage(stack);
        if (cageEntry != null) {
            return cageEntry;
        }

        // 3. 任意带 ENTITY_DATA 组件的物品
        CustomData entityData = stack.get(DataComponents.ENTITY_DATA);
        if (entityData != null) {
            CompoundTag tag = entityData.copyTag();
            String id = tag.getString("id");
            ResourceLocation parsed = ResourceLocation.tryParse(id);
            if (parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed)) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(parsed);
                if (type != EntityType.PLAYER && type.canSummon()) {
                    CompoundTag clean = SummonEntry.sanitizeEntityNbt(tag);
                    return new SummonEntry(parsed.toString(), clean.isEmpty() ? "" : clean.toString());
                }
            }
        }
        return null;
    }

    private static CompoundTag extractSpawnEggNbt(ItemStack stack) {
        CompoundTag out = new CompoundTag();
        CustomData entityData = stack.get(DataComponents.ENTITY_DATA);
        if (entityData != null) {
            out.merge(SummonEntry.sanitizeEntityNbt(entityData.copyTag()));
        }
        String beeType = readBeeTypeComponent(stack);
        if (beeType != null && !beeType.isEmpty() && !out.contains("type")) {
            out.putString("type", beeType);
        }
        return out;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private static String readBeeTypeComponent(ItemStack stack) {
        try {
            var opt = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(PB_BEE_TYPE_COMPONENT);
            if (opt.isEmpty()) return null;
            Object val = stack.get((DataComponentType<Object>) opt.get());
            if (val instanceof ResourceLocation rl) return rl.toString();
            if (val instanceof String s && !s.isEmpty()) return s;
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    private static SummonEntry extractFromBeeCage(ItemStack stack) {
        try {
            Class<?> cageCls = Class.forName("cy.jdkdigital.productivebees.common.item.BeeCage");
            if (!cageCls.isInstance(stack.getItem())) return null;
            Method isFilled = cageCls.getMethod("isFilled", ItemStack.class);
            if (!Boolean.TRUE.equals(isFilled.invoke(null, stack))) return null;

            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null) {
                CompoundTag tag = custom.copyTag();
                String entityId = tag.getString("entity");
                if (entityId.isEmpty()) entityId = tag.getString("id");
                if (entityId.isEmpty() && tag.contains("type")) {
                    entityId = PB_CONFIGURABLE_BEE_ID;
                }
                ResourceLocation parsed = ResourceLocation.tryParse(entityId);
                if (parsed != null && BuiltInRegistries.ENTITY_TYPE.containsKey(parsed)) {
                    CompoundTag clean = SummonEntry.sanitizeEntityNbt(tag);
                    clean.remove("entity");
                    clean.remove("name");
                    clean.remove("mod");
                    return new SummonEntry(parsed.toString(), clean.isEmpty() ? "" : clean.toString());
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 将选中的 NBT 预设应用到已有 SNBT 上：变体类补丁按字段合并保留已有通用标记，完整采样则替换。 */
    public static String applyPreset(String existingSnbt, NbtPreset preset) {
        if (preset == null || preset.nbtSnbt().isEmpty()) {
            return SummonEntry.normalizeEntityNbt(existingSnbt);
        }
        if (preset.replaceAll()) {
            return preset.nbtSnbt();
        }
        return mergeNbt(existingSnbt, preset.nbtSnbt());
    }

    public static String mergeNbt(String existingSnbt, String patchSnbt) {
        String cleanPatch = SummonEntry.normalizeEntityNbt(patchSnbt);
        if (cleanPatch.isEmpty()) return SummonEntry.normalizeEntityNbt(existingSnbt);
        CompoundTag patchTag = SummonEntry.parseNbtOrNull(cleanPatch);
        if (patchTag == null) return cleanPatch;

        CompoundTag base = SummonEntry.parseNbtOrNull(existingSnbt);
        if (base == null) {
            return SummonEntry.normalizeEntityNbt(patchTag.toString());
        }
        CompoundTag merged = base.copy();
        merged.merge(patchTag);
        return SummonEntry.normalizeEntityNbt(merged.toString());
    }

    public static boolean hasBooleanFlag(String snbt, String key) {
        CompoundTag tag = SummonEntry.parseNbtOrNull(snbt);
        return tag != null && tag.getBoolean(key);
    }

    public static String toggleBooleanFlag(String snbt, String key) {
        CompoundTag tag = SummonEntry.parseNbtOrNull(snbt);
        CompoundTag next = (tag != null) ? tag.copy() : new CompoundTag();
        if (next.getBoolean(key)) {
            next.remove(key);
        } else {
            next.putBoolean(key, true);
        }
        return next.isEmpty() ? "" : SummonEntry.normalizeEntityNbt(next.toString());
    }

    /** 为已选生物条目解析更友好的展示名（例如将 configurable_bee + diamond 显示为“钻石蜜蜂”）。 */
    public static String resolveEntryDisplayName(SummonEntry entry) {
        if (entry == null) return "";
        String baseName = ScepterCreationRadialScreen.resolveEntityDisplayName(entry.entityId());
        if (!entry.hasNbt()) return baseName;
        String presetLabel = resolvePresetLabel(entry.entityId(), entry.nbtSnbt());
        if (presetLabel != null && !presetLabel.isEmpty()) {
            return presetLabel;
        }
        return baseName;
    }

    @Nullable
    public static String resolvePresetLabel(String entityId, String nbtSnbt) {
        CompoundTag tag = SummonEntry.parseNbtOrNull(nbtSnbt);
        if (tag == null) return null;

        if (PB_CONFIGURABLE_BEE_ID.equals(entityId) && tag.contains("type")) {
            String beeType = tag.getString("type");
            if (!beeType.isEmpty()) {
                return formatBeeDisplayName(beeType, null);
            }
        }
        if (tag.contains("CustomName")) {
            String raw = tag.getString("CustomName");
            if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                return raw.substring(1, raw.length() - 1);
            }
        }
        List<NbtPreset> vanilla = VANILLA_PRESETS.get(entityId);
        if (vanilla != null) {
            for (NbtPreset p : vanilla) {
                if (p.nbtSnbt().equals(nbtSnbt)) {
                    return p.label();
                }
            }
        }
        List<NbtPreset> creative = getCreativeSpawnEggPresets().get(entityId);
        if (creative != null) {
            for (NbtPreset p : creative) {
                if (p.nbtSnbt().equals(nbtSnbt)) {
                    return p.label();
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<NbtPreset> getProductiveBeePresets() {
        List<NbtPreset> cached = productiveBeeCache;
        if (cached != null) return cached;
        List<NbtPreset> built = new ArrayList<>();
        try {
            Class<?> reloadCls = Class.forName("cy.jdkdigital.productivebees.setup.BeeReloadListener");
            Object instance = reloadCls.getField("INSTANCE").get(null);
            Method getData = reloadCls.getMethod("getData");
            Object rawMap = getData.invoke(instance);
            if (rawMap instanceof Map<?, ?> map && !map.isEmpty()) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (!(e.getKey() instanceof ResourceLocation beeId)) continue;
                    CompoundTag beeData = (e.getValue() instanceof CompoundTag ct) ? ct : null;
                    String label = formatBeeDisplayName(beeId.toString(), beeData);
                    CompoundTag nbt = new CompoundTag();
                    nbt.putString("type", beeId.toString());
                    built.add(NbtPreset.of(label, nbt.toString(), "蜜蜂", false));
                }
                built.sort(Comparator.comparing(NbtPreset::label, String.CASE_INSENSITIVE_ORDER));
            }
        } catch (Throwable ignored) {
        }
        if (!built.isEmpty()) {
            productiveBeeCache = List.copyOf(built);
            return productiveBeeCache;
        }
        return built;
    }

    private static String formatBeeDisplayName(String beeTypeId, @Nullable CompoundTag beeData) {
        ResourceLocation rl = ResourceLocation.tryParse(beeTypeId);
        if (rl != null) {
            String key1 = "entity.productivebees." + rl.getPath() + "_bee";
            if (I18n.exists(key1)) return I18n.get(key1);
            String key2 = "entity." + rl.getNamespace() + "." + rl.getPath() + "_bee";
            if (I18n.exists(key2)) return I18n.get(key2);
            String key3 = "entity." + rl.getNamespace() + "." + rl.getPath();
            if (I18n.exists(key3)) return I18n.get(key3);
        }
        if (beeData != null && beeData.contains("name")) {
            String raw = beeData.getString("name");
            if (!raw.isEmpty()) return raw + " Bee";
        }
        if (rl != null) {
            return humanizePath(rl.getPath()) + " Bee";
        }
        return beeTypeId;
    }

    private static String humanizePath(String path) {
        String[] parts = path.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static Map<String, List<NbtPreset>> getCreativeSpawnEggPresets() {
        Map<String, List<NbtPreset>> cached = creativeEggCache;
        if (cached != null) return cached;

        Map<String, Map<String, NbtPreset>> grouped = new LinkedHashMap<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null) {
                CreativeModeTabs.tryRebuildTabContents(
                        mc.player.connection.enabledFeatures(),
                        mc.player.canUseGameMasterBlocks(),
                        mc.level.registryAccess());
            }
            for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
                for (ItemStack stack : tab.getDisplayItems()) {
                    if (!(stack.getItem() instanceof SpawnEggItem egg)) continue;
                    CompoundTag nbt = extractSpawnEggNbt(stack);
                    if (nbt.isEmpty()) continue;
                    EntityType<?> type = egg.getType(stack);
                    if (type == null || type == EntityType.PLAYER || !type.canSummon()) continue;
                    ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                    if (key == null) continue;
                    String entityId = key.toString();
                    String snbt = SummonEntry.normalizeEntityNbt(nbt.toString());
                    if (snbt.isEmpty()) continue;
                    String label = stack.getHoverName().getString();
                    grouped.computeIfAbsent(entityId, k -> new LinkedHashMap<>())
                            .putIfAbsent(snbt, NbtPreset.of(label, snbt, "刷怪蛋", false));
                }
            }
        } catch (Throwable ignored) {
        }

        Map<String, List<NbtPreset>> result = new LinkedHashMap<>();
        for (var entry : grouped.entrySet()) {
            List<NbtPreset> list = new ArrayList<>(entry.getValue().values());
            list.sort(Comparator.comparing(NbtPreset::label, String.CASE_INSENSITIVE_ORDER));
            result.put(entry.getKey(), List.copyOf(list));
        }
        if (!result.isEmpty()) {
            creativeEggCache = Map.copyOf(result);
            return creativeEggCache;
        }
        return result;
    }

    private static Map<String, List<NbtPreset>> buildVanillaPresets() {
        Map<String, List<NbtPreset>> m = new LinkedHashMap<>();

        m.put("minecraft:creeper", List.of(
                NbtPreset.of("闪电苦力怕 (高压)", "{powered:1b}", "原版", false),
                NbtPreset.of("高爆苦力怕 (半径 10)", "{powered:1b,ExplosionRadius:10b}", "原版", false),
                NbtPreset.of("即爆苦力怕", "{ignited:1b,Fuse:5s}", "原版", false)
        ));

        m.put("minecraft:villager", List.of(
                NbtPreset.of("图书管理员", "{VillagerData:{profession:\"minecraft:librarian\",level:1}}", "职业", false),
                NbtPreset.of("武器匠", "{VillagerData:{profession:\"minecraft:weaponsmith\",level:1}}", "职业", false),
                NbtPreset.of("盔甲匠", "{VillagerData:{profession:\"minecraft:armorer\",level:1}}", "职业", false),
                NbtPreset.of("工具匠", "{VillagerData:{profession:\"minecraft:toolsmith\",level:1}}", "职业", false),
                NbtPreset.of("牧师", "{VillagerData:{profession:\"minecraft:cleric\",level:1}}", "职业", false),
                NbtPreset.of("农民", "{VillagerData:{profession:\"minecraft:farmer\",level:1}}", "职业", false),
                NbtPreset.of("制箭师", "{VillagerData:{profession:\"minecraft:fletcher\",level:1}}", "职业", false),
                NbtPreset.of("制图师", "{VillagerData:{profession:\"minecraft:cartographer\",level:1}}", "职业", false),
                NbtPreset.of("屠夫", "{VillagerData:{profession:\"minecraft:butcher\",level:1}}", "职业", false),
                NbtPreset.of("牧羊人", "{VillagerData:{profession:\"minecraft:shepherd\",level:1}}", "职业", false),
                NbtPreset.of("石匠", "{VillagerData:{profession:\"minecraft:mason\",level:1}}", "职业", false),
                NbtPreset.of("皮匠", "{VillagerData:{profession:\"minecraft:leatherworker\",level:1}}", "职业", false),
                NbtPreset.of("渔夫", "{VillagerData:{profession:\"minecraft:fisherman\",level:1}}", "职业", false),
                NbtPreset.of("傻子村民", "{VillagerData:{profession:\"minecraft:nitwit\",level:1}}", "职业", false),
                NbtPreset.of("大师级 (Lv.5)", "{VillagerData:{level:5}}", "等级", false),
                NbtPreset.of("沼泽村民", "{VillagerData:{type:\"minecraft:swamp\"}}", "群系", false),
                NbtPreset.of("雪原村民", "{VillagerData:{type:\"minecraft:snow\"}}", "群系", false),
                NbtPreset.of("丛林村民", "{VillagerData:{type:\"minecraft:jungle\"}}", "群系", false),
                NbtPreset.of("沙漠村民", "{VillagerData:{type:\"minecraft:desert\"}}", "群系", false),
                NbtPreset.of("针叶林村民", "{VillagerData:{type:\"minecraft:taiga\"}}", "群系", false),
                NbtPreset.of("热带草原村民", "{VillagerData:{type:\"minecraft:savanna\"}}", "群系", false)
        ));

        List<NbtPreset> slimeSizes = List.of(
                NbtPreset.of("小型 (Size 0)", "{Size:0}", "体型", false),
                NbtPreset.of("中型 (Size 1)", "{Size:1}", "体型", false),
                NbtPreset.of("大型 (Size 3)", "{Size:3}", "体型", false),
                NbtPreset.of("巨型 (Size 8)", "{Size:8}", "体型", false),
                NbtPreset.of("超大 (Size 15)", "{Size:15}", "体型", false)
        );
        m.put("minecraft:slime", slimeSizes);
        m.put("minecraft:magma_cube", slimeSizes);

        m.put("minecraft:phantom", List.of(
                NbtPreset.of("普通体型 (Size 0)", "{Size:0}", "体型", false),
                NbtPreset.of("大型幻翼 (Size 5)", "{Size:5}", "体型", false),
                NbtPreset.of("巨型幻翼 (Size 15)", "{Size:15}", "体型", false)
        ));

        m.put("minecraft:sheep", List.of(
                NbtPreset.of("彩虹羊 (jeb_)", "{CustomName:'\"jeb_\"'}", "彩蛋", false),
                NbtPreset.of("粉色羊", "{Color:6b}", "颜色", false),
                NbtPreset.of("白色羊", "{Color:0b}", "颜色", false),
                NbtPreset.of("红色羊", "{Color:14b}", "颜色", false),
                NbtPreset.of("蓝色羊", "{Color:11b}", "颜色", false),
                NbtPreset.of("青色羊", "{Color:9b}", "颜色", false),
                NbtPreset.of("紫色羊", "{Color:10b}", "颜色", false),
                NbtPreset.of("黄色羊", "{Color:4b}", "颜色", false),
                NbtPreset.of("黑色羊", "{Color:15b}", "颜色", false),
                NbtPreset.of("剪毛羊", "{Sheared:1b}", "状态", false)
        ));

        m.put("minecraft:axolotl", List.of(
                NbtPreset.of("粉红美西螈 (Lucy)", "{Variant:0}", "变种", false),
                NbtPreset.of("棕色美西螈 (Wild)", "{Variant:1}", "变种", false),
                NbtPreset.of("金色美西螈 (Gold)", "{Variant:2}", "变种", false),
                NbtPreset.of("青色美西螈 (Cyan)", "{Variant:3}", "变种", false),
                NbtPreset.of("蓝色稀有美西螈 (Blue)", "{Variant:4}", "变种", false)
        ));

        m.put("minecraft:frog", List.of(
                NbtPreset.of("温带蛙 (橙色)", "{variant:\"minecraft:temperate\"}", "变种", false),
                NbtPreset.of("寒带蛙 (绿色)", "{variant:\"minecraft:cold\"}", "变种", false),
                NbtPreset.of("热带蛙 (白色)", "{variant:\"minecraft:warm\"}", "变种", false)
        ));

        m.put("minecraft:fox", List.of(
                NbtPreset.of("红狐", "{Type:\"red\"}", "变种", false),
                NbtPreset.of("雪狐", "{Type:\"snow\"}", "变种", false),
                NbtPreset.of("睡觉狐狸", "{Sleeping:1b}", "状态", false)
        ));

        m.put("minecraft:mooshroom", List.of(
                NbtPreset.of("红色哞菇", "{Type:\"red\"}", "变种", false),
                NbtPreset.of("棕色哞菇", "{Type:\"brown\"}", "变种", false)
        ));

        m.put("minecraft:rabbit", List.of(
                NbtPreset.of("杀手兔", "{RabbitType:99}", "特殊", false),
                NbtPreset.of("Toast 彩蛋兔", "{CustomName:'\"Toast\"'}", "彩蛋", false),
                NbtPreset.of("棕色兔", "{RabbitType:0}", "变种", false),
                NbtPreset.of("白色兔", "{RabbitType:1}", "变种", false),
                NbtPreset.of("黑色兔", "{RabbitType:2}", "变种", false),
                NbtPreset.of("金色兔", "{RabbitType:4}", "变种", false)
        ));

        m.put("minecraft:wolf", List.of(
                NbtPreset.of("苍白狼 (Pale)", "{variant:\"minecraft:pale\"}", "变种", false),
                NbtPreset.of("斑点狼 (Spotted)", "{variant:\"minecraft:spotted\"}", "变种", false),
                NbtPreset.of("雪地狼 (Snowy)", "{variant:\"minecraft:snowy\"}", "变种", false),
                NbtPreset.of("黑狼 (Black)", "{variant:\"minecraft:black\"}", "变种", false),
                NbtPreset.of("灰狼 (Ashen)", "{variant:\"minecraft:ashen\"}", "变种", false),
                NbtPreset.of("锈色狼 (Rusty)", "{variant:\"minecraft:rusty\"}", "变种", false),
                NbtPreset.of("森林狼 (Woods)", "{variant:\"minecraft:woods\"}", "变种", false),
                NbtPreset.of("栗色狼 (Chestnut)", "{variant:\"minecraft:chestnut\"}", "变种", false),
                NbtPreset.of("条纹狼 (Striped)", "{variant:\"minecraft:striped\"}", "变种", false)
        ));

        m.put("minecraft:cat", List.of(
                NbtPreset.of("虎斑猫 (Tabby)", "{variant:\"minecraft:tabby\"}", "变种", false),
                NbtPreset.of("黑猫 (Black)", "{variant:\"minecraft:black\"}", "变种", false),
                NbtPreset.of("橘猫 (Red)", "{variant:\"minecraft:red\"}", "变种", false),
                NbtPreset.of("暹罗猫 (Siamese)", "{variant:\"minecraft:siamese\"}", "变种", false),
                NbtPreset.of("英短猫 (British Shorthair)", "{variant:\"minecraft:british_shorthair\"}", "变种", false),
                NbtPreset.of("三花猫 (Calico)", "{variant:\"minecraft:calico\"}", "变种", false),
                NbtPreset.of("波斯猫 (Persian)", "{variant:\"minecraft:persian\"}", "变种", false),
                NbtPreset.of("布偶猫 (Ragdoll)", "{variant:\"minecraft:ragdoll\"}", "变种", false),
                NbtPreset.of("白猫 (White)", "{variant:\"minecraft:white\"}", "变种", false),
                NbtPreset.of("Jellie 猫", "{variant:\"minecraft:jellie\"}", "变种", false),
                NbtPreset.of("纯黑猫 (All Black)", "{variant:\"minecraft:all_black\"}", "变种", false)
        ));

        m.put("minecraft:panda", List.of(
                NbtPreset.of("棕色熊猫", "{MainGene:\"brown\",HiddenGene:\"brown\"}", "基因", false),
                NbtPreset.of("顽皮熊猫", "{MainGene:\"playful\",HiddenGene:\"playful\"}", "基因", false),
                NbtPreset.of("懒惰熊猫", "{MainGene:\"lazy\",HiddenGene:\"lazy\"}", "基因", false),
                NbtPreset.of("发愁熊猫", "{MainGene:\"worried\",HiddenGene:\"worried\"}", "基因", false),
                NbtPreset.of("好斗熊猫", "{MainGene:\"aggressive\",HiddenGene:\"aggressive\"}", "基因", false),
                NbtPreset.of("虚弱熊猫", "{MainGene:\"weak\",HiddenGene:\"weak\"}", "基因", false)
        ));

        m.put("minecraft:parrot", List.of(
                NbtPreset.of("红蓝鹦鹉", "{Variant:0}", "变种", false),
                NbtPreset.of("蓝鹦鹉", "{Variant:1}", "变种", false),
                NbtPreset.of("绿鹦鹉", "{Variant:2}", "变种", false),
                NbtPreset.of("黄蓝鹦鹉", "{Variant:3}", "变种", false),
                NbtPreset.of("灰鹦鹉", "{Variant:4}", "变种", false)
        ));

        m.put("minecraft:horse", List.of(
                NbtPreset.of("已驯服马", "{Tame:1b}", "状态", false),
                NbtPreset.of("纯白马 (已驯服)", "{Tame:1b,Variant:0}", "变种", false),
                NbtPreset.of("栗色马 (已驯服)", "{Tame:1b,Variant:2}", "变种", false),
                NbtPreset.of("纯黑马 (已驯服)", "{Tame:1b,Variant:4}", "变种", false)
        ));

        m.put("minecraft:goat", List.of(
                NbtPreset.of("尖叫山羊", "{IsScreamingGoat:1b}", "特殊", false),
                NbtPreset.of("双角完整尖叫山羊", "{IsScreamingGoat:1b,HasLeftHorn:1b,HasRightHorn:1b}", "特殊", false)
        ));

        m.put("minecraft:vindicator", List.of(
                NbtPreset.of("Johnny (攻击一切生物)", "{Johnny:1b,CustomName:'\"Johnny\"'}", "彩蛋", false)
        ));

        m.put("minecraft:iron_golem", List.of(
                NbtPreset.of("玩家建造傀儡 (不主动攻击玩家)", "{PlayerCreated:1b}", "状态", false)
        ));

        m.put("minecraft:armor_stand", List.of(
                NbtPreset.of("带手臂+无底座", "{ShowArms:1b,NoBasePlate:1b}", "原版", false),
                NbtPreset.of("小型盔甲架 (带手臂)", "{Small:1b,ShowArms:1b,NoBasePlate:1b}", "原版", false),
                NbtPreset.of("隐形标记盔甲架", "{Invisible:1b,Marker:1b,NoGravity:1b}", "原版", false)
        ));

        m.put("minecraft:shulker", List.of(
                NbtPreset.of("白色潜影贝", "{Color:0b}", "颜色", false),
                NbtPreset.of("紫色潜影贝", "{Color:10b}", "颜色", false),
                NbtPreset.of("青色潜影贝", "{Color:9b}", "颜色", false),
                NbtPreset.of("红色潜影贝", "{Color:14b}", "颜色", false),
                NbtPreset.of("金色/黄色潜影贝", "{Color:4b}", "颜色", false)
        ));

        m.put("minecraft:bee", List.of(
                NbtPreset.of("带花粉蜜蜂", "{HasNectar:1b}", "状态", false),
                NbtPreset.of("幼年蜜蜂", "{Age:-24000}", "原版", false)
        ));

        m.put("minecraft:spider", List.of(
                NbtPreset.of("蜘蛛骑士 (骷髅骑乘)", "{Passengers:[{id:\"minecraft:skeleton\"}]}", "组合", false)
        ));

        m.put("minecraft:chicken", List.of(
                NbtPreset.of("鸡骑士 (幼年僵尸骑乘)", "{Passengers:[{id:\"minecraft:zombie\",IsBaby:1b}]}", "组合", false)
        ));

        return Map.copyOf(m);
    }
}
