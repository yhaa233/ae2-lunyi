package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class AstralCatalysisTest {

    @Test
    void crystalBlocksStackUpTo1000PerTypeIndependentlyAndPersist() {
        AstralCatalysisData data = new AstralCatalysisData();
        assertEquals(600, data.addCrystal("minecraft:amethyst_block", "minecraft:amethyst_shard", "紫水晶块", 600));
        assertEquals(400, data.addCrystal("minecraft:amethyst_block", "minecraft:amethyst_shard", "紫水晶块", 500));
        assertEquals(0, data.addCrystal("minecraft:amethyst_block", "minecraft:amethyst_shard", "紫水晶块", 10));
        assertEquals(1000, data.getCrystal("minecraft:amethyst_block").count);

        // 另一种水晶块独立计数，同样最多 1000
        assertEquals(250, data.addCrystal("ae2:quartz_block", "ae2:certus_quartz_crystal", "赛特斯石英块", 250));
        assertEquals(1250L, data.totalCrystalBlocks());

        assertEquals(64, data.removeCrystal("minecraft:amethyst_block", 64));
        assertEquals(936, data.getCrystal("minecraft:amethyst_block").count);

        CompoundTag tag = new CompoundTag();
        data.save(tag);
        AstralCatalysisData restored = new AstralCatalysisData();
        restored.load(tag);
        assertEquals(936, restored.getCrystal("minecraft:amethyst_block").count);
        assertEquals(250, restored.getCrystal("ae2:quartz_block").count);
        assertEquals(1186L, restored.totalCrystalBlocks());
    }

    @Test
    void crystalResearchScalesWithGrowthAcceleratorAndCollapseMatrix() {
        AstralCatalysisData data = new AstralCatalysisData();

        // 默认 1× / 100t
        assertEquals(1, data.yieldMultiplier(false));
        assertEquals(100, data.intervalTicks(false));
        assertEquals(1, data.yieldMultiplier(true));
        assertEquals(100, data.intervalTicks(true));

        // 催生器未满 700 时不可投入闪电坍缩矩阵
        assertFalse(data.isPrerequisiteMet(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX));
        assertEquals(0, data.addResearchProgress(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX, 8));

        // 投入 99 个仍未满一档，投入第 100 个升至 2× / 90t
        assertEquals(99, data.addResearchProgress(AstralCatalysisData.RESEARCH_ACCELERATOR, 99));
        assertEquals(1, data.yieldMultiplier(false));
        assertEquals(100, data.intervalTicks(false));
        assertEquals(1, data.addResearchProgress(AstralCatalysisData.RESEARCH_ACCELERATOR, 1));
        assertEquals(2, data.yieldMultiplier(false));
        assertEquals(90, data.intervalTicks(false));

        // 投满 700 个催生器：达到 8× / 30t
        assertEquals(600, data.addResearchProgress(AstralCatalysisData.RESEARCH_ACCELERATOR, 999));
        assertEquals(700, data.researchProgress(AstralCatalysisData.RESEARCH_ACCELERATOR));
        assertEquals(8, data.yieldMultiplier(false));
        assertEquals(30, data.intervalTicks(false));
        assertEquals(8, data.yieldMultiplier(true));
        assertEquals(30, data.intervalTicks(true));

        // 解锁闪电坍缩矩阵阶段：每 8 个 +1×，56 个时 15× 且仍为 30t
        assertTrue(data.isPrerequisiteMet(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX));
        assertEquals(56, data.addResearchProgress(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX, 56));
        assertEquals(15, data.yieldMultiplier(true));
        assertEquals(30, data.intervalTicks(true));
        // 若未装闪电科技，倍率停留在 8× / 30t
        assertEquals(8, data.yieldMultiplier(false));
        assertEquals(30, data.intervalTicks(false));

        // 放满 64 个闪电坍缩矩阵：16× 且速度直接提升至 1 tick
        assertEquals(8, data.addResearchProgress(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX, 20));
        assertEquals(64, data.researchProgress(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX));
        assertEquals(16, data.yieldMultiplier(true));
        assertEquals(1, data.intervalTicks(true));
    }

    @Test
    void projectorCatalysisTicksWithMysteryCoreBoostAndPersists() {
        var block = ModBlocks.ASTRAL_PROJECTOR.get();
        var projector = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

        projector.getCatalysis().addCrystal("minecraft:amethyst_block", "minecraft:amethyst_shard", "Amethyst", 10);
        projector.getCatalysis().addResearchProgress(AstralCatalysisData.RESEARCH_ACCELERATOR, 700);
        projector.getCatalysis().addResearchProgress(AstralCatalysisData.RESEARCH_COLLAPSE_MATRIX, 64);
        projector.mysteryCores.setItem(HolographicCoreMenu.CORE_SLOT_CATALYSIS, new ItemStack(ModItems.MYSTERY_CORE.get()));

        assertEquals(80_000, projector.catalysisYield(false));
        assertEquals(160_000, projector.catalysisYield(true));

        CompoundTag saved = new CompoundTag();
        projector.saveAdditional(saved, registries);
        var copy = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        copy.loadAdditional(saved, registries);
        assertEquals(160_000, copy.catalysisYield(true));
        assertEquals(10, copy.getCatalysis().getCrystal("minecraft:amethyst_block").count);

        var level = mock(ServerLevel.class);
        var core = mock(HolographicCoreBlock.Core.class);
        var bridge = new Object();
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockEntity(any())).thenReturn(core);
        when(core.aeNodeBridge()).thenReturn(bridge);

        try (var ae = mockStatic(Ae2Compat.class);
             var crystal = mockStatic(CrystalCatalysisBridge.class)) {
            ae.when(() -> Ae2Compat.isHolographicCoreOnline(bridge)).thenReturn(true);
            crystal.when(CrystalCatalysisBridge::isAe2ltLoaded).thenReturn(true);
            var shard = new ItemStack(Items.AMETHYST_SHARD);
            crystal.when(() -> CrystalCatalysisBridge.resolveCrystalTemplate(eq(level), any())).thenReturn(shard);

            // 1t 间隔，推进 1 tick 即产出 10 * 160,000 = 1,600,000 个紫水晶碎片
            copy.tickCatalysis(level, copy.getBlockPos(), Direction.NORTH);
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(bridge, shard, 1_600_000L), times(1));
        }
    }
}
