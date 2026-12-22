package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralBeehiveTest {

    @Test
    void speedUpgradesReduceIntervalDownToMinimumOneTick() {
        AstralBeehiveData hive = new AstralBeehiveData();
        assertEquals(100, hive.intervalTicks());

        // 普通速度升级最多 8 个，每个 -5t -> 降至 60t
        assertEquals(8, hive.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_1, 20));
        assertEquals(60, hive.intervalTicks());
        assertEquals(0, hive.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_1, 5));

        // 速度升级+ 叠加在普通速度上：6 个 × -10t = -60t -> 最低卡在 1t
        assertEquals(5, hive.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_2, 5));
        assertEquals(10, hive.intervalTicks());
        assertEquals(1, hive.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_2, 1));
        assertEquals(1, hive.intervalTicks());

        // 单独投入 10 个速度升级+ 也能达到最低 1t
        AstralBeehiveData hivePlusOnly = new AstralBeehiveData();
        assertEquals(10, hivePlusOnly.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_2, 15));
        assertEquals(1, hivePlusOnly.intervalTicks());
    }

    @Test
    void productivityTiersUseHighestUnlockedWithoutPrerequisites() {
        AstralBeehiveData hive = new AstralBeehiveData();
        assertEquals(1, hive.productivityMultiplier());

        // 不足 16 个不解锁
        assertEquals(15, hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_2X, 15));
        assertEquals(1, hive.productivityMultiplier());

        // 直接跳过低档解锁 6X
        assertEquals(16, hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_6X, 16));
        assertEquals(6, hive.productivityMultiplier());

        // 解锁低档不会覆盖高档
        assertEquals(1, hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_2X, 1));
        assertEquals(6, hive.productivityMultiplier());

        // 解锁 10X 取最高
        assertEquals(16, hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_10X, 16));
        assertEquals(10, hive.productivityMultiplier());
    }

    @Test
    void combBlockAndCentrifugeUnlockThresholdsAndToggleWork() {
        AstralBeehiveData hive = new AstralBeehiveData();
        assertFalse(hive.isCombBlockUnlocked());
        assertFalse(hive.isAutoCentrifugeUnlocked());
        assertFalse(hive.isAutoCentrifugeActive());

        assertEquals(16, hive.addResearchProgress(AstralBeehiveData.RESEARCH_COMB_BLOCK, 16));
        assertTrue(hive.isCombBlockUnlocked());

        // 离心机需要 100 个普通离心机
        assertEquals("productivebees:centrifuge",
                AstralBeehiveData.researchItemId(AstralBeehiveData.RESEARCH_CENTRIFUGE));
        assertEquals(99, hive.addResearchProgress(AstralBeehiveData.RESEARCH_CENTRIFUGE, 99));
        assertFalse(hive.isAutoCentrifugeUnlocked());
        assertEquals(1, hive.addResearchProgress(AstralBeehiveData.RESEARCH_CENTRIFUGE, 5));
        assertTrue(hive.isAutoCentrifugeUnlocked());
        assertTrue(hive.isAutoCentrifugeActive());

        hive.toggleAutoCentrifuge();
        assertFalse(hive.isAutoCentrifugeActive());
        hive.toggleAutoCentrifuge();
        assertTrue(hive.isAutoCentrifugeActive());
    }

    @Test
    void beesStackInfinitelyBySpeciesAndGeneAndPersistToNbt() {
        AstralBeehiveData hive = new AstralBeehiveData();
        CompoundTag nbt = new CompoundTag();
        nbt.putString("type", "productivebees:diamond");

        hive.addBee("productivebees:diamond", "productivebees:configurable_bee", 3, 500_000_000_000L, "钻石蜜蜂", nbt);
        hive.addBee("productivebees:diamond", "productivebees:configurable_bee", 3, 500_000_000_000L, "钻石蜜蜂", nbt);
        hive.addBee("productivebees:diamond", "productivebees:configurable_bee", 0, 2L, "钻石蜜蜂", nbt);

        assertEquals(2, hive.bees().size());
        assertEquals(1_000_000_000_002L, hive.totalBeeCount());
        assertEquals(1_000_000_000_000L, hive.getBee("productivebees:diamond|3").count);

        assertEquals(1L, hive.removeBee("productivebees:diamond|0", 1L));
        assertEquals(1L, hive.getBee("productivebees:diamond|0").count);
        assertEquals(1L, hive.removeBee("productivebees:diamond|0", 0L));
        assertNull(hive.getBee("productivebees:diamond|0"));

        hive.addResearchProgress(AstralBeehiveData.RESEARCH_SPEED_1, 8);
        hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_4X, 16);
        hive.flowers().add(new ItemStack(Items.DIAMOND_BLOCK));

        CompoundTag saved = new CompoundTag();
        hive.save(saved, RegistryAccess.EMPTY);

        AstralBeehiveData restored = new AstralBeehiveData();
        restored.load(saved, RegistryAccess.EMPTY);
        assertEquals(60, restored.intervalTicks());
        assertEquals(4, restored.productivityMultiplier());
        assertEquals(1_000_000_000_000L, restored.totalBeeCount());
        assertEquals(1, restored.flowers().size());
        assertTrue(restored.flowers().getFirst().is(Items.DIAMOND_BLOCK));
    }

    @Test
    void biologyTabIsBlockedWhenProductiveBeesNotLoaded() {
        var pos = new BlockPos(1, 64, 1);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 0);

        var menu = new HolographicCoreMenu(9, inventory, pos, null, data);
        assertFalse(menu.isProductiveBeesAvailable());

        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        // 未加载丰产蜜蜂时：产线页可用（默认落到通用星渊种子库），但蜂箱子页签与蜂箱研究被屏蔽
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertEquals(HolographicCoreMenu.TAB_BIOLOGY, menu.activeTab());
        assertTrue(menu.isBiologyTabActive());
        assertTrue(menu.isSeedVaultSubTabActive());
        assertFalse(menu.isBeeHiveSubTabActive());
        assertFalse(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_BEES));
        assertFalse(menu.getSlot(72).isActive());

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertFalse(menu.isBeeResearchTabActive());

        // 加载丰产蜜蜂后允许切入蜂箱子页签与蜂箱研究页
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 1);
        assertTrue(menu.isProductiveBeesAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_BEES));
        assertEquals(HolographicCoreMenu.TAB_BIOLOGY, menu.activeTab());
        assertTrue(menu.isBiologyTabActive());
        assertTrue(menu.isBeeHiveSubTabActive());
        assertTrue(menu.getSlot(72).isActive());
        assertTrue(menu.getSlot(73).isActive());
    }

    @Test
    void productivityGeneMatchesProductiveBeesScalingFormula() {
        // 基础产出为 1 时：普通=1×、中=2×、高=3×、极高=4×
        assertEquals(1, ProductiveBeesHiveBridge.applyProductivityGene(1, 0));
        assertEquals(2, ProductiveBeesHiveBridge.applyProductivityGene(1, 1));
        assertEquals(3, ProductiveBeesHiveBridge.applyProductivityGene(1, 2));
        assertEquals(4, ProductiveBeesHiveBridge.applyProductivityGene(1, 3));

        // 基础产出 > 1 时按 AdvancedBeehiveBlockEntity 原版公式叠加
        assertEquals(2, ProductiveBeesHiveBridge.applyProductivityGene(2, 0));
        assertEquals(5, ProductiveBeesHiveBridge.applyProductivityGene(2, 1));
        assertEquals(6, ProductiveBeesHiveBridge.applyProductivityGene(2, 2));
        assertEquals(6, ProductiveBeesHiveBridge.applyProductivityGene(2, 3));
    }
}
