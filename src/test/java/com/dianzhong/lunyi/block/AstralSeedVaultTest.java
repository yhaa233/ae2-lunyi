package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.compat.seeds.GrowableSeedBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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

        String[] expectedFallbackIds = {
                "minecraft:grass_block",
                "minecraft:dirt",
                "minecraft:amethyst_block",
                "minecraft:moss_block",
                "minecraft:bone_block",
                "minecraft:hay_block"
        };

        for (int tier = 0; tier < AstralSeedVaultData.TIER_COUNT; tier++) {
            assertEquals(expectedIds[tier], AstralSeedVaultData.farmlandItemId(tier, true));
            assertEquals(expectedFallbackIds[tier], AstralSeedVaultData.farmlandItemId(tier, false));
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
    void seedsStackUpTo1000PerTypeAndPersistToNbt() {
        AstralSeedVaultData vault = new AstralSeedVaultData();
        assertEquals(600L, vault.addSeed("mysticalagriculture:diamond_seeds", "mysticalagriculture:diamond_essence", "钻石种子",
                600L));
        assertEquals(400L, vault.addSeed("mysticalagriculture:diamond_seeds", "mysticalagriculture:diamond_essence", "钻石种子",
                500L));
        assertEquals(0L, vault.addSeed("mysticalagriculture:diamond_seeds", "mysticalagriculture:diamond_essence", "钻石种子",
                10L));
        assertEquals(64L, vault.addSeed("mysticalagriculture:nether_star_seeds", "mysticalagriculture:nether_star_essence", "下界之星种子",
                64L));

        assertEquals(2, vault.seeds().size());
        assertEquals(1064L, vault.totalSeedCount());
        assertEquals(1000L, vault.getSeed("mysticalagriculture:diamond_seeds").count);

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
        assertEquals(1000L, restored.totalSeedCount());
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

    @Test
    void outputSeedTogglePersistsPreservesUserChoiceAndLegacyNbtDefaultsFalse() {
        AstralSeedVaultData vault = new AstralSeedVaultData();
        vault.addSeed("minecraft:wheat_seeds", "minecraft:wheat", "小麦种子", 10L, true);
        assertTrue(vault.getSeed("minecraft:wheat_seeds").outputSeed);

        int revBefore = vault.revision();
        assertTrue(vault.toggleOutputSeed("minecraft:wheat_seeds"));
        assertFalse(vault.getSeed("minecraft:wheat_seeds").outputSeed);
        assertEquals(revBefore + 1, vault.revision());

        // 重复 addSeed 累加数量不得覆盖玩家已切换好的 outputSeed 状态
        vault.addSeed("minecraft:wheat_seeds", "minecraft:wheat", "小麦种子", 5L, true);
        assertEquals(15L, vault.getSeed("minecraft:wheat_seeds").count);
        assertFalse(vault.getSeed("minecraft:wheat_seeds").outputSeed);

        // 切回 true 并验证 NBT 持久化
        assertTrue(vault.toggleOutputSeed("minecraft:wheat_seeds"));
        CompoundTag saved = new CompoundTag();
        vault.save(saved);
        AstralSeedVaultData restored = new AstralSeedVaultData();
        restored.load(saved);
        assertTrue(restored.getSeed("minecraft:wheat_seeds").outputSeed);

        // 模拟 1.3.2 旧存档（不含 output_seed 字段）-> 缺省回退为 false
        CompoundTag legacyRoot = new CompoundTag();
        ListTag legacySeeds = new ListTag();
        CompoundTag legacyEntry = new CompoundTag();
        legacyEntry.putString("seedId", "mysticalagriculture:iron_seeds");
        legacyEntry.putString("essenceId", "mysticalagriculture:iron_essence");
        legacyEntry.putString("name", "铁种子");
        legacyEntry.putLong("count", 8L);
        legacySeeds.add(legacyEntry);
        legacyRoot.put("seeds", legacySeeds);
        CompoundTag legacyParent = new CompoundTag();
        legacyParent.put("astralSeedVault", legacyRoot);

        AstralSeedVaultData fromLegacy = new AstralSeedVaultData();
        fromLegacy.load(legacyParent);
        assertNotNull(fromLegacy.getSeed("mysticalagriculture:iron_seeds"));
        assertFalse(fromLegacy.getSeed("mysticalagriculture:iron_seeds").outputSeed);
    }

    @Test
    void seedVaultAndResearchRemainAlwaysOpenWithoutMysticalAgriculture() {
        var pos = new BlockPos(2, 64, 2);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 0);
        data.set(HolographicCoreMenu.DATA_MA_LOADED, 0);

        var menu = new HolographicCoreMenu(12, inventory, pos, null, data);
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        // 无神秘农业时：「产线」页与种子库子页签可用
        assertTrue(menu.isAnyBiologyModAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.isSeedVaultSubTabActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.SEED_INPUT_SLOT_INDEX).isActive());

        // 种子研究同样常开放（自动使用原版方块平替）
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertTrue(menu.isSeedResearchTabActive());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_SEEDS));
        assertTrue(menu.isSeedResearchTabActive());
    }

    @Test
    void growableSeedBridgeRecognizesVanillaGrowablesAndRejectsNonGrowables() {
        // 接受小麦种子、橡木树苗、南瓜种子、胡萝卜、甘蔗、下界疣
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.WHEAT_SEEDS)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.OAK_SAPLING)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.PUMPKIN_SEEDS)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.CARROT)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.POTATO)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.SUGAR_CANE)));
        assertTrue(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.NETHER_WART)));

        // 拒绝非可生长物
        assertFalse(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.COBBLESTONE)));
        assertFalse(GrowableSeedBridge.isAcceptableSeed(new ItemStack(Items.DIAMOND_SWORD)));
        assertFalse(GrowableSeedBridge.isAcceptableSeed(ItemStack.EMPTY));

        // 校验静态解析：小麦种子 -> 主产物小麦 + 可开关种子自产
        var wheat = GrowableSeedBridge.parseGrowable(null, new ItemStack(Items.WHEAT_SEEDS));
        assertNotNull(wheat);
        assertEquals("minecraft:wheat", wheat.primaryItemId());
        assertTrue(wheat.selfToggleable());
        assertTrue(wheat.defaultOutputSeed());

        // 校验静态解析：橡木树苗 -> 主产物橡木原木 + 可开关树苗自产
        var oak = GrowableSeedBridge.parseGrowable(null, new ItemStack(Items.OAK_SAPLING));
        assertNotNull(oak);
        assertEquals("minecraft:oak_log", oak.primaryItemId());
        assertTrue(oak.selfToggleable());
        assertTrue(oak.defaultOutputSeed());

        // 校验静态解析：南瓜种子 -> 主产物南瓜 + 可开关种子自产
        var pumpkin = GrowableSeedBridge.parseGrowable(null, new ItemStack(Items.PUMPKIN_SEEDS));
        assertNotNull(pumpkin);
        assertEquals("minecraft:pumpkin", pumpkin.primaryItemId());
        assertTrue(pumpkin.selfToggleable());
        assertTrue(pumpkin.defaultOutputSeed());

        // 校验静态解析：胡萝卜/甘蔗 -> 以自身为主产物且锁定不可关闭
        var carrot = GrowableSeedBridge.parseGrowable(null, new ItemStack(Items.CARROT));
        assertNotNull(carrot);
        assertEquals("minecraft:carrot", carrot.primaryItemId());
        assertFalse(carrot.selfToggleable());

        var cane = GrowableSeedBridge.parseGrowable(null, new ItemStack(Items.SUGAR_CANE));
        assertNotNull(cane);
        assertEquals("minecraft:sugar_cane", cane.primaryItemId());
        assertFalse(cane.selfToggleable());
    }
}
