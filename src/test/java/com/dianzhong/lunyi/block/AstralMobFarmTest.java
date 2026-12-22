package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.mobs.MobEggLootBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralMobFarmTest {

    @Test
    void sequentialVanillaResearchUpgradesYieldAndIntervalAndEnforcesOrder() {
        AstralMobFarmData data = new AstralMobFarmData();
        assertEquals(100, data.intervalTicks());
        assertEquals(1, data.yieldMultiplier());
        assertEquals(-1, data.highestUnlockedTier());

        assertFalse(data.isPrerequisiteMet(AstralMobFarmData.TIER_ENDER_EYE));
        assertEquals(0, data.addResearchProgress(AstralMobFarmData.TIER_ENDER_EYE, 100));

        String[] expectedIds = {
                "minecraft:soul_sand",
                "minecraft:ender_eye",
                "minecraft:wither_skeleton_skull",
                "minecraft:nether_star"
        };
        int[] expectedYields = {25, 50, 75, 100};
        int[] expectedIntervals = {75, 50, 25, 1};

        for (int tier = 0; tier < AstralMobFarmData.TIER_COUNT; tier++) {
            assertEquals(expectedIds[tier], AstralMobFarmData.researchItemId(tier));
            assertEquals(100, AstralMobFarmData.researchMax(tier));
            assertTrue(data.isPrerequisiteMet(tier));
            assertEquals(99, data.addResearchProgress(tier, 99));
            assertFalse(data.isTierUnlocked(tier));
            assertEquals(1, data.addResearchProgress(tier, 50));
            assertTrue(data.isTierUnlocked(tier));
            assertEquals(tier, data.highestUnlockedTier());
            assertEquals(expectedYields[tier], data.yieldMultiplier());
            assertEquals(expectedIntervals[tier], data.intervalTicks());
        }
    }

    @Test
    void eggsCapAt1000PerTypePersistAndParseSpawnEggs() {
        AstralMobFarmData data = new AstralMobFarmData();
        assertEquals(600, data.addMob("minecraft:zombie_spawn_egg", "minecraft:zombie", "僵尸", 600));
        assertEquals(400, data.addMob("minecraft:zombie_spawn_egg", "minecraft:zombie", "僵尸", 600));
        assertEquals(0, data.addMob("minecraft:zombie_spawn_egg", "minecraft:zombie", "僵尸", 1));
        assertEquals(1000, data.getMob("minecraft:zombie_spawn_egg").count);

        assertEquals(5, data.addMob("minecraft:wither_spawn_egg", "minecraft:wither", "凋灵", 5));
        assertEquals(1005L, data.totalEggCount());
        assertEquals(2, data.removeMob("minecraft:wither_spawn_egg", 2));
        assertEquals(3, data.getMob("minecraft:wither_spawn_egg").count);

        data.addResearchProgress(AstralMobFarmData.TIER_SOUL_SAND, 100);
        CompoundTag saved = new CompoundTag();
        data.save(saved);

        AstralMobFarmData restored = new AstralMobFarmData();
        restored.load(saved);
        assertEquals(25, restored.yieldMultiplier());
        assertEquals(75, restored.intervalTicks());
        assertEquals(1000, restored.getMob("minecraft:zombie_spawn_egg").count);
        assertEquals(3, restored.getMob("minecraft:wither_spawn_egg").count);

        var parsed = MobEggLootBridge.parseEgg(new ItemStack(Items.BLAZE_SPAWN_EGG));
        assertNotNull(parsed);
        assertEquals("minecraft:blaze_spawn_egg", parsed.eggItemId());
        assertEquals("minecraft:blaze", parsed.entityTypeId());
        assertNull(MobEggLootBridge.parseEgg(new ItemStack(Items.DIAMOND)));
    }

    @Test
    void menuActivatesMobTabAndProjectorTicksWithMysteryCore() {
        var pos = new BlockPos(4, 64, 4);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);

        var menu = new HolographicCoreMenu(31, inventory, pos, null, data);
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_MOBS));
        assertTrue(menu.isMobFarmSubTabActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.MOB_INPUT_SLOT_INDEX).isActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.MOB_CORE_SLOT).isActive());

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_MOBS));
        assertTrue(menu.isMobResearchTabActive());

        var block = ModBlocks.ASTRAL_PROJECTOR.get();
        var projector = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

        projector.getMobFarm().addMob("minecraft:wither_spawn_egg", "minecraft:wither", "凋灵", 2);
        for (int t = 0; t < AstralMobFarmData.TIER_COUNT; t++) {
            projector.getMobFarm().addResearchProgress(t, 100);
        }
        projector.mysteryCores.setItem(HolographicCoreMenu.CORE_SLOT_MOBS, new ItemStack(ModItems.MYSTERY_CORE.get()));
        assertEquals(1_000_000, projector.mobFarmYield());

        CompoundTag saved = new CompoundTag();
        projector.saveAdditional(saved, registries);
        var copy = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        copy.loadAdditional(saved, registries);
        assertEquals(1_000_000, copy.mobFarmYield());
        assertEquals(1, copy.getMobFarm().intervalTicks());

        var serverLevel = mock(ServerLevel.class);
        var core = mock(HolographicCoreBlock.Core.class);
        var bridge = new Object();
        when(serverLevel.isLoaded(any())).thenReturn(true);
        when(serverLevel.getBlockEntity(any())).thenReturn(core);
        when(core.aeNodeBridge()).thenReturn(bridge);

        try (var ae = mockStatic(Ae2Compat.class);
             var mobs = mockStatic(MobEggLootBridge.class)) {
            ae.when(() -> Ae2Compat.isHolographicCoreOnline(bridge)).thenReturn(true);
            var star = new ItemStack(Items.NETHER_STAR);
            mobs.when(() -> MobEggLootBridge.computeCycleOutputs(eq(serverLevel), any(), eq(1_000_000L)))
                    .thenReturn(List.of(new MobEggLootBridge.ProducedItem(star, 2_000_000L)));

            copy.tickMobFarm(serverLevel, copy.getBlockPos(), Direction.NORTH);
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(bridge, star, 2_000_000L), times(1));
        }
    }
}
