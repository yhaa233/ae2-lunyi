package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class YaoriSwordTest {
    @Test void eclipseOnlyExecutesEligibleLivingTargetsWithinItsSphere() {
        var caster = mock(ServerPlayer.class);
        var level = mock(ServerLevel.class);
        var sources = mock(DamageSources.class);
        var damage = mock(DamageSource.class);
        var cooldowns = new ItemCooldowns();
        when(caster.getCooldowns()).thenReturn(cooldowns);
        when(caster.getBoundingBox()).thenReturn(new AABB(0, 0, 0, 1, 2, 1));
        when(caster.level()).thenReturn(level);
        when(caster.serverLevel()).thenReturn(level);
        when(level.damageSources()).thenReturn(sources);
        when(sources.playerAttack(caster)).thenReturn(damage);
        var wolf = mock(Wolf.class);
        when(wolf.getOwnerUUID()).thenReturn(UUID.randomUUID());
        var rider = mock(Player.class);
        var chair = mock(WheelchairEntity.class);
        var immune = mock(Zombie.class);
        var outside = mock(Zombie.class);
        var wild = mock(Wolf.class);
        List<LivingEntity> entities = List.of(rider, wolf, chair, immune, wild, outside);
        for (var entity : entities) when(entity.isAlive()).thenReturn(true);
        when(caster.distanceToSqr(immune)).thenReturn(1024.0);
        when(caster.distanceToSqr(outside)).thenReturn(1025.0);
        when(level.getEntitiesOfClass(eq(LivingEntity.class), any(), any())).thenAnswer(call ->
                entities.stream().filter(call.<Predicate<LivingEntity>>getArgument(2)).toList());
        try (var packets = mockStatic(PacketDistributor.class)) {
            var sword = ModItems.YAORI.get();
            when(caster.getItemInHand(InteractionHand.MAIN_HAND)).thenReturn(sword.getDefaultInstance());
            sword.use(level, caster, InteractionHand.MAIN_HAND);
            sword.use(level, caster, InteractionHand.MAIN_HAND);
            assertTrue(cooldowns.isOnCooldown(sword));
            verify(immune).die(damage);
            verify(immune).remove(Entity.RemovalReason.KILLED);
            verify(wild).die(damage);
            for (var protectedTarget : List.of(rider, wolf, chair, outside)) {
                verify(protectedTarget, never()).setHealth(anyFloat());
                verify(protectedTarget, never()).remove(any());
            }
        }
    }

    @Test void onlyDirectYaoriMeleeHitsReceiveInfiniteDamage() {
        var player = mock(Player.class);
        var damage = mock(DamageSource.class);
        var event = mock(LivingDamageEvent.Pre.class);
        var stack = ModItems.YAORI.get().getDefaultInstance();
        when(player.getMainHandItem()).thenReturn(stack);
        when(event.getSource()).thenReturn(damage);
        when(damage.getDirectEntity()).thenReturn(player);
        YaoriSword.onMeleeDamage(event);
        verify(event, never()).setNewDamage(anyFloat());
        when(damage.is(DamageTypes.PLAYER_ATTACK)).thenReturn(true);
        YaoriSword.onMeleeDamage(event);
        verify(event).setNewDamage(Float.POSITIVE_INFINITY);
    }

    @Test void looting255FollowsConfigToggleForEnchantmentQueriesAndTooltip() {
        var sword = ModItems.YAORI.get();
        var stack = sword.getDefaultInstance();
        @SuppressWarnings("unchecked")
        Holder.Reference<Enchantment> looting = mock(Holder.Reference.class);
        @SuppressWarnings("unchecked")
        Holder.Reference<Enchantment> sharpness = mock(Holder.Reference.class);
        when(looting.is(Enchantments.LOOTING)).thenReturn(true);
        when(sharpness.is(Enchantments.LOOTING)).thenReturn(false);
        @SuppressWarnings("unchecked")
        HolderLookup.RegistryLookup<Enchantment> lookup = mock(HolderLookup.RegistryLookup.class);
        when(lookup.get(Enchantments.LOOTING)).thenReturn(Optional.of(looting));

        boolean previous = Config.isYaoriLootingEnabled();
        try {
            Config.YAORI_LOOTING_ENABLED.set(true);
            assertEquals(YaoriSword.LOOTING_LEVEL, stack.getEnchantmentLevel(looting));
            assertEquals(0, stack.getEnchantmentLevel(sharpness));
            assertEquals(YaoriSword.LOOTING_LEVEL, stack.getAllEnchantments(lookup).getLevel(looting));

            List<Component> enabledTooltip = new ArrayList<>();
            sword.appendHoverText(stack, Item.TooltipContext.EMPTY, enabledTooltip, TooltipFlag.NORMAL);
            assertEquals(5, enabledTooltip.size());
            assertTrue(enabledTooltip.getFirst().getString().contains("255"));

            Config.YAORI_LOOTING_ENABLED.set(false);
            assertEquals(0, stack.getEnchantmentLevel(looting));
            assertEquals(0, stack.getAllEnchantments(lookup).getLevel(looting));

            List<Component> disabledTooltip = new ArrayList<>();
            sword.appendHoverText(stack, Item.TooltipContext.EMPTY, disabledTooltip, TooltipFlag.NORMAL);
            assertEquals(4, disabledTooltip.size());

            // Per-sword radial wheel settings work independently of host config (for multiplayer players)
            YaoriSword.writeSettings(stack, new YaoriSword.Settings(true, 100));
            assertEquals(100, stack.getEnchantmentLevel(looting));
            assertEquals(100, stack.getAllEnchantments(lookup).getLevel(looting));

            YaoriSword.writeSettings(stack, new YaoriSword.Settings(false, 100));
            assertEquals(0, stack.getEnchantmentLevel(looting));
            assertEquals(100, YaoriSword.readSettings(stack).lootingLevel());

            var payload = com.dianzhong.lunyi.network.YaoriConfigPayload.of(true, new YaoriSword.Settings(true, 255));
            var buf = io.netty.buffer.Unpooled.buffer();
            try {
                com.dianzhong.lunyi.network.YaoriConfigPayload.STREAM_CODEC.encode(buf, payload);
                assertEquals(payload, com.dianzhong.lunyi.network.YaoriConfigPayload.STREAM_CODEC.decode(buf));
            } finally {
                buf.release();
            }
        } finally {
            Config.YAORI_LOOTING_ENABLED.set(previous);
        }
    }
}
