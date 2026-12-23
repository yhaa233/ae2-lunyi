package com.dianzhong.lunyi.block;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import com.dianzhong.lunyi.compat.jei.MultiblockStructureJeiCategory;
import com.dianzhong.lunyi.compat.jei.PrismCacheJeiCategory;
import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.recipe.ResearchLockedShapedRecipe;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.world.PrismRealm;
import com.dianzhong.lunyi.world.PrismTerrain;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class AstralStargateResearchTest {

    @Test
    void stargateProgressRequiresOnePrismCoreAndTenSpaceFragmentsAndPersists() {
        AstralResearchData data = new AstralResearchData();
        assertFalse(data.isStargateUnlocked());
        assertEquals(1, data.stargateRemaining(AstralResearchData.STARGATE_REQ_PRISM_CORE));
        assertEquals(10, data.stargateRemaining(AstralResearchData.STARGATE_REQ_SPACE_FRAGMENT));

        // 仅投入 1 个星霓穹仪主核，尚未解锁
        assertEquals(1, data.addStargateProgress(AstralResearchData.STARGATE_REQ_PRISM_CORE, 5));
        assertEquals(0, data.addStargateProgress(AstralResearchData.STARGATE_REQ_PRISM_CORE, 1));
        assertFalse(data.isStargateUnlocked());

        // 投入 9 个空间碎片仍未解锁
        assertEquals(9, data.addStargateProgress(AstralResearchData.STARGATE_REQ_SPACE_FRAGMENT, 9));
        assertFalse(data.isStargateUnlocked());

        // 补齐最后 1 个空间碎片（超额投入不消耗），完成解锁
        assertEquals(1, data.addStargateProgress(AstralResearchData.STARGATE_REQ_SPACE_FRAGMENT, 10));
        assertTrue(data.isStargateUnlocked());

        HolderLookup.Provider registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        CompoundTag saved = data.save(new CompoundTag(), registries);

        AstralResearchData restored = AstralResearchData.load(saved, registries);
        assertEquals(1, restored.stargateProgress(AstralResearchData.STARGATE_REQ_PRISM_CORE));
        assertEquals(10, restored.stargateProgress(AstralResearchData.STARGATE_REQ_SPACE_FRAGMENT));
        assertTrue(restored.isStargateUnlocked());
    }

    @Test
    void prismBuilderRecipeJsonDeserializesAndEnforcesResearchUnlock() throws Exception {
        try (var stream = getClass().getResourceAsStream("/data/ae2_lunyi/recipe/prism_builder.json")) {
            assertNotNull(stream, "prism_builder.json must exist in resources");
            var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("ae2_lunyi:research_shaped", json.get("type").getAsString());

            var parsed = ResearchLockedShapedRecipe.Serializer.CODEC
                    .codec()
                    .parse(JsonOps.INSTANCE, json)
                    .getOrThrow();

            assertEquals(AstralResearchData.RESEARCH_STARGATE_WARP, parsed.researchId());
            assertTrue(parsed.recipeResult().is(ModItems.PRISM_BUILDER.get()));
            assertEquals(1, parsed.recipeResult().getCount());

            ItemStack glass = new ItemStack(Items.PURPLE_STAINED_GLASS);
            ItemStack abyss = new ItemStack(PrismRealm.ITEMS.get(PrismTerrain.Material.ABYSS).get());
            ItemStack star = new ItemStack(PrismRealm.ITEMS.get(PrismTerrain.Material.STAR).get());
            ItemStack rose = new ItemStack(PrismRealm.ITEMS.get(PrismTerrain.Material.ROSE).get());
            ItemStack opal = new ItemStack(PrismRealm.ITEMS.get(PrismTerrain.Material.OPAL).get());
            ItemStack core = new ItemStack(ModBlocks.PRISM_CORE_ITEM.get());

            CraftingInput validInput = CraftingInput.of(3, 3, List.of(
                    glass, abyss, glass,
                    rose, core, opal,
                    glass, star, glass
            ));
            CraftingInput wrongInput = CraftingInput.of(3, 3, List.of(
                    glass, star, glass,
                    rose, core, opal,
                    glass, abyss, glass
            ));

            Level clientLevel = mock(Level.class);
            when(clientLevel.isClientSide()).thenReturn(true);

            try {
                AstralResearchData.setClientStargateUnlocked(false);
                assertFalse(parsed.matches(validInput, clientLevel),
                        "Prism builder recipe must stay locked before Stargate Warp research is completed");

                AstralResearchData.setClientStargateUnlocked(true);
                assertTrue(parsed.matches(validInput, clientLevel),
                        "Prism builder recipe must match once Stargate Warp research is unlocked");
                assertFalse(parsed.matches(wrongInput, clientLevel),
                        "Swapped top/bottom blocks must not match shaped recipe");
            } finally {
                AstralResearchData.clearClientState();
            }
        }
    }

    @Test
    void menuResearchTabAlwaysSupportsStargateEvenWithoutOptionalMods() {
        var pos = new BlockPos(0, 64, 0);
        var inventory = mock(Inventory.class);
        var data = new SimpleContainerData(HolographicCoreMenu.DATA_COUNT);
        data.set(HolographicCoreMenu.DATA_INTEGRATED, 1);
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 0);
        data.set(HolographicCoreMenu.DATA_MA_LOADED, 0);

        var menu = new HolographicCoreMenu(21, inventory, pos, null, data);
        var player = mock(Player.class);
        var level = mock(Level.class);
        when(player.level()).thenReturn(level);
        when(level.isClientSide()).thenReturn(true);

        assertTrue(menu.isAnyBiologyModAvailable());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_TAB_RESEARCH));
        assertTrue(menu.isAnyResearchTabActive());
        assertTrue(menu.isSeedResearchTabActive());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_STARGATE));
        assertTrue(menu.isStargateResearchTabActive());

        // 安装双可选模组后仍可切换到星门跃迁研究
        data.set(HolographicCoreMenu.DATA_PB_LOADED, 1);
        data.set(HolographicCoreMenu.DATA_MA_LOADED, 1);
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_BEES));
        assertTrue(menu.isBeeResearchTabActive());
        assertTrue(menu.clickMenuButton(player, HolographicCoreMenu.BTN_RESEARCH_STARGATE));
        assertTrue(menu.isStargateResearchTabActive());
        assertFalse(menu.isBeeResearchTabActive());
        assertFalse(menu.isSeedResearchTabActive());
    }

    @Test
    void processingPatternCannotBypassStargateResearchLock() {
        IPatternDetails fakeProcessingPattern = mock(IPatternDetails.class);
        AEItemKey builderKey = AEItemKey.of(ModItems.PRISM_BUILDER.get());
        when(fakeProcessingPattern.getOutputs()).thenReturn(List.of(new GenericStack(builderKey, 1L)));

        Level clientLevel = mock(Level.class);
        when(clientLevel.isClientSide()).thenReturn(true);

        try {
            AstralResearchData.setClientStargateUnlocked(false);
            assertTrue(RecipeValidator.hasLockedResearchOutput(clientLevel, fakeProcessingPattern));
            assertEquals(RecipeValidator.Check.FORGED, RecipeValidator.check(clientLevel, fakeProcessingPattern),
                    "Unresearched prism_builder processing pattern must be rejected as FORGED");

            AstralResearchData.setClientStargateUnlocked(true);
            assertFalse(RecipeValidator.hasLockedResearchOutput(clientLevel, fakeProcessingPattern));
        } finally {
            AstralResearchData.clearClientState();
        }
    }

    @Test
    void newMachineAndBuilderRecipesParseAndMatchExpectedIngredients() throws Exception {
        // 1. 工业机壳
        var industrial = parseShaped("/data/ae2_lunyi/recipe/industrial_casing.json");
        assertTrue(industrial.matches(CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY,
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_BLOCK), new ItemStack(Items.IRON_INGOT),
                ItemStack.EMPTY, new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY
        )), null));

        // 2. 强化合金机壳
        var reinforced = parseShaped("/data/ae2_lunyi/recipe/reinforced_casing.json");
        var indItem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "industrial_casing"));
        assertTrue(reinforced.matches(CraftingInput.of(3, 3, List.of(
                ItemStack.EMPTY, new ItemStack(Items.IRON_BLOCK), ItemStack.EMPTY,
                new ItemStack(Items.IRON_BLOCK), new ItemStack(indItem), new ItemStack(Items.IRON_BLOCK),
                ItemStack.EMPTY, new ItemStack(Items.IRON_BLOCK), ItemStack.EMPTY
        )), null));

        // 3. 拉丝钢板（切石机）
        var brushed = parseStonecutter("/data/ae2_lunyi/recipe/brushed_steel_panel.json");
        assertTrue(brushed.matches(new SingleRecipeInput(new ItemStack(Items.IRON_BLOCK)), null));

        // 4. 精密机械组件（类 TNT：铁粒 + 强化合金机壳）
        var precision = parseShaped("/data/ae2_lunyi/recipe/precision_assembly.json");
        var reinfItem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "reinforced_casing"));
        assertTrue(precision.matches(CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.IRON_NUGGET), new ItemStack(reinfItem), new ItemStack(Items.IRON_NUGGET),
                new ItemStack(reinfItem), new ItemStack(Items.IRON_NUGGET), new ItemStack(reinfItem),
                new ItemStack(Items.IRON_NUGGET), new ItemStack(reinfItem), new ItemStack(Items.IRON_NUGGET)
        )), null));

        // 5. 轨道散热口
        var vent = parseShaped("/data/ae2_lunyi/recipe/orbital_vent.json");
        assertTrue(vent.matches(CraftingInput.of(3, 3, List.of(
                new ItemStack(indItem), new ItemStack(indItem), new ItemStack(indItem),
                new ItemStack(Items.IRON_BARS), new ItemStack(Items.IRON_BARS), new ItemStack(Items.IRON_BARS),
                new ItemStack(indItem), new ItemStack(indItem), new ItemStack(indItem)
        )), null));

        // 6. 轨道机壳
        var orbitalCasing = parseShaped("/data/ae2_lunyi/recipe/orbital_casing.json");
        assertTrue(orbitalCasing.matches(CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.GLASS), new ItemStack(Items.COAL), new ItemStack(Items.GLASS),
                new ItemStack(Items.COAL), new ItemStack(indItem), new ItemStack(Items.COAL),
                new ItemStack(Items.GLASS), new ItemStack(Items.COAL), new ItemStack(Items.GLASS)
        )), null));

        // 7. 轨道能量核心（JSON 校验）
        try (var s = getClass().getResourceAsStream("/data/ae2_lunyi/recipe/orbital_core.json")) {
            assertNotNull(s);
            var json = JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("ae2:dense_energy_cell",
                    json.getAsJsonObject("key").getAsJsonObject("D").get("item").getAsString());
            assertEquals("ae2_lunyi:orbital_casing",
                    json.getAsJsonObject("key").getAsJsonObject("O").get("item").getAsString());
            assertEquals("ae2_lunyi:orbital_core",
                    json.getAsJsonObject("result").get("id").getAsString());
        }

        // 8. 全息矩阵核心（类 TNT：轨道机壳 + 轨道能量核心）
        var holo = parseShaped("/data/ae2_lunyi/recipe/holographic_core.json");
        var orbCasItem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "orbital_casing"));
        var orbCoreItem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "orbital_core"));
        assertTrue(holo.matches(CraftingInput.of(3, 3, List.of(
                new ItemStack(orbCasItem), new ItemStack(orbCoreItem), new ItemStack(orbCasItem),
                new ItemStack(orbCoreItem), new ItemStack(orbCasItem), new ItemStack(orbCoreItem),
                new ItemStack(orbCasItem), new ItemStack(orbCoreItem), new ItemStack(orbCasItem)
        )), null));

        // 9. 星渊仪投影中枢
        var proj = parseShapeless("/data/ae2_lunyi/recipe/astral_projector.json");
        var precItem = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2_lunyi", "precision_assembly"));
        assertTrue(proj.matches(CraftingInput.of(2, 1, List.of(
                new ItemStack(orbCoreItem), new ItemStack(precItem)
        )), null));

        // 12. 星渊仪一键搭建器
        var builder = parseShapeless("/data/ae2_lunyi/recipe/multiblock_builder.json");
        assertTrue(builder.matches(CraftingInput.of(2, 1, List.of(
                new ItemStack(ModBlocks.WHEELCHAIR_CPU_ITEM.get()),
                new ItemStack(ModBlocks.HOLOGRAPHIC_CORE_ITEM.get())
        )), null));
    }

    @Test
    void multiblockMaterialCountsAndJeiModelsMatchStructuresAndDropRates() {
        var globePlan = BuilderPlan.globe(Direction.NORTH);
        assertNotNull(globePlan);
        var globeMats = globePlan.materials();
        assertEquals(16, globeMats.size());
        assertEquals(3909, globeMats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum());

        var prismPlan = BuilderPlan.prism(Direction.NORTH);
        assertNotNull(prismPlan);
        var prismMats = prismPlan.materials();
        assertEquals(26, prismMats.size());
        assertEquals(37439, prismMats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum());

        var armillaryPlan = BuilderPlan.armillary(Direction.NORTH);
        assertNotNull(armillaryPlan);
        var armillaryMats = armillaryPlan.materials();
        assertEquals(22, armillaryMats.size());
        assertEquals(6270, armillaryMats.stream().mapToInt(BuilderPlan.MaterialRequirement::count).sum());

        // 回归验证：4 个朝向的曜轮浑仪主枢位置与 originFor 精确反推一致，且轮椅核心 FORMED=true 与铜灯状态变化不影响成型匹配
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            var dirPlan = BuilderPlan.armillary(dir);
            assertNotNull(dirPlan);
            BlockPos fakeOrigin = new BlockPos(100, 64, -200);
            BlockPos expectedKeystone = fakeOrigin.relative(dir, ArmillaryKeystoneBlock.FRONT_OFFSET)
                    .above(ArmillaryKeystoneBlock.KEYSTONE_Y);
            assertEquals(fakeOrigin, ArmillaryKeystoneBlock.originFor(expectedKeystone, dir));
            boolean foundKeystone = false;
            for (var cell : dirPlan.blocks()) {
                if (cell.state().getBlock() instanceof ArmillaryKeystoneBlock) {
                    foundKeystone = true;
                    assertEquals(expectedKeystone, fakeOrigin.offset(cell.offset()));
                    assertEquals(dir, cell.state().getValue(ArmillaryKeystoneBlock.FACING));
                }
            }
            assertTrue(foundKeystone, "Keystone must exist in plan for facing " + dir);
        }
        var cpuPlain = ModBlocks.WHEELCHAIR_CPU.get().defaultBlockState();
        var cpuFormed = cpuPlain.setValue(appeng.block.crafting.AbstractCraftingUnitBlock.FORMED, true);
        assertTrue(BuilderPlan.same(cpuFormed, cpuPlain), "WheelchairCpuBlock FORMED=true must match blueprint");
        var bulbLit = net.minecraft.world.level.block.Blocks.COPPER_BULB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.CopperBulbBlock.LIT, true);
        var bulbUnlit = net.minecraft.world.level.block.Blocks.COPPER_BULB.defaultBlockState()
                .setValue(net.minecraft.world.level.block.CopperBulbBlock.LIT, false);
        assertTrue(BuilderPlan.same(bulbUnlit, bulbLit), "Copper bulb state toggle must match blueprint");

        var mbRecipes = MultiblockStructureJeiCategory.buildRecipes();
        assertEquals(3, mbRecipes.size());
        assertFalse(mbRecipes.get(0).prism());
        assertTrue(mbRecipes.get(1).prism());
        assertEquals(MultiblockStructureJeiCategory.ARMILLARY_ID, mbRecipes.get(2).id());

        var cacheRecipes = PrismCacheJeiCategory.buildRecipes();
        assertEquals(2, cacheRecipes.size());
        assertEquals("0.05%", cacheRecipes.get(0).chanceText());
        assertTrue(cacheRecipes.get(0).output().is(ModItems.INFINITE_STORAGE_CELL.get()));
        assertEquals("0.02%", cacheRecipes.get(1).chanceText());
        assertTrue(cacheRecipes.get(1).output().is(ModItems.VOID_PHASE_O.get()));
    }

    private ShapedRecipe parseShaped(String path) throws Exception {
        try (var s = getClass().getResourceAsStream(path)) {
            assertNotNull(s, "Missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject();
            return ShapedRecipe.Serializer.CODEC.codec().parse(JsonOps.INSTANCE, json).getOrThrow();
        }
    }

    private ShapelessRecipe parseShapeless(String path) throws Exception {
        try (var s = getClass().getResourceAsStream(path)) {
            assertNotNull(s, "Missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject();
            return net.minecraft.world.item.crafting.RecipeSerializer.SHAPELESS_RECIPE.codec()
                    .codec().parse(JsonOps.INSTANCE, json).getOrThrow();
        }
    }

    private StonecutterRecipe parseStonecutter(String path) throws Exception {
        try (var s = getClass().getResourceAsStream(path)) {
            assertNotNull(s, "Missing " + path);
            var json = JsonParser.parseReader(new InputStreamReader(s, StandardCharsets.UTF_8)).getAsJsonObject();
            return net.minecraft.world.item.crafting.RecipeSerializer.STONECUTTER.codec()
                    .codec().parse(JsonOps.INSTANCE, json).getOrThrow();
        }
    }
}
