package com.dianzhong.lunyi;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.world.PrismRealm;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.advancements.TreeNodePosition;
import net.minecraft.advancements.critereon.ChangeDimensionTrigger;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AdvancementsTest {
    private static final List<String> ALL_IDS = List.of(
            "root",
            "wheelchair",
            "wheelchair_cpu",
            "holographic_core",
            "astral_projector",
            "multiblock_builder",
            "space_fragment",
            "prism_core",
            "prism_builder",
            "enter_prism_sea",
            "mystery_core",
            "infinite_storage_cell",
            "void_phase_o",
            "yaori",
            "muchu",
            "golden_scepter"
    );

    private static JsonObject readJson(String resourcePath) throws Exception {
        try (var in = AdvancementsTest.class.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Map<String, AdvancementHolder> loadAllAdvancements() throws Exception {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        Map<String, AdvancementHolder> loaded = new LinkedHashMap<>();
        for (String name : ALL_IDS) {
            var json = readJson("/data/ae2_lunyi/advancement/" + name + ".json");
            var advancement = Advancement.CODEC.parse(ops, json).getOrThrow();
            var id = ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, name);
            loaded.put(name, new AdvancementHolder(id, advancement));
        }
        return loaded;
    }

    @Test
    void allAdvancementsDecodeBuildValidTreeAndHaveTranslations() throws Exception {
        var loaded = loadAllAdvancements();
        var zhCn = readJson("/assets/ae2_lunyi/lang/zh_cn.json");
        var enUs = readJson("/assets/ae2_lunyi/lang/en_us.json");

        AdvancementTree tree = new AdvancementTree();
        tree.addAll(new ArrayList<>(loaded.values()));
        var roots = new ArrayList<net.minecraft.advancements.AdvancementNode>();
        tree.roots().forEach(roots::add);
        assertEquals(1, roots.size(), "Expected a single advancement tab root");
        var rootNode = roots.getFirst();
        assertEquals(ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "root"), rootNode.holder().id());
        TreeNodePosition.run(rootNode);

        for (var entry : loaded.entrySet()) {
            String name = entry.getKey();
            var holder = entry.getValue();
            var node = tree.get(holder.id());
            assertNotNull(node, "Advancement missing from tree: " + name);

            var display = holder.value().display().orElseThrow(() -> new AssertionError("Missing display: " + name));
            assertFalse(display.getIcon().isEmpty(), "Empty icon for: " + name);

            var titleContents = assertInstanceOf(TranslatableContents.class, display.getTitle().getContents(), name);
            var descContents = assertInstanceOf(TranslatableContents.class, display.getDescription().getContents(), name);
            for (String key : List.of(titleContents.getKey(), descContents.getKey())) {
                assertTrue(zhCn.has(key) && !zhCn.get(key).getAsString().isBlank(), "Missing zh_cn key: " + key);
                assertTrue(enUs.has(key) && !enUs.get(key).getAsString().isBlank(), "Missing en_us key: " + key);
            }

            if ("root".equals(name)) {
                var bg = display.getBackground().orElseThrow(() -> new AssertionError("Root missing background"));
                String bgResource = "/assets/" + bg.getNamespace() + "/" + bg.getPath();
                try (var in = getClass().getResourceAsStream(bgResource)) {
                    assertNotNull(in, "Root background texture not found: " + bgResource);
                }
                assertFalse(display.shouldShowToast(), "Root should not pop a duplicate toast");
                assertFalse(display.shouldAnnounceChat(), "Root should not announce in chat");
            } else {
                assertTrue(holder.value().parent().isPresent(), "Non-root missing parent: " + name);
                assertTrue(display.shouldShowToast(), "Advancement should show toast: " + name);
                assertTrue(display.shouldAnnounceChat(), "Advancement should announce in chat: " + name);
            }
        }
    }

    @Test
    void itemAndDimensionTriggersMatchExpectedTargets() throws Exception {
        var loaded = loadAllAdvancements();
        Map<String, Item> itemAdvancements = new LinkedHashMap<>();
        itemAdvancements.put("wheelchair", ModItems.WHEELCHAIR_SPAWN_EGG.get());
        itemAdvancements.put("wheelchair_cpu", ModBlocks.WHEELCHAIR_CPU_ITEM.get());
        itemAdvancements.put("holographic_core", ModBlocks.HOLOGRAPHIC_CORE_ITEM.get());
        itemAdvancements.put("astral_projector", ModBlocks.ASTRAL_PROJECTOR_ITEM.get());
        itemAdvancements.put("multiblock_builder", ModItems.MULTIBLOCK_BUILDER.get());
        itemAdvancements.put("space_fragment", ModItems.SPACE_FRAGMENT.get());
        itemAdvancements.put("prism_core", ModBlocks.PRISM_CORE_ITEM.get());
        itemAdvancements.put("prism_builder", ModItems.PRISM_BUILDER.get());
        itemAdvancements.put("mystery_core", ModItems.MYSTERY_CORE.get());
        itemAdvancements.put("infinite_storage_cell", ModItems.INFINITE_STORAGE_CELL.get());
        itemAdvancements.put("void_phase_o", ModItems.VOID_PHASE_O.get());
        itemAdvancements.put("yaori", ModItems.YAORI.get());
        itemAdvancements.put("muchu", ModItems.MUCHU.get());
        itemAdvancements.put("golden_scepter", ModItems.GOLDEN_SCEPTER.get());

        var rootCriteria = loaded.get("root").value().criteria();
        var rootItemTrigger = assertInstanceOf(
                InventoryChangeTrigger.TriggerInstance.class,
                rootCriteria.get("has_any_item").triggerInstance());
        var rootDimTrigger = assertInstanceOf(
                ChangeDimensionTrigger.TriggerInstance.class,
                rootCriteria.get("entered_prism_sea").triggerInstance());
        assertEquals(1, loaded.get("root").value().requirements().size(), "Root criteria should be OR-combined");

        var stoneInv = new Inventory(null);
        stoneInv.setItem(0, new ItemStack(Items.STONE));
        assertFalse(rootItemTrigger.matches(stoneInv, new ItemStack(Items.STONE), 1, 35, 1));
        assertTrue(rootDimTrigger.matches(Level.OVERWORLD, PrismRealm.KEY));
        assertFalse(rootDimTrigger.matches(Level.OVERWORLD, Level.NETHER));

        for (var entry : itemAdvancements.entrySet()) {
            String name = entry.getKey();
            Item item = entry.getValue();
            var stack = new ItemStack(item);
            var inv = new Inventory(null);
            inv.setItem(0, stack);

            var adv = loaded.get(name).value();
            assertEquals(1, adv.criteria().size(), name);
            var trigger = assertInstanceOf(
                    InventoryChangeTrigger.TriggerInstance.class,
                    adv.criteria().values().iterator().next().triggerInstance(),
                    name);
            assertTrue(trigger.matches(inv, stack, 1, 35, 1), "Item trigger should match " + name);
            assertFalse(trigger.matches(stoneInv, new ItemStack(Items.STONE), 1, 35, 1),
                    "Item trigger should not match stone for " + name);
            assertTrue(rootItemTrigger.matches(inv, stack, 1, 35, 1),
                    "Root trigger should unlock for main item " + name);
        }

        var prismAdv = loaded.get("enter_prism_sea").value();
        var prismTrigger = assertInstanceOf(
                ChangeDimensionTrigger.TriggerInstance.class,
                prismAdv.criteria().get("entered_prism_sea").triggerInstance());
        assertTrue(prismTrigger.matches(Level.OVERWORLD, PrismRealm.KEY));
        assertTrue(prismTrigger.matches(Level.NETHER, PrismRealm.KEY));
        assertFalse(prismTrigger.matches(PrismRealm.KEY, Level.OVERWORLD));
        assertFalse(prismTrigger.matches(Level.OVERWORLD, Level.END));
    }
}
