package com.dianzhong.lunyi.registry;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.InfiniteStorageCellItem;
import com.dianzhong.lunyi.item.MultiblockBuilderItem;
import com.dianzhong.lunyi.item.MysteryCoreItem;
import com.dianzhong.lunyi.item.MuchuPickaxe;
import com.dianzhong.lunyi.item.YaoriSword;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 物品注册表。
 */
public final class ModItems {
    private ModItems() {}

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ae2lunyi.MODID);
    public static final DeferredItem<YaoriSword> YAORI = ITEMS.register("yaori", YaoriSword::new);
    public static final DeferredItem<MuchuPickaxe> MUCHU = ITEMS.register("muchu", MuchuPickaxe::new);
    public static final DeferredItem<GoldenScepterItem> GOLDEN_SCEPTER =
            ITEMS.register("golden_scepter", GoldenScepterItem::new);
    public static final DeferredItem<MultiblockBuilderItem> MULTIBLOCK_BUILDER =
            ITEMS.register("multiblock_builder", () -> new MultiblockBuilderItem());
    public static final DeferredItem<MultiblockBuilderItem> PRISM_BUILDER =
            ITEMS.register("prism_builder", () -> new MultiblockBuilderItem(true));
    public static final DeferredItem<MultiblockBuilderItem> ARMILLARY_BUILDER =
            ITEMS.register("armillary_builder", () -> new MultiblockBuilderItem(MultiblockBuilderItem.Kind.ARMILLARY));
    public static final DeferredItem<Item> SPACE_FRAGMENT = ITEMS.registerSimpleItem("space_fragment");
    public static final DeferredItem<MysteryCoreItem> MYSTERY_CORE = ITEMS.register("mystery_core", MysteryCoreItem::new);
    public static final DeferredItem<Item> VOID_PHASE_O =
            ITEMS.registerSimpleItem("void_phase_o", new Item.Properties().stacksTo(1)
                    .component(DataComponents.LORE, new ItemLore(List.of(
                            Component.translatable("item.ae2_lunyi.void_phase_o.supply")))));
    public static final DeferredItem<InfiniteStorageCellItem> INFINITE_STORAGE_CELL =
            ITEMS.register("infinite_storage_cell", com.dianzhong.lunyi.compat.ae2.Ae2Compat::createInfiniteStorageCellItem);

    /**
     * 轮椅刷怪蛋。主色取木头的棕色，斑点色取轮胎的深灰。
     */
    public static final DeferredItem<DeferredSpawnEggItem> WHEELCHAIR_SPAWN_EGG =
            ITEMS.register("wheelchair_spawn_egg",
                    () -> new DeferredSpawnEggItem(ModEntities.WHEELCHAIR, 0x8B5A2B, 0x2E2E2E, new Item.Properties()));
}
