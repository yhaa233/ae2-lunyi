package com.dianzhong.lunyi.compat.ae2;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import appeng.api.behaviors.ContainerItemStrategies;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyTypes;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ICellHandler;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.mixin.CreativeTabAccess;
import com.dianzhong.lunyi.registry.ModItems;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

final class VoidPhaseCell implements StorageCell {
    private static final VoidPhaseCell INSTANCE = new VoidPhaseCell();
    private static volatile Set<AEKey> cachedCatalog;

    static void register() {
        StorageCells.addCellHandler(new ICellHandler() {
            public boolean isCell(ItemStack stack) {
                return stack.is(ModItems.VOID_PHASE_O.get());
            }

            public StorageCell getCellInventory(ItemStack stack, ISaveProvider provider) {
                return isCell(stack) ? INSTANCE : null;
            }
        });
    }

    static void clearCatalog() {
        cachedCatalog = null;
    }

    private static Set<AEKey> catalog() {
        var cached = cachedCatalog;
        if (cached != null) {
            return cached;
        }
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread()) {
            return Set.of();
        }
        cached = buildCatalog(server.registryAccess(), server.getWorldData().enabledFeatures());
        cachedCatalog = cached;
        return cached;
    }

    boolean supplies(AEKey key) {
        return key != null && catalog().contains(key);
    }

    private static Set<AEKey> buildCatalog(RegistryAccess registries, FeatureFlagSet features) {
        Set<AEKey> keys = new HashSet<>();
        for (var item : BuiltInRegistries.ITEM) {
            if (item.isEnabled(features)) {
                try {
                    addStack(keys, item.getDefaultInstance());
                } catch (RuntimeException | LinkageError e) {
                    ae2lunyi.LOGGER.warn("Could not enumerate default stack for {}", BuiltInRegistries.ITEM.getKey(item), e);
                }
            }
        }

        // Generate each category into our own collection, including search-only variants.
        // The integrated client owns the display lists on the shared creative tabs.
        var parameters = new CreativeModeTab.ItemDisplayParameters(features, true, registries);
        for (var entry : BuiltInRegistries.CREATIVE_MODE_TAB.entrySet()) {
            var tab = entry.getValue();
            if (tab.getType() == CreativeModeTab.Type.CATEGORY) {
                var generated = new ArrayList<ItemStack>();
                CreativeModeTab.Output collect = (stack, visibility) -> {
                    if (stack.getItem().isEnabled(features)) addStack(keys, stack);
                };
                try {
                    EventHooks.onCreativeModeTabBuildContents(tab, entry.getKey(),
                            (params, output) -> ((CreativeTabAccess) tab).ae2lunyi$generator().accept(params,
                                    (stack, visibility) -> {
                                        generated.add(stack);
                                        output.accept(stack, visibility);
                                    }), parameters, collect);
                } catch (RuntimeException | LinkageError e) {
                    ae2lunyi.LOGGER.warn("Could not enumerate creative variants for {}", entry.getKey().location(), e);
                    // A third-party listener may fail after the tab generated its items.
                    generated.forEach(stack -> collect.accept(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS));
                }
            }
        }
        for (var fluid : BuiltInRegistries.FLUID) {
            if (fluid != Fluids.EMPTY && fluid.isSource(fluid.defaultFluidState())) {
                keys.add(AEFluidKey.of(fluid));
            }
        }
        var chemicalId = ResourceLocation.parse("appmek:chemical");
        var chemicalType = AEKeyTypes.getAll().stream().filter(type -> type.getId().equals(chemicalId))
                .findFirst().orElse(null);
        var chemicals = BuiltInRegistries.REGISTRY.get(ResourceLocation.parse("mekanism:chemical"));
        if (chemicalType != null && chemicals != null) {
            for (var id : chemicals.keySet()) {
                if (id.equals(ResourceLocation.parse("mekanism:empty"))) continue;
                var tag = new CompoundTag();
                tag.putString("id", id.toString());
                var key = chemicalType.loadKeyFromTag(registries, tag);
                if (key != null) keys.add(key);
            }
        }
        return Set.copyOf(keys);
    }

    private static void addStack(Set<AEKey> keys, ItemStack stack) {
        if (stack.isEmpty()) return;
        var generic = GenericStack.isWrapped(stack) ? GenericStack.unwrapItemStack(stack) : GenericStack.fromItemStack(stack);
        if (generic == null || !keys.add(generic.what())) return;
        for (var type : AEKeyTypes.getAll()) {
            try {
                var content = ContainerItemStrategies.getContainedStack(stack, type);
                if (content != null) keys.add(content.what());
            } catch (RuntimeException | LinkageError e) {
                ae2lunyi.LOGGER.warn("Could not inspect {} contents for {}", type.getId(), BuiltInRegistries.ITEM.getKey(stack.getItem()), e);
            }
        }
    }

    @Override
    public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        MEStorage.checkPreconditions(key, amount, mode, source);
        return catalog().contains(key) ? amount : 0;
    }

    @Override
    public void getAvailableStacks(KeyCounter out) {
        for (AEKey key : catalog()) out.add(key, Long.MAX_VALUE);
    }

    @Override
    public CellState getStatus() {
        return CellState.NOT_EMPTY;
    }

    @Override
    public double getIdleDrain() {
        return 2;
    }

    @Override
    public Component getDescription() {
        return ModItems.VOID_PHASE_O.get().getDescription();
    }

    @Override
    public void persist() {
        // Supply is derived from the active registries. There is no mutable balance to save.
    }
}
