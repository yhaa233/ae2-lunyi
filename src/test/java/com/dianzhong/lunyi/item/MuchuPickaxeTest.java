package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.PlayerProtection;
import com.dianzhong.lunyi.network.MuchuConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MuchuPickaxeTest {
    @Test
    void settingsPersistAndApplyDynamicEnchantments() {
        var stack = ModItems.MUCHU.get().getDefaultInstance();
        @SuppressWarnings("unchecked")
        Holder.Reference<Enchantment> silk = mock(Holder.Reference.class);
        @SuppressWarnings("unchecked")
        Holder.Reference<Enchantment> fortune = mock(Holder.Reference.class);
        @SuppressWarnings("unchecked")
        Holder.Reference<Enchantment> efficiency = mock(Holder.Reference.class);
        when(silk.is(Enchantments.SILK_TOUCH)).thenReturn(true);
        when(fortune.is(Enchantments.FORTUNE)).thenReturn(true);
        when(efficiency.is(Enchantments.EFFICIENCY)).thenReturn(true);
        @SuppressWarnings("unchecked")
        HolderLookup.RegistryLookup<Enchantment> lookup = mock(HolderLookup.RegistryLookup.class);
        when(lookup.get(Enchantments.SILK_TOUCH)).thenReturn(Optional.of(silk));
        when(lookup.get(Enchantments.FORTUNE)).thenReturn(Optional.of(fortune));
        when(lookup.get(Enchantments.EFFICIENCY)).thenReturn(Optional.of(efficiency));

        assertEquals(0, stack.getEnchantmentLevel(silk));
        assertEquals(0, stack.getEnchantmentLevel(fortune));
        assertEquals(0, stack.getEnchantmentLevel(efficiency));

        var settings = MuchuPickaxe.Settings.DEFAULT
                .withFortuneLevel(999)
                .withFortuneEnabled(true)
                .withEfficiencyLevel(255)
                .withEfficiencyEnabled(true);
        MuchuPickaxe.writeSettings(stack, settings);
        assertEquals(255, MuchuPickaxe.readSettings(stack).fortuneLevel());
        assertEquals(0, stack.getEnchantmentLevel(silk));
        assertEquals(255, stack.getEnchantmentLevel(fortune));
        assertEquals(255, stack.getEnchantmentLevel(efficiency));
        var all = stack.getAllEnchantments(lookup);
        assertEquals(0, all.getLevel(silk));
        assertEquals(255, all.getLevel(fortune));
        assertEquals(255, all.getLevel(efficiency));

        MuchuPickaxe.writeSettings(stack, MuchuPickaxe.readSettings(stack).withSilkTouch(true));
        assertEquals(1, stack.getEnchantmentLevel(silk));
        assertEquals(0, stack.getEnchantmentLevel(fortune));
        assertEquals(255, MuchuPickaxe.readSettings(stack).fortuneLevel());
    }

    @Test
    void providesOneAndHalfBlockReachModifierInMainHand() {
        var stack = ModItems.MUCHU.get().getDefaultInstance();
        double reachBonus = stack.getAttributeModifiers().modifiers().stream()
                .filter(entry -> entry.attribute().equals(Attributes.BLOCK_INTERACTION_RANGE)
                        && entry.slot() == EquipmentSlotGroup.MAINHAND
                        && entry.modifier().operation() == AttributeModifier.Operation.ADD_VALUE)
                .mapToDouble(entry -> entry.modifier().amount())
                .sum();
        assertEquals(1.5D, reachBonus, 1e-6);
    }

    @Test
    void carryingYaoriOrMuchuGrantsProtectionAndFlight() {
        for (var relic : List.of(ModItems.YAORI.get(), ModItems.MUCHU.get())) {
            Player player = mock(Player.class);
            Inventory inv = mock(Inventory.class);
            AttributeInstance flight = new AttributeInstance(NeoForgeMod.CREATIVE_FLIGHT, ignored -> {});
            Abilities abilities = new Abilities();
            when(player.getInventory()).thenReturn(inv);
            when(player.getAttribute(NeoForgeMod.CREATIVE_FLIGHT)).thenReturn(flight);
            when(player.getAbilities()).thenReturn(abilities);
            when(inv.getContainerSize()).thenReturn(1);
            when(inv.getItem(0)).thenReturn(relic.getDefaultInstance());

            assertTrue(PlayerProtection.isProtected(player));
            PlayerProtection.syncFlight(player);
            assertTrue(flight.hasModifier(PlayerProtection.RELIC_FLIGHT_MODIFIER_ID));
            assertEquals(1.0D, flight.getValue(), 1e-6);

            // Dropping the relic revokes flight safely
            when(inv.getItem(0)).thenReturn(ItemStack.EMPTY);
            abilities.flying = true;
            PlayerProtection.syncFlight(player);
            assertFalse(flight.hasModifier(PlayerProtection.RELIC_FLIGHT_MODIFIER_ID));
            assertFalse(abilities.flying);
        }
    }

    @Test
    void omniToolToggleEnablesShovelHoeAndShearsAbilitiesAndSpeed() {
        var swordPick = ModItems.MUCHU.get();
        var stack = swordPick.getDefaultInstance();

        // Off by default: pickaxe only
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.PICKAXE_DIG));
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.AXE_STRIP));
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.SHOVEL_FLATTEN));
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.HOE_TILL));
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.SHEARS_HARVEST));

        // On: axe, shovel, hoe, and shears all enabled
        MuchuPickaxe.writeSettings(stack, MuchuPickaxe.Settings.DEFAULT.withOmniTool(true));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.AXE_STRIP));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.AXE_SCRAPE));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.SHOVEL_FLATTEN));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.HOE_TILL));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.SHEARS_HARVEST));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.SHEARS_CARVE));
        assertTrue(swordPick.getDestroySpeed(stack, Blocks.COBWEB.defaultBlockState()) >= 15.0F);
        var axeBlock = mock(net.minecraft.world.level.block.state.BlockState.class);
        when(axeBlock.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE)).thenReturn(true);
        var shovelBlock = mock(net.minecraft.world.level.block.state.BlockState.class);
        when(shovelBlock.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL)).thenReturn(true);
        var hoeBlock = mock(net.minecraft.world.level.block.state.BlockState.class);
        when(hoeBlock.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_HOE)).thenReturn(true);
        assertTrue(swordPick.getDestroySpeed(stack, axeBlock) >= 9.0F);
        assertTrue(swordPick.getDestroySpeed(stack, shovelBlock) >= 9.0F);
        assertTrue(swordPick.getDestroySpeed(stack, hoeBlock) >= 9.0F);

        // Individual sub-toggles: turn off Axe and Hoe independently while keeping Shovel and Shears on
        var partial = MuchuPickaxe.readSettings(stack).withAxeEnabled(false).withHoeEnabled(false);
        MuchuPickaxe.writeSettings(stack, partial);
        assertEquals(2, MuchuPickaxe.readSettings(stack).activeOmniCount());
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.AXE_STRIP));
        assertFalse(swordPick.canPerformAction(stack, ItemAbilities.HOE_TILL));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.SHOVEL_FLATTEN));
        assertTrue(swordPick.canPerformAction(stack, ItemAbilities.SHEARS_HARVEST));

        // Turning off the remaining two automatically turns omniTool off; turning omniTool back on restores all 4
        var allOff = partial.withShovelEnabled(false).withShearsEnabled(false);
        assertFalse(allOff.omniTool());
        assertEquals(0, allOff.activeOmniCount());
        var restored = allOff.withOmniTool(true);
        assertTrue(restored.omniTool());
        assertEquals(4, restored.activeOmniCount());

        assertTrue(swordPick.getDestroySpeed(stack, Blocks.REINFORCED_DEEPSLATE.defaultBlockState()) >= 9.0F);
        assertTrue(swordPick.isCorrectToolForDrops(stack, Blocks.BEDROCK.defaultBlockState()));
        assertTrue(swordPick.isCorrectToolForDrops(stack, Blocks.END_PORTAL_FRAME.defaultBlockState()));
        assertTrue(swordPick.isCorrectToolForDrops(stack, Blocks.REINFORCED_DEEPSLATE.defaultBlockState()));
    }

    @Test
    void specialUnbreakableBlocksDropWhenMinedWithMuchu() {
        var tool = ModItems.MUCHU.get().getDefaultInstance();
        ServerLevel level = mock(ServerLevel.class);
        when(level.getRandom()).thenReturn(RandomSource.create(1L));
        List<ItemEntity> drops = new ArrayList<>();
        var event = new BlockDropsEvent(level, BlockPos.ZERO, Blocks.REINFORCED_DEEPSLATE.defaultBlockState(),
                null, drops, null, tool);
        MuchuPickaxe.onBlockDrops(event);
        assertEquals(1, drops.size());
        assertEquals(Items.REINFORCED_DEEPSLATE, drops.getFirst().getItem().getItem());
    }

    @Test
    void forceMineWithNbtSavesBlockEntityBeforeRemovingBlock() {
        var tool = ModItems.MUCHU.get().getDefaultInstance();
        MuchuPickaxe.writeSettings(tool, MuchuPickaxe.Settings.DEFAULT.withSilkTouch(true));

        ServerPlayer player = mock(ServerPlayer.class);
        ServerLevel level = mock(ServerLevel.class);
        BlockEntity chestBe = mock(BlockEntity.class);
        BlockPos pos = new BlockPos(2, 64, 3);
        when(player.getMainHandItem()).thenReturn(tool);
        when(player.canInteractWithBlock(pos, 1.5D)).thenReturn(true);
        when(player.serverLevel()).thenReturn(level);
        when(level.isLoaded(pos)).thenReturn(true);
        when(level.getBlockState(pos)).thenReturn(Blocks.CHEST.defaultBlockState());
        when(level.getBlockEntity(pos)).thenReturn(chestBe);
        when(level.registryAccess()).thenReturn(RegistryAccess.EMPTY);

        try (var blockStatic = mockStatic(Block.class, CALLS_REAL_METHODS)) {
            ArgumentCaptor<ItemStack> dropCaptor = ArgumentCaptor.forClass(ItemStack.class);
            blockStatic.when(() -> Block.popResource(eq(level), eq(pos), dropCaptor.capture())).thenAnswer(i -> null);

            assertTrue(MuchuPickaxe.forceMineWithNbt(player, pos));

            var order = inOrder(chestBe, level);
            order.verify(chestBe).saveToItem(any(ItemStack.class), eq(RegistryAccess.EMPTY));
            order.verify(level).removeBlockEntity(pos);
            order.verify(level).setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            assertEquals(Items.CHEST, dropCaptor.getValue().getItem());
        }
    }

    @Test
    void autoSmeltReplacesSmeltableDropsSplitsLargeStacksAndAddsXp() {
        var tool = ModItems.MUCHU.get().getDefaultInstance();
        MuchuPickaxe.writeSettings(tool, MuchuPickaxe.Settings.DEFAULT.withAutoSmelt(true));

        ServerLevel level = mock(ServerLevel.class);
        RecipeManager manager = mock(RecipeManager.class);
        SmeltingRecipe recipe = mock(SmeltingRecipe.class);
        when(level.getRecipeManager()).thenReturn(manager);
        when(level.registryAccess()).thenReturn(RegistryAccess.EMPTY);
        when(level.getRandom()).thenReturn(RandomSource.create(1L));
        when(recipe.assemble(any(SingleRecipeInput.class), eq(RegistryAccess.EMPTY)))
                .thenReturn(new ItemStack(Items.IRON_INGOT, 1));
        when(recipe.getExperience()).thenReturn(0.7F);
        var holder = new RecipeHolder<>(ResourceLocation.parse("minecraft:iron_ingot_from_smelting_raw_iron"), recipe);
        when(manager.getRecipeFor(eq(RecipeType.SMELTING), any(SingleRecipeInput.class), eq(level)))
                .thenReturn(Optional.of(holder));

        ItemEntity drop1 = mock(ItemEntity.class);
        ItemEntity drop2 = mock(ItemEntity.class);
        when(drop1.getItem()).thenReturn(new ItemStack(Items.RAW_IRON, 64));
        when(drop2.getItem()).thenReturn(new ItemStack(Items.RAW_IRON, 36));
        List<ItemStack> updated1 = new ArrayList<>();
        List<ItemStack> updated2 = new ArrayList<>();
        doAnswer(c -> { updated1.add(c.getArgument(0)); return null; }).when(drop1).setItem(any());
        doAnswer(c -> { updated2.add(c.getArgument(0)); return null; }).when(drop2).setItem(any());

        List<ItemEntity> drops = new ArrayList<>(List.of(drop1, drop2));
        var event = new BlockDropsEvent(level, BlockPos.ZERO, Blocks.IRON_ORE.defaultBlockState(), null, drops, null, tool);
        event.setDroppedExperience(2);

        MuchuPickaxe.onBlockDrops(event);

        assertEquals(1, updated1.size());
        assertEquals(Items.IRON_INGOT, updated1.getFirst().getItem());
        assertEquals(64, updated1.getFirst().getCount());
        assertEquals(1, updated2.size());
        assertEquals(Items.IRON_INGOT, updated2.getFirst().getItem());
        assertEquals(36, updated2.getFirst().getCount());
        assertEquals(72, event.getDroppedExperience());
    }

    @Test
    void payloadRoundTripsSettingsThroughByteBuf() {
        var settings = new MuchuPickaxe.Settings(false, true, 255, true, 128, true,
                true, true, false, true, false);
        var payload = MuchuConfigPayload.of(true, settings);
        var buf = Unpooled.buffer();
        try {
            MuchuConfigPayload.STREAM_CODEC.encode(buf, payload);
            var decoded = MuchuConfigPayload.STREAM_CODEC.decode(buf);
            assertEquals(payload, decoded);
            assertEquals(settings, decoded.toSettings());
        } finally {
            buf.release();
        }
    }
}
