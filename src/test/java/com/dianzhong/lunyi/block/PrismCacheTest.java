package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrismCacheTest {
    private static PrismCacheBlock.Cache cache() {
        var block = ModBlocks.PRISM_CACHE.get();
        return block.newBlockEntity(BlockPos.ZERO,block.defaultBlockState());
    }

    private static RandomSource rolls(int phase,int heart) {
        var random = mock(RandomSource.class);
        when(random.nextInt(10_000)).thenReturn(phase,heart);
        return random;
    }

    @Test void eachRareItemGetsOneIndependentRollPerChest() {
        assertTrue(Config.prismCourtyardVoidPhaseO());
        for (boolean allow : new boolean[]{true,false}) for (int i : new int[]{0,1,2,9999})
            for (int j : new int[]{0,4,5,9999}) {
                var box = cache();
                var rng = rolls(i,j);
                assertTrue(box.restock(1,rng,allow));
                verify(rng,times(2)).nextInt(10_000);
                assertEquals(allow && i<2 ? 1 : 0,box.countItem(ModItems.VOID_PHASE_O.get()));
                assertEquals(j<5 ? 1 : 0,box.countItem(ModItems.INFINITE_STORAGE_CELL.get()));
                assertFalse(box.isEmpty());
            }
    }

    @Test void mysteryCoreGetsThreeOutOfOneHundredIndependentOfBothJackpots() {
        for (int i=0;i<100;i++) {
            var box=cache();
            var rng=rolls(0,0);
            when(rng.nextInt(100)).thenReturn(i);
            assertTrue(box.restock(100,rng,true));
            assertEquals(i<3 ? 1 : 0,box.countItem(ModItems.MYSTERY_CORE.get()));
            assertEquals(1,box.countItem(ModItems.VOID_PHASE_O.get()));
            assertEquals(1,box.countItem(ModItems.INFINITE_STORAGE_CELL.get()));
            assertFalse(box.restock(999999,rng,true));
            verify(rng,times(1)).nextInt(100);
        }
    }

    @Test void cooldownSurvivesReloadAndNeverReplacesUncollectedLoot() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var a = cache();
        assertTrue(a.restock(100,rolls(0,0),true));
        var tag = new CompoundTag();
        a.saveAdditional(tag,registries);
        var b = cache();
        b.loadAdditional(tag,registries);
        assertEquals(1,b.countItem(ModItems.VOID_PHASE_O.get()));
        assertEquals(1,b.countItem(ModItems.INFINITE_STORAGE_CELL.get()));
        assertEquals(1,b.countItem(ModItems.MYSTERY_CORE.get()));
        assertFalse(b.restock(999999,rolls(99,99),false));
        b.clearContent();
        var empty = new CompoundTag();
        b.saveAdditional(empty,registries);
        var c = cache();
        c.loadAdditional(empty,registries);
        assertFalse(c.restock(24099,rolls(0,0),true));
        assertTrue(c.restock(24100,rolls(0,0),false));
        assertEquals(0,c.countItem(ModItems.VOID_PHASE_O.get()));
        assertEquals(1,c.countItem(ModItems.INFINITE_STORAGE_CELL.get()));
        assertEquals(1,c.countItem(ModItems.MYSTERY_CORE.get()));
        assertTrue(c.countItem(Items.DIAMOND)>0);
    }

    @Test void returnRiftMatchesTheVisibleOpeningAtWalkingAndFlyingHeight() {
        assertTrue(PrismRiftBlock.inside(0,0,0));
        assertTrue(PrismRiftBlock.inside(PrismJump.center(25)*PrismRiftBlock.SCALE,
                25*PrismRiftBlock.SCALE-.8,0));
        assertFalse(PrismRiftBlock.inside(0,0,2));
        assertFalse(PrismRiftBlock.inside(-3,0,0));
        assertFalse(PrismRiftBlock.inside(0,9,0));
    }
}
