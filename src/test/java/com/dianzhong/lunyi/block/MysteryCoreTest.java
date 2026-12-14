package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge;
import com.dianzhong.lunyi.compat.seeds.MysticalAgricultureBridge;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import org.junit.jupiter.api.Test;

import static com.dianzhong.lunyi.block.HolographicCoreMenu.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MysteryCoreTest {
    private static AstralProjectorBlock.Projector globe() {
        var block = ModBlocks.ASTRAL_PROJECTOR.get();
        return block.newBlockEntity(new BlockPos(7,64,0),
                block.defaultBlockState().setValue(AstralProjectorBlock.ACTIVE,true));
    }

    @Test void socketsKeepTheirModuleThroughReloadAndStackWithResearch() {
        var g=globe();
        var registries=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var item=ModItems.MYSTERY_CORE.get();
        assertEquals(1,item.getDefaultMaxStackSize());
        assertEquals(1,g.beeYield());
        assertEquals(1,g.seedYield());
        g.mysteryCores.setItem(SUBTAB_BEES,new ItemStack(item));
        assertEquals(10000,g.beeYield());
        assertEquals(1,g.seedYield());
        g.getBeehive().addResearchProgress(AstralBeehiveData.RESEARCH_PROD_10X,16);
        for (int i=0;i<AstralSeedVaultData.TIER_COUNT;i++) g.getSeedVault().addResearchProgress(i,100);
        g.mysteryCores.setItem(SUBTAB_SEEDS,new ItemStack(item));
        var tag=new CompoundTag();
        g.saveAdditional(tag,registries);
        var copy=globe();
        copy.loadAdditional(tag,registries);
        assertEquals(100000,copy.beeYield());
        assertEquals(1280000,copy.seedYield());
        assertEquals(100,copy.getBeehive().intervalTicks());
        assertEquals(1,copy.getSeedVault().intervalTicks());
        assertEquals(Long.MAX_VALUE,AstralSeedVaultData.saturatingMul(Long.MAX_VALUE,copy.seedYield()));
        copy.mysteryCores.removeItem(SUBTAB_BEES,1);
        assertEquals(10,copy.beeYield());
        assertEquals(1280000,copy.seedYield());
        tag.remove("mysteryCores");
        copy.loadAdditional(tag,registries);
        assertEquals(128,copy.seedYield());
        assertTrue(copy.mysteryCores.isEmpty());
    }

    @Test void shiftClickRoutesOnlyToVisibleSocketAndNeverToTheFlowerLibrary() {
        var projector=globe();
        var block=ModBlocks.HOLOGRAPHIC_CORE.get();
        var terminal=block.newBlockEntity(new BlockPos(0,60,0),
                block.defaultBlockState().setValue(HolographicCoreBlock.INTEGRATED,true));
        var world=mock(Level.class);
        when(world.isLoaded(any())).thenReturn(true);
        when(world.getBlockEntity(projector.getBlockPos())).thenReturn(projector);
        when(world.getBlockEntity(terminal.getBlockPos())).thenReturn(terminal);
        terminal.setLevel(world);
        projector.setLevel(world);
        var player=mock(Player.class);
        when(player.level()).thenReturn(world);
        when(player.getAbilities()).thenReturn(new Abilities());
        var inv=new Inventory(player);
        when(player.getInventory()).thenReturn(inv);
        try (var bees=mockStatic(ProductiveBeesHiveBridge.class);
             var plants=mockStatic(MysticalAgricultureBridge.class)) {
            bees.when(ProductiveBeesHiveBridge::isLoaded).thenReturn(true);
            plants.when(MysticalAgricultureBridge::isLoaded).thenReturn(true);
            var menu=new HolographicCoreMenu(1,inv,terminal);
            assertTrue(menu.clickMenuButton(player,BTN_TAB_BIOLOGY));
            assertTrue(menu.clickMenuButton(player,BTN_BIO_BEES));
            var item=ModItems.MYSTERY_CORE.get();
            var bee=menu.getSlot(BEE_CORE_SLOT);
            var seed=menu.getSlot(SEED_CORE_SLOT);
            assertTrue(bee.isActive());
            assertFalse(bee.mayPlace(new ItemStack(Items.DIAMOND)));
            assertFalse(menu.getSlot(73).mayPlace(new ItemStack(item)));
            assertFalse(seed.mayPlace(new ItemStack(item)));
            inv.setItem(9,new ItemStack(item));
            inv.setItem(10,new ItemStack(item));
            menu.clicked(36,0,ClickType.QUICK_MOVE,player);
            menu.clicked(37,0,ClickType.QUICK_MOVE,player);
            assertTrue(inv.getItem(9).isEmpty());
            assertTrue(inv.getItem(10).is(item));
            assertEquals(10000,projector.beeYield());
            assertEquals(1,projector.seedYield());
            assertTrue(projector.getBeehive().flowers().isEmpty());
            menu.clickMenuButton(player,BTN_BIO_SEEDS);
            assertFalse(bee.mayPickup(player));
            assertTrue(seed.isActive());
            menu.clicked(37,0,ClickType.QUICK_MOVE,player);
            assertEquals(10000,projector.seedYield());
            assertEquals(0,inv.countItem(item));
            menu.clicked(SEED_CORE_SLOT,0,ClickType.QUICK_MOVE,player);
            assertEquals(1,inv.countItem(item));
            assertEquals(1,projector.seedYield());
            assertEquals(10000,projector.beeYield());
            var other=new HolographicCoreMenu(2,inv,terminal);
            assertTrue(other.getSlot(BEE_CORE_SLOT).hasItem());
            assertFalse(other.getSlot(SEED_CORE_SLOT).hasItem());
        }
    }

    @Test void modelLoadsWithMinecraftAndHasARealTexture() throws Exception {
        try (var stream=getClass().getResourceAsStream("/assets/ae2_lunyi/models/item/mystery_core.json")) {
            assertNotNull(stream);
            var model=BlockModel.fromStream(new InputStreamReader(stream,StandardCharsets.UTF_8));
            assertFalse(model.getElements().isEmpty());
            assertTrue(model.getElements().stream().allMatch(e -> e.faces.size()==6));
        }
        try (var stream=getClass().getResourceAsStream("/assets/ae2_lunyi/textures/item/mystery_core.png")) {
            assertNotNull(stream);
            assertNotNull(javax.imageio.ImageIO.read(stream));
        }
    }

    @Test void oneCycleSendsBoostedAmountsWithoutRepeatingTheProductionWork() {
        var g=globe();
        var level=mock(ServerLevel.class);
        var core=mock(HolographicCoreBlock.Core.class);
        var bridge=new Object();
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockEntity(any())).thenReturn(core);
        when(core.aeNodeBridge()).thenReturn(bridge);
        var hive=g.getBeehive();
        hive.addBee("minecraft:bee","minecraft:bee",0,2,"Bee",new CompoundTag());
        hive.flowers().add(new ItemStack(Items.POPPY));
        hive.addResearchProgress(AstralBeehiveData.RESEARCH_PROD_4X,16);
        g.getSeedVault().addSeed("test:seed","test:essence","Seed",3);
        g.mysteryCores.setItem(SUBTAB_BEES,new ItemStack(ModItems.MYSTERY_CORE.get()));
        g.mysteryCores.setItem(SUBTAB_SEEDS,new ItemStack(ModItems.MYSTERY_CORE.get()));
        try (var ae=mockStatic(Ae2Compat.class);
             var bees=mockStatic(ProductiveBeesHiveBridge.class);
             var plants=mockStatic(MysticalAgricultureBridge.class)) {
            ae.when(() -> Ae2Compat.isHolographicCoreOnline(bridge)).thenReturn(true);
            bees.when(ProductiveBeesHiveBridge::isLoaded).thenReturn(true);
            bees.when(() -> ProductiveBeesHiveBridge.matchesAnyFlower(any(),any(),any())).thenReturn(true);
            var comb=new ItemStack(Items.HONEYCOMB);
            var essence=new ItemStack(Items.DIAMOND);
            bees.when(() -> ProductiveBeesHiveBridge.computeCycleOutputs(eq(level),any(),eq(false),eq(40000),eq(false)))
                    .thenReturn(List.of(new ProductiveBeesHiveBridge.ProducedOutput(comb,null,80000)));
            plants.when(MysticalAgricultureBridge::isLoaded).thenReturn(true);
            plants.when(() -> MysticalAgricultureBridge.resolveEssenceTemplate(any())).thenReturn(essence);
            for (int tick=0;tick<100;tick++) {
                g.tickBeehive(level,g.getBlockPos(),Direction.NORTH);
                g.tickSeedVault(level,g.getBlockPos(),Direction.NORTH);
            }
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(bridge,comb,80000L),times(1));
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(bridge,essence,30000L),times(1));
        }
    }

    @Test void dismantleReturnsBothInstalledCoresToStorage() {
        var g=globe();
        var level=mock(ServerLevel.class,withSettings().stubOnly());
        var player=mock(ServerPlayer.class);
        var core=mock(HolographicCoreBlock.Core.class);
        var bridge=new Object();
        when(core.aeNodeBridge()).thenReturn(bridge);
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        when(level.mayInteract(eq(player),any())).thenReturn(true);
        when(level.hasChunk(anyInt(),anyInt())).thenReturn(true);
        when(level.isLoaded(any())).thenReturn(true);
        when(level.getBlockEntity(any())).thenReturn(core);
        when(level.getBlockState(any())).thenReturn(Blocks.AIR.defaultBlockState());
        g.setLevel(level);
        var item=ModItems.MYSTERY_CORE.get();
        g.mysteryCores.setItem(0,new ItemStack(item));
        g.mysteryCores.setItem(1,new ItemStack(item));
        try (var ae=mockStatic(Ae2Compat.class)) {
            ae.when(() -> Ae2Compat.isHolographicCoreOnline(bridge)).thenReturn(true);
            assertFalse(g.dismantleToAe(player));
            assertEquals(2,g.mysteryCores.countItem(item));
            ae.when(() -> Ae2Compat.insertItemToCoreNetwork(eq(bridge),any(),eq(1L),anyBoolean())).thenReturn(1L);
            assertTrue(g.dismantleToAe(player));
            assertTrue(g.mysteryCores.isEmpty());
            ae.verify(() -> Ae2Compat.insertItemToCoreNetwork(eq(bridge),argThat(s -> s.is(item)),eq(1L),eq(false)),times(2));
        }
    }
}
