package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * 暮初：黑夜版曜日宇宙镐。
 * <ul>
 *   <li>手持增加 1.5 格触及距离；可挖掘基岩、末地传送门框架、强化深板岩并掉落；</li>
 *   <li>置于物品栏中提供与曜日/轮椅同款无敌、飞行、增益与负面免疫；</li>
 *   <li>手持按 G 打开星夜轮盘，可切换精准采集（开启时按住 Alt 左键强挖方块并保存 NBT 掉落）、
 *       时运 1~255、效率 1~255、自动熔炼、全能工具（斧头 / 铲子 / 锄头 / 剪刀，每项可单独开关）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class MuchuPickaxe extends PickaxeItem {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 255;
    public static final double REACH_BONUS = 1.5D;

    private static final ResourceLocation REACH_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "muchu_reach");

    private static final String TAG_ROOT = "ae2_lunyi_muchu";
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

    public record Settings(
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
            boolean shearsEnabled
    ) {
        public static final Settings DEFAULT = new Settings(
                false, false, MIN_LEVEL, false, MIN_LEVEL, false,
                false, true, true, true, true);

        public Settings {
            fortuneLevel = clampLevel(fortuneLevel);
            efficiencyLevel = clampLevel(efficiencyLevel);
        }

        public boolean isAxeActive() {
            return omniTool && axeEnabled;
        }

        public boolean isShovelActive() {
            return omniTool && shovelEnabled;
        }

        public boolean isHoeActive() {
            return omniTool && hoeEnabled;
        }

        public boolean isShearsActive() {
            return omniTool && shearsEnabled;
        }

        public int activeOmniCount() {
            if (!omniTool) return 0;
            return (axeEnabled ? 1 : 0) + (shovelEnabled ? 1 : 0) + (hoeEnabled ? 1 : 0) + (shearsEnabled ? 1 : 0);
        }

        public Settings withSilkTouch(boolean enabled) {
            return new Settings(enabled, enabled ? false : fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withFortuneEnabled(boolean enabled) {
            return new Settings(enabled ? false : silkTouch, enabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withFortuneLevel(int level) {
            return new Settings(silkTouch, fortuneEnabled, clampLevel(level),
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withEfficiencyEnabled(boolean enabled) {
            return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                    enabled, efficiencyLevel, autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withEfficiencyLevel(int level) {
            return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, clampLevel(level), autoSmelt,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withAutoSmelt(boolean enabled) {
            return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, enabled,
                    omniTool, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
        }

        public Settings withOmniTool(boolean enabled) {
            // 若四项子功能此前全被关闭，重新开启总开关时自动全部恢复为开
            boolean allOff = !axeEnabled && !shovelEnabled && !hoeEnabled && !shearsEnabled;
            if (enabled && allOff) {
                return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                        efficiencyEnabled, efficiencyLevel, autoSmelt,
                        true, true, true, true, true);
            }
            return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    enabled, axeEnabled, shovelEnabled, hoeEnabled, shearsEnabled);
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
            return new Settings(silkTouch, fortuneEnabled, fortuneLevel,
                    efficiencyEnabled, efficiencyLevel, autoSmelt,
                    nextOmni, axe, shovel, hoe, shears);
        }
    }

    public MuchuPickaxe() {
        super(Tiers.NETHERITE, new Item.Properties()
                .stacksTo(1)
                .fireResistant()
                .rarity(Rarity.EPIC)
                .attributes(createMuchuAttributes())
                .component(DataComponents.UNBREAKABLE, new Unbreakable(false)));
    }

    private static ItemAttributeModifiers createMuchuAttributes() {
        var base = createAttributes(Tiers.NETHERITE, 1.0F, -2.8F);
        var builder = ItemAttributeModifiers.builder();
        for (var entry : base.modifiers()) {
            builder.add(entry.attribute(), entry.modifier(), entry.slot());
        }
        builder.add(Attributes.BLOCK_INTERACTION_RANGE,
                new AttributeModifier(REACH_MODIFIER_ID, REACH_BONUS, AttributeModifier.Operation.ADD_VALUE),
                EquipmentSlotGroup.MAINHAND);
        return builder.build();
    }

    public static int clampLevel(int level) {
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
    }

    public static Settings readSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return Settings.DEFAULT;
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, CompoundTag.TAG_COMPOUND)) return Settings.DEFAULT;
        CompoundTag tag = root.getCompound(TAG_ROOT);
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
        return new Settings(silk, fortuneOn, fortuneLvl, effOn, effLvl, smelt, omni, axe, shovel, hoe, shears);
    }

    public static void writeSettings(ItemStack stack, Settings settings) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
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
            root.put(TAG_ROOT, tag);
        });
    }

    public static boolean isSpecialUnbreakableDrop(BlockState state) {
        return state.is(Blocks.BEDROCK)
                || state.is(Blocks.END_PORTAL_FRAME)
                || state.is(Blocks.REINFORCED_DEEPSLATE);
    }

    private static boolean isInstantBreakSpecial(BlockState state) {
        return state.is(Blocks.BEDROCK) || state.is(Blocks.END_PORTAL_FRAME);
    }

    public static boolean isShearableBlock(BlockState state) {
        return state.is(BlockTags.LEAVES)
                || state.is(Blocks.COBWEB)
                || state.is(Blocks.VINE)
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.DEAD_BUSH)
                || state.is(Blocks.SEAGRASS)
                || state.is(Blocks.TALL_SEAGRASS)
                || state.is(Blocks.GLOW_LICHEN)
                || state.is(Blocks.HANGING_ROOTS)
                || state.is(Blocks.WEEPING_VINES)
                || state.is(Blocks.WEEPING_VINES_PLANT)
                || state.is(Blocks.TWISTING_VINES)
                || state.is(Blocks.TWISTING_VINES_PLANT)
                || state.is(Blocks.NETHER_SPROUTS);
    }

    @Override
    public float getDestroySpeed(ItemStack stack, BlockState state) {
        float base = super.getDestroySpeed(stack, state);
        if (state.is(Blocks.REINFORCED_DEEPSLATE)) {
            return Math.max(base, Tiers.NETHERITE.getSpeed());
        }
        Settings s = readSettings(stack);
        if (s.isShearsActive()) {
            if (state.is(Blocks.COBWEB) || state.is(BlockTags.LEAVES)) {
                return Math.max(base, 15.0F);
            }
            if (state.is(BlockTags.WOOL) || isShearableBlock(state)) {
                return Math.max(base, Tiers.NETHERITE.getSpeed());
            }
        }
        if ((s.isAxeActive() && state.is(BlockTags.MINEABLE_WITH_AXE))
                || (s.isShovelActive() && state.is(BlockTags.MINEABLE_WITH_SHOVEL))
                || (s.isHoeActive() && state.is(BlockTags.MINEABLE_WITH_HOE))) {
            return Math.max(base, Tiers.NETHERITE.getSpeed());
        }
        return base;
    }

    @Override
    public boolean isCorrectToolForDrops(ItemStack stack, BlockState state) {
        if (isSpecialUnbreakableDrop(state)) return true;
        Settings s = readSettings(stack);
        if ((s.isAxeActive() && state.is(BlockTags.MINEABLE_WITH_AXE))
                || (s.isShovelActive() && state.is(BlockTags.MINEABLE_WITH_SHOVEL))
                || (s.isHoeActive() && state.is(BlockTags.MINEABLE_WITH_HOE))
                || (s.isShearsActive() && (state.is(BlockTags.WOOL) || isShearableBlock(state)))) {
            return true;
        }
        return super.isCorrectToolForDrops(stack, state);
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ItemAbility ability) {
        if (ItemAbilities.DEFAULT_PICKAXE_ACTIONS.contains(ability)) return true;
        Settings s = readSettings(stack);
        if (s.isAxeActive() && ItemAbilities.DEFAULT_AXE_ACTIONS.contains(ability)) return true;
        if (s.isShovelActive() && ItemAbilities.DEFAULT_SHOVEL_ACTIONS.contains(ability)) return true;
        if (s.isHoeActive() && ItemAbilities.DEFAULT_HOE_ACTIONS.contains(ability)) return true;
        if (s.isShearsActive() && ItemAbilities.DEFAULT_SHEARS_ACTIONS.contains(ability)) return true;
        return false;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Settings s = readSettings(context.getItemInHand());
        if (s.activeOmniCount() == 0) {
            return super.useOn(context);
        }
        // 1. 剪刀修剪植物尖端
        if (s.isShearsActive()) {
            InteractionResult shears = Items.SHEARS.useOn(context);
            if (shears.consumesAction()) return shears;
        }
        // 2. 斧头去皮 / 刮氧化铜 / 除蜡
        if (s.isAxeActive()) {
            InteractionResult axe = Items.NETHERITE_AXE.useOn(context);
            if (axe.consumesAction()) return axe;
        }
        // 3. 锄头与铲子（两者皆开时普通右键耕地、潜行右键压土径；单开哪项直接生效哪项）
        Player player = context.getPlayer();
        boolean sneaking = player != null && player.isShiftKeyDown();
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
        return super.useOn(context);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (readSettings(stack).isShearsActive()) {
            InteractionResult res = Items.SHEARS.interactLivingEntity(stack, player, target, hand);
            if (res.consumesAction()) return res;
        }
        return super.interactLivingEntity(stack, player, target, hand);
    }

    @Override
    public int getEnchantmentLevel(ItemStack stack, Holder<Enchantment> enchantment) {
        int base = super.getEnchantmentLevel(stack, enchantment);
        Settings s = readSettings(stack);
        if (s.silkTouch() && enchantment.is(Enchantments.SILK_TOUCH)) {
            return Math.max(base, 1);
        }
        if (s.fortuneEnabled() && enchantment.is(Enchantments.FORTUNE)) {
            return Math.max(base, s.fortuneLevel());
        }
        if (s.efficiencyEnabled() && enchantment.is(Enchantments.EFFICIENCY)) {
            return Math.max(base, s.efficiencyLevel());
        }
        return base;
    }

    @Override
    public ItemEnchantments getAllEnchantments(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> lookup) {
        ItemEnchantments base = super.getAllEnchantments(stack, lookup);
        Settings s = readSettings(stack);
        if (!s.silkTouch() && !s.fortuneEnabled() && !s.efficiencyEnabled()) {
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
        return mutable == null ? base : mutable.toImmutable();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Settings s = readSettings(stack);
        if (s.silkTouch() && !hasStoredAtLeast(stack, Enchantments.SILK_TOUCH, 1)) {
            lines.add(Component.translatable("enchantment.minecraft.silk_touch").withStyle(ChatFormatting.AQUA));
        }
        if (s.fortuneEnabled() && !hasStoredAtLeast(stack, Enchantments.FORTUNE, s.fortuneLevel())) {
            lines.add(enchantLine("enchantment.minecraft.fortune", s.fortuneLevel(), ChatFormatting.AQUA));
        }
        if (s.efficiencyEnabled() && !hasStoredAtLeast(stack, Enchantments.EFFICIENCY, s.efficiencyLevel())) {
            lines.add(enchantLine("enchantment.minecraft.efficiency", s.efficiencyLevel(), ChatFormatting.AQUA));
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
        lines.add(Component.translatable("item.ae2_lunyi.muchu.reach").withStyle(ChatFormatting.BLUE));
        lines.add(Component.translatable("item.ae2_lunyi.muchu.special").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.muchu.radial",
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

    private static boolean hasStoredAtLeast(ItemStack stack, net.minecraft.resources.ResourceKey<Enchantment> key, int level) {
        for (var entry : stack.getTagEnchantments().entrySet()) {
            if (entry.getKey().is(key) && entry.getIntValue() >= level) {
                return true;
            }
        }
        return false;
    }

    /** 生存/冒险模式下左键挖掘基岩与末地传送门框架时直接破除并掉落。 */
    @SubscribeEvent
    static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isCreative()) return;
        if (!ModItems.MUCHU.isBound() || !event.getItemStack().is(ModItems.MUCHU.get())) return;

        ServerLevel level = player.serverLevel();
        BlockPos pos = event.getPos();
        BlockState state = level.getBlockState(pos);
        if (!isInstantBreakSpecial(state)) return;

        BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, pos, state, player);
        if (NeoForge.EVENT_BUS.post(breakEvent).isCanceled()) return;

        level.levelEvent(2001, pos, Block.getId(state));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        Block.popResource(level, pos, new ItemStack(state.getBlock()));
        event.setCanceled(true);
    }

    /**
     * 精准采集开启时按住 Alt 左键：强制挖掘指向方块并保存其 BlockEntity NBT / 组件后掉落。
     */
    public static boolean forceMineWithNbt(ServerPlayer player, BlockPos pos) {
        if (player.isSpectator() || !ModItems.MUCHU.isBound()) return false;
        ItemStack tool = player.getMainHandItem();
        if (!tool.is(ModItems.MUCHU.get()) || !readSettings(tool).silkTouch()) return false;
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
        Block.popResource(level, pos, drop);
        return true;
    }

    /** 处理特殊方块掉落（强化深板岩等）、剪刀掉落，以及自动熔炼。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onBlockDrops(BlockDropsEvent event) {
        ItemStack tool = event.getTool();
        if (!ModItems.MUCHU.isBound() || !tool.is(ModItems.MUCHU.get())) return;
        Settings s = readSettings(tool);

        ServerLevel level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState state = event.getState();
        List<ItemEntity> drops = event.getDrops();

        if (isSpecialUnbreakableDrop(state) && drops.isEmpty()) {
            Item item = state.getBlock().asItem();
            if (item != Items.AIR) {
                drops.add(createDropEntity(level, pos, new ItemStack(item)));
            }
        }

        if (s.isShearsActive() && !s.silkTouch() && isShearableBlock(state)) {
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

        if (!s.autoSmelt()) return;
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

    private static ItemEntity createDropEntity(ServerLevel level, BlockPos pos, ItemStack stack) {
        var rng = level.getRandom();
        double vx = rng.nextDouble() * 0.2D - 0.1D;
        double vz = rng.nextDouble() * 0.2D - 0.1D;
        return new ItemEntity(level, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, stack, vx, 0.2D, vz);
    }
}
