package com.dianzhong.lunyi.entity;

import com.dianzhong.lunyi.PlayerProtection;
import com.dianzhong.lunyi.registry.ModEntities;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WheelchairEntityTest {
    @Test
    void nonMeleeDamageFromSneakingPlayerDoesNotDismantleWheelchair() {
        WheelchairEntity chair = mock(WheelchairEntity.class, CALLS_REAL_METHODS);
        Level level = mock(Level.class);
        when(chair.level()).thenReturn(level);
        Player player = mock(Player.class);
        when(player.isShiftKeyDown()).thenReturn(true);
        DamageSource railgunDamage = mock(DamageSource.class);
        when(railgunDamage.getDirectEntity()).thenReturn(player);
        when(railgunDamage.is(DamageTypes.PLAYER_ATTACK)).thenReturn(false);

        assertFalse(chair.hurt(railgunDamage, 600.0F));
        verify(chair, never()).discard();
    }

    @Test
    void meleeAttackWithoutSneakDoesNotDismantleWheelchair() {
        WheelchairEntity chair = mock(WheelchairEntity.class, CALLS_REAL_METHODS);
        Level level = mock(Level.class);
        when(chair.level()).thenReturn(level);
        Player player = mock(Player.class);
        when(player.isShiftKeyDown()).thenReturn(false);
        DamageSource melee = mock(DamageSource.class);
        when(melee.getDirectEntity()).thenReturn(player);
        when(melee.is(DamageTypes.PLAYER_ATTACK)).thenReturn(true);

        assertFalse(chair.hurt(melee, 1.0F));
        verify(chair, never()).discard();
    }

    @Test
    void shiftMeleeAttackDismantlesWheelchair() throws Exception {
        Level level = mock(Level.class);
        RandomSource random = RandomSource.create();
        Field randomField = Level.class.getField("random");
        randomField.setAccessible(true);
        randomField.set(level, random);
        when(level.getRandom()).thenReturn(random);
        WheelchairEntity chair = spy(new WheelchairEntity(ModEntities.WHEELCHAIR.get(), level));
        doNothing().when(chair).ejectPassengers();
        doReturn(null).when(chair).saveWithoutId(any());
        doNothing().when(chair).discard();
        Player player = mock(Player.class);
        when(player.isShiftKeyDown()).thenReturn(true);
        when(player.getName()).thenReturn(Component.literal("tester"));
        DamageSource melee = mock(DamageSource.class);
        when(melee.getDirectEntity()).thenReturn(player);
        when(melee.is(DamageTypes.PLAYER_ATTACK)).thenReturn(true);

        assertTrue(chair.hurt(melee, 1.0F));
        verify(level).addFreshEntity(any(ItemEntity.class));
        verify(chair).discard();
    }

    @Test
    void protectionPredicateMatchesWheelchairAndItsRiderOnly() {
        WheelchairEntity chair = mock(WheelchairEntity.class);
        Player rider = mock(Player.class);
        when(rider.getVehicle()).thenReturn(chair);
        Player carrier = mock(Player.class);
        Inventory inv = mock(Inventory.class);
        when(inv.getContainerSize()).thenReturn(36);
        when(inv.getItem(anyInt())).thenReturn(ItemStack.EMPTY);
        when(inv.getItem(5)).thenReturn(new ItemStack(ModItems.YAORI.get()));
        when(carrier.getInventory()).thenReturn(inv);
        Player bystander = mock(Player.class);
        Zombie mob = mock(Zombie.class);

        assertTrue(PlayerProtection.isWheelchairOrRider(chair));
        assertTrue(PlayerProtection.isWheelchairOrRider(rider));
        assertTrue(PlayerProtection.hasYaori(carrier));
        assertTrue(PlayerProtection.isProtected(carrier));
        assertTrue(PlayerProtection.isWheelchairOrRider(carrier));
        assertFalse(PlayerProtection.isProtected(bystander));
        assertFalse(PlayerProtection.isWheelchairOrRider(bystander));
        assertFalse(PlayerProtection.isWheelchairOrRider(mob));
        assertFalse(PlayerProtection.isWheelchairOrRider(null));
    }

    @Test
    void carryingYaoriGrantsDamageImmunityHarmfulEffectBlockAndBuffs() throws Exception {
        Player carrier = mock(Player.class);
        Inventory inv = mock(Inventory.class);
        when(inv.getContainerSize()).thenReturn(36);
        when(inv.getItem(anyInt())).thenReturn(ItemStack.EMPTY);
        when(inv.getItem(0)).thenReturn(new ItemStack(ModItems.YAORI.get()));
        when(carrier.getInventory()).thenReturn(inv);

        // 1. Incoming damage canceled
        var damageEvent = new LivingIncomingDamageEvent(carrier, new DamageContainer(mock(DamageSource.class), 100.0F));
        Method onDamage = PlayerProtection.class.getDeclaredMethod("onIncomingDamage", LivingIncomingDamageEvent.class);
        onDamage.setAccessible(true);
        onDamage.invoke(null, damageEvent);
        assertTrue(damageEvent.isCanceled());

        // 2. Harmful effect rejected, beneficial effect allowed
        Method onEffect = PlayerProtection.class.getDeclaredMethod("onEffectApplicable", MobEffectEvent.Applicable.class);
        onEffect.setAccessible(true);
        var poisonEvent = new MobEffectEvent.Applicable(carrier, new MobEffectInstance(MobEffects.POISON, 100), null);
        onEffect.invoke(null, poisonEvent);
        assertEquals(MobEffectEvent.Applicable.Result.DO_NOT_APPLY, poisonEvent.getResult());

        var regenEvent = new MobEffectEvent.Applicable(carrier, new MobEffectInstance(MobEffects.REGENERATION, 100), null);
        onEffect.invoke(null, regenEvent);
        assertEquals(MobEffectEvent.Applicable.Result.DEFAULT, regenEvent.getResult());

        // 3. Clearing existing harmful effects & applying all 5 wheelchair buffs
        when(carrier.getActiveEffects()).thenReturn(List.of(
                new MobEffectInstance(MobEffects.WITHER, 100),
                new MobEffectInstance(MobEffects.NIGHT_VISION, 100)));
        PlayerProtection.clearHarmfulEffects(carrier);
        verify(carrier).removeEffect(MobEffects.WITHER);
        verify(carrier, never()).removeEffect(MobEffects.NIGHT_VISION);

        PlayerProtection.applyProtectionBuffs(carrier);
        verify(carrier, times(5)).addEffect(any(MobEffectInstance.class));
    }
}
