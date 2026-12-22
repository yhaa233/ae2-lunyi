package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.neural.HostileNeuralBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralNeuralTest {

    @Test
    void sequentialNeuralResearchUpdatesYieldAndIntervalExactTiers() {
        AstralNeuralData data = new AstralNeuralData();
        assertEquals(100, data.intervalTicks());
        assertEquals(1, data.yieldMultiplier());
        assertEquals(-1, data.highestUnlockedTier());

        // 必须按顺序解锁：不可跳过前置档位
        assertFalse(data.isPrerequisiteMet(AstralNeuralData.TIER_LOOT_FABRICATOR));
        assertFalse(data.isPrerequisiteMet(AstralNeuralData.TIER_DATA_CENTER));
        assertFalse(data.isPrerequisiteMet(AstralNeuralData.TIER_PREDICTION_MATRIX));
        assertEquals(0, data.addResearchProgress(AstralNeuralData.TIER_LOOT_FABRICATOR, 100));
        assertEquals(0, data.addResearchProgress(AstralNeuralData.TIER_PREDICTION_MATRIX, 1000));

        String[] expectedIds = {
                "hostilenetworks:sim_chamber",
                "hostilenetworks:loot_fabricator",
                "hostilenetworks:data_center",
                "hostilenetworks:prediction_matrix"
        };
        int[] expectedCosts = {100, 100, 100, 1000};
        int[] expectedYields = {25, 50, 75, 100};
        int[] expectedIntervals = {75, 50, 25, 1};

        for (int tier = 0; tier < AstralNeuralData.TIER_COUNT; tier++) {
            assertEquals(expectedIds[tier], AstralNeuralData.researchItemId(tier));
            assertEquals(expectedCosts[tier], AstralNeuralData.researchMax(tier));
            assertTrue(data.isPrerequisiteMet(tier));

            int almost = expectedCosts[tier] - 1;
            assertEquals(almost, data.addResearchProgress(tier, almost));
            assertFalse(data.isTierUnlocked(tier));
            if (tier + 1 < AstralNeuralData.TIER_COUNT) {
                assertFalse(data.isPrerequisiteMet(tier + 1));
                assertEquals(0, data.addResearchProgress(tier + 1, 10));
            }
            assertEquals(1, data.addResearchProgress(tier, 999));
            assertTrue(data.isTierUnlocked(tier));
            assertEquals(tier, data.highestUnlockedTier());
            assertEquals(expectedYields[tier], data.yieldMultiplier());
            assertEquals(expectedIntervals[tier], data.intervalTicks());
        }
    }

    @Test
    void modelsCapAt10PerTypePreservePredictionToggleOrderAndPersist() {
        AstralNeuralData data = new AstralNeuralData();
        for (int i = 0; i < AstralNeuralData.MAX_MODELS_PER_TYPE; i++) {
            assertTrue(data.addModel("hostilenetworks:zombie", "僵尸数据模型", i * 10));
        }
        // 第 11 个同种模型被拒绝，其它种模型仍可存入
        assertFalse(data.addModel("hostilenetworks:zombie", "僵尸数据模型", 1254));
        assertTrue(data.addModel("hostilenetworks:wither", "凋灵数据模型", 0));

        assertEquals(10, data.getModel("hostilenetworks:zombie").count());
        assertEquals(90, data.getModel("hostilenetworks:zombie").maxData());
        assertEquals(0, data.getModel("hostilenetworks:zombie").minData());
        assertEquals(11, data.totalModelCount());

        // 默认不产出预测产物，切换后开启且新存入同种模型不覆盖开关状态
        assertFalse(data.getModel("hostilenetworks:wither").outputPrediction);
        assertTrue(data.toggleOutputPrediction("hostilenetworks:wither"));
        assertTrue(data.getModel("hostilenetworks:wither").outputPrediction);
        assertTrue(data.addModel("hostilenetworks:wither", "凋灵数据模型", 1254));
        assertTrue(data.getModel("hostilenetworks:wither").outputPrediction);

        // 取出优先返回高数据模型
        List<Integer> taken = data.removeModels("hostilenetworks:wither", 1);
        assertEquals(List.of(1254), taken);
        assertEquals(1, data.getModel("hostilenetworks:wither").count());
        assertEquals(0, data.getModel("hostilenetworks:wither").maxData());

        data.addResearchProgress(AstralNeuralData.TIER_SIM_CHAMBER, 100);
        data.addResearchProgress(AstralNeuralData.TIER_LOOT_FABRICATOR, 40);

        CompoundTag saved = new CompoundTag();
        data.save(saved);
        AstralNeuralData restored = new AstralNeuralData();
        restored.load(saved);

        assertEquals(25, restored.yieldMultiplier());
        assertEquals(75, restored.intervalTicks());
        assertEquals(40, restored.researchProgress(AstralNeuralData.TIER_LOOT_FABRICATOR));
        assertEquals(10, restored.getModel("hostilenetworks:zombie").count());
        assertEquals(90, restored.getModel("hostilenetworks:zombie").maxData());
        assertTrue(restored.getModel("hostilenetworks:wither").outputPrediction);
    }

    @Test
    void menuHidesNeuralModuleWhenModAbsentAndEnablesWhenPresent() {
        var pos = new BlockPos(4, 64, 4);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_HNN_LOADED, 0);

        var menu = new HolographicCoreMenu(21, inventory, pos, null, data);
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        // 未安装敌对神经网络时：产线子页签与研究子页签均关闭且不可切换
        assertFalse(menu.isHostileNeuralAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertFalse(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_NEURAL));
        assertFalse(menu.isNeuralSubTabActive());
        assertFalse(menu.getSlot(HolographicCoreMenu.NEURAL_INPUT_SLOT_INDEX).isActive());
        assertFalse(menu.getSlot(HolographicCoreMenu.NEURAL_CORE_SLOT).isActive());

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertFalse(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_NEURAL));
        assertFalse(menu.isNeuralResearchTabActive());

        // 安装敌对神经网络时：正常开放切换与槽位激活
        data.set(HolographicCoreMenu.DATA_HNN_LOADED, 1);
        assertTrue(menu.isHostileNeuralAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_BIOLOGY));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_BIO_NEURAL));
        assertTrue(menu.isNeuralSubTabActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.NEURAL_INPUT_SLOT_INDEX).isActive());
        assertTrue(menu.getSlot(HolographicCoreMenu.NEURAL_CORE_SLOT).isActive());

        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_NEURAL));
        assertTrue(menu.isNeuralResearchTabActive());
    }

    @Test
    void projectorNeuralTicksWithMysteryCoreAndSkipsWhenHnnAbsent() {
        var block = ModBlocks.ASTRAL_PROJECTOR.get();
        var projector = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

        projector.getNeural().addModel("hostilenetworks:wither", "凋灵数据模型", 1254);
        projector.getNeural().addResearchProgress(AstralNeuralData.TIER_SIM_CHAMBER, 100);
        projector.getNeural().addResearchProgress(AstralNeuralData.TIER_LOOT_FABRICATOR, 100);
        projector.getNeural().addResearchProgress(AstralNeuralData.TIER_DATA_CENTER, 100);
        projector.getNeural().addResearchProgress(AstralNeuralData.TIER_PREDICTION_MATRIX, 1000);
        projector.mysteryCores.setItem(HolographicCoreMenu.CORE_SLOT_NEURAL, new ItemStack(ModItems.MYSTERY_CORE.get()));

        assertEquals(1_000_000, projector.neuralYield());

        CompoundTag saved = new CompoundTag();
        projector.saveAdditional(saved, registries);
        var copy = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        copy.loadAdditional(saved, registries);
        assertEquals(1_000_000, copy.neuralYield());
        assertEquals(1, copy.getNeural().intervalTicks());

        var level = mock(ServerLevel.class);
        var core = mock(HolographicCoreBlock.Core.class);
        var bridge = new Object();
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockEntity(any())).thenReturn(core);
        when(core.aeNodeBridge()).thenReturn(bridge);

        try (var ae = mockStatic(Ae2Compat.class);
             var hnn = mockStatic(HostileNeuralBridge.class)) {
            ae.when(() -> Ae2Compat.isHolographicCoreOnline(bridge)).thenReturn(true);

            // 模组未加载时完全关闭，不产生任何输出
            hnn.when(HostileNeuralBridge::isLoaded).thenReturn(false);
            copy.tickNeural(level, copy.getBlockPos(), Direction.NORTH);
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(any(), any(), anyLong()), never());

            // 模组加载时按 1t 间隔将产出写入 ME 网络
            hnn.when(HostileNeuralBridge::isLoaded).thenReturn(true);
            var star = new ItemStack(Items.NETHER_STAR);
            hnn.when(() -> HostileNeuralBridge.simulateAndUpgradeCycle(any(), eq(1_000_000L), any()))
                    .thenReturn(new HostileNeuralBridge.CycleResult(
                            List.of(new HostileNeuralBridge.ProducedItem(star, 1_000_000L)), false, false));

            copy.tickNeural(level, copy.getBlockPos(), Direction.NORTH);
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(bridge, star, 1_000_000L), times(1));
        }

        // 准确率滚动边界校验
        RandomSource rng = RandomSource.create(42L);
        assertEquals(0, HostileNeuralBridge.rollAccuracy(0.0f, rng));
        assertEquals(1, HostileNeuralBridge.rollAccuracy(1.0f, rng));
    }
}
