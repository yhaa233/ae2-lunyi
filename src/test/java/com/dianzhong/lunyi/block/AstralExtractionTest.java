package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class AstralExtractionTest {

    @Test
    void pioneerResearchScalesEvery100LaserDrillsUpTo20xAnd1Tick() {
        AstralExtractionData data = new AstralExtractionData();
        assertEquals(1, data.yieldMultiplier());
        assertEquals(100, data.intervalTicks());

        assertEquals(99, data.addLaserDrillProgress(99));
        assertEquals(1, data.yieldMultiplier());
        assertEquals(100, data.intervalTicks());

        assertEquals(1, data.addLaserDrillProgress(1));
        assertEquals(2, data.yieldMultiplier());
        assertEquals(90, data.intervalTicks());

        assertEquals(400, data.addLaserDrillProgress(400));
        assertEquals(10, data.yieldMultiplier());
        assertEquals(50, data.intervalTicks());

        assertEquals(400, data.addLaserDrillProgress(400));
        assertEquals(18, data.yieldMultiplier());
        assertEquals(10, data.intervalTicks());

        assertEquals(100, data.addLaserDrillProgress(500));
        assertEquals(1000, data.laserDrillProgress());
        assertEquals(20, data.yieldMultiplier());
        assertEquals(1, data.intervalTicks());
    }

    @Test
    void extractionDataPersistsCatalystsAndLaserProgressAndStacksWithMysteryCore() {
        var block = ModBlocks.ASTRAL_PROJECTOR.get();
        var projector = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);

        projector.getExtraction().addLaserDrillProgress(1000);
        projector.getExtraction().catalysts().setItem(0, new ItemStack(Items.WITHER_SKELETON_SKULL, 3));
        projector.getExtraction().catalysts().setItem(1, new ItemStack(Items.SOUL_SAND, 4));
        projector.mysteryCores.setItem(HolographicCoreMenu.CORE_SLOT_EXTRACTION, new ItemStack(ModItems.MYSTERY_CORE.get()));

        assertEquals(200_000, projector.extractionYield());

        CompoundTag saved = new CompoundTag();
        projector.saveAdditional(saved, registries);
        var copy = block.newBlockEntity(new BlockPos(0, 64, 0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE, true));
        copy.loadAdditional(saved, registries);

        assertEquals(1000, copy.getExtraction().laserDrillProgress());
        assertEquals(200_000, copy.extractionYield());
        assertEquals(3, copy.getExtraction().catalysts().getItem(0).getCount());
        assertTrue(copy.getExtraction().catalysts().getItem(0).is(Items.WITHER_SKELETON_SKULL));
        assertEquals(4, copy.getExtraction().catalysts().getItem(1).getCount());
        assertTrue(copy.getExtraction().catalysts().getItem(1).is(Items.SOUL_SAND));
    }

    @Test
    void extractionSpecsCoverBaseThreeAndIfeuFiveRecipes() {
        var baseSpecs = IndustrialForegoingBridge.availableSpecs(false);
        assertEquals(3, baseSpecs.size());
        assertEquals(IndustrialForegoingBridge.FLUID_ETHER_GAS, baseSpecs.get(0).fluidId());
        assertEquals(10, baseSpecs.get(0).baseAmount());
        assertEquals(IndustrialForegoingBridge.FLUID_PINK_SLIME, baseSpecs.get(1).fluidId());
        assertEquals(100, baseSpecs.get(1).baseAmount());
        assertEquals(IndustrialForegoingBridge.FLUID_LATEX, baseSpecs.get(2).fluidId());
        assertEquals(100, baseSpecs.get(2).baseAmount());

        var fullSpecs = IndustrialForegoingBridge.availableSpecs(true);
        assertEquals(5, fullSpecs.size());
        assertEquals(IndustrialForegoingBridge.FLUID_SCULK_MATTER, fullSpecs.get(3).fluidId());
        assertEquals(10, fullSpecs.get(3).baseAmount());
        assertEquals(IndustrialForegoingBridge.FLUID_DRAGON_BREATH, fullSpecs.get(4).fluidId());
        assertEquals(10, fullSpecs.get(4).baseAmount());

        // 缺少透镜时，仅有凋零头、灵魂沙、刷怪蛋、原木、幽匿尖啸体和龙蛋不能激活任何提取线
        SimpleContainer catalysts = new SimpleContainer(AstralExtractionData.CATALYST_SLOTS);
        catalysts.setItem(0, new ItemStack(Items.WITHER_SKELETON_SKULL, 3));
        catalysts.setItem(1, new ItemStack(Items.SOUL_SAND, 4));
        catalysts.setItem(2, new ItemStack(Items.PIG_SPAWN_EGG, 1));
        catalysts.setItem(3, new ItemStack(Items.OAK_LOG, 1));
        catalysts.setItem(4, new ItemStack(Items.SCULK_SHRIEKER, 1));
        catalysts.setItem(5, new ItemStack(Items.DRAGON_EGG, 1));
        assertEquals(0, IndustrialForegoingBridge.evaluateActiveMask(catalysts, true));
    }
}
