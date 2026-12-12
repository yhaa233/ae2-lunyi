package com.dianzhong.lunyi.compat.ae2;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import appeng.api.storage.StorageCells;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.NetworkStorage;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.WorldData;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.junit.jupiter.api.Test;

class VoidPhaseCellTest {
    @Test
    void suppliesCreativeResourcesWhileMounted() {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var server = mock(MinecraftServer.class);
        var worldData = mock(WorldData.class);
        when(server.registryAccess()).thenReturn(registries);
        when(server.isSameThread()).thenReturn(true);
        when(server.getWorldData()).thenReturn(worldData);
        when(worldData.enabledFeatures()).thenReturn(FeatureFlags.DEFAULT_FLAGS);
        try (var hooks = mockStatic(ServerLifecycleHooks.class)) {
            hooks.when(ServerLifecycleHooks::getCurrentServer).thenReturn(server);
            var network = new NetworkStorage();
            var inventory = StorageCells.getCellInventory(ModItems.VOID_PHASE_O.toStack(), null);
            assertNotNull(inventory);
            var drive = new DriveWatcher(inventory, () -> {});
            network.mount(0, drive);
            var source = IActionSource.empty();
            var listed = network.getAvailableStacks();
            var diamond = AEItemKey.of(Items.DIAMOND);
            for (AEKey key : new AEKey[]{diamond, AEFluidKey.of(Fluids.WATER),
                    AEItemKey.of(PotionContents.createItemStack(Items.POTION, Potions.HEALING))}) {
                assertEquals(Long.MAX_VALUE, listed.get(key), key::toString);
                assertEquals(Long.MAX_VALUE, network.extract(key, Long.MAX_VALUE, Actionable.MODULATE, source));
                assertEquals(Long.MAX_VALUE, network.extract(key, Long.MAX_VALUE, Actionable.MODULATE, source));
            }
            if (ModList.get().isLoaded("appmek")) {
                var chemical = AEKeyTypes.get(ResourceLocation.parse("appmek:chemical"));
                for (String chemicalId : new String[]{"mekanism:nuclear_waste", "mekanism:spent_nuclear_waste"}) {
                    var tag = new CompoundTag();
                    tag.putString("id", chemicalId);
                    var key = chemical.loadKeyFromTag(registries, tag);
                    assertNotNull(key);
                    assertEquals(Long.MAX_VALUE, listed.get(key));
                    assertEquals(Long.MAX_VALUE, network.extract(key, Long.MAX_VALUE, Actionable.MODULATE, source));
                }
            }
            var named = Items.DIAMOND.getDefaultInstance();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Player's diamond"));
            assertEquals(0, network.extract(AEItemKey.of(named), 1, Actionable.MODULATE, source));
            network.unmount(drive);
            assertTrue(network.getAvailableStacks().isEmpty());
            assertEquals(0, network.extract(diamond, 1, Actionable.MODULATE, source));
        } finally {
            VoidPhaseCell.clearCatalog();
        }
    }
}
