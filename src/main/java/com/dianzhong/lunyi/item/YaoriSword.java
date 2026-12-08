package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.network.YaoriSlashPayload;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class YaoriSword extends SwordItem {
    static final int RADIUS = 32;
    public static final int MIN_LOOTING_LEVEL = 1;
    public static final int LOOTING_LEVEL = 255;

    private static final String TAG_ROOT = "ae2_lunyi_yaori";
    private static final String TAG_LOOTING_ON = "looting_on";
    private static final String TAG_LOOTING_LVL = "looting_lvl";

    public record Settings(boolean lootingEnabled, int lootingLevel) {
        public Settings {
            lootingLevel = clampLootingLevel(lootingLevel);
        }

        public Settings withLootingEnabled(boolean enabled) {
            return new Settings(enabled, lootingLevel);
        }

        public Settings withLootingLevel(int level) {
            return new Settings(lootingEnabled, clampLootingLevel(level));
        }
    }

    public YaoriSword() {
        super(Tiers.NETHERITE, new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.EPIC)
                .attributes(createAttributes(Tiers.NETHERITE, 3, -2.4F).withTooltip(false))
                .component(DataComponents.UNBREAKABLE, new Unbreakable(false)));
    }

    public static int clampLootingLevel(int level) {
        return Math.max(MIN_LOOTING_LEVEL, Math.min(LOOTING_LEVEL, level));
    }

    /** 读取单把曜日的配置；若玩家尚未在轮盘中修改过，则默认遵循全局配置 {@link Config#YAORI_LOOTING_ENABLED}。 */
    public static Settings readSettings(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            CompoundTag root = data.copyTag();
            if (root.contains(TAG_ROOT, CompoundTag.TAG_COMPOUND)) {
                CompoundTag tag = root.getCompound(TAG_ROOT);
                boolean enabled = tag.contains(TAG_LOOTING_ON)
                        ? tag.getBoolean(TAG_LOOTING_ON)
                        : Config.isYaoriLootingEnabled();
                int level = tag.contains(TAG_LOOTING_LVL)
                        ? clampLootingLevel(tag.getInt(TAG_LOOTING_LVL))
                        : LOOTING_LEVEL;
                return new Settings(enabled, level);
            }
        }
        return new Settings(Config.isYaoriLootingEnabled(), LOOTING_LEVEL);
    }

    public static void writeSettings(ItemStack stack, Settings settings) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(TAG_LOOTING_ON, settings.lootingEnabled());
            tag.putInt(TAG_LOOTING_LVL, clampLootingLevel(settings.lootingLevel()));
            root.put(TAG_ROOT, tag);
        });
    }

    @Override
    public int getEnchantmentLevel(ItemStack stack, Holder<Enchantment> enchantment) {
        int base = super.getEnchantmentLevel(stack, enchantment);
        Settings s = readSettings(stack);
        if (s.lootingEnabled() && enchantment.is(Enchantments.LOOTING)) {
            return Math.max(base, s.lootingLevel());
        }
        return base;
    }

    @Override
    public ItemEnchantments getAllEnchantments(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> lookup) {
        ItemEnchantments base = super.getAllEnchantments(stack, lookup);
        Settings s = readSettings(stack);
        if (!s.lootingEnabled()) return base;
        var looting = lookup.get(Enchantments.LOOTING);
        if (looting.isEmpty() || base.getLevel(looting.get()) >= s.lootingLevel()) return base;
        var mutable = new ItemEnchantments.Mutable(base);
        mutable.set(looting.get(), s.lootingLevel());
        return mutable.toImmutable();
    }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        Settings s = readSettings(stack);
        if (s.lootingEnabled() && !hasStoredLootingAtLeast(stack, s.lootingLevel())) {
            lines.add(Component.translatable("enchantment.minecraft.looting")
                    .append(" ")
                    .append(Component.translatableWithFallback("enchantment.level." + s.lootingLevel(),
                            Integer.toString(s.lootingLevel())))
                    .withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("item.ae2_lunyi.yaori.damage").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("item.ae2_lunyi.yaori.use", RADIUS).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.yaori.radial",
                Component.keybind("key.ae2_lunyi.muchu_radial").withStyle(ChatFormatting.WHITE))
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.yaori.passive").withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static boolean hasStoredLootingAtLeast(ItemStack stack, int level) {
        for (var entry : stack.getTagEnchantments().entrySet()) {
            if (entry.getKey().is(Enchantments.LOOTING) && entry.getIntValue() >= level) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onMeleeDamage(LivingDamageEvent.Pre event) {
        var source = event.getSource();
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof Player player
                && player.getMainHandItem().is(ModItems.YAORI.get())) {
            // Apply infinity after armor calculations so resistance cannot turn it into infinity - infinity.
            event.setNewDamage(Float.POSITIVE_INFINITY);
        }
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return new InteractionResultHolder<>(cast(player), player.getItemInHand(hand));
    }

    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return context.getPlayer() == null ? InteractionResult.PASS : cast(context.getPlayer());
    }

    @SubscribeEvent
    static void onEntityClick(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getItemStack().is(ModItems.YAORI.get())) {
            event.setCancellationResult(cast(event.getEntity()));
            event.setCanceled(true);
        }
    }

    private static InteractionResult cast(Player player) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer caster && !caster.getCooldowns().isOnCooldown(ModItems.YAORI.get())) {
            ServerLevel level = caster.serverLevel();
            caster.getCooldowns().addCooldown(ModItems.YAORI.get(), 12);
            var source = level.damageSources().playerAttack(caster);
            var targets = level.getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(RADIUS),
                    target -> caster.distanceToSqr(target) <= RADIUS * RADIUS);
            for (LivingEntity target : targets) execute(target, source, caster);
            level.playSound(null, caster.blockPosition(), SoundEvents.TRIDENT_THUNDER.value(), SoundSource.PLAYERS, 1.0F, 1.5F);
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new YaoriSlashPayload(caster.getId()));
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    static void execute(LivingEntity target, DamageSource source, Player caster) {
        if (!target.isAlive() || YaoriTargets.isProtected(target)) return;
        target.setLastHurtByPlayer(caster);
        target.setHealth(0);
        target.die(source);
        if (!target.isRemoved() && (target.isAlive() || !target.hasPose(net.minecraft.world.entity.Pose.DYING))) {
            target.remove(Entity.RemovalReason.KILLED);
        }
    }
}
