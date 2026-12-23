package com.dianzhong.lunyi.entity;

import com.dianzhong.lunyi.PlayerProtection;
import com.dianzhong.lunyi.registry.ModEntities;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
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
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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

    @Test
    void carryingGoldenScepterInHotbarOrInventorySuppressesHostileAggro() throws Exception {
        Player hotbarCarrier = mock(Player.class);
        Inventory hotbarInv = mock(Inventory.class);
        when(hotbarInv.getContainerSize()).thenReturn(36);
        when(hotbarInv.getItem(anyInt())).thenReturn(ItemStack.EMPTY);
        when(hotbarInv.getItem(0)).thenReturn(new ItemStack(ModItems.GOLDEN_SCEPTER.get()));
        when(hotbarCarrier.getInventory()).thenReturn(hotbarInv);

        Player bagCarrier = mock(Player.class);
        Inventory bagInv = mock(Inventory.class);
        when(bagInv.getContainerSize()).thenReturn(36);
        when(bagInv.getItem(anyInt())).thenReturn(ItemStack.EMPTY);
        when(bagInv.getItem(22)).thenReturn(new ItemStack(ModItems.GOLDEN_SCEPTER.get()));
        when(bagCarrier.getInventory()).thenReturn(bagInv);

        Player yaoriOnly = mock(Player.class);
        Inventory yaoriInv = mock(Inventory.class);
        when(yaoriInv.getContainerSize()).thenReturn(36);
        when(yaoriInv.getItem(anyInt())).thenReturn(ItemStack.EMPTY);
        when(yaoriInv.getItem(0)).thenReturn(new ItemStack(ModItems.YAORI.get()));
        when(yaoriOnly.getInventory()).thenReturn(yaoriInv);

        Player plainPlayer = mock(Player.class);

        Zombie zombie = mock(Zombie.class);
        doReturn(net.minecraft.world.entity.EntityType.ZOMBIE).when(zombie).getType();
        net.minecraft.world.entity.animal.Cow cow = mock(net.minecraft.world.entity.animal.Cow.class);
        doReturn(net.minecraft.world.entity.EntityType.COW).when(cow).getType();

        assertTrue(PlayerProtection.isHostileMob(zombie));
        assertFalse(PlayerProtection.isHostileMob(cow));
        assertFalse(PlayerProtection.isHostileMob(plainPlayer));

        assertTrue(PlayerProtection.shouldPreventHostileAggro(zombie, hotbarCarrier));
        assertTrue(PlayerProtection.shouldPreventHostileAggro(zombie, bagCarrier));
        assertFalse(PlayerProtection.shouldPreventHostileAggro(zombie, yaoriOnly));
        assertFalse(PlayerProtection.shouldPreventHostileAggro(zombie, plainPlayer));
        assertFalse(PlayerProtection.shouldPreventHostileAggro(cow, hotbarCarrier));

        Method onChangeTarget = PlayerProtection.class.getDeclaredMethod("onLivingChangeTarget", LivingChangeTargetEvent.class);
        onChangeTarget.setAccessible(true);

        var blockedEvent = new LivingChangeTargetEvent(zombie, hotbarCarrier, LivingChangeTargetEvent.LivingTargetType.MOB_TARGET);
        onChangeTarget.invoke(null, blockedEvent);
        assertTrue(blockedEvent.isCanceled());

        var bagBlockedEvent = new LivingChangeTargetEvent(zombie, bagCarrier, LivingChangeTargetEvent.LivingTargetType.MOB_TARGET);
        onChangeTarget.invoke(null, bagBlockedEvent);
        assertTrue(bagBlockedEvent.isCanceled());

        var allowedEvent = new LivingChangeTargetEvent(zombie, plainPlayer, LivingChangeTargetEvent.LivingTargetType.MOB_TARGET);
        onChangeTarget.invoke(null, allowedEvent);
        assertFalse(allowedEvent.isCanceled());
    }

    @Test
    void wheelchairFollowsPlayerOnSameDimensionTeleport() {
        ServerLevel level = mock(ServerLevel.class);
        WheelchairEntity chair = mock(WheelchairEntity.class);
        when(chair.level()).thenReturn(level);
        when(chair.isRemoved()).thenReturn(false);

        ServerPlayer player = mock(ServerPlayer.class);
        ServerGamePacketListenerImpl connection = mock(ServerGamePacketListenerImpl.class);
        player.connection = connection;
        when(player.serverLevel()).thenReturn(level);
        when(player.isRemoved()).thenReturn(false);
        when(player.isAlive()).thenReturn(true);
        when(player.getX()).thenReturn(500.0D);
        when(player.getY()).thenReturn(100.72D);
        when(player.getZ()).thenReturn(-250.0D);
        when(player.getYRot()).thenReturn(90.0F);
        when(player.startRiding(chair, true)).thenReturn(true);

        // Relative Y preserves mount offset so wheelchair doesn't drift upward on /tp ~ ~ ~
        WheelchairTeleportHelper.followPlayer(player, chair, 0.72D, true);

        verify(chair).moveTo(500.0D, 100.0D, -250.0D, 90.0F, 0.0F);
        verify(chair).setDeltaMovement(Vec3.ZERO);
        verify(chair).resetFallDistance();
        verify(player).startRiding(chair, true);
        assertInstanceOf(WheelchairVehicleSync.class, connection);
        verify((WheelchairVehicleSync) connection).ae2lunyi$syncVehiclePosition(chair);
    }

    @Test
    void wheelchairFollowsPlayerAcrossDimensions() {
        ServerLevel overworld = mock(ServerLevel.class);
        ServerLevel nether = mock(ServerLevel.class);
        WheelchairEntity oldChair = mock(WheelchairEntity.class);
        WheelchairEntity newChair = mock(WheelchairEntity.class);
        when(oldChair.level()).thenReturn(overworld);
        when(oldChair.isRemoved()).thenReturn(false);
        when(newChair.isRemoved()).thenReturn(false);
        when(oldChair.changeDimension(any(DimensionTransition.class))).thenReturn(newChair);

        ServerPlayer player = mock(ServerPlayer.class);
        ServerGamePacketListenerImpl connection = mock(ServerGamePacketListenerImpl.class);
        player.connection = connection;
        when(player.serverLevel()).thenReturn(nether);
        when(player.isRemoved()).thenReturn(false);
        when(player.isAlive()).thenReturn(true);
        when(player.getX()).thenReturn(10.0D);
        when(player.getY()).thenReturn(80.0D);
        when(player.getZ()).thenReturn(20.0D);
        when(player.getYRot()).thenReturn(180.0F);
        when(player.startRiding(newChair, true)).thenReturn(true);

        // Absolute Y places wheelchair directly on destination floor
        WheelchairTeleportHelper.followPlayer(player, oldChair, 0.72D, false);

        ArgumentCaptor<DimensionTransition> captor = ArgumentCaptor.forClass(DimensionTransition.class);
        verify(oldChair).changeDimension(captor.capture());
        DimensionTransition transition = captor.getValue();
        assertSame(nether, transition.newLevel());
        assertEquals(new Vec3(10.0D, 80.0D, 20.0D), transition.pos());
        assertEquals(180.0F, transition.yRot());
        verify(player).startRiding(newChair, true);
        verify((WheelchairVehicleSync) connection).ae2lunyi$syncVehiclePosition(newChair);
    }
}
