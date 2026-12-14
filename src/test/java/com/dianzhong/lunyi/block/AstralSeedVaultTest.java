package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralSeedVaultTest {

    @Test
    void sequentialFarmlandProgressionUpdatesYieldAndIntervalCorrectly() {
        AstralSeedVaultData vault = new AstralSeedVaultData();
        assertEquals(100, vault.intervalTicks());
        assertEquals(100, vault.yieldPercent());
        assertEquals(1, vault.yieldMultiplier());
        assertEquals(-1, vault.highestUnlockedTier());

        // 不能跳过前置耕地直接研究高阶耕地
        assertFalse(vault.isPrerequisiteMet(AstralSeedVaultData.TIER_PRUDENTIUM));
        assertFalse(vault.isPrerequisiteMet(AstralSeedVaultData.TIER_INSANIUM));
        assertEquals(0, vault.addResearchProgress(AstralSeedVaultData.TIER_PRUDENTIUM, 100));
        assertEquals(0, vault.addResearchProgress(AstralSeedVaultData.TIER_INSANIUM, 100));

        // 逐级投入 100 个耕地：下级 -> 初级 -> 中级 -> 高级 -> 终极 -> 究极
        int[] expectedPercents = {400, 800, 1600, 3200, 6400, 12800};
        int[] expectedIntervals = {80, 60, 40, 20, 10, 1};
        String[] expectedIds = {
                "mysticalagriculture:inferium_farmland",
                "mysticalagriculture:prudentium_farmland",
                "mysticalagriculture:tertium_farmland",
                "mysticalagriculture:imperium_farmland",
                "mysticalagriculture:supremium_farmland",
                "mysticalagradditions:insanium_farmland"
        };

        for (int tier = 0; tier < AstralSeedVaultData.TIER_COUNT; tier++) {
            assertEquals(expectedIds[tier], AstralSeedVaultData.farmlandItemId(tier));
            assertTrue(vault.isPrerequisiteMet(tier));
            // 不满 100 个不解锁
            assertEquals(99, vault.addResearchProgress(tier, 99));
            assertFalse(vault.isTierUnlocked(tier));
            if (tier + 1 < AstralSeedVaultData.TIER_COUNT) {
                assertFalse(vault.isPrerequisiteMet(tier + 1));
                assertEquals(0, vault.addResearchProgress(tier + 1, 10));
            }
            // 补满最后 1 个，超额投入不消耗
            assertEquals(1, vault.addResearchProgress(tier, 50));
            assertTrue(vault.isTierUnlocked(tier));
            assertEquals(tier, vault.highestUnlockedTier());
            assertEquals(expectedPercents[tier], vault.yieldPercent());
            assertEquals(expectedIntervals[tier], vault.intervalTicks());
        }
    }

    @Test
    void seedsStackInfinitelyAndPersistToNbt() {
        AstralSeedVaultData vault = new AstralSeedVaultData();
        vault.addSeed("mysticalagriculture:diamond_seeds", "mysticalagriculture:diamond_essence", "钻石种子",
                500_000_000_000L);
        vault.addSeed("mysticalagriculture:diamond_seeds", "mysticalagriculture:diamond_essence", "钻石种子",
                500_000_000_000L);
        vault.addSeed("mysticalagriculture:nether_star_seeds", "mysticalagriculture:nether_star_essence", "下界之星种子",
                64L);

        assertEquals(2, vault.seeds().size());
        assertEquals(1_000_000_000_064L, vault.totalSeedCount());
        assertEquals(1_000_000_000_000L, vault.getSeed("mysticalagriculture:diamond_seeds").count);

        assertEquals(10L, vault.removeSeed("mysticalagriculture:nether_star_seeds", 10L));
        assertEquals(54L, vault.getSeed("mysticalagriculture:nether_star_seeds").count);
        assertEquals(54L, vault.removeSeed("mysticalagriculture:nether_star_seeds", 0L));
        assertNull(vault.getSeed("mysticalagriculture:nether_star_seeds"));

        vault.addResearchProgress(AstralSeedVaultData.TIER_INFERIUM, 100);
        vault.addResearchProgress(AstralSeedVaultData.TIER_PRUDENTIUM, 100);
        vault.addResearchProgress(AstralSeedVaultData.TIER_TERTIUM, 45);

        CompoundTag saved = new CompoundTag();
        vault.save(saved);

        AstralSeedVaultData restored = new AstralSeedVaultData();
        restored.load(saved);
        assertEquals(60, restored.intervalTicks());
        assertEquals(800, restored.yieldPercent());
        assertEquals(AstralSeedVaultData.TIER_PRUDENTIUM, restored.highestUnlockedTier());
        assertEquals(45, restored.researchProgress(AstralSeedVaultData.TIER_TERTIUM));
        assertEquals(1_000_000_000_000L, restored.totalSeedCount());
        assertEquals("mysticalagriculture:diamond_essence",
                restored.getSeed("mysticalagriculture:diamond_seeds").essenceItemId);
    }

    @Test
    void menuSwitchesBetweenBeeAndSeedSubTabsAndRespectsModAvailability() {
        var pos = new BlockPos(2, 64, 2);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 0);
        data.set(HolographicCoreMenu.DATA_MA_LOADED, 1);

        var menu = new HolographicCoreMenu(11, inventory, pos, null, data);
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        // 仅加载神秘农业时：生物页与研究页自动落到种子子模块
        assertTrue(menu.isAnyBiologyModAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.isSeedVaultSubTabActive());
        assertFalse(menu.isBeeHiveSubTabActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.SEED_INPUT_SLOT_INDEX).isActive());
        assertFalse(menu.getSlot(72).isActive());
        assertFalse(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_BEES));

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertTrue(menu.isSeedResearchTabActive());
        assertFalse(menu.isBeeResearchTabActive());

        // 双模组同时加载时：允许在蜂箱/种子库、蜜蜂研究/种子研究之间自由切换
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 1);
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_BEES));
        assertTrue(menu.isBeeResearchTabActive());
        assertFalse(menu.isSeedResearchTabActive());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_SEEDS));
        assertTrue(menu.isSeedResearchTabActive());

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_BEES));
        assertTrue(menu.isBeeHiveSubTabActive());
        assertTrue(menu.getSlot(72).isActive());
        assertFalse(menu.getSlot(HolographicCoreMenu.SEED_INPUT_SLOT_INDEX).isActive());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_SEEDS));
        assertTrue(menu.isSeedVaultSubTabActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.SEED_INPUT_SLOT_INDEX).isActive());
        assertFalse(menu.getSlot(72).isActive());
    }
}
