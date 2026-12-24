package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.network.YaoriSlashPayload;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * 世界权柄 (Authority of the World)：
 * <ul>
 *   <li>按住模式键弹出模式轮盘，在「工具模式」与「创世模式（预留）」之间切换；</li>
 *   <li>物品栏常驻无敌、飞行、255 级增益与负面效果免疫；主手 +1.5 格方块交互距离；</li>
 *   <li>工具模式完整融合曜日（无限近战伤害、右键 32 格日蚀斩、抢夺 1~255）与暮初（基岩/传送门框架/强化深板岩挖掘掉落、
 *       精准采集 + Alt 强挖保留 NBT、时运 1~255、效率 1~255、自动熔炼、斧/铲/锄/剪独立子开关）；</li>
 *   <li>支持在 AE2 原版 ME 无线访问点绑定（放进绑定槽或潜行右键），绑定后即可跨维度无线连接，
 *       将「挖掘掉落」与「战利品掉落」分别直入背包或 AE 网络。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public class GoldenScepterItem extends PickaxeItem {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 255;
    public static final int SLASH_RADIUS = YaoriSword.RADIUS;
    public static final double REACH_BONUS = MuchuPickaxe.REACH_BONUS;

    private static final ResourceLocation REACH_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "scepter_reach");

    private static final String TAG_ROOT = "ae2_lunyi_scepter";
    private static final String TAG_MODE = "mode";
    private static final String TAG_SILK = "silk_touch";
    private static final String TAG_FORTUNE_ON = "fortune_on";
    private static final String TAG_FORTUNE_LVL = "fortune_lvl";
    private static final String TAG_EFF_ON = "efficiency_on";
    private static final String TAG_EFF_LVL = "efficiency_lvl";
    private static final String TAG_SMELT = "auto_smelt";
    private static final String TAG_OMNI = "omni_tool";
    private static final String TAG_AXE = "omni_axe";
    private static final String TAG_SHOVEL = "omni_shovel";
    private static final String TAG_HOE = "omni_hoe";
    private static final String TAG_SHEARS = "omni_shears";
    private static final String TAG_LOOTING_ON = "looting_on";
    private static final String TAG_LOOTING_LVL = "looting_lvl";
    private static final String TAG_MINING_DROP = "mining_drop";
    private static final String TAG_LOOT_DROP = "loot_drop";
    private static final String TAG_AE_AUTO_CONNECT = "ae_auto_connect";
    private static final String TAG_KILL_FRIENDLY = "kill_friendly_mobs";
    private static final String TAG_BEHEADING = "beheading";
    private static final String TAG_CAPTURING = "capturing";

    private static final String TAG_AE_LINK = "ae2_lunyi_scepter_ae_link";
    private static final String TAG_AE_DIM = "dim";
    private static final String TAG_AE_X = "x";
    private static final String TAG_AE_Y = "y";
    private static final String TAG_AE_Z = "z";

    private static final String TAG_CREATION_ROOT = "ae2_lunyi_scepter_creation";
    private static final String TAG_CREATION_AUTH = "authority";
    private static final String TAG_CREATION_ENTITY = "entity_id";
    private static final String TAG_CREATION_ENTITIES = "entities";
    private static final String TAG_CREATION_ENTITY_ENTRIES = "entity_entries";
    private static final String TAG_CREATION_ENTITY_NBT = "nbt";
    private static final String TAG_CREATION_ENTITY_COUNT = "count";
    private static final String TAG_CREATION_EFFECT = "effect_id";
    private static final String TAG_CREATION_EFFECT_LVL = "effect_lvl";
    private static final String TAG_CREATION_EFFECT_DUR = "effect_dur";
    private static final String TAG_CREATION_EFFECTS = "effects";
    private static final String TAG_CREATION_STRUCT = "structure_id";
    private static final String TAG_CREATION_MAGIC_MODE = "magic_mode";
    private static final String TAG_CREATION_ENCHANTS = "enchantments";
    private static final String TAG_CREATION_ENCHANT_ID = "id";
    private static final String TAG_CREATION_ENCHANT_LVL = "lvl";

    private static final String TAG_DESTR_ROOT = "ae2_lunyi_scepter_destruction";
    private static final String TAG_DESTR_SILK = "silk_touch";
    private static final String TAG_DESTR_FORTUNE_ON = "fortune_on";
    private static final String TAG_DESTR_FORTUNE_LVL = "fortune_lvl";
    private static final String TAG_DESTR_SMELT = "auto_smelt";
    private static final String TAG_DESTR_OUTPUT = "output_mode";
    private static final String TAG_DESTR_POS1 = "pos1";
    private static final String TAG_DESTR_POS2 = "pos2";
    private static final String TAG_DESTR_CONTAINER = "container";

    private static final String TAG_TIME_ROOT = "ae2_lunyi_scepter_time";
    private static final String TAG_TIME_RATE = "accel_rate";
    private static final String TAG_TIME_DUR = "duration_sec";

    private static final String TAG_SPACE_ROOT = "ae2_lunyi_scepter_space";
    private static final String TAG_SPACE_SELECTED = "manually_selected_snapshot";

    public static final int DEFAULT_EFFECT_DURATION_SEC = 180;
    public static final int INFINITE_EFFECT_DURATION_SEC = -1;
    public static final int MAX_MULTI_SELECT = 64;
    public static final int MAX_ENTITY_NBT_LENGTH = 16384;
    public static final int MIN_SUMMON_COUNT = 1;
    public static final int MAX_SUMMON_COUNT = 256;
    public static final int MAX_TOTAL_SUMMON_PER_CAST = 512;

    public static int clampSummonCount(int count) {
        return Math.max(MIN_SUMMON_COUNT, Math.min(MAX_SUMMON_COUNT, count));
    }
    /** 破坏权能选区长宽（X / Z）上限，高度（Y）不限。 */
    public static final int MAX_DESTRUCTION_SPAN_XZ = 1024;
    /** 时间权能选区上限：长 16 × 高 5 × 宽 16，默认 2048 倍加速。 */
    public static final int MAX_TIME_SPAN_X = 16;
    public static final int MAX_TIME_SPAN_Y = 5;
    public static final int MAX_TIME_SPAN_Z = 16;
    public static final int MIN_TIME_RATE = 2;
    public static final int MAX_TIME_RATE = 2048;
    public static final int DEFAULT_TIME_RATE = 2048;
    public static final int DEFAULT_TIME_DURATION_SEC = 60;
    /** 空间权能选区上限：长 64 × 高 256 × 宽 64。 */
    public static final int MAX_SPACE_SPAN_XZ = 64;
    public static final int MAX_SPACE_SPAN_Y = 256;

    private static final List<String> TRANSIENT_ENTITY_NBT_KEYS = List.of(
            "id", "UUID", "Pos", "Motion", "Rotation", "Dimension",
            "WorldUUIDLeast", "WorldUUIDMost", "PortalCooldown",
            "FallDistance", "OnGround", "HurtTime", "HurtByTimestamp", "DeathTime",
            "SleepingX", "SleepingY", "SleepingZ", "Leash", "leash", "Brain"
    );

    public record SummonEntry(String entityId, String nbtSnbt, int count) {
        public SummonEntry {
            entityId = (entityId == null) ? "" : entityId.trim();
            nbtSnbt = normalizeEntityNbt(nbtSnbt);
            count = clampSummonCount(count);
        }

        public SummonEntry(String entityId, String nbtSnbt) {
            this(entityId, nbtSnbt, MIN_SUMMON_COUNT);
        }

        public SummonEntry(String entityId) {
            this(entityId, "", MIN_SUMMON_COUNT);
        }

        public boolean hasNbt() {
            return !nbtSnbt.isEmpty();
        }

        public String uniqueKey() {
            return hasNbt() ? entityId + "\0" + nbtSnbt : entityId;
        }

        public SummonEntry withNbt(String nextNbt) {
            return new SummonEntry(entityId, nextNbt, count);
        }

        public SummonEntry withCount(int nextCount) {
            return new SummonEntry(entityId, nbtSnbt, clampSummonCount(nextCount));
        }

        public static String normalizeEntityNbt(@Nullable String raw) {
            if (raw == null) return "";
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || "{}".equals(trimmed)) return "";
            if (trimmed.length() > MAX_ENTITY_NBT_LENGTH) {
                trimmed = trimmed.substring(0, MAX_ENTITY_NBT_LENGTH);
            }
            return trimmed;
        }

        @Nullable
        public static CompoundTag parseNbtOrNull(@Nullable String snbt) {
            String clean = normalizeEntityNbt(snbt);
            if (clean.isEmpty()) return null;
            try {
                return TagParser.parseTag(clean);
            } catch (CommandSyntaxException ignored) {
                return null;
            }
        }

        public static boolean isValidNbtOrEmpty(@Nullable String snbt) {
            String clean = normalizeEntityNbt(snbt);
            return clean.isEmpty() || parseNbtOrNull(clean) != null;
        }

        public static CompoundTag sanitizeEntityNbt(CompoundTag raw) {
            CompoundTag clean = raw.copy();
            for (String key : TRANSIENT_ENTITY_NBT_KEYS) {
                clean.remove(key);
            }
            return clean;
        }

        public static String captureEntityNbt(Entity entity) {
            CompoundTag raw = entity.saveWithoutId(new CompoundTag());
            CompoundTag clean = sanitizeEntityNbt(raw);
            return clean.isEmpty() ? "" : normalizeEntityNbt(clean.toString());
        }
    }

    public record EffectEntry(String effectId, int level, int durationSeconds) {
        public EffectEntry {
            effectId = (effectId == null) ? "" : effectId.trim();
            level = clampLevel(level);
            durationSeconds = normalizeDurationSeconds(durationSeconds);
        }
    }

    public enum MagicSubMode {
        POTION(0, "gui.ae2_lunyi.scepter.magic.tab_potion"),
        ENCHANT(1, "gui.ae2_lunyi.scepter.magic.tab_enchant");

        public final int id;
        public final String translationKey;

        MagicSubMode(int id, String translationKey) {
            this.id = id;
            this.translationKey = translationKey;
        }

        public static MagicSubMode byId(int id) {
            return id == ENCHANT.id ? ENCHANT : POTION;
        }
    }

    public record EnchantEntry(String enchantId, int level) {
        public EnchantEntry {
            enchantId = (enchantId == null) ? "" : enchantId.trim();
            level = clampLevel(level);
        }
    }

    public enum CreationAuthority {
        TIME(0, "gui.ae2_lunyi.scepter.auth.time", true),
        SPACE(1, "gui.ae2_lunyi.scepter.auth.space", true),
        LIFE(2, "gui.ae2_lunyi.scepter.auth.life", true),
        DESTRUCTION(3, "gui.ae2_lunyi.scepter.auth.destruction", true),
        MAGIC(4, "gui.ae2_lunyi.scepter.auth.magic", true),
        CREATION(5, "gui.ae2_lunyi.scepter.auth.creation", true);

        public final int id;
        public final String translationKey;
        public final boolean implemented;

        CreationAuthority(int id, String translationKey, boolean implemented) {
            this.id = id;
            this.translationKey = translationKey;
            this.implemented = implemented;
        }

        public static CreationAuthority byId(int id) {
            for (CreationAuthority a : values()) {
                if (a.id == id) return a;
            }
            return LIFE;
        }
    }

    public record CreationSettings(
            CreationAuthority activeAuthority,
            List<SummonEntry> summonEntries,
            List<EffectEntry> effects,
            String structureId,
            MagicSubMode magicSubMode,
            List<EnchantEntry> enchantments
    ) {
        public static final CreationSettings DEFAULT = new CreationSettings(
                CreationAuthority.LIFE, List.of(), List.of(), "", MagicSubMode.POTION, List.of());

        public CreationSettings(CreationAuthority activeAuthority,
                                List<String> summonEntities,
                                List<EffectEntry> effects,
                                String structureId) {
            this(activeAuthority, toSummonEntries(summonEntities), effects, structureId, MagicSubMode.POTION, List.of());
        }

        private static List<SummonEntry> toSummonEntries(@Nullable List<String> ids) {
            if (ids == null || ids.isEmpty()) return List.of();
            List<SummonEntry> out = new ArrayList<>(ids.size());
            for (String raw : ids) {
                if (raw == null) continue;
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    out.add(new SummonEntry(trimmed, ""));
                }
            }
            return out;
        }

        public CreationSettings {
            activeAuthority = (activeAuthority == null) ? CreationAuthority.LIFE : activeAuthority;
            // 去重（按生物 ID + NBT 区分，允许同一生物配置多种不同 NBT）并限制上限
            Map<String, SummonEntry> cleanEntries = new LinkedHashMap<>();
            if (summonEntries != null) {
                for (SummonEntry entry : summonEntries) {
                    if (entry == null || entry.entityId().isEmpty()) continue;
                    String key = entry.uniqueKey();
                    if (!cleanEntries.containsKey(key) && cleanEntries.size() >= MAX_MULTI_SELECT) continue;
                    cleanEntries.put(key, entry);
                }
            }
            summonEntries = List.copyOf(cleanEntries.values());

            Map<String, EffectEntry> cleanEffects = new LinkedHashMap<>();
            if (effects != null) {
                for (EffectEntry e : effects) {
                    if (e == null || e.effectId().isEmpty()) continue;
                    if (!cleanEffects.containsKey(e.effectId()) && cleanEffects.size() >= MAX_MULTI_SELECT) continue;
                    cleanEffects.put(e.effectId(), e);
                }
            }
            effects = List.copyOf(cleanEffects.values());
            structureId = (structureId == null) ? "" : structureId.trim();
            magicSubMode = (magicSubMode == null) ? MagicSubMode.POTION : magicSubMode;

            Map<String, EnchantEntry> cleanEnchants = new LinkedHashMap<>();
            if (enchantments != null) {
                for (EnchantEntry e : enchantments) {
                    if (e == null || e.enchantId().isEmpty()) continue;
                    if (!cleanEnchants.containsKey(e.enchantId()) && cleanEnchants.size() >= MAX_MULTI_SELECT) continue;
                    cleanEnchants.put(e.enchantId(), e);
                }
            }
            enchantments = List.copyOf(cleanEnchants.values());
        }

        public List<String> summonEntities() {
            if (summonEntries.isEmpty()) return List.of();
            List<String> ids = new ArrayList<>(summonEntries.size());
            for (SummonEntry entry : summonEntries) {
                ids.add(entry.entityId());
            }
            return List.copyOf(ids);
        }

        public CreationSettings withActiveAuthority(CreationAuthority auth) {
            return new CreationSettings(auth, summonEntries, effects, structureId, magicSubMode, enchantments);
        }

        public CreationSettings withSummonEntities(List<String> ids) {
            return withSummonEntries(toSummonEntries(ids));
        }

        public CreationSettings withSummonEntries(List<SummonEntry> entries) {
            return new CreationSettings(CreationAuthority.LIFE, entries, effects, structureId, magicSubMode, enchantments);
        }

        public CreationSettings withEffects(List<EffectEntry> list) {
            return new CreationSettings(CreationAuthority.MAGIC, summonEntries, list, structureId, MagicSubMode.POTION, enchantments);
        }

        public CreationSettings withMagicSelection(MagicSubMode mode,
                                                   List<EffectEntry> effectList,
                                                   List<EnchantEntry> enchantList) {
            return new CreationSettings(CreationAuthority.MAGIC, summonEntries, effectList, structureId, mode, enchantList);
        }

        public CreationSettings withStructure(String id) {
            return new CreationSettings(CreationAuthority.CREATION, summonEntries, effects, id, magicSubMode, enchantments);
        }
    }

    public static int normalizeDurationSeconds(int seconds) {
        if (seconds < 0) return INFINITE_EFFECT_DURATION_SEC;
        return Math.max(1, Math.min(36000, seconds));
    }

    public enum DestructionOutput {
        AUTO(0, "gui.ae2_lunyi.scepter.destr.out.auto"),
        AE_NETWORK(1, "gui.ae2_lunyi.scepter.destr.out.ae"),
        CONTAINER(2, "gui.ae2_lunyi.scepter.destr.out.container");

        public final int id;
        public final String translationKey;

        DestructionOutput(int id, String translationKey) {
            this.id = id;
            this.translationKey = translationKey;
        }

        public static DestructionOutput byId(int id) {
            for (DestructionOutput o : values()) {
                if (o.id == id) return o;
            }
            return AUTO;
        }
    }

    public record DestructionSettings(
            boolean silkTouch,
            boolean fortuneEnabled,
            int fortuneLevel,
            boolean autoSmelt,
            DestructionOutput outputMode,
            @Nullable GlobalPos pos1,
            @Nullable GlobalPos pos2,
            @Nullable GlobalPos boundContainer
    ) {
        public static final DestructionSettings DEFAULT = new DestructionSettings(
                false, false, MIN_LEVEL, false, DestructionOutput.AUTO, null, null, null);

        public DestructionSettings {
            if (silkTouch && fortuneEnabled) {
                fortuneEnabled = false;
            }
            fortuneLevel = clampLevel(fortuneLevel);
            outputMode = (outputMode == null) ? DestructionOutput.AUTO : outputMode;
        }

        public boolean hasFullSelection() {
            return pos1 != null && pos2 != null && pos1.dimension().equals(pos2.dimension());
        }

        public int selectionSpanX() {
            if (!hasFullSelection()) return 0;
            return Math.abs(pos1.pos().getX() - pos2.pos().getX()) + 1;
        }

        public int selectionSpanY() {
            if (!hasFullSelection()) return 0;
            return Math.abs(pos1.pos().getY() - pos2.pos().getY()) + 1;
        }

        public int selectionSpanZ() {
            if (!hasFullSelection()) return 0;
            return Math.abs(pos1.pos().getZ() - pos2.pos().getZ()) + 1;
        }

        public long selectionVolume() {
            if (!hasFullSelection()) return 0L;
            return (long) selectionSpanX() * (long) selectionSpanY() * (long) selectionSpanZ();
        }

        public boolean isSelectionSpanValid() {
            return hasFullSelection()
                    && selectionSpanX() <= MAX_DESTRUCTION_SPAN_XZ
                    && selectionSpanZ() <= MAX_DESTRUCTION_SPAN_XZ;
        }

        public static boolean isSpanWithinLimit(BlockPos a, BlockPos b) {
            int spanX = Math.abs(a.getX() - b.getX()) + 1;
            int spanZ = Math.abs(a.getZ() - b.getZ()) + 1;
            return spanX <= MAX_DESTRUCTION_SPAN_XZ && spanZ <= MAX_DESTRUCTION_SPAN_XZ;
        }

        public DestructionSettings withSilkTouch(boolean enabled) {
            return new DestructionSettings(enabled, enabled ? false : fortuneEnabled, fortuneLevel,
                    autoSmelt, outputMode, pos1, pos2, boundContainer);
        }

        public DestructionSettings withFortuneEnabled(boolean enabled) {
            return new DestructionSettings(enabled ? false : silkTouch, enabled, fortuneLevel,
                    autoSmelt, outputMode, pos1, pos2, boundContainer);
        }

        public DestructionSettings withFortuneLevel(int level) {
            return new DestructionSettings(silkTouch, fortuneEnabled, clampLevel(level),
                    autoSmelt, outputMode, pos1, pos2, boundContainer);
        }

        public DestructionSettings withAutoSmelt(boolean enabled) {
            return new DestructionSettings(silkTouch, fortuneEnabled, fortuneLevel,
                    enabled, outputMode, pos1, pos2, boundContainer);
        }

        public DestructionSettings withOutputMode(DestructionOutput mode) {
            return new DestructionSettings(silkTouch, fortuneEnabled, fortuneLevel,
                    autoSmelt, mode, pos1, pos2, boundContainer);
        }

        public DestructionSettings withSelection(@Nullable GlobalPos p1, @Nullable GlobalPos p2) {
            return new DestructionSettings(silkTouch, fortuneEnabled, fortuneLevel,
                    autoSmelt, outputMode, p1, p2, boundContainer);
        }

        public DestructionSettings clearSelection() {
            return new DestructionSettings(silkTouch, fortuneEnabled, fortuneLevel,
                    autoSmelt, outputMode, null, null, boundContainer);
        }

        public DestructionSettings withBoundContainer(@Nullable GlobalPos container) {
            return new DestructionSettings(silkTouch, fortuneEnabled, fortuneLevel,
                    autoSmelt, outputMode, pos1, pos2, container);
        }

        /**
         * 沿指定方向扩展或收缩选区边界（类似投影选区滚轮微调）：
         * <ul>
         *   <li>若只选了一点，则以该点作为起点向面向方向拉出选区；</li>
         *   <li>X / Z 跨度严格限制在 {@link #MAX_DESTRUCTION_SPAN_XZ} 格内，Y 限制在世界建筑高度内，且不会反向穿透。</li>
         * </ul>
         */
        @Nullable
        public DestructionSettings expandSelection(Direction facing, int delta, int worldMinY, int worldMaxY) {
            if (facing == null || delta == 0) return this;
            GlobalPos a = pos1 != null ? pos1 : pos2;
            GlobalPos b = pos2 != null ? pos2 : pos1;
            if (a == null || b == null || !a.dimension().equals(b.dimension())) {
                return null;
            }
            ResourceKey<Level> dim = a.dimension();
            BlockPos p1 = a.pos();
            BlockPos p2 = b.pos();

            int minX = Math.min(p1.getX(), p2.getX());
            int maxX = Math.max(p1.getX(), p2.getX());
            int minY = Math.min(p1.getY(), p2.getY());
            int maxY = Math.max(p1.getY(), p2.getY());
            int minZ = Math.min(p1.getZ(), p2.getZ());
            int maxZ = Math.max(p1.getZ(), p2.getZ());

            int nextMinX = minX, nextMaxX = maxX;
            int nextMinY = minY, nextMaxY = maxY;
            int nextMinZ = minZ, nextMaxZ = maxZ;

            switch (facing) {
                case EAST -> nextMaxX = clampInt(maxX + delta, minX, minX + MAX_DESTRUCTION_SPAN_XZ - 1);
                case WEST -> nextMinX = clampInt(minX - delta, maxX - MAX_DESTRUCTION_SPAN_XZ + 1, maxX);
                case SOUTH -> nextMaxZ = clampInt(maxZ + delta, minZ, minZ + MAX_DESTRUCTION_SPAN_XZ - 1);
                case NORTH -> nextMinZ = clampInt(minZ - delta, maxZ - MAX_DESTRUCTION_SPAN_XZ + 1, maxZ);
                case UP -> nextMaxY = clampInt(maxY + delta, minY, worldMaxY);
                case DOWN -> nextMinY = clampInt(minY - delta, worldMinY, maxY);
            }

            int p1x = (p1.getX() <= p2.getX()) ? nextMinX : nextMaxX;
            int p2x = (p1.getX() <= p2.getX()) ? nextMaxX : nextMinX;
            int p1y = (p1.getY() <= p2.getY()) ? nextMinY : nextMaxY;
            int p2y = (p1.getY() <= p2.getY()) ? nextMaxY : nextMinY;
            int p1z = (p1.getZ() <= p2.getZ()) ? nextMinZ : nextMaxZ;
            int p2z = (p1.getZ() <= p2.getZ()) ? nextMaxZ : nextMinZ;

            return withSelection(
                    GlobalPos.of(dim, new BlockPos(p1x, p1y, p1z)),
                    GlobalPos.of(dim, new BlockPos(p2x, p2y, p2z)));
        }

        private static int clampInt(int v, int lo, int hi) {
            return Math.max(lo, Math.min(hi, v));
        }
    }

    public static int clampTimeRate(int rate) {
        return Math.max(MIN_TIME_RATE, Math.min(MAX_TIME_RATE, rate));
    }

    public record TimeSettings(
            int accelRate,
            int durationSeconds,
            @Nullable GlobalPos pos1,
            @Nullable GlobalPos pos2
    ) {
        public static final TimeSettings DEFAULT = new TimeSettings(
                DEFAULT_TIME_RATE, DEFAULT_TIME_DURATION_SEC, null, null);

        public TimeSettings {
            accelRate = clampTimeRate(accelRate);
            durationSeconds = normalizeDurationSeconds(durationSeconds);
        }

        public boolean hasFullSelection() {
            return pos1 != null && pos2 != null && pos1.dimension().equals(pos2.dimension());
        }

        public int selectionSpanX() {
            return hasFullSelection() ? Math.abs(pos1.pos().getX() - pos2.pos().getX()) + 1 : 0;
        }

        public int selectionSpanY() {
            return hasFullSelection() ? Math.abs(pos1.pos().getY() - pos2.pos().getY()) + 1 : 0;
        }

        public int selectionSpanZ() {
            return hasFullSelection() ? Math.abs(pos1.pos().getZ() - pos2.pos().getZ()) + 1 : 0;
        }

        public long selectionVolume() {
            return hasFullSelection() ? (long) selectionSpanX() * (long) selectionSpanY() * (long) selectionSpanZ() : 0L;
        }

        public boolean isSelectionSpanValid() {
            return hasFullSelection()
                    && selectionSpanX() <= MAX_TIME_SPAN_X
                    && selectionSpanY() <= MAX_TIME_SPAN_Y
                    && selectionSpanZ() <= MAX_TIME_SPAN_Z;
        }

        public static boolean isSpanWithinLimit(BlockPos a, BlockPos b) {
            int sx = Math.abs(a.getX() - b.getX()) + 1;
            int sy = Math.abs(a.getY() - b.getY()) + 1;
            int sz = Math.abs(a.getZ() - b.getZ()) + 1;
            return sx <= MAX_TIME_SPAN_X && sy <= MAX_TIME_SPAN_Y && sz <= MAX_TIME_SPAN_Z;
        }

        public TimeSettings withConfig(int rate, int durationSec) {
            return new TimeSettings(rate, durationSec, pos1, pos2);
        }

        public TimeSettings withSelection(@Nullable GlobalPos p1, @Nullable GlobalPos p2) {
            return new TimeSettings(accelRate, durationSeconds, p1, p2);
        }

        public TimeSettings clearSelection() {
            return new TimeSettings(accelRate, durationSeconds, null, null);
        }

        @Nullable
        public TimeSettings expandSelection(Direction facing, int delta, int worldMinY, int worldMaxY) {
            GlobalPos[] pair = expandBoxPair(pos1, pos2, facing, delta,
                    MAX_TIME_SPAN_X, MAX_TIME_SPAN_Y, MAX_TIME_SPAN_Z, worldMinY, worldMaxY);
            if (pair == null) return null;
            return withSelection(pair[0], pair[1]);
        }
    }

    public record SpaceSettings(
            @Nullable GlobalPos pos1,
            @Nullable GlobalPos pos2,
            String selectedSnapshotId
    ) {
        public static final SpaceSettings DEFAULT = new SpaceSettings(null, null, "");

        public SpaceSettings {
            selectedSnapshotId = (selectedSnapshotId == null) ? "" : selectedSnapshotId.trim();
        }

        public boolean hasFullSelection() {
            return pos1 != null && pos2 != null && pos1.dimension().equals(pos2.dimension());
        }

        public int selectionSpanX() {
            return hasFullSelection() ? Math.abs(pos1.pos().getX() - pos2.pos().getX()) + 1 : 0;
        }

        public int selectionSpanY() {
            return hasFullSelection() ? Math.abs(pos1.pos().getY() - pos2.pos().getY()) + 1 : 0;
        }

        public int selectionSpanZ() {
            return hasFullSelection() ? Math.abs(pos1.pos().getZ() - pos2.pos().getZ()) + 1 : 0;
        }

        public long selectionVolume() {
            return hasFullSelection() ? (long) selectionSpanX() * (long) selectionSpanY() * (long) selectionSpanZ() : 0L;
        }

        public boolean isSelectionSpanValid() {
            return hasFullSelection()
                    && selectionSpanX() <= MAX_SPACE_SPAN_XZ
                    && selectionSpanY() <= MAX_SPACE_SPAN_Y
                    && selectionSpanZ() <= MAX_SPACE_SPAN_XZ;
        }

        public static boolean isSpanWithinLimit(BlockPos a, BlockPos b) {
            int sx = Math.abs(a.getX() - b.getX()) + 1;
            int sy = Math.abs(a.getY() - b.getY()) + 1;
            int sz = Math.abs(a.getZ() - b.getZ()) + 1;
            return sx <= MAX_SPACE_SPAN_XZ && sy <= MAX_SPACE_SPAN_Y && sz <= MAX_SPACE_SPAN_XZ;
        }

        public SpaceSettings withSelection(@Nullable GlobalPos p1, @Nullable GlobalPos p2) {
            return new SpaceSettings(p1, p2, selectedSnapshotId);
        }

        public SpaceSettings clearSelection() {
            return new SpaceSettings(null, null, selectedSnapshotId);
        }

        public SpaceSettings withSelectedSnapshot(String id) {
            return new SpaceSettings(pos1, pos2, id);
        }

        @Nullable
        public SpaceSettings expandSelection(Direction facing, int delta, int worldMinY, int worldMaxY) {
            GlobalPos[] pair = expandBoxPair(pos1, pos2, facing, delta,
                    MAX_SPACE_SPAN_XZ, MAX_SPACE_SPAN_Y, MAX_SPACE_SPAN_XZ, worldMinY, worldMaxY);
            if (pair == null) return null;
            return withSelection(pair[0], pair[1]);
        }
    }

    @Nullable
    private static GlobalPos[] expandBoxPair(@Nullable GlobalPos pos1, @Nullable GlobalPos pos2,
                                             Direction facing, int delta,
                                             int maxSpanX, int maxSpanY, int maxSpanZ,
                                             int worldMinY, int worldMaxY) {
        if (facing == null || delta == 0) {
            return (pos1 == null && pos2 == null) ? null : new GlobalPos[]{pos1, pos2};
        }
        GlobalPos a = pos1 != null ? pos1 : pos2;
        GlobalPos b = pos2 != null ? pos2 : pos1;
        if (a == null || b == null || !a.dimension().equals(b.dimension())) {
            return null;
        }
        ResourceKey<Level> dim = a.dimension();
        BlockPos p1 = a.pos();
        BlockPos p2 = b.pos();

        int minX = Math.min(p1.getX(), p2.getX());
        int maxX = Math.max(p1.getX(), p2.getX());
        int minY = Math.min(p1.getY(), p2.getY());
        int maxY = Math.max(p1.getY(), p2.getY());
        int minZ = Math.min(p1.getZ(), p2.getZ());
        int maxZ = Math.max(p1.getZ(), p2.getZ());

        int nextMinX = minX, nextMaxX = maxX;
        int nextMinY = minY, nextMaxY = maxY;
        int nextMinZ = minZ, nextMaxZ = maxZ;

        switch (facing) {
            case EAST -> nextMaxX = Math.max(minX, Math.min(minX + maxSpanX - 1, maxX + delta));
            case WEST -> nextMinX = Math.max(maxX - maxSpanX + 1, Math.min(maxX, minX - delta));
            case SOUTH -> nextMaxZ = Math.max(minZ, Math.min(minZ + maxSpanZ - 1, maxZ + delta));
            case NORTH -> nextMinZ = Math.max(maxZ - maxSpanZ + 1, Math.min(maxZ, minZ - delta));
            case UP -> nextMaxY = Math.max(minY, Math.min(Math.min(worldMaxY, minY + maxSpanY - 1), maxY + delta));
            case DOWN -> nextMinY = Math.max(Math.max(worldMinY, maxY - maxSpanY + 1), Math.min(maxY, minY - delta));
        }

        int p1x = (p1.getX() <= p2.getX()) ? nextMinX : nextMaxX;
        int p2x = (p1.getX() <= p2.getX()) ? nextMaxX : nextMinX;
        int p1y = (p1.getY() <= p2.getY()) ? nextMinY : nextMaxY;
        int p2y = (p1.getY() <= p2.getY()) ? nextMaxY : nextMinY;
        int p1z = (p1.getZ() <= p2.getZ()) ? nextMinZ : nextMaxZ;
        int p2z = (p1.getZ() <= p2.getZ()) ? nextMaxZ : nextMinZ;

        return new GlobalPos[]{
                GlobalPos.of(dim, new BlockPos(p1x, p1y, p1z)),
                GlobalPos.of(dim, new BlockPos(p2x, p2y, p2z))
        };
    }

    public enum Mode {
        TOOL(0, "gui.ae2_lunyi.scepter.mode.tool"),
        CREATION(1, "gui.ae2_lunyi.scepter.mode.creation");

        public final int id;
        public final String translationKey;

        Mode(int id, String translationKey) {
            this.id = id;
            this.translationKey = translationKey;
        }

        public static Mode byId(int id) {
            return id == CREATION.id ? CREATION : TOOL;
        }
    }

    public enum DropTarget {
        WORLD(0, "gui.ae2_lunyi.scepter.drop.world"),
        INVENTORY(1, "gui.ae2_lunyi.scepter.drop.inventory"),
        AE_NETWORK(2, "gui.ae2_lunyi.scepter.drop.ae");

        public final int id;
        public final String translationKey;

        DropTarget(int id, String translationKey) {
            this.id = id;
            this.translationKey = translationKey;
        }

        public DropTarget next() {
            return switch (this) {
                case WORLD -> INVENTORY;
                case INVENTORY -> AE_NETWORK;
                case AE_NETWORK -> WORLD;
            };
        }

        public static DropTarget byId(int id) {
            return switch (id) {
                case 1 -> INVENTORY;
                case 2 -> AE_NETWORK;
                default -> WORLD;
            };
        }
    }

    public record Settings(
            Mode mode,
            boolean silkTouch,
            boolean fortuneEnabled,
            int fortuneLevel,
            boolean efficiencyEnabled,
            int efficiencyLevel,
            boolean autoSmelt,
            boolean omniTool,
            boolean axeEnabled,
            boolean shovelEnabled,
            boolean hoeEnabled,
            boolean shearsEnabled,
            boolean lootingEnabled,
            int lootingLevel,
            DropTarget miningDropTarget,
            DropTarget lootDropTarget,
            boolean aeAutoConnect,
            boolean killFriendlyMobs,
            boolean beheading,
            boolean capturing
    ) {
        public Settings(
                Mode mode,
                boolean silkTouch,
                boolean fortuneEnabled,
                int fortuneLevel,
                boolean efficiencyEnabled,
                int efficiencyLevel,
                boolean autoSmelt,
                boolean omniTool,
                boolean axeEnabled,
                boolean shovelEnabled,
                boolean hoeEnabled,
                boolean shearsEnabled,
                boolean lootingEnabled,
                int lootingLevel,
                DropTarget miningDropTarget,
                DropTarget lootDropTarget
        ) {
            this(mode, silkTouch, fortuneEnabled, fortuneLevel, efficiencyEnabled, efficiencyLevel,
                    autoSmelt, omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, true, false, false, false);
        }

        public Settings(
                Mode mode,
                boolean silkTouch,
                boolean fortuneEnabled,
                int fortuneLevel,
                boolean efficiencyEnabled,
                int efficiencyLevel,
                boolean autoSmelt,
                boolean omniTool,
                boolean axeEnabled,
                boolean shovelEnabled,
                boolean hoeEnabled,
                boolean shearsEnabled,
                boolean lootingEnabled,
                int lootingLevel,
                DropTarget miningDropTarget,
                DropTarget lootDropTarget,
                boolean aeAutoConnect
        ) {
            this(mode, silkTouch, fortuneEnabled, fortuneLevel, efficiencyEnabled, efficiencyLevel,
                    autoSmelt, omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, false, false, false);
        }

        public Settings(
                Mode mode,
                boolean silkTouch,
                boolean fortuneEnabled,
                int fortuneLevel,
                boolean efficiencyEnabled,
                int efficiencyLevel,
                boolean autoSmelt,
                boolean omniTool,
                boolean axeEnabled,
                boolean shovelEnabled,
                boolean hoeEnabled,
                boolean shearsEnabled,
                boolean lootingEnabled,
                int lootingLevel,
                DropTarget miningDropTarget,
                DropTarget lootDropTarget,
                boolean aeAutoConnect,
                boolean killFriendlyMobs
        ) {
            this(mode, silkTouch, fortuneEnabled, fortuneLevel, efficiencyEnabled, efficiencyLevel,
                    autoSmelt, omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, false, false);
        }

        public Settings {
            mode = (mode == null) ? Mode.TOOL : mode;
            fortuneLevel = clampLevel(fortuneLevel);
            efficiencyLevel = clampLevel(efficiencyLevel);
            lootingLevel = clampLevel(lootingLevel);
            miningDropTarget = (miningDropTarget == null) ? DropTarget.WORLD : miningDropTarget;
            lootDropTarget = (lootDropTarget == null) ? DropTarget.WORLD : lootDropTarget;
        }

        public static Settings defaultSettings() {
            return new Settings(
                    Mode.TOOL,
                    false, false, MIN_LEVEL, false, MIN_LEVEL, false,
                    false, true, true, true, true,
                    Config.isYaoriLootingEnabled(), MAX_LEVEL,
                    DropTarget.WORLD, DropTarget.WORLD, true, false, false, false);
        }

        public boolean isToolMode() {
            return mode == Mode.TOOL;
        }

        public boolean isAxeActive() {
            return isToolMode() && omniTool && axeEnabled;
        }

        public boolean isShovelActive() {
            return isToolMode() && omniTool && shovelEnabled;
        }

        public boolean isHoeActive() {
            return isToolMode() && omniTool && hoeEnabled;
        }

        public boolean isShearsActive() {
            return isToolMode() && omniTool && shearsEnabled;
        }

        public int activeOmniCount() {
            if (!omniTool) return 0;
            return (axeEnabled ? 1 : 0) + (shovelEnabled ? 1 : 0) + (hoeEnabled ? 1 : 0) + (shearsEnabled ? 1 : 0);
        }

        public boolean hasAnyDropRouting() {
            return miningDropTarget != DropTarget.WORLD || lootDropTarget != DropTarget.WORLD;
        }

        public Settings withMode(Mode nextMode) {
            return new Settings(nextMode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withSilkTouch(boolean enabled) {
            return new Settings(mode, enabled, enabled ? false : fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withFortuneEnabled(boolean enabled) {
            return new Settings(mode, enabled ? false : silkTouch, enabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withFortuneLevel(int level) {
            return new Settings(mode, silkTouch, fortuneEnabled, clampLevel(level),
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withEfficiencyEnabled(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    enabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withEfficiencyLevel(int level) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, clampLevel(level), autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withAutoSmelt(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, enabled,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withOmniTool(boolean enabled) {
            boolean allOff = !axeEnabled && !shovelEnabled && !hoeEnabled && !shearsEnabled;
            if (enabled && allOff) {
                return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                        efficiencyEnabled, efficiencyLevel, autoSmelt,
                        true, true, true, true, true,
                        lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
            }
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    enabled, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withAxeEnabled(boolean enabled) {
            return withSubTool(enabled, shovelEnabled, hoeEnabled, shearsEnabled, enabled);
        }

        public Settings withShovelEnabled(boolean enabled) {
            return withSubTool(axeEnabled, enabled, hoeEnabled, shearsEnabled, enabled);
        }

        public Settings withHoeEnabled(boolean enabled) {
            return withSubTool(axeEnabled, shovelEnabled, enabled, shearsEnabled, enabled);
        }

        public Settings withShearsEnabled(boolean enabled) {
            return withSubTool(axeEnabled, shovelEnabled, hoeEnabled, enabled, enabled);
        }

        private Settings withSubTool(boolean axe, boolean shovel, boolean hoe, boolean shears, boolean turnedOn) {
            boolean anyOn = axe || shovel || hoe || shears;
            boolean nextOmni = turnedOn ? true : (omniTool && anyOn);
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    nextOmni, axe, shovel, hoe, shears,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withLootingEnabled(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    enabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withLootingLevel(int level) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, clampLevel(level), miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withMiningDropTarget(DropTarget target) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, target, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withLootDropTarget(DropTarget target) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, target, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withBothDropTargets(DropTarget target) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, target, target, aeAutoConnect, killFriendlyMobs, beheading, capturing);
        }

        public Settings withAeAutoConnect(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, enabled, killFriendlyMobs, beheading, capturing);
        }

        public Settings withKillFriendlyMobs(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, enabled, beheading, capturing);
        }

        public Settings withBeheading(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, enabled, capturing);
        }

        public Settings withCapturing(boolean enabled) {
            return new Settings(mode, silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled,
                    lootingEnabled, lootingLevel, miningDropTarget, lootDropTarget, aeAutoConnect, killFriendlyMobs, beheading, enabled);
        }
    }

    public GoldenScepterItem() {
        super(SupremeMining.SUPREME_TIER, new Item.Properties()
                .stacksTo(1)
                .fireResistant()
                .rarity(Rarity.EPIC)
                .attributes(createScepterAttributes())
                .component(DataComponents.UNBREAKABLE, new Unbreakable(false)));
    }

    private static ItemAttributeModifiers createScepterAttributes() {
        var base = createAttributes(SupremeMining.SUPREME_TIER, 3.0F, -2.4F);
        var builder = ItemAttributeModifiers.builder();
        for (var entry : base.modifiers()) {
            builder.add(entry.attribute(), entry.modifier(), entry.slot());
        }
        builder.add(Attributes.BLOCK_INTERACTION_RANGE,
                new AttributeModifier(REACH_MODIFIER_ID, REACH_BONUS, AttributeModifier.Operation.ADD_VALUE),
                EquipmentSlotGroup.MAINHAND);
        return builder.build().withTooltip(false);
    }

    public static int clampLevel(int level) {
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
    }

    public static Settings readSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return Settings.defaultSettings();
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, CompoundTag.TAG_COMPOUND)) return Settings.defaultSettings();
        CompoundTag tag = root.getCompound(TAG_ROOT);

        Mode mode = Mode.byId(tag.getInt(TAG_MODE));
        boolean silk = tag.getBoolean(TAG_SILK);
        boolean fortuneOn = tag.getBoolean(TAG_FORTUNE_ON);
        int fortuneLvl = tag.contains(TAG_FORTUNE_LVL) ? clampLevel(tag.getInt(TAG_FORTUNE_LVL)) : MIN_LEVEL;
        boolean effOn = tag.getBoolean(TAG_EFF_ON);
        int effLvl = tag.contains(TAG_EFF_LVL) ? clampLevel(tag.getInt(TAG_EFF_LVL)) : MIN_LEVEL;
        boolean smelt = tag.getBoolean(TAG_SMELT);
        boolean omni = tag.getBoolean(TAG_OMNI);
        boolean axe = !tag.contains(TAG_AXE) || tag.getBoolean(TAG_AXE);
        boolean shovel = !tag.contains(TAG_SHOVEL) || tag.getBoolean(TAG_SHOVEL);
        boolean hoe = !tag.contains(TAG_HOE) || tag.getBoolean(TAG_HOE);
        boolean shears = !tag.contains(TAG_SHEARS) || tag.getBoolean(TAG_SHEARS);
        boolean lootingOn = tag.contains(TAG_LOOTING_ON)
                ? tag.getBoolean(TAG_LOOTING_ON)
                : Config.isYaoriLootingEnabled();
        int lootingLvl = tag.contains(TAG_LOOTING_LVL)
                ? clampLevel(tag.getInt(TAG_LOOTING_LVL))
                : MAX_LEVEL;
        DropTarget miningDrop = DropTarget.byId(tag.getInt(TAG_MINING_DROP));
        DropTarget lootDrop = DropTarget.byId(tag.getInt(TAG_LOOT_DROP));
        boolean aeAutoConnect = !tag.contains(TAG_AE_AUTO_CONNECT) || tag.getBoolean(TAG_AE_AUTO_CONNECT);
        boolean killFriendlyMobs = tag.contains(TAG_KILL_FRIENDLY) && tag.getBoolean(TAG_KILL_FRIENDLY);
        boolean beheading = tag.contains(TAG_BEHEADING) && tag.getBoolean(TAG_BEHEADING);
        boolean capturing = tag.contains(TAG_CAPTURING) && tag.getBoolean(TAG_CAPTURING);
        return new Settings(mode, silk, fortuneOn, fortuneLvl, effOn, effLvl, smelt,
                omni, axe, shovel, hoe, shears, lootingOn, lootingLvl, miningDrop, lootDrop,
                aeAutoConnect, killFriendlyMobs, beheading, capturing);
    }

    public static void writeSettings(ItemStack stack, Settings settings) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            tag.putInt(TAG_MODE, settings.mode().id);
            tag.putBoolean(TAG_SILK, settings.silkTouch());
            tag.putBoolean(TAG_FORTUNE_ON, settings.fortuneEnabled());
            tag.putInt(TAG_FORTUNE_LVL, clampLevel(settings.fortuneLevel()));
            tag.putBoolean(TAG_EFF_ON, settings.efficiencyEnabled());
            tag.putInt(TAG_EFF_LVL, clampLevel(settings.efficiencyLevel()));
            tag.putBoolean(TAG_SMELT, settings.autoSmelt());
            tag.putBoolean(TAG_OMNI, settings.omniTool());
            tag.putBoolean(TAG_AXE, settings.axeEnabled());
            tag.putBoolean(TAG_SHOVEL, settings.shovelEnabled());
            tag.putBoolean(TAG_HOE, settings.hoeEnabled());
            tag.putBoolean(TAG_SHEARS, settings.shearsEnabled());
            tag.putBoolean(TAG_LOOTING_ON, settings.lootingEnabled());
            tag.putInt(TAG_LOOTING_LVL, clampLevel(settings.lootingLevel()));
            tag.putInt(TAG_MINING_DROP, settings.miningDropTarget().id);
            tag.putInt(TAG_LOOT_DROP, settings.lootDropTarget().id);
            tag.putBoolean(TAG_AE_AUTO_CONNECT, settings.aeAutoConnect());
            tag.putBoolean(TAG_KILL_FRIENDLY, settings.killFriendlyMobs());
            tag.putBoolean(TAG_BEHEADING, settings.beheading());
            tag.putBoolean(TAG_CAPTURING, settings.capturing());
            root.put(TAG_ROOT, tag);
        });
    }

    // ------------------------------------------------------------------
    // AE2 无线连接点跨维度绑定坐标读写（不依赖 AE2 类）
    // ------------------------------------------------------------------

    @Nullable
    public static GlobalPos getAeLinkPos(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_AE_LINK, CompoundTag.TAG_COMPOUND)) return null;
        CompoundTag link = root.getCompound(TAG_AE_LINK);
        ResourceLocation dimId = ResourceLocation.tryParse(link.getString(TAG_AE_DIM));
        if (dimId == null) return null;
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId);
        BlockPos pos = new BlockPos(link.getInt(TAG_AE_X), link.getInt(TAG_AE_Y), link.getInt(TAG_AE_Z));
        return GlobalPos.of(dim, pos);
    }

    public static void setAeLinkPos(ItemStack stack, GlobalPos pos) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag link = new CompoundTag();
            link.putString(TAG_AE_DIM, pos.dimension().location().toString());
            link.putInt(TAG_AE_X, pos.pos().getX());
            link.putInt(TAG_AE_Y, pos.pos().getY());
            link.putInt(TAG_AE_Z, pos.pos().getZ());
            root.put(TAG_AE_LINK, link);
        });
    }

    public static void clearAeLinkPos(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> root.remove(TAG_AE_LINK));
    }

    // ------------------------------------------------------------------
    // 创世模式配置读写（六大权能：时间 / 空间 / 生命 / 破坏 / 魔法 / 创造）
    // ------------------------------------------------------------------

    public static CreationSettings readCreationSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return CreationSettings.DEFAULT;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_CREATION_ROOT, CompoundTag.TAG_COMPOUND)) return CreationSettings.DEFAULT;
        CompoundTag tag = root.getCompound(TAG_CREATION_ROOT);
        CreationAuthority auth = CreationAuthority.byId(tag.getInt(TAG_CREATION_AUTH));

        List<SummonEntry> entities = new ArrayList<>();
        if (tag.contains(TAG_CREATION_ENTITY_ENTRIES, Tag.TAG_LIST)) {
            ListTag list = tag.getList(TAG_CREATION_ENTITY_ENTRIES, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag item = list.getCompound(i);
                String eid = item.getString(TAG_CREATION_ENTITY);
                String nbt = item.getString(TAG_CREATION_ENTITY_NBT);
                int cnt = item.contains(TAG_CREATION_ENTITY_COUNT) ? item.getInt(TAG_CREATION_ENTITY_COUNT) : MIN_SUMMON_COUNT;
                if (!eid.isEmpty()) {
                    entities.add(new SummonEntry(eid, nbt, cnt));
                }
            }
        } else if (tag.contains(TAG_CREATION_ENTITIES, Tag.TAG_LIST)) {
            ListTag list = tag.getList(TAG_CREATION_ENTITIES, Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                String eid = list.getString(i);
                if (!eid.isEmpty()) {
                    entities.add(new SummonEntry(eid, ""));
                }
            }
        } else if (tag.contains(TAG_CREATION_ENTITY, Tag.TAG_STRING)) {
            String legacy = tag.getString(TAG_CREATION_ENTITY);
            if (!legacy.isEmpty()) entities.add(new SummonEntry(legacy, ""));
        }

        List<EffectEntry> effects = new ArrayList<>();
        if (tag.contains(TAG_CREATION_EFFECTS, Tag.TAG_LIST)) {
            ListTag list = tag.getList(TAG_CREATION_EFFECTS, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag item = list.getCompound(i);
                String eid = item.getString(TAG_CREATION_EFFECT);
                int elvl = item.contains(TAG_CREATION_EFFECT_LVL) ? item.getInt(TAG_CREATION_EFFECT_LVL) : MIN_LEVEL;
                int edur = item.contains(TAG_CREATION_EFFECT_DUR) ? item.getInt(TAG_CREATION_EFFECT_DUR) : DEFAULT_EFFECT_DURATION_SEC;
                if (!eid.isEmpty()) {
                    effects.add(new EffectEntry(eid, elvl, edur));
                }
            }
        } else if (tag.contains(TAG_CREATION_EFFECT, Tag.TAG_STRING)) {
            String legacy = tag.getString(TAG_CREATION_EFFECT);
            if (!legacy.isEmpty()) {
                int elvl = tag.contains(TAG_CREATION_EFFECT_LVL) ? tag.getInt(TAG_CREATION_EFFECT_LVL) : MIN_LEVEL;
                int edur = tag.contains(TAG_CREATION_EFFECT_DUR) ? tag.getInt(TAG_CREATION_EFFECT_DUR) : DEFAULT_EFFECT_DURATION_SEC;
                effects.add(new EffectEntry(legacy, elvl, edur));
            }
        }

        String structId = tag.getString(TAG_CREATION_STRUCT);
        MagicSubMode magicMode = MagicSubMode.byId(tag.getInt(TAG_CREATION_MAGIC_MODE));
        List<EnchantEntry> enchants = new ArrayList<>();
        if (tag.contains(TAG_CREATION_ENCHANTS, Tag.TAG_LIST)) {
            ListTag list = tag.getList(TAG_CREATION_ENCHANTS, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag item = list.getCompound(i);
                String id = item.getString(TAG_CREATION_ENCHANT_ID);
                int lvl = item.contains(TAG_CREATION_ENCHANT_LVL) ? item.getInt(TAG_CREATION_ENCHANT_LVL) : MIN_LEVEL;
                if (!id.isEmpty()) {
                    enchants.add(new EnchantEntry(id, lvl));
                }
            }
        }
        return new CreationSettings(auth, entities, effects, structId, magicMode, enchants);
    }

    public static void writeCreationSettings(ItemStack stack, CreationSettings cs) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            tag.putInt(TAG_CREATION_AUTH, cs.activeAuthority().id);

            ListTag entityEntryList = new ListTag();
            ListTag entityList = new ListTag();
            for (SummonEntry entry : cs.summonEntries()) {
                CompoundTag et = new CompoundTag();
                et.putString(TAG_CREATION_ENTITY, entry.entityId());
                if (entry.hasNbt()) {
                    et.putString(TAG_CREATION_ENTITY_NBT, entry.nbtSnbt());
                }
                if (entry.count() > MIN_SUMMON_COUNT) {
                    et.putInt(TAG_CREATION_ENTITY_COUNT, entry.count());
                }
                entityEntryList.add(et);
                entityList.add(StringTag.valueOf(entry.entityId()));
            }
            tag.put(TAG_CREATION_ENTITY_ENTRIES, entityEntryList);
            tag.put(TAG_CREATION_ENTITIES, entityList);

            ListTag effectList = new ListTag();
            for (EffectEntry e : cs.effects()) {
                CompoundTag et = new CompoundTag();
                et.putString(TAG_CREATION_EFFECT, e.effectId());
                et.putInt(TAG_CREATION_EFFECT_LVL, clampLevel(e.level()));
                et.putInt(TAG_CREATION_EFFECT_DUR, normalizeDurationSeconds(e.durationSeconds()));
                effectList.add(et);
            }
            tag.put(TAG_CREATION_EFFECTS, effectList);
            tag.putString(TAG_CREATION_STRUCT, cs.structureId());
            tag.putInt(TAG_CREATION_MAGIC_MODE, cs.magicSubMode().id);

            ListTag enchantList = new ListTag();
            for (EnchantEntry e : cs.enchantments()) {
                CompoundTag et = new CompoundTag();
                et.putString(TAG_CREATION_ENCHANT_ID, e.enchantId());
                et.putInt(TAG_CREATION_ENCHANT_LVL, clampLevel(e.level()));
                enchantList.add(et);
            }
            tag.put(TAG_CREATION_ENCHANTS, enchantList);
            root.put(TAG_CREATION_ROOT, tag);
        });
    }

    // ------------------------------------------------------------------
    // 破坏权能配置读写（选区 Pos1 / Pos2、绑定容器、时运 / 精准 / 熔炼 / 回传目标）
    // ------------------------------------------------------------------

    public static DestructionSettings readDestructionSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return DestructionSettings.DEFAULT;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_DESTR_ROOT, CompoundTag.TAG_COMPOUND)) return DestructionSettings.DEFAULT;
        CompoundTag tag = root.getCompound(TAG_DESTR_ROOT);
        boolean silk = tag.getBoolean(TAG_DESTR_SILK);
        boolean fortuneOn = tag.getBoolean(TAG_DESTR_FORTUNE_ON);
        int fortuneLvl = tag.contains(TAG_DESTR_FORTUNE_LVL) ? clampLevel(tag.getInt(TAG_DESTR_FORTUNE_LVL)) : MIN_LEVEL;
        boolean smelt = tag.getBoolean(TAG_DESTR_SMELT);
        DestructionOutput out = DestructionOutput.byId(tag.getInt(TAG_DESTR_OUTPUT));
        GlobalPos p1 = readGlobalPosTag(tag, TAG_DESTR_POS1);
        GlobalPos p2 = readGlobalPosTag(tag, TAG_DESTR_POS2);
        GlobalPos container = readGlobalPosTag(tag, TAG_DESTR_CONTAINER);
        return new DestructionSettings(silk, fortuneOn, fortuneLvl, smelt, out, p1, p2, container);
    }

    public static void writeDestructionSettings(ItemStack stack, DestructionSettings ds) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(TAG_DESTR_SILK, ds.silkTouch());
            tag.putBoolean(TAG_DESTR_FORTUNE_ON, ds.fortuneEnabled());
            tag.putInt(TAG_DESTR_FORTUNE_LVL, clampLevel(ds.fortuneLevel()));
            tag.putBoolean(TAG_DESTR_SMELT, ds.autoSmelt());
            tag.putInt(TAG_DESTR_OUTPUT, ds.outputMode().id);
            writeGlobalPosTag(tag, TAG_DESTR_POS1, ds.pos1());
            writeGlobalPosTag(tag, TAG_DESTR_POS2, ds.pos2());
            writeGlobalPosTag(tag, TAG_DESTR_CONTAINER, ds.boundContainer());
            root.put(TAG_DESTR_ROOT, tag);
        });
    }

    @Nullable
    private static GlobalPos readGlobalPosTag(CompoundTag parent, String key) {
        if (!parent.contains(key, CompoundTag.TAG_COMPOUND)) return null;
        CompoundTag sub = parent.getCompound(key);
        ResourceLocation dimId = ResourceLocation.tryParse(sub.getString(TAG_AE_DIM));
        if (dimId == null) return null;
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, dimId);
        return GlobalPos.of(dim, new BlockPos(sub.getInt(TAG_AE_X), sub.getInt(TAG_AE_Y), sub.getInt(TAG_AE_Z)));
    }

    private static void writeGlobalPosTag(CompoundTag parent, String key, @Nullable GlobalPos pos) {
        if (pos == null) return;
        CompoundTag sub = new CompoundTag();
        sub.putString(TAG_AE_DIM, pos.dimension().location().toString());
        sub.putInt(TAG_AE_X, pos.pos().getX());
        sub.putInt(TAG_AE_Y, pos.pos().getY());
        sub.putInt(TAG_AE_Z, pos.pos().getZ());
        parent.put(key, sub);
    }

    // ------------------------------------------------------------------
    // 时间权能配置读写（加速倍率 / 持续时间 / 选区 Pos1 / Pos2）
    // ------------------------------------------------------------------

    public static TimeSettings readTimeSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return TimeSettings.DEFAULT;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_TIME_ROOT, CompoundTag.TAG_COMPOUND)) return TimeSettings.DEFAULT;
        CompoundTag tag = root.getCompound(TAG_TIME_ROOT);
        int rate = tag.contains(TAG_TIME_RATE) ? clampTimeRate(tag.getInt(TAG_TIME_RATE)) : DEFAULT_TIME_RATE;
        int dur = tag.contains(TAG_TIME_DUR) ? normalizeDurationSeconds(tag.getInt(TAG_TIME_DUR)) : DEFAULT_TIME_DURATION_SEC;
        GlobalPos p1 = readGlobalPosTag(tag, TAG_DESTR_POS1);
        GlobalPos p2 = readGlobalPosTag(tag, TAG_DESTR_POS2);
        return new TimeSettings(rate, dur, p1, p2);
    }

    public static void writeTimeSettings(ItemStack stack, TimeSettings ts) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            tag.putInt(TAG_TIME_RATE, clampTimeRate(ts.accelRate()));
            tag.putInt(TAG_TIME_DUR, normalizeDurationSeconds(ts.durationSeconds()));
            writeGlobalPosTag(tag, TAG_DESTR_POS1, ts.pos1());
            writeGlobalPosTag(tag, TAG_DESTR_POS2, ts.pos2());
            root.put(TAG_TIME_ROOT, tag);
        });
    }

    // ------------------------------------------------------------------
    // 空间权能配置读写（选区 Pos1 / Pos2 / 已选收纳快照 ID）
    // ------------------------------------------------------------------

    public static SpaceSettings readSpaceSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return SpaceSettings.DEFAULT;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_SPACE_ROOT, CompoundTag.TAG_COMPOUND)) return SpaceSettings.DEFAULT;
        CompoundTag tag = root.getCompound(TAG_SPACE_ROOT);
        GlobalPos p1 = readGlobalPosTag(tag, TAG_DESTR_POS1);
        GlobalPos p2 = readGlobalPosTag(tag, TAG_DESTR_POS2);
        String selected = tag.getString(TAG_SPACE_SELECTED);
        return new SpaceSettings(p1, p2, selected);
    }

    public static void writeSpaceSettings(ItemStack stack, SpaceSettings ss) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            writeGlobalPosTag(tag, TAG_DESTR_POS1, ss.pos1());
            writeGlobalPosTag(tag, TAG_DESTR_POS2, ss.pos2());
            tag.putString(TAG_SPACE_SELECTED, ss.selectedSnapshotId());
            root.put(TAG_SPACE_ROOT, tag);
        });
    }

    // Older standalone packs also registered this blueprint as a jigsaw structure.
    private static final ResourceLocation PRISM_ASCENT = ResourceLocation.parse("ae2_lunyi:prism_ascent");

    private static boolean excludedStructure(ResourceLocation key) {
        return PRISM_ASCENT.equals(key);
    }

    /** 收集当前世界可由权杖召唤的结构 ID，按字母排序。 */
    public static List<String> collectRegisteredStructures(ServerLevel level) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        List<String> ids = new ArrayList<>();
        for (ResourceLocation key : registry.keySet()) {
            if (excludedStructure(key)) continue;
            ids.add(key.toString());
        }
        ids.sort(Comparator.naturalOrder());
        return ids;
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(ChatFormatting.GOLD);
    }

    // ------------------------------------------------------------------
    // 暮初工具属性：挖掘速度、正确工具判定、斧/铲/锄/剪刀能力
    // ------------------------------------------------------------------

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        Settings s = readSettings(stack);
        if (!s.isToolMode() || state.isAir()) return 1.0F;
        float base = super.getDestroySpeed(stack, state);
        if (s.isShearsActive() && (state.is(Blocks.COBWEB) || state.is(BlockTags.LEAVES))) {
            base = Math.max(base, 15.0F);
        }
        return SupremeMining.computeDestroySpeed(base, state);
    }

    @Override
    public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) {
        Settings s = readSettings(stack);
        return s.isToolMode() && !state.isAir();
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility ability) {
        Settings s = readSettings(stack);
        if (!s.isToolMode()) return false;
        if (ItemAbilities.DEFAULT_PICKAXE_ACTIONS.contains(ability)) return true;
        if (ItemAbilities.DEFAULT_SWORD_ACTIONS.contains(ability)) return true;
        if (s.isAxeActive() && ItemAbilities.DEFAULT_AXE_ACTIONS.contains(ability)) return true;
        if (s.isShovelActive() && ItemAbilities.DEFAULT_SHOVEL_ACTIONS.contains(ability)) return true;
        if (s.isHoeActive() && ItemAbilities.DEFAULT_HOE_ACTIONS.contains(ability)) return true;
        if (s.isShearsActive() && ItemAbilities.DEFAULT_SHEARS_ACTIONS.contains(ability)) return true;
        return false;
    }

    // ------------------------------------------------------------------
    // 右键交互：潜行右键 AE 无线访问点直接绑定；工具模式优先全能工具交互，未命中则释放日蚀斩
    // ------------------------------------------------------------------

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        ItemStack held = context.getItemInHand();
        Settings s = readSettings(held);
        CreationSettings creationSettings = s.isToolMode() ? null : readCreationSettings(held);
        boolean allowAeBind = s.isToolMode()
                || creationSettings.activeAuthority() == CreationAuthority.DESTRUCTION
                || (creationSettings.activeAuthority() == CreationAuthority.SPACE
                        && readSpaceSettings(held).selectedSnapshotId().isEmpty())
                || creationSettings.activeAuthority() == CreationAuthority.LIFE
                || creationSettings.activeAuthority() == CreationAuthority.CREATION;
        if (allowAeBind && player != null && player.isShiftKeyDown()
                && Ae2Compat.tryBindWirelessAccessPoint(context.getLevel(), context.getClickedPos(), held)) {
            if (!context.getLevel().isClientSide()) {
                GlobalPos linked = getAeLinkPos(held);
                if (linked != null) {
                    player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.ae_bound",
                                    linked.dimension().location().getPath(),
                                    linked.pos().getX(), linked.pos().getY(), linked.pos().getZ())
                                    .withStyle(ChatFormatting.GOLD),
                            true);
                }
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
        }

        if (!s.isToolMode()) {
            return handleCreationUseOn(context, held);
        }
        // 工具模式下无论自动连接开关如何，Shift+右键均支持对指向方块手动建立无频道远程连接；
        // 若指向非 AE 方块且开启全能工具（如潜行右键草方块压土径），优先放行全能工具交互
        if (player != null && player.isShiftKeyDown()) {
            if (!Ae2Compat.isPotentialAeBlock(context.getLevel(), context.getClickedPos()) && s.activeOmniCount() > 0) {
                InteractionResult omni = tryOmniUseOn(context, s, true);
                if (omni.consumesAction()) return omni;
            }
            if (player instanceof ServerPlayer sp) {
                handleManualAeConnect(sp, held, sp.serverLevel(), context.getClickedPos(), context.getClickedFace());
            }
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
        }
        if (s.activeOmniCount() > 0) {
            InteractionResult omni = tryOmniUseOn(context, s, false);
            if (omni.consumesAction()) return omni;
        }
        return InteractionResult.PASS;
    }

    private static InteractionResult tryOmniUseOn(UseOnContext context, Settings s, boolean sneaking) {
        if (s.isShearsActive()) {
            InteractionResult shears = Items.SHEARS.useOn(context);
            if (shears.consumesAction()) return shears;
        }
        if (s.isAxeActive()) {
            InteractionResult axe = Items.NETHERITE_AXE.useOn(context);
            if (axe.consumesAction()) return axe;
        }
        if (sneaking) {
            if (s.isShovelActive()) {
                InteractionResult shovel = Items.NETHERITE_SHOVEL.useOn(context);
                if (shovel.consumesAction()) return shovel;
            }
            if (s.isHoeActive()) {
                InteractionResult hoe = Items.NETHERITE_HOE.useOn(context);
                if (hoe.consumesAction()) return hoe;
            }
        } else {
            if (s.isHoeActive()) {
                InteractionResult hoe = Items.NETHERITE_HOE.useOn(context);
                if (hoe.consumesAction()) return hoe;
            }
            if (s.isShovelActive()) {
                InteractionResult shovel = Items.NETHERITE_SHOVEL.useOn(context);
                if (shovel.consumesAction()) return shovel;
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        Settings s = readSettings(stack);
        if (!s.isToolMode()) {
            return handleCreationInteractEntity(stack, player, target);
        }
        if (s.isShearsActive()) {
            InteractionResult res = Items.SHEARS.interactLivingEntity(stack, player, target, hand);
            if (res.consumesAction()) return res;
        }
        return castEclipseSlash(player, stack);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Settings s = readSettings(stack);
        if (!s.isToolMode()) {
            return new InteractionResultHolder<>(handleCreationUseAir(stack, player, hand), stack);
        }
        return new InteractionResultHolder<>(castEclipseSlash(player, stack), stack);
    }

    // ------------------------------------------------------------------
    // 创世模式交互实现：生命权能（召唤生物）、魔法权能（药水效果）、创造权能（召唤结构）
    // ------------------------------------------------------------------

    private static InteractionResult handleCreationUseOn(UseOnContext context, ItemStack stack) {
        Player player = context.getPlayer();
        if (player == null || player.isSpectator()) return InteractionResult.PASS;
        CreationSettings cs = readCreationSettings(stack);
        switch (cs.activeAuthority()) {
            case LIFE -> {
                if (player instanceof ServerPlayer sp) {
                    summonSelectedEntity(sp, sp.serverLevel(), context.getClickedPos(), context.getClickedFace(), cs);
                }
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            case MAGIC -> {
                if (cs.magicSubMode() == MagicSubMode.ENCHANT) {
                    if (!context.getLevel().isClientSide()) {
                        player.displayClientMessage(
                                Component.translatable("message.ae2_lunyi.scepter.magic_enchant_air_tip")
                                        .withStyle(ChatFormatting.GOLD),
                                true);
                    }
                    return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
                }
                if (player.isShiftKeyDown()) {
                    if (player instanceof ServerPlayer sp) {
                        applySelectedEffect(sp, sp, cs);
                    }
                    return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
                }
                if (!context.getLevel().isClientSide()) {
                    player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.magic_usage").withStyle(ChatFormatting.GOLD),
                            true);
                }
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            case CREATION -> {
                // Right click and the execution key both use the displayed projection's request ID.
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            case DESTRUCTION -> {
                if (player.isShiftKeyDown()) {
                    if (player instanceof ServerPlayer sp) {
                        tryBindDestructionContainer(sp, sp.serverLevel(), context.getClickedPos(), context.getClickedFace(), stack);
                    }
                    return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
                }
                if (player instanceof ServerPlayer sp) {
                    setDestructionPoint(sp, stack, context.getClickedPos(), true);
                }
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            case TIME -> {
                if (player.isShiftKeyDown()) {
                    if (player instanceof ServerPlayer sp) {
                        TimeAuthorityManager.accelerateBlock(sp, sp.serverLevel(), context.getClickedPos(), readTimeSettings(stack));
                    }
                    return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
                }
                if (player instanceof ServerPlayer sp) {
                    setTimePoint(sp, stack, context.getClickedPos(), true);
                }
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            case SPACE -> {
                if (player.isShiftKeyDown()) {
                    if (player instanceof ServerPlayer sp) {
                        SpacePocketStorage.releaseSelected(sp, stack, context.getClickedPos(), context.getClickedFace());
                    }
                    return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
                }
                if (player instanceof ServerPlayer sp) {
                    setSpacePoint(sp, stack, context.getClickedPos(), true);
                }
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
            default -> {
                notifyAuthorityWip(player, cs.activeAuthority());
                return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
            }
        }
    }

    private static InteractionResult handleCreationUseAir(ItemStack stack, Player player, InteractionHand hand) {
        if (player.isSpectator()) return InteractionResult.PASS;
        CreationSettings cs = readCreationSettings(stack);
        if (cs.activeAuthority() == CreationAuthority.MAGIC) {
            if (cs.magicSubMode() == MagicSubMode.ENCHANT) {
                if (player instanceof ServerPlayer sp) {
                    enchantOffhandItem(sp, hand, cs);
                }
                return InteractionResult.sidedSuccess(player.level().isClientSide());
            }
            if (player.isShiftKeyDown()) {
                if (player instanceof ServerPlayer sp) {
                    applySelectedEffect(sp, sp, cs);
                }
                return InteractionResult.sidedSuccess(player.level().isClientSide());
            }
        }
        if (!player.level().isClientSide()) {
            if (!cs.activeAuthority().implemented) {
                notifyAuthorityWip(player, cs.activeAuthority());
            } else if (cs.activeAuthority() == CreationAuthority.MAGIC) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.magic_usage").withStyle(ChatFormatting.GOLD),
                        true);
            } else if (cs.activeAuthority() == CreationAuthority.DESTRUCTION) {
                if (!player.isShiftKeyDown() && player instanceof ServerPlayer sp) {
                    var eye = sp.getEyePosition();
                    var end = eye.add(sp.getLookAngle().scale(512.0D));
                    var hit = sp.serverLevel().clip(new net.minecraft.world.level.ClipContext(
                            eye, end,
                            net.minecraft.world.level.ClipContext.Block.OUTLINE,
                            net.minecraft.world.level.ClipContext.Fluid.NONE,
                            sp));
                    if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                        setDestructionPoint(sp, stack, hit.getBlockPos(), true);
                        return InteractionResult.sidedSuccess(false);
                    }
                }
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.destr_usage").withStyle(ChatFormatting.GOLD),
                        true);
            } else if (cs.activeAuthority() == CreationAuthority.TIME) {
                if (player instanceof ServerPlayer sp) {
                    if (player.isShiftKeyDown()) {
                        TimeAuthorityManager.accelerateSky(sp, sp.serverLevel(), readTimeSettings(stack));
                    } else {
                        player.displayClientMessage(
                                Component.translatable("message.ae2_lunyi.scepter.time_usage").withStyle(ChatFormatting.AQUA),
                                true);
                    }
                }
            } else if (cs.activeAuthority() == CreationAuthority.SPACE) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.space_usage").withStyle(ChatFormatting.LIGHT_PURPLE),
                        true);
            }
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide());
    }

    private static InteractionResult handleCreationInteractEntity(ItemStack stack, Player player, LivingEntity target) {
        if (player.isSpectator()) return InteractionResult.PASS;
        CreationSettings cs = readCreationSettings(stack);
        if (cs.activeAuthority() == CreationAuthority.LIFE && player.isShiftKeyDown()) {
            if (target instanceof Player || !target.getType().canSummon()) {
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer sp) {
                ResourceLocation typeKey = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
                if (typeKey != null) {
                    String nbt = SummonEntry.captureEntityNbt(target);
                    SummonEntry captured = new SummonEntry(typeKey.toString(), nbt);
                    List<SummonEntry> updated = new ArrayList<>(cs.summonEntries());
                    updated.removeIf(e -> e.uniqueKey().equals(captured.uniqueKey()));
                    if (updated.size() >= MAX_MULTI_SELECT) {
                        updated.remove(0);
                    }
                    updated.add(captured);
                    writeCreationSettings(stack, cs.withSummonEntries(updated));
                    sp.inventoryMenu.broadcastChanges();
                    sp.serverLevel().playSound(null, sp.blockPosition(),
                            SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.8F, 1.4F);
                    sp.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.life_captured_nbt",
                                    target.getDisplayName()).withStyle(ChatFormatting.GOLD),
                            true);
                }
            }
            return InteractionResult.sidedSuccess(player.level().isClientSide());
        }
        if (cs.activeAuthority() == CreationAuthority.MAGIC && cs.magicSubMode() == MagicSubMode.POTION) {
            if (player instanceof ServerPlayer sp) {
                applySelectedEffect(sp, player.isShiftKeyDown() ? sp : target, cs);
            }
            return InteractionResult.sidedSuccess(player.level().isClientSide());
        }
        if (cs.activeAuthority() == CreationAuthority.TIME && player.isShiftKeyDown()) {
            if (player instanceof ServerPlayer sp) {
                TimeAuthorityManager.accelerateEntity(sp, sp.serverLevel(), target, readTimeSettings(stack));
            }
            return InteractionResult.sidedSuccess(player.level().isClientSide());
        }
        return InteractionResult.PASS;
    }

    private static void notifyAuthorityWip(Player player, CreationAuthority auth) {
        if (player != null && !player.level().isClientSide()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.auth_wip",
                            Component.translatable(auth.translationKey).withStyle(ChatFormatting.GOLD))
                            .withStyle(ChatFormatting.YELLOW),
                    true);
        }
    }

    /** 生命权能：在右键方块表面召唤所有已选生物（支持自定义/预设 NBT，多只时自动微幅散开避免重叠卡死）。 */
    public static boolean summonSelectedEntity(ServerPlayer player, ServerLevel level,
                                               BlockPos clickedPos, Direction face, CreationSettings cs) {
        List<SummonEntry> targets = cs.summonEntries();
        if (targets.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.life_not_selected").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        BlockPos spawnPos = level.getBlockState(clickedPos).getCollisionShape(level, clickedPos).isEmpty()
                ? clickedPos
                : clickedPos.relative(face);
        float yRot = (player.getYRot() + 180.0F) % 360.0F;
        int spawnedCount = 0;
        Component lastDesc = null;
        String invalidNbtEntity = null;

        int totalPlanned = 0;
        for (SummonEntry entry : targets) {
            totalPlanned = Math.min(MAX_TOTAL_SUMMON_PER_CAST, totalPlanned + entry.count());
        }
        int spawnIdx = 0;
        for (SummonEntry entry : targets) {
            if (spawnedCount >= MAX_TOTAL_SUMMON_PER_CAST) break;
            ResourceLocation id = ResourceLocation.tryParse(entry.entityId());
            var optType = (id != null) ? BuiltInRegistries.ENTITY_TYPE.getOptional(id) : java.util.Optional.<EntityType<?>>empty();
            if (optType.isEmpty()) continue;
            EntityType<?> type = optType.get();
            if (type == EntityType.PLAYER || !type.canSummon()) continue;

            CompoundTag customTag = null;
            if (entry.hasNbt()) {
                customTag = SummonEntry.parseNbtOrNull(entry.nbtSnbt());
                if (customTag == null) {
                    invalidNbtEntity = entry.entityId();
                    continue;
                }
            }

            int copies = entry.count();
            for (int c = 0; c < copies && spawnedCount < MAX_TOTAL_SUMMON_PER_CAST; c++) {
                double offsetX = 0.0D;
                double offsetZ = 0.0D;
                if (totalPlanned > 1) {
                    // 黄金角费马螺旋排布：无论 2 只还是上百只都能平滑均匀散开，避免重叠卡死
                    double angle = spawnIdx * 2.399963229728653D;
                    double spread = totalPlanned <= 8
                            ? Math.min(1.6D, 0.45D + 0.12D * totalPlanned)
                            : Math.min(4.8D, 0.42D * Math.sqrt(spawnIdx + 1));
                    offsetX = Math.cos(angle) * spread;
                    offsetZ = Math.sin(angle) * spread;
                }
                spawnIdx++;
                double x = spawnPos.getX() + 0.5D + offsetX;
                double y = spawnPos.getY();
                double z = spawnPos.getZ() + 0.5D + offsetZ;

                Entity entity = createConfiguredSummonEntity(level, type, id, spawnPos, x, y, z, yRot, customTag);
                if (entity == null) break;

                level.addFreshEntityWithPassengers(entity);
                spawnedCount++;
                lastDesc = entity.getDisplayName();
            }
        }

        if (spawnedCount == 0) {
            if (invalidNbtEntity != null) {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_invalid_nbt", invalidNbtEntity)
                                .withStyle(ChatFormatting.RED),
                        true);
            } else {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.life_invalid", String.join(", ", cs.summonEntities()))
                                .withStyle(ChatFormatting.RED),
                        true);
            }
            return false;
        }

        level.playSound(null, spawnPos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.25F);
        level.sendParticles(ParticleTypes.END_ROD,
                spawnPos.getX() + 0.5D, spawnPos.getY() + 0.8D, spawnPos.getZ() + 0.5D,
                20, 0.45D, 0.5D, 0.45D, 0.04D);
        if (spawnedCount == 1 && lastDesc != null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.life_summoned", lastDesc)
                            .withStyle(ChatFormatting.GOLD),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.life_summoned_multi", spawnedCount)
                            .withStyle(ChatFormatting.GOLD),
                    true);
        }
        return true;
    }

    @Nullable
    public static Entity createConfiguredSummonEntity(ServerLevel level, EntityType<?> type, ResourceLocation typeId,
                                                      BlockPos spawnPos, double x, double y, double z, float yRot,
                                                      @Nullable CompoundTag customTag) {
        CompoundTag sanitized = (customTag != null && !customTag.isEmpty())
                ? SummonEntry.sanitizeEntityNbt(customTag)
                : null;
        if (sanitized != null && sanitized.contains("Passengers", Tag.TAG_LIST)) {
            CompoundTag loadTag = sanitized.copy();
            loadTag.putString("id", typeId.toString());
            Entity loaded = EntityType.loadEntityRecursive(loadTag, level, e -> {
                e.moveTo(x, y, z, yRot, 0.0F);
                e.setUUID(UUID.randomUUID());
                return e;
            });
            if (loaded instanceof Mob mob) {
                mob.yHeadRot = mob.getYRot();
                mob.yBodyRot = mob.getYRot();
            }
            return loaded;
        }

        Entity entity = type.create(level);
        if (entity == null) return null;
        entity.moveTo(x, y, z, yRot, 0.0F);
        if (entity instanceof Mob mob) {
            mob.yHeadRot = mob.getYRot();
            mob.yBodyRot = mob.getYRot();
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(spawnPos), MobSpawnType.SPAWN_EGG, null);
        }
        if (sanitized != null && !sanitized.isEmpty()) {
            CompoundTag merged = entity.saveWithoutId(new CompoundTag());
            merged.merge(sanitized);
            entity.load(merged);
            entity.moveTo(x, y, z, yRot, 0.0F);
            entity.setUUID(UUID.randomUUID());
            if (entity instanceof Mob mob) {
                mob.yHeadRot = mob.getYRot();
                mob.yBodyRot = mob.getYRot();
            }
            if (entity instanceof LivingEntity living && !sanitized.contains("Health")) {
                float maxHealth = living.getMaxHealth();
                if (maxHealth > 0.0F && living.getHealth() != maxHealth) {
                    living.setHealth(maxHealth);
                }
            }
        }
        return entity;
    }

    /** 魔法权能：对自己（Shift+右键）或目标生物（右键生物）一次性施加全部已选药水效果（每项各自等级与时长）。 */
    public static boolean applySelectedEffect(ServerPlayer caster, LivingEntity target, CreationSettings cs) {
        List<EffectEntry> list = cs.effects();
        if (list.isEmpty()) {
            caster.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_not_selected").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        int applied = 0;
        Component lastEffectName = null;
        int lastLevel = 1;
        for (EffectEntry entry : list) {
            ResourceLocation id = ResourceLocation.tryParse(entry.effectId());
            var optHolder = (id != null)
                    ? BuiltInRegistries.MOB_EFFECT.getHolder(id)
                    : java.util.Optional.<Holder.Reference<MobEffect>>empty();
            if (optHolder.isEmpty()) continue;
            Holder<MobEffect> effectHolder = optHolder.get();
            int amplifier = clampLevel(entry.level()) - 1;
            int durationTicks = entry.durationSeconds() < 0
                    ? MobEffectInstance.INFINITE_DURATION
                    : entry.durationSeconds() * 20;
            MobEffectInstance instance = new MobEffectInstance(effectHolder, durationTicks, amplifier, false, true, true);
            target.addEffect(instance, caster);
            applied++;
            lastEffectName = effectHolder.value().getDisplayName();
            lastLevel = entry.level();
        }

        if (applied == 0) {
            caster.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_invalid", list.get(0).effectId())
                            .withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        ServerLevel level = caster.serverLevel();
        level.playSound(null, target.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.85F, 1.35F);
        level.sendParticles(ParticleTypes.ENCHANT,
                target.getX(), target.getY() + target.getBbHeight() * 0.6D, target.getZ(),
                24, 0.45D, 0.5D, 0.45D, 0.08D);
        if (applied == 1 && lastEffectName != null) {
            caster.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_applied",
                            target.getDisplayName(), lastEffectName, lastLevel)
                            .withStyle(ChatFormatting.GOLD),
                    true);
        } else {
            caster.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_applied_multi",
                            target.getDisplayName(), applied)
                            .withStyle(ChatFormatting.GOLD),
                    true);
        }
        return true;
    }

    /**
     * 魔法权能（附魔模式）：对着空气右键，零经验消耗、无任何物品/冲突/最高等级限制，为副手（或另一只手）的物品附加全部已选附魔。
     */
    public static boolean enchantOffhandItem(ServerPlayer player, InteractionHand scepterHand, CreationSettings cs) {
        List<EnchantEntry> list = cs.enchantments();
        if (list.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_enchant_not_selected")
                            .withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        InteractionHand targetHand = (scepterHand == InteractionHand.MAIN_HAND)
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        ItemStack target = player.getItemInHand(targetHand);
        if (target.isEmpty()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_enchant_no_offhand")
                            .withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        ServerLevel level = player.serverLevel();
        var registry = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var componentType = target.is(Items.ENCHANTED_BOOK)
                ? DataComponents.STORED_ENCHANTMENTS
                : DataComponents.ENCHANTMENTS;
        ItemEnchantments existing = target.getOrDefault(componentType, ItemEnchantments.EMPTY);
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(existing);

        int applied = 0;
        Component lastName = null;
        int lastLevel = 1;
        for (EnchantEntry entry : list) {
            ResourceLocation id = ResourceLocation.tryParse(entry.enchantId());
            if (id == null) continue;
            var holderOpt = registry.getHolder(ResourceKey.create(Registries.ENCHANTMENT, id));
            if (holderOpt.isEmpty()) continue;
            Holder<Enchantment> holder = holderOpt.get();
            int lvl = clampLevel(entry.level());
            mutable.set(holder, lvl);
            applied++;
            lastName = holder.value().description();
            lastLevel = lvl;
        }

        if (applied == 0) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_enchant_invalid", list.get(0).enchantId())
                            .withStyle(ChatFormatting.RED),
                    true);
            return false;
        }

        target.set(componentType, mutable.toImmutable());
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, player.blockPosition(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.95F, 1.35F);
        level.sendParticles(ParticleTypes.ENCHANT,
                player.getX(), player.getY() + 1.2D, player.getZ(),
                28, 0.55D, 0.5D, 0.55D, 0.1D);

        if (applied == 1 && lastName != null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_enchant_applied",
                            target.getHoverName(), lastName, lastLevel).withStyle(ChatFormatting.GOLD),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.magic_enchant_applied_multi",
                            target.getHoverName(), applied).withStyle(ChatFormatting.GOLD),
                    true);
        }
        return true;
    }

    @Nullable
    public static Structure findStructure(ServerLevel level, String structureId) {
        ResourceLocation id = ResourceLocation.tryParse(structureId);
        if (id == null || excludedStructure(id)) return null;
        return level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id);
    }

    public static net.minecraft.util.RandomSource structurePlacementRandom(long seed, ChunkPos origin, ChunkPos chunk) {
        return net.minecraft.util.RandomSource.create(seed ^ origin.toLong()
                ^ net.minecraft.util.Mth.getSeed(chunk.x, 0, chunk.z));
    }

    public static StructureStart generateStructureStart(ServerLevel level, Structure structure, ChunkPos chunk) {
        if (structure instanceof com.dianzhong.lunyi.world.PrismImpactStructure impactStructure) {
            return impactStructure.createSummonStart(level, chunk);
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        return structure.generate(
                level.registryAccess(), generator, generator.getBiomeSource(),
                level.getChunkSource().randomState(), level.getStructureManager(), level.getSeed(),
                chunk, 0, level, biome -> true);
    }

    // ------------------------------------------------------------------
    // 破坏权能：选点、Alt+滚轮沿朝向微调、Shift+右键绑定容器、执行功能按键入口
    // ------------------------------------------------------------------

    /** 判断指定方块是否可作为破坏权能的回传容器（支持任意模组 IItemHandler 或原版 Container）。 */
    public static boolean isBindableContainer(ServerLevel level, BlockPos pos, @Nullable Direction face) {
        if (level.getCapability(Capabilities.ItemHandler.BLOCK, pos, face) != null) return true;
        if (face != null && level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null) != null) return true;
        for (Direction dir : Direction.values()) {
            if (level.getCapability(Capabilities.ItemHandler.BLOCK, pos, dir) != null) return true;
        }
        return level.getBlockEntity(pos) instanceof Container;
    }

    /** 破坏权能 · 潜行右键绑定掉落物回传容器。 */
    public static boolean tryBindDestructionContainer(ServerPlayer player, ServerLevel level,
                                                      BlockPos pos, Direction face, ItemStack scepter) {
        if (!isBindableContainer(level, pos, face)) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_not_container").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        GlobalPos target = GlobalPos.of(level.dimension(), pos.immutable());
        DestructionSettings next = readDestructionSettings(scepter).withBoundContainer(target);
        writeDestructionSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85F, 1.35F);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.destr_container_bound",
                        target.dimension().location().getPath(),
                        pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GOLD),
                true);
        return true;
    }

    /** 破坏权能 · 设置选区第一点（左键）或第二点（右键），自动校验长宽不超过 1024。 */
    public static boolean setDestructionPoint(ServerPlayer player, ItemStack scepter, BlockPos pos, boolean isPos2) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        ServerLevel level = player.serverLevel();
        GlobalPos clicked = GlobalPos.of(level.dimension(), pos.immutable());
        DestructionSettings cur = readDestructionSettings(scepter);

        GlobalPos p1 = cur.pos1();
        GlobalPos p2 = cur.pos2();
        if (isPos2) {
            if (p1 != null && !p1.dimension().equals(clicked.dimension())) {
                p1 = null;
            }
            if (p1 != null && !DestructionSettings.isSpanWithinLimit(p1.pos(), clicked.pos())) {
                int sx = Math.abs(p1.pos().getX() - clicked.pos().getX()) + 1;
                int sz = Math.abs(p1.pos().getZ() - clicked.pos().getZ()) + 1;
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.destr_too_large",
                                sx, sz, MAX_DESTRUCTION_SPAN_XZ).withStyle(ChatFormatting.RED),
                        true);
                return false;
            }
            p2 = clicked;
        } else {
            // 左键点 1 若与旧点 2 跨维度或超出上限，自动清空旧点 2 开启全新选区，避免被旧选区锁死
            if (p2 != null && (!p2.dimension().equals(clicked.dimension())
                    || !DestructionSettings.isSpanWithinLimit(clicked.pos(), p2.pos()))) {
                p2 = null;
            }
            p1 = clicked;
        }

        DestructionSettings next = cur.withSelection(p1, p2);
        writeDestructionSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS,
                0.55F, isPos2 ? 1.45F : 1.15F);

        if (next.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.destr_pos2_box" : "message.ae2_lunyi.scepter.destr_pos1_box",
                            pos.getX(), pos.getY(), pos.getZ(),
                            next.selectionSpanX(), next.selectionSpanY(), next.selectionSpanZ(),
                            next.selectionVolume()).withStyle(ChatFormatting.GOLD),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.destr_pos2" : "message.ae2_lunyi.scepter.destr_pos1",
                            pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.GOLD),
                    true);
        }
        return true;
    }

    /** 破坏权能 · Alt+滚轮（±1）或 Shift+Alt+滚轮（±50）沿玩家面向方向调整选区距离。 */
    public static boolean adjustDestructionSelection(ServerPlayer player, InteractionHand hand,
                                                     Direction facing, int delta) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || delta == 0 || facing == null) return false;
        ItemStack scepter = player.getItemInHand(hand);
        if (!scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        Settings s = readSettings(scepter);
        CreationSettings cs = readCreationSettings(scepter);
        if (s.isToolMode() || cs.activeAuthority() != CreationAuthority.DESTRUCTION) return false;

        DestructionSettings cur = readDestructionSettings(scepter);
        GlobalPos anchor = cur.pos1() != null ? cur.pos1() : cur.pos2();
        if (anchor == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_no_pos_scroll").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (!anchor.dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }

        int clampedDelta = Math.max(-MAX_DESTRUCTION_SPAN_XZ, Math.min(MAX_DESTRUCTION_SPAN_XZ, delta));
        DestructionSettings next = cur.expandSelection(facing, clampedDelta,
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        if (next == null) return false;

        writeDestructionSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(),
                SoundSource.PLAYERS, 0.35F, clampedDelta > 0 ? 1.35F : 0.95F);

        String signStr = clampedDelta > 0 ? ("+" + clampedDelta) : Integer.toString(clampedDelta);
        player.displayClientMessage(
                Component.translatable("message.ae2_lunyi.scepter.destr_expanded",
                        Component.translatable("gui.ae2_lunyi.dir." + facing.getName()),
                        signStr,
                        next.selectionSpanX(), next.selectionSpanY(), next.selectionSpanZ(),
                        next.selectionVolume()).withStyle(ChatFormatting.GOLD),
                true);
        return true;
    }

    /**
     * 响应配置界面中的「执行功能」按键：触发当前创世模式激活权能（破坏 / 创造 / 时间 / 空间）。
     */
    public static boolean executeCreationAuthority(ServerPlayer player, InteractionHand hand,
                                                   @Nullable BlockPos targetPos, boolean sneaking) {
        if (player.isSpectator() || !ModItems.GOLDEN_SCEPTER.isBound()) return false;
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        Settings s = readSettings(stack);
        if (s.isToolMode()) return false;

        CreationSettings cs = readCreationSettings(stack);
        return switch (cs.activeAuthority()) {
            case DESTRUCTION -> DestructionExcavator.handleExecuteKey(player, hand, stack, sneaking);
            case CREATION -> false; // PlaceProjectionPayload uses the same anchor and rotation as the preview.
            case TIME -> TimeAuthorityManager.handleExecuteKey(player, stack, sneaking);
            case SPACE -> false; // 收纳由命名弹窗确认后单独提交。
            case LIFE, MAGIC -> {
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.execute_right_click_only",
                                Component.translatable(cs.activeAuthority().translationKey)).withStyle(ChatFormatting.YELLOW),
                        true);
                yield false;
            }
        };
    }

    // ------------------------------------------------------------------
    // 时间权能选点（最大 16×5×16）与空间权能选点（最大 64×256×64）
    // ------------------------------------------------------------------

    public static boolean setTimePoint(ServerPlayer player, ItemStack scepter, BlockPos pos, boolean isPos2) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        ServerLevel level = player.serverLevel();
        GlobalPos clicked = GlobalPos.of(level.dimension(), pos.immutable());
        TimeSettings cur = readTimeSettings(scepter);

        GlobalPos p1 = cur.pos1();
        GlobalPos p2 = cur.pos2();
        boolean clamped = false;
        if (isPos2) {
            if (p1 != null && !p1.dimension().equals(clicked.dimension())) p1 = null;
            if (p1 != null && !TimeSettings.isSpanWithinLimit(p1.pos(), clicked.pos())) {
                // 超出 16×5×16 上限时自动沿指向方向夹紧至最大合法选区，方便直接框满最大范围
                BlockPos clampedPos = clampTargetWithinSpan(p1.pos(), clicked.pos(),
                        MAX_TIME_SPAN_X, MAX_TIME_SPAN_Y, MAX_TIME_SPAN_Z);
                p2 = GlobalPos.of(level.dimension(), clampedPos);
                clamped = true;
            } else {
                p2 = clicked;
            }
        } else {
            // 左键重选点 1：若旧点 2 超出 16×5×16 或在不同维度，自动清空旧点 2 开启新选区
            if (p2 != null && (!p2.dimension().equals(clicked.dimension())
                    || !TimeSettings.isSpanWithinLimit(clicked.pos(), p2.pos()))) {
                p2 = null;
            }
            p1 = clicked;
        }

        TimeSettings next = cur.withSelection(p1, p2);
        (isPos2 ? SelectionTarget.SECOND : SelectionTarget.FIRST).save(scepter, CreationAuthority.TIME);
        writeTimeSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.55F, isPos2 ? 1.55F : 1.2F);
        if (clamped && next.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.time_clamped_box",
                            next.selectionSpanX(), next.selectionSpanY(), next.selectionSpanZ(),
                            MAX_TIME_SPAN_X, MAX_TIME_SPAN_Y, MAX_TIME_SPAN_Z).withStyle(ChatFormatting.GOLD),
                    true);
        } else if (next.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.time_pos2_box" : "message.ae2_lunyi.scepter.time_pos1_box",
                            pos.getX(), pos.getY(), pos.getZ(),
                            next.selectionSpanX(), next.selectionSpanY(), next.selectionSpanZ()).withStyle(ChatFormatting.AQUA),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.time_pos2" : "message.ae2_lunyi.scepter.time_pos1",
                            pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.AQUA),
                    true);
        }
        return true;
    }

    public static BlockPos clampTargetWithinSpan(BlockPos anchor, BlockPos target,
                                                 int maxSpanX, int maxSpanY, int maxSpanZ) {
        int dx = target.getX() - anchor.getX();
        int dy = target.getY() - anchor.getY();
        int dz = target.getZ() - anchor.getZ();
        int cx = Math.max(-(maxSpanX - 1), Math.min(maxSpanX - 1, dx));
        int cy = Math.max(-(maxSpanY - 1), Math.min(maxSpanY - 1, dy));
        int cz = Math.max(-(maxSpanZ - 1), Math.min(maxSpanZ - 1, dz));
        return new BlockPos(anchor.getX() + cx, anchor.getY() + cy, anchor.getZ() + cz);
    }

    public static boolean adjustTimeSelection(ServerPlayer player, InteractionHand hand, Direction facing, int delta) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || delta == 0 || facing == null) return false;
        ItemStack scepter = player.getItemInHand(hand);
        if (!scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        if (readSettings(scepter).isToolMode() || readCreationSettings(scepter).activeAuthority() != CreationAuthority.TIME) {
            return false;
        }
        TimeSettings cur = readTimeSettings(scepter);
        GlobalPos anchor = cur.pos1() != null ? cur.pos1() : cur.pos2();
        if (anchor == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.selection_missing").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (!anchor.dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        var target = SelectionTarget.read(scepter, CreationAuthority.TIME, cur.pos1() != null, cur.pos2() != null);
        var moved = target.move(cur.pos1(), cur.pos2(), facing, delta,
                MAX_TIME_SPAN_X, MAX_TIME_SPAN_Y, MAX_TIME_SPAN_Z,
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        TimeSettings next = cur.withSelection(moved.first(), moved.second());
        if (next.equals(cur)) return false;
        var before = target == SelectionTarget.SECOND ? cur.pos2() : cur.pos1();
        var after = target == SelectionTarget.SECOND ? next.pos2() : next.pos1();
        int clampedDelta = (after.pos().get(facing.getAxis()) - before.pos().get(facing.getAxis()))
                * facing.getAxisDirection().getStep();
        writeTimeSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(),
                SoundSource.PLAYERS, 0.35F, clampedDelta > 0 ? 1.4F : 0.95F);
        var active = Component.translatable("message.ae2_lunyi.scepter.focus_" + target.name().toLowerCase(java.util.Locale.ROOT));
        player.displayClientMessage(Component.translatable("message.ae2_lunyi.scepter.selection_moved", active,
                Component.translatable("gui.ae2_lunyi.dir." + facing.getName()),
                clampedDelta > 0 ? "+" + clampedDelta : Integer.toString(clampedDelta),
                after.pos().getX(), after.pos().getY(), after.pos().getZ())
                .withStyle(ChatFormatting.AQUA), true);
        return true;
    }

    public static boolean setSpacePoint(ServerPlayer player, ItemStack scepter, BlockPos pos, boolean isPos2) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        ServerLevel level = player.serverLevel();
        GlobalPos clicked = GlobalPos.of(level.dimension(), pos.immutable());
        SpaceSettings cur = readSpaceSettings(scepter);

        GlobalPos p1 = cur.pos1();
        GlobalPos p2 = cur.pos2();
        if (isPos2) {
            if (p1 != null && !p1.dimension().equals(clicked.dimension())) p1 = null;
            if (p1 != null && !SpaceSettings.isSpanWithinLimit(p1.pos(), clicked.pos())) {
                int sx = Math.abs(p1.pos().getX() - clicked.pos().getX()) + 1;
                int sy = Math.abs(p1.pos().getY() - clicked.pos().getY()) + 1;
                int sz = Math.abs(p1.pos().getZ() - clicked.pos().getZ()) + 1;
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.space_too_large",
                                sx, sy, sz, MAX_SPACE_SPAN_XZ, MAX_SPACE_SPAN_Y, MAX_SPACE_SPAN_XZ)
                                .withStyle(ChatFormatting.RED),
                        true);
                return false;
            }
            p2 = clicked;
        } else {
            // 左键重选点 1：若旧点 2 超出 64×256×64 或在不同维度，自动清空旧点 2 开启新选区
            if (p2 != null && (!p2.dimension().equals(clicked.dimension())
                    || !SpaceSettings.isSpanWithinLimit(clicked.pos(), p2.pos()))) {
                p2 = null;
            }
            p1 = clicked;
        }

        SpaceSettings next = cur.withSelection(p1, p2);
        (isPos2 ? SelectionTarget.SECOND : SelectionTarget.FIRST).save(scepter, CreationAuthority.SPACE);
        writeSpaceSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, pos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.4F, isPos2 ? 1.55F : 1.25F);
        if (next.hasFullSelection()) {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.space_pos2_box" : "message.ae2_lunyi.scepter.space_pos1_box",
                            pos.getX(), pos.getY(), pos.getZ(),
                            next.selectionSpanX(), next.selectionSpanY(), next.selectionSpanZ(),
                            next.selectionVolume()).withStyle(ChatFormatting.LIGHT_PURPLE),
                    true);
        } else {
            player.displayClientMessage(
                    Component.translatable(isPos2 ? "message.ae2_lunyi.scepter.space_pos2" : "message.ae2_lunyi.scepter.space_pos1",
                            pos.getX(), pos.getY(), pos.getZ()).withStyle(ChatFormatting.LIGHT_PURPLE),
                    true);
        }
        return true;
    }

    public static boolean adjustSpaceSelection(ServerPlayer player, InteractionHand hand, Direction facing, int delta) {
        if (!ModItems.GOLDEN_SCEPTER.isBound() || delta == 0 || facing == null) return false;
        ItemStack scepter = player.getItemInHand(hand);
        if (!scepter.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        if (readSettings(scepter).isToolMode() || readCreationSettings(scepter).activeAuthority() != CreationAuthority.SPACE) {
            return false;
        }
        SpaceSettings cur = readSpaceSettings(scepter);
        GlobalPos anchor = cur.pos1() != null ? cur.pos1() : cur.pos2();
        if (anchor == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.selection_missing").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (!anchor.dimension().equals(level.dimension())) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.destr_wrong_dim").withStyle(ChatFormatting.YELLOW),
                    true);
            return false;
        }
        var target = SelectionTarget.read(scepter, CreationAuthority.SPACE, cur.pos1() != null, cur.pos2() != null);
        var moved = target.move(cur.pos1(), cur.pos2(), facing, delta,
                MAX_SPACE_SPAN_XZ, MAX_SPACE_SPAN_Y, MAX_SPACE_SPAN_XZ,
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        SpaceSettings next = cur.withSelection(moved.first(), moved.second());
        if (next.equals(cur)) return false;
        var before = target == SelectionTarget.SECOND ? cur.pos2() : cur.pos1();
        var after = target == SelectionTarget.SECOND ? next.pos2() : next.pos1();
        int clampedDelta = (after.pos().get(facing.getAxis()) - before.pos().get(facing.getAxis()))
                * facing.getAxisDirection().getStep();
        writeSpaceSettings(scepter, next);
        player.inventoryMenu.broadcastChanges();
        level.playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(),
                SoundSource.PLAYERS, 0.35F, clampedDelta > 0 ? 1.4F : 0.95F);
        var active = Component.translatable("message.ae2_lunyi.scepter.focus_" + target.name().toLowerCase(java.util.Locale.ROOT));
        player.displayClientMessage(Component.translatable("message.ae2_lunyi.scepter.selection_moved", active,
                Component.translatable("gui.ae2_lunyi.dir." + facing.getName()),
                clampedDelta > 0 ? "+" + clampedDelta : Integer.toString(clampedDelta),
                after.pos().getX(), after.pos().getY(), after.pos().getZ())
                .withStyle(ChatFormatting.LIGHT_PURPLE), true);
        return true;
    }

    /** 创世模式 · 魔法权能右键生物（优先拦截村民交易等默认交互，确保能直接施加药水效果）。 */
    @SubscribeEvent
    static void onEntityClick(PlayerInteractEvent.EntityInteractSpecific event) {
        if (!ModItems.GOLDEN_SCEPTER.isBound()) return;
        ItemStack stack = event.getItemStack();
        if (!stack.is(ModItems.GOLDEN_SCEPTER.get())) return;
        Settings s = readSettings(stack);
        if (s.isToolMode()) return;
        CreationSettings cs = readCreationSettings(stack);
        if ((cs.activeAuthority() == CreationAuthority.MAGIC
                || (cs.activeAuthority() == CreationAuthority.TIME && event.getEntity().isShiftKeyDown()))
                && event.getTarget() instanceof LivingEntity living) {
            event.setCancellationResult(handleCreationInteractEntity(stack, event.getEntity(), living));
            event.setCanceled(true);
        }
    }

    private static InteractionResult castEclipseSlash(Player player, ItemStack stack) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer caster && ModItems.GOLDEN_SCEPTER.isBound()
                && !caster.getCooldowns().isOnCooldown(ModItems.GOLDEN_SCEPTER.get())) {
            ServerLevel level = caster.serverLevel();
            caster.getCooldowns().addCooldown(ModItems.GOLDEN_SCEPTER.get(), 12);
            boolean killFriendly = readSettings(stack).killFriendlyMobs();
            var source = level.damageSources().playerAttack(caster);
            var targets = level.getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(SLASH_RADIUS),
                    target -> caster.distanceToSqr(target) <= SLASH_RADIUS * SLASH_RADIUS);
            for (LivingEntity target : targets) {
                if (YaoriTargets.isExcluded(target, killFriendly)) continue;
                YaoriSword.execute(target, source, caster);
            }
            level.playSound(null, caster.blockPosition(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 1.0F, 1.5F);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new YaoriSlashPayload(caster.getId()));
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    // ------------------------------------------------------------------
    // 动态附魔：精准采集 / 时运 1~255 / 效率 1~255 / 抢夺 1~255
    // ------------------------------------------------------------------

    @Override
    public int getEnchantmentLevel(ItemStack stack, Holder<Enchantment> enchantment) {
        int base = super.getEnchantmentLevel(stack, enchantment);
        Settings s = readSettings(stack);
        if (!s.isToolMode()) return base;
        if (s.silkTouch() && enchantment.is(Enchantments.SILK_TOUCH)) {
            return Math.max(base, 1);
        }
        if (s.fortuneEnabled() && enchantment.is(Enchantments.FORTUNE)) {
            return Math.max(base, s.fortuneLevel());
        }
        if (s.efficiencyEnabled() && enchantment.is(Enchantments.EFFICIENCY)) {
            return Math.max(base, s.efficiencyLevel());
        }
        if (s.lootingEnabled() && enchantment.is(Enchantments.LOOTING)) {
            return Math.max(base, s.lootingLevel());
        }
        return base;
    }

    @Override
    public ItemEnchantments getAllEnchantments(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> lookup) {
        ItemEnchantments base = super.getAllEnchantments(stack, lookup);
        Settings s = readSettings(stack);
        if (!s.isToolMode()) return base;
        if (!s.silkTouch() && !s.fortuneEnabled() && !s.efficiencyEnabled() && !s.lootingEnabled()) {
            return base;
        }
        ItemEnchantments.Mutable mutable = null;
        if (s.silkTouch()) {
            var silk = lookup.get(Enchantments.SILK_TOUCH);
            if (silk.isPresent() && base.getLevel(silk.get()) < 1) {
                mutable = new ItemEnchantments.Mutable(base);
                mutable.set(silk.get(), 1);
            }
        }
        if (s.fortuneEnabled()) {
            var fortune = lookup.get(Enchantments.FORTUNE);
            if (fortune.isPresent() && base.getLevel(fortune.get()) < s.fortuneLevel()) {
                if (mutable == null) mutable = new ItemEnchantments.Mutable(base);
                mutable.set(fortune.get(), s.fortuneLevel());
            }
        }
        if (s.efficiencyEnabled()) {
            var eff = lookup.get(Enchantments.EFFICIENCY);
            if (eff.isPresent() && base.getLevel(eff.get()) < s.efficiencyLevel()) {
                if (mutable == null) mutable = new ItemEnchantments.Mutable(base);
                mutable.set(eff.get(), s.efficiencyLevel());
            }
        }
        if (s.lootingEnabled()) {
            var looting = lookup.get(Enchantments.LOOTING);
            if (looting.isPresent() && base.getLevel(looting.get()) < s.lootingLevel()) {
                if (mutable == null) mutable = new ItemEnchantments.Mutable(base);
                mutable.set(looting.get(), s.lootingLevel());
            }
        }
        return mutable == null ? base : mutable.toImmutable();
    }

    // ------------------------------------------------------------------
    // 悬浮提示
    // ------------------------------------------------------------------

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Settings s = readSettings(stack);
        ChatFormatting modeColor = s.isToolMode() ? ChatFormatting.GOLD : ChatFormatting.AQUA;
        lines.add(Component.translatable("item.ae2_lunyi.scepter.current_mode",
                Component.translatable(s.mode().translationKey).withStyle(modeColor))
                .withStyle(ChatFormatting.YELLOW));

        if (s.isToolMode()) {
            if (s.silkTouch() && !hasStoredAtLeast(stack, Enchantments.SILK_TOUCH, 1)) {
                lines.add(Component.translatable("enchantment.minecraft.silk_touch").withStyle(ChatFormatting.AQUA));
            }
            if (s.fortuneEnabled() && !hasStoredAtLeast(stack, Enchantments.FORTUNE, s.fortuneLevel())) {
                lines.add(enchantLine("enchantment.minecraft.fortune", s.fortuneLevel(), ChatFormatting.AQUA));
            }
            if (s.efficiencyEnabled() && !hasStoredAtLeast(stack, Enchantments.EFFICIENCY, s.efficiencyLevel())) {
                lines.add(enchantLine("enchantment.minecraft.efficiency", s.efficiencyLevel(), ChatFormatting.AQUA));
            }
            if (s.lootingEnabled() && !hasStoredAtLeast(stack, Enchantments.LOOTING, s.lootingLevel())) {
                lines.add(enchantLine("enchantment.minecraft.looting", s.lootingLevel(), ChatFormatting.GOLD));
            }
            if (s.autoSmelt()) {
                lines.add(Component.translatable("item.ae2_lunyi.muchu.smelt").withStyle(ChatFormatting.GOLD));
            }
            if (s.activeOmniCount() > 0) {
                List<Component> active = new ArrayList<>(4);
                if (s.isAxeActive()) active.add(Component.translatable("gui.ae2_lunyi.muchu.tool.axe"));
                if (s.isShovelActive()) active.add(Component.translatable("gui.ae2_lunyi.muchu.tool.shovel"));
                if (s.isHoeActive()) active.add(Component.translatable("gui.ae2_lunyi.muchu.tool.hoe"));
                if (s.isShearsActive()) active.add(Component.translatable("gui.ae2_lunyi.muchu.tool.shears"));
                var joined = Component.empty();
                for (int i = 0; i < active.size(); i++) {
                    if (i > 0) joined.append(" / ");
                    joined.append(active.get(i));
                }
                lines.add(Component.translatable("item.ae2_lunyi.muchu.omni", joined).withStyle(ChatFormatting.GREEN));
            }
            if (s.hasAnyDropRouting()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.drop_summary",
                        Component.translatable(s.miningDropTarget().translationKey).withStyle(ChatFormatting.YELLOW),
                        Component.translatable(s.lootDropTarget().translationKey).withStyle(ChatFormatting.YELLOW))
                        .withStyle(ChatFormatting.GOLD));
            }
            GlobalPos linked = getAeLinkPos(stack);
            if (linked != null) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.ae_linked",
                        linked.dimension().location().getPath(),
                        linked.pos().getX(), linked.pos().getY(), linked.pos().getZ())
                        .withStyle(ChatFormatting.GREEN));
                lines.add(Component.translatable(
                        s.aeAutoConnect()
                                ? "item.ae2_lunyi.scepter.ae_auto_connect_on"
                                : "item.ae2_lunyi.scepter.ae_auto_connect_off")
                        .withStyle(s.aeAutoConnect() ? ChatFormatting.AQUA : ChatFormatting.YELLOW));
            } else {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.ae_unlinked").withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(Component.translatable(
                    s.killFriendlyMobs()
                            ? "item.ae2_lunyi.scepter.kill_friendly_on"
                            : "item.ae2_lunyi.scepter.kill_friendly_off")
                    .withStyle(s.killFriendlyMobs() ? ChatFormatting.RED : ChatFormatting.GREEN));
            if (s.beheading()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.beheading_on").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            if (s.capturing()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.capturing_on").withStyle(ChatFormatting.AQUA));
            }
            lines.add(Component.translatable("item.ae2_lunyi.yaori.damage").withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("item.ae2_lunyi.muchu.reach").withStyle(ChatFormatting.BLUE));
            lines.add(Component.translatable("item.ae2_lunyi.yaori.use", SLASH_RADIUS).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("item.ae2_lunyi.muchu.special").withStyle(ChatFormatting.GRAY));
        } else {
            CreationSettings cs = readCreationSettings(stack);
            lines.add(Component.translatable("item.ae2_lunyi.scepter.current_auth",
                    Component.translatable(cs.activeAuthority().translationKey).withStyle(ChatFormatting.GOLD))
                    .withStyle(ChatFormatting.YELLOW));
            if (!cs.summonEntries().isEmpty()) {
                SummonEntry first = cs.summonEntries().get(0);
                String firstText = first.hasNbt() ? first.entityId() + " [NBT]" : first.entityId();
                if (first.count() > 1) {
                    firstText = firstText + " ×" + first.count();
                }
                String summary = cs.summonEntries().size() == 1
                        ? firstText
                        : firstText + " +" + (cs.summonEntries().size() - 1);
                lines.add(Component.translatable("item.ae2_lunyi.scepter.life_selected", summary)
                        .withStyle(ChatFormatting.GRAY));
            }
            if (cs.magicSubMode() == MagicSubMode.ENCHANT && !cs.enchantments().isEmpty()) {
                var first = cs.enchantments().get(0);
                if (cs.enchantments().size() == 1) {
                    lines.add(Component.translatable("item.ae2_lunyi.scepter.magic_enchant_selected",
                            first.enchantId(), first.level()).withStyle(ChatFormatting.GRAY));
                } else {
                    lines.add(Component.translatable("item.ae2_lunyi.scepter.magic_enchant_selected_multi",
                            cs.enchantments().size()).withStyle(ChatFormatting.GRAY));
                }
            } else if (!cs.effects().isEmpty()) {
                var first = cs.effects().get(0);
                if (cs.effects().size() == 1) {
                    lines.add(Component.translatable("item.ae2_lunyi.scepter.magic_selected",
                            first.effectId(), first.level()).withStyle(ChatFormatting.GRAY));
                } else {
                    lines.add(Component.translatable("item.ae2_lunyi.scepter.magic_selected_multi",
                            cs.effects().size()).withStyle(ChatFormatting.GRAY));
                }
            }
            if (!cs.structureId().isEmpty()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.creation_selected",
                        StructureNameLocalizer.displayName(cs.structureId()))
                        .withStyle(ChatFormatting.GRAY));
            }
            DestructionSettings ds = readDestructionSettings(stack);
            if (ds.hasFullSelection()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.destr_box",
                        ds.selectionSpanX(), ds.selectionSpanY(), ds.selectionSpanZ(), ds.selectionVolume())
                        .withStyle(ChatFormatting.GOLD));
            }
            if (ds.boundContainer() != null) {
                GlobalPos bc = ds.boundContainer();
                lines.add(Component.translatable("item.ae2_lunyi.scepter.destr_container_linked",
                        bc.dimension().location().getPath(),
                        bc.pos().getX(), bc.pos().getY(), bc.pos().getZ()).withStyle(ChatFormatting.GREEN));
            }
            TimeSettings ts = readTimeSettings(stack);
            if (ts.hasFullSelection()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.time_box",
                        ts.selectionSpanX(), ts.selectionSpanY(), ts.selectionSpanZ(), ts.accelRate())
                        .withStyle(ChatFormatting.AQUA));
            }
            SpaceSettings ss = readSpaceSettings(stack);
            if (ss.hasFullSelection()) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.space_box",
                        ss.selectionSpanX(), ss.selectionSpanY(), ss.selectionSpanZ(), ss.selectionVolume())
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            GlobalPos linked = getAeLinkPos(stack);
            if (linked != null) {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.ae_linked",
                        linked.dimension().location().getPath(),
                        linked.pos().getX(), linked.pos().getY(), linked.pos().getZ())
                        .withStyle(ChatFormatting.GREEN));
                lines.add(Component.translatable(
                        s.aeAutoConnect()
                                ? "item.ae2_lunyi.scepter.ae_auto_connect_on"
                                : "item.ae2_lunyi.scepter.ae_auto_connect_off")
                        .withStyle(s.aeAutoConnect() ? ChatFormatting.AQUA : ChatFormatting.YELLOW));
            } else {
                lines.add(Component.translatable("item.ae2_lunyi.scepter.ae_unlinked").withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(Component.translatable("item.ae2_lunyi.scepter.creation_radial_tip",
                    Component.keybind("key.ae2_lunyi.muchu_radial").withStyle(ChatFormatting.WHITE))
                    .withStyle(ChatFormatting.GRAY));
        }

        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            var mode = com.dianzhong.lunyi.client.ClientSettings.keyName(com.dianzhong.lunyi.client.ClientSettings.scepterModeKey);
            lines.add(Component.translatable("item.ae2_lunyi.scepter.mode_radial", mode).withStyle(ChatFormatting.GOLD));
            var rotate = com.dianzhong.lunyi.client.ClientSettings.keyName(com.dianzhong.lunyi.client.ClientSettings.scepterRotateKey);
            lines.add(Component.translatable("item.ae2_lunyi.scepter.rotate", rotate).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("item.ae2_lunyi.scepter.tool_radial",
                Component.keybind("key.ae2_lunyi.muchu_radial").withStyle(ChatFormatting.WHITE))
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.muchu.passive").withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static Component enchantLine(String key, int level, ChatFormatting color) {
        return Component.translatable(key)
                .append(" ")
                .append(Component.translatableWithFallback("enchantment.level." + level, Integer.toString(level)))
                .withStyle(color);
    }

    private static boolean hasStoredAtLeast(ItemStack stack, ResourceKey<Enchantment> key, int level) {
        for (var entry : stack.getTagEnchantments().entrySet()) {
            if (entry.getKey().is(key) && entry.getIntValue() >= level) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 掉落物直入背包 / AE 网络核心路由（返回未存入的剩余物品，绝不吞物品）
    // ------------------------------------------------------------------

    /**
     * 将单个物品堆按指定去向路由；返回仍需留在世界掉落的剩余物品（空堆表示全部收入）。
     */
    public static ItemStack routeSingleStack(ServerPlayer player, ItemStack scepter,
                                             ItemStack drop, DropTarget target) {
        if (drop.isEmpty() || target == DropTarget.WORLD || player == null) {
            return drop;
        }
        ItemStack remaining = drop.copy();
        if (target == DropTarget.AE_NETWORK) {
            int inserted = Ae2Compat.insertToLinkedNetwork(player, scepter, remaining);
            if (inserted > 0) {
                remaining.shrink(inserted);
            }
            return remaining;
        }
        if (target == DropTarget.INVENTORY) {
            player.getInventory().add(remaining);
            return remaining;
        }
        return remaining;
    }

    /** 将掉落实体集合按指定去向路由，全部收走的实体直接移除，部分剩余的更新堆叠数量。 */
    static void routeDropEntities(ServerPlayer player, ItemStack scepter,
                                  Iterable<ItemEntity> drops, DropTarget target) {
        if (target == DropTarget.WORLD || player == null) return;
        Iterator<ItemEntity> it = drops.iterator();
        while (it.hasNext()) {
            ItemEntity entity = it.next();
            ItemStack raw = entity.getItem();
            if (raw.isEmpty()) continue;
            ItemStack rem = routeSingleStack(player, scepter, raw, target);
            if (rem.isEmpty()) {
                it.remove();
            } else if (rem.getCount() != raw.getCount()) {
                entity.setItem(rem);
            }
        }
    }

    // ------------------------------------------------------------------
    // 事件：无限近战伤害、战利品直收、基岩/传送门直破、NBT 强挖、挖掘掉落熔炼与直收
    // ------------------------------------------------------------------

    /** 铁砧合成：曜日 + 暮初（左右顺序不限）合成「世界权柄」，并继承两者的轮盘配置。 */
    @SubscribeEvent
    static void onAnvilUpdate(AnvilUpdateEvent event) {
        if (!ModItems.YAORI.isBound() || !ModItems.MUCHU.isBound() || !ModItems.GOLDEN_SCEPTER.isBound()) {
            return;
        }
        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();
        ItemStack yaori;
        ItemStack muchu;
        if (left.is(ModItems.YAORI.get()) && right.is(ModItems.MUCHU.get())) {
            yaori = left;
            muchu = right;
        } else if (left.is(ModItems.MUCHU.get()) && right.is(ModItems.YAORI.get())) {
            muchu = left;
            yaori = right;
        } else {
            return;
        }

        ItemStack output = new ItemStack(ModItems.GOLDEN_SCEPTER.get());
        YaoriSword.Settings ys = YaoriSword.readSettings(yaori);
        MuchuPickaxe.Settings ms = MuchuPickaxe.readSettings(muchu);
        Settings fused = new Settings(
                Mode.TOOL,
                ms.silkTouch(),
                ms.fortuneEnabled(),
                ms.fortuneLevel(),
                ms.efficiencyEnabled(),
                ms.efficiencyLevel(),
                ms.autoSmelt(),
                ms.omniTool(),
                ms.axeEnabled(),
                ms.shovelEnabled(),
                ms.hoeEnabled(),
                ms.shearsEnabled(),
                ys.lootingEnabled(),
                ys.lootingLevel(),
                DropTarget.WORLD,
                DropTarget.WORLD);
        writeSettings(output, fused);

        String customName = event.getName();
        if (customName != null && !customName.isBlank()) {
            output.set(DataComponents.CUSTOM_NAME, Component.literal(customName));
        }
        event.setOutput(output);
        event.setCost(1);
        event.setMaterialCost(1);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onMeleeDamage(LivingDamageEvent.Pre event) {
        if (!ModItems.GOLDEN_SCEPTER.isBound()) return;
        var source = event.getSource();
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player) {
            ItemStack main = player.getMainHandItem();
            if (main.is(ModItems.GOLDEN_SCEPTER.get()) && readSettings(main).isToolMode()) {
                event.setNewDamage(Float.POSITIVE_INFINITY);
            }
        }
    }

    /** 战利品掉落处理：使用「世界权柄」近战或日蚀斩击杀生物时，触发斩首/捕捉并将全部战利品按配置路由至世界/背包/AE 网络。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onLivingDrops(LivingDropsEvent event) {
        if (!ModItems.GOLDEN_SCEPTER.isBound()) return;
        ServerPlayer killer = null;
        if (event.getSource().getEntity() instanceof ServerPlayer sp) {
            killer = sp;
        } else if (event.getSource().getDirectEntity() instanceof ServerPlayer sp) {
            killer = sp;
        }
        if (killer == null) return;

        ItemStack scepter = findHeldScepter(killer);
        if (scepter.isEmpty()) return;
        Settings s = readSettings(scepter);
        if (!s.isToolMode()) return;

        LivingEntity victim = event.getEntity();
        if (victim != null && victim.level() instanceof ServerLevel level) {
            if (s.beheading()) {
                ItemStack head = ScepterMobDrops.resolveHead(victim);
                if (!head.isEmpty()) {
                    event.getDrops().add(new ItemEntity(level, victim.getX(), victim.getY() + 0.5D, victim.getZ(), head));
                }
            }
            if (s.capturing()) {
                ItemStack egg = ScepterMobDrops.resolveSpawnEgg(victim);
                if (!egg.isEmpty()) {
                    event.getDrops().add(new ItemEntity(level, victim.getX(), victim.getY() + 0.5D, victim.getZ(), egg));
                }
            }
        }

        if (s.lootDropTarget() == DropTarget.WORLD) return;
        routeDropEntities(killer, scepter, event.getDrops(), s.lootDropTarget());
    }

    private static ItemStack findHeldScepter(Player player) {
        Item item = ModItems.GOLDEN_SCEPTER.get();
        ItemStack main = player.getMainHandItem();
        if (main.is(item)) return main;
        ItemStack off = player.getOffhandItem();
        if (off.is(item)) return off;
        return ItemStack.EMPTY;
    }

    /**
     * 获取当前应生效的 AE 自动连接目标（无论权柄处于工具模式还是创世模式均生效）。
     * 优先检查传入的权柄物品，其次扫描玩家副手、主手与物品栏。
     */
    @Nullable
    public static GlobalPos getAutoConnectTarget(@Nullable Player player, @Nullable ItemStack preferredScepter) {
        if (!ModItems.GOLDEN_SCEPTER.isBound()) return null;
        Item item = ModItems.GOLDEN_SCEPTER.get();
        if (preferredScepter != null && isAutoConnectReady(preferredScepter, item)) {
            return getAeLinkPos(preferredScepter);
        }
        ItemStack found = findAutoConnectScepter(player);
        return found.isEmpty() ? null : getAeLinkPos(found);
    }

    /** 在玩家副手、主手与物品栏中查找第一把已绑定 ME 无线访问点且开启了「AE 自动连接」的世界权柄（工具/创世模式通用）。 */
    public static ItemStack findAutoConnectScepter(Player player) {
        if (player == null || !ModItems.GOLDEN_SCEPTER.isBound()) return ItemStack.EMPTY;
        Item item = ModItems.GOLDEN_SCEPTER.get();
        ItemStack off = player.getOffhandItem();
        if (isAutoConnectReady(off, item)) return off;
        ItemStack main = player.getMainHandItem();
        if (isAutoConnectReady(main, item)) return main;
        var inv = player.getInventory();
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack candidate = inv.items.get(i);
            if (isAutoConnectReady(candidate, item)) {
                return candidate;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean isAutoConnectReady(ItemStack stack, Item scepterItem) {
        return !stack.isEmpty()
                && stack.is(scepterItem)
                && getAeLinkPos(stack) != null
                && readSettings(stack).aeAutoConnect();
    }

    private static void handleManualAeConnect(ServerPlayer player,
                                              ItemStack scepter,
                                              ServerLevel level,
                                              BlockPos pos,
                                              Direction face) {
        GlobalPos linked = getAeLinkPos(scepter);
        if (linked == null) {
            player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.ae_connect_unbound")
                            .withStyle(ChatFormatting.YELLOW),
                    true);
            return;
        }
        Ae2Compat.ManualConnectResult result = Ae2Compat.manualConnectBlock(player, level, pos, face, linked);
        Component blockName = level.getBlockState(pos).getBlock().getName();
        switch (result) {
            case CONNECTED -> {
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.75F, 1.35F);
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.ae_connected", blockName)
                                .withStyle(ChatFormatting.GOLD),
                        true);
            }
            case ALREADY_CONNECTED -> {
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.25F);
                player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.ae_already_connected", blockName)
                                .withStyle(ChatFormatting.AQUA),
                        true);
            }
            case LINK_OFFLINE -> player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.ae_link_offline")
                            .withStyle(ChatFormatting.RED),
                    true);
            case CONTROLLER_CONFLICT -> player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.ae_controller_conflict")
                            .withStyle(ChatFormatting.RED),
                    true);
            case NOT_AE_BLOCK, SELF_LINK, AE2_UNAVAILABLE -> player.displayClientMessage(
                    Component.translatable("message.ae2_lunyi.scepter.ae_cannot_connect")
                            .withStyle(ChatFormatting.RED),
                    true);
        }
    }

    /** 玩家携带已绑定且开启自动连接的世界权柄放置方块时，自动为支持 AE 的方块建立无频道远程连线。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onBlockPlacedAutoConnect(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !ModItems.GOLDEN_SCEPTER.isBound()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isFakePlayer()) return;

        ItemStack scepter = findAutoConnectScepter(player);
        if (scepter.isEmpty()) return;
        GlobalPos linked = getAeLinkPos(scepter);
        if (linked == null) return;
        Ae2Compat.queueAutoConnectBlock(player, level, event.getPos(), linked);
    }

    /** 兼容将 AE2 线缆部件（如总线、终端、样板供应器面板）附加到现有线缆时的自动远程连接。 */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onPartPlacedAutoConnect(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || !ModItems.GOLDEN_SCEPTER.isBound()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isFakePlayer()) return;
        if (!Ae2Compat.isAePartItem(event.getItemStack())) return;

        ItemStack scepter = findAutoConnectScepter(player);
        if (scepter.isEmpty()) return;
        GlobalPos linked = getAeLinkPos(scepter);
        if (linked == null) return;
        Ae2Compat.queueAutoConnectBlock(player, level, event.getPos(), linked);
        if (event.getFace() != null) {
            Ae2Compat.queueAutoConnectBlock(player, level, event.getPos().relative(event.getFace()), linked);
        }
    }

    @SubscribeEvent
    static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isCreative() || !ModItems.GOLDEN_SCEPTER.isBound()) return;
        ItemStack stack = event.getItemStack();
        if (!stack.is(ModItems.GOLDEN_SCEPTER.get())) return;
        Settings s = readSettings(stack);
        if (!s.isToolMode()) return;

        ServerLevel level = player.serverLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.BEDROCK) && !state.is(Blocks.END_PORTAL_FRAME)) return;

        BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, pos, state, player);
        if (NeoForge.EVENT_BUS.post(breakEvent).isCanceled()) return;

        level.levelEvent(2001, pos, Block.getId(state));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        ItemStack drop = routeSingleStack(player, stack, new ItemStack(state.getBlock()), s.miningDropTarget());
        if (!drop.isEmpty()) {
            Block.popResource(level, pos, drop);
        }
        VeinMining.chainSpecialInstantBreak(player, level, pos, state, chainedStack -> {
            ItemStack rem = routeSingleStack(player, stack, chainedStack, s.miningDropTarget());
            if (!rem.isEmpty()) {
                Block.popResource(level, pos, rem);
            }
        });
        event.setCanceled(true);
    }

    /** 精准采集开启时按住 Alt 左键：强制挖掘指向方块并保存其 BlockEntity NBT / 组件后按挖掘掉落配置入袋/入网或掉落。 */
    public static boolean forceMineWithNbt(ServerPlayer player, BlockPos pos) {
        if (player.isSpectator() || !ModItems.GOLDEN_SCEPTER.isBound()) return false;
        ItemStack tool = player.getMainHandItem();
        if (!tool.is(ModItems.GOLDEN_SCEPTER.get())) return false;
        Settings s = readSettings(tool);
        if (!s.isToolMode() || !s.silkTouch()) return false;
        if (!player.canInteractWithBlock(pos, 1.5D)) return false;

        ServerLevel level = player.serverLevel();
        if (!level.isLoaded(pos)) return false;
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return false;

        Item blockItem = state.getBlock().asItem();
        if (blockItem == Items.AIR) return false;

        BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, pos, state, player);
        if (NeoForge.EVENT_BUS.post(breakEvent).isCanceled()) return false;

        ItemStack drop = new ItemStack(blockItem);
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            be.saveToItem(drop, level.registryAccess());
            level.removeBlockEntity(pos);
        }
        level.levelEvent(2001, pos, Block.getId(state));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        ItemStack rem = routeSingleStack(player, tool, drop, s.miningDropTarget());
        if (!rem.isEmpty()) {
            Block.popResource(level, pos, rem);
        }
        VeinMining.chainForceMineWithNbt(player, level, pos, state, chainedDrop -> {
            ItemStack chainedRem = routeSingleStack(player, tool, chainedDrop, s.miningDropTarget());
            if (!chainedRem.isEmpty()) {
                Block.popResource(level, pos, chainedRem);
            }
        });
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void onBlockDrops(BlockDropsEvent event) {
        if (!ModItems.GOLDEN_SCEPTER.isBound()) return;
        ItemStack tool = event.getTool();
        if (!tool.is(ModItems.GOLDEN_SCEPTER.get())) return;
        Settings s = readSettings(tool);
        if (!s.isToolMode()) return;

        ServerLevel level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        List<ItemEntity> drops = event.getDrops();

        if (MuchuPickaxe.isSpecialUnbreakableDrop(state) && drops.isEmpty()) {
            Item item = state.getBlock().asItem();
            if (item != Items.AIR) {
                drops.add(createDropEntity(level, pos, new ItemStack(item)));
            }
        }

        if (s.isShearsActive() && !s.silkTouch() && MuchuPickaxe.isShearableBlock(state)) {
            Item selfItem = state.getBlock().asItem();
            if (selfItem != Items.AIR) {
                boolean alreadySelf = false;
                for (ItemEntity entity : drops) {
                    if (entity.getItem().is(selfItem)) {
                        alreadySelf = true;
                        break;
                    }
                }
                if (!alreadySelf) {
                    drops.clear();
                    drops.add(createDropEntity(level, pos, new ItemStack(selfItem)));
                }
            }
        }

        if (s.autoSmelt()) {
            var recipes = level.getRecipeManager();
            var registries = level.registryAccess();
            List<ItemEntity> extra = null;
            float bonusXp = 0.0F;

            for (ItemEntity entity : drops) {
                ItemStack raw = entity.getItem();
                if (raw.isEmpty()) continue;
                var input = new SingleRecipeInput(raw);
                var match = recipes.getRecipeFor(RecipeType.SMELTING, input, level);
                if (match.isEmpty()) continue;
                var recipe = match.get().value();
                ItemStack smelted = recipe.assemble(input, registries);
                if (smelted.isEmpty()) continue;

                long total = (long) smelted.getCount() * raw.getCount();
                int maxStack = Math.max(1, smelted.getMaxStackSize());
                int firstCount = (int) Math.min(total, maxStack);
                entity.setItem(smelted.copyWithCount(firstCount));
                long remaining = total - firstCount;
                while (remaining > 0) {
                    int chunk = (int) Math.min(remaining, maxStack);
                    if (extra == null) extra = new ArrayList<>();
                    ItemEntity split = new ItemEntity(level, entity.getX(), entity.getY(), entity.getZ(),
                            smelted.copyWithCount(chunk));
                    split.setDeltaMovement(entity.getDeltaMovement());
                    extra.add(split);
                    remaining -= chunk;
                }
                bonusXp += recipe.getExperience() * raw.getCount();
            }

            if (extra != null) {
                drops.addAll(extra);
            }
            if (bonusXp > 0.0F) {
                int xp = (int) Math.floor(bonusXp);
                if (level.getRandom().nextFloat() < (bonusXp - xp)) {
                    xp++;
                }
                if (xp > 0) {
                    event.setDroppedExperience(event.getDroppedExperience() + xp);
                }
            }
        }

        // 最后执行挖掘掉落物直入背包 / AE 网络（确保熔炼后的成品也能直接入袋/入网）
        if (s.miningDropTarget() != DropTarget.WORLD && event.getBreaker() instanceof ServerPlayer breaker) {
            routeDropEntities(breaker, tool, drops, s.miningDropTarget());
        }
    }

    private static ItemEntity createDropEntity(ServerLevel level, BlockPos pos, ItemStack stack) {
        var rng = level.getRandom();
        double vx = rng.nextDouble() * 0.2D - 0.1D;
        double vz = rng.nextDouble() * 0.2D - 0.1D;
        return new ItemEntity(level, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, stack, vx, 0.2D, vz);
    }
}
