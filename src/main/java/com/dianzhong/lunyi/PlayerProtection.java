package com.dianzhong.lunyi;

import com.dianzhong.lunyi.compat.curios.CuriosCompat;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 坐在轮椅上或物品栏内持有「曜日」的玩家同样无敌：
 * <ul>
 *   <li>进入伤害结算之前直接取消；</li>
 *   <li>持续刷新轮椅同款增益，并免疫/清除所有负面药水效果；</li>
 *   <li>同时豁免混沌守卫激光与电磁炮选靶。</li>
 * </ul>
 */
@EventBusSubscriber(modid = ae2lunyi.MODID)
public final class PlayerProtection {
    public static final ResourceLocation RELIC_FLIGHT_MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "relic_flight");

    private PlayerProtection() {}

    public static boolean isRidingWheelchair(Player player) {
        return player.getVehicle() instanceof WheelchairEntity;
    }

    public static boolean hasYaori(Player player) {
        return ModItems.YAORI.isBound() && carriesItem(player, ModItems.YAORI.get());
    }

    public static boolean hasMuchu(Player player) {
        return ModItems.MUCHU.isBound() && carriesItem(player, ModItems.MUCHU.get());
    }

    public static boolean hasGoldenScepter(Player player) {
        return ModItems.GOLDEN_SCEPTER.isBound() && carriesItem(player, ModItems.GOLDEN_SCEPTER.get());
    }

    /** 物品栏、头部装备栏或 Curios 饰品栏内佩戴/持有轮椅强化版 yhaa233 玩偶。 */
    public static boolean hasWheelchairDoll(Player player) {
        if (!ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.isBound()) {
            return false;
        }
        Item doll = ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.get();
        return carriesItem(player, doll) || CuriosCompat.hasEquipped(player, doll);
    }

    public static boolean hasProtectiveRelic(Player player) {
        return hasYaori(player) || hasMuchu(player) || hasGoldenScepter(player) || hasWheelchairDoll(player);
    }

    private static boolean carriesItem(Player player, Item item) {
        Inventory inventory = player.getInventory();
        if (inventory != null) {
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                if (inventory.getItem(i).is(item)) {
                    return true;
                }
            }
        }
        return player.containerMenu != null && player.containerMenu.getCarried().is(item);
    }

    public static boolean isProtected(Player player) {
        return isRidingWheelchair(player) || hasProtectiveRelic(player);
    }

    public static boolean isWheelchairOrRider(Entity entity) {
        return entity instanceof WheelchairEntity
                || (entity instanceof Player player && isProtected(player));
    }

    /** 清除玩家身上的所有负面效果。 */
    public static void clearHarmfulEffects(Player player) {
        List<Holder<MobEffect>> harmful = null;
        for (MobEffectInstance instance : player.getActiveEffects()) {
            if (instance.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                if (harmful == null) {
                    harmful = new ArrayList<>(2);
                }
                harmful.add(instance.getEffect());
            }
        }
        if (harmful != null) {
            for (Holder<MobEffect> holder : harmful) {
                player.removeEffect(holder);
            }
        }
    }

    /** 施加轮椅同款常驻增益：抗性提升/生命恢复/抗火/饱和（255 级）+ 夜视（1 分钟）。 */
    public static void applyProtectionBuffs(Player player) {
        player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,
                WheelchairEntity.EFFECT_DURATION_TICKS, WheelchairEntity.EFFECT_AMPLIFIER,
                false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION,
                WheelchairEntity.EFFECT_DURATION_TICKS, WheelchairEntity.EFFECT_AMPLIFIER,
                false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,
                WheelchairEntity.EFFECT_DURATION_TICKS, WheelchairEntity.EFFECT_AMPLIFIER,
                false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.SATURATION,
                WheelchairEntity.EFFECT_DURATION_TICKS, WheelchairEntity.EFFECT_AMPLIFIER,
                false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,
                WheelchairEntity.NIGHT_VISION_DURATION_TICKS, 0,
                false, false, true));
    }

    @SubscribeEvent
    static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player player && isProtected(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof Player player
                && Config.RIDER_IMMUNE_HARMFUL.get()
                && isProtected(player)) {
            MobEffectInstance effect = event.getEffectInstance();
            if (effect != null && effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
            }
        }
    }

    /** 持有曜日或暮初时赋予创造飞行能力，离身时安全撤回且不影响创造模式或其它飞行模组。 */
    public static void syncFlight(Player player) {
        AttributeInstance flight = player.getAttribute(NeoForgeMod.CREATIVE_FLIGHT);
        if (flight == null) return;
        if (hasProtectiveRelic(player)) {
            if (!flight.hasModifier(RELIC_FLIGHT_MODIFIER_ID)) {
                flight.addTransientModifier(new AttributeModifier(
                        RELIC_FLIGHT_MODIFIER_ID, 1.0D, AttributeModifier.Operation.ADD_VALUE));
            }
        } else if (flight.hasModifier(RELIC_FLIGHT_MODIFIER_ID)) {
            flight.removeModifier(RELIC_FLIGHT_MODIFIER_ID);
            if (!player.mayFly() && player.getAbilities().flying) {
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
        }
    }

    @SubscribeEvent
    static void onPlayerTick(PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        if (player.level().isClientSide()) {
            return;
        }
        syncFlight(player);
        if (isRidingWheelchair(player) || !hasProtectiveRelic(player)) {
            return;
        }
        if (Config.RIDER_IMMUNE_HARMFUL.get()) {
            clearHarmfulEffects(player);
        }
        if (player.tickCount % WheelchairEntity.EFFECT_REFRESH_INTERVAL == 0) {
            applyProtectionBuffs(player);
        }
    }
}
