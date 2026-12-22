package com.dianzhong.lunyi.compat.jei;

import com.dianzhong.lunyi.network.AstralJeiRecipesPayload;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AstralJeiRecipeTest {

    @Test
    void splitsMultiblockAndNormalRecipesSeparately() {
        List<String[]> raw = List.of(
                new String[]{
                        "mekanismgenerators:multiblock/fusion_dt_fe",
                        "mekanismgenerators:fusion",
                        "mekanismgenerators:fusion_fuel#1",
                        "appflux:fex4000000",
                        "1"
                },
                new String[]{
                        "mekanismgenerators:multiblock/fission_water",
                        "mekanismgenerators:fission",
                        "mekanism:fissile_fuel#1;minecraft:water#200",
                        "mekanism:nuclear_wastex1,mekanism:steamx200",
                        "1"
                },
                new String[]{
                        "minecraft:iron_block",
                        "minecraft:crafting",
                        "minecraft:iron_ingot#1;minecraft:iron_ingot#1;minecraft:iron_ingot#1;"
                                + "minecraft:iron_ingot#1;minecraft:iron_ingot#1;minecraft:iron_ingot#1;"
                                + "minecraft:iron_ingot#1;minecraft:iron_ingot#1;minecraft:iron_ingot#1",
                        "minecraft:iron_blockx1",
                        "0"
                }
        );

        AstralJeiRecipe.SplitResult split = AstralJeiRecipe.split(raw);
        assertEquals(2, split.multiblock().size());
        assertEquals(1, split.normal().size());

        // 聚变反应堆：验证含 'x' 的 appflux:fe 解析正确
        AstralJeiRecipe fusion = split.multiblock().get(0);
        assertTrue(fusion.multiblock());
        assertEquals("mekanismgenerators:fusion", fusion.type());
        assertEquals(1, fusion.inputs().size());
        assertEquals(List.of("mekanismgenerators:fusion_fuel"), fusion.inputs().get(0).ids());
        assertEquals(1L, fusion.inputs().get(0).amount());
        assertEquals(1, fusion.outputs().size());
        assertEquals("appflux:fe", fusion.outputs().get(0).id());
        assertEquals(4_000_000L, fusion.outputs().get(0).amount());

        // 裂变反应堆：双输入双输出
        AstralJeiRecipe fission = split.multiblock().get(1);
        assertEquals(2, fission.inputs().size());
        assertEquals(2, fission.outputs().size());
        assertEquals("mekanism:nuclear_waste", fission.outputs().get(0).id());
        assertEquals(1L, fission.outputs().get(0).amount());
        assertEquals("mekanism:steam", fission.outputs().get(1).id());
        assertEquals(200L, fission.outputs().get(1).amount());

        // 普通合成：9 个相同铁锭合并为单个 ×9 槽
        AstralJeiRecipe ironBlock = split.normal().get(0);
        assertFalse(ironBlock.multiblock());
        assertEquals(1, ironBlock.inputs().size());
        assertEquals(List.of("minecraft:iron_ingot"), ironBlock.inputs().get(0).ids());
        assertEquals(9L, ironBlock.inputs().get(0).amount());
        assertEquals("minecraft:iron_block", ironBlock.outputs().get(0).id());
        assertEquals(1L, ironBlock.outputs().get(0).amount());
    }

    @Test
    void handlesIdsContainingXWithoutTruncating() {
        AstralJeiRecipe recipe = AstralJeiRecipe.parse(new String[]{
                "mekanism:processing/uranium_hexafluoride",
                "mekanism:chemical_infusing",
                "mekanism:uranium_oxide#1;mekanism:hydrofluoric_acid#1",
                "mekanism:uranium_hexafluoridex2,appflux:fe",
                "0"
        });
        assertNotNull(recipe);
        assertEquals(2, recipe.outputs().size());
        assertEquals("mekanism:uranium_hexafluoride", recipe.outputs().get(0).id());
        assertEquals(2L, recipe.outputs().get(0).amount());
        assertEquals("appflux:fe", recipe.outputs().get(1).id());
        assertEquals(1L, recipe.outputs().get(1).amount());
    }

    @Test
    void skipsUnknownAndDuplicateRecipes() {
        List<String[]> raw = List.of(
                new String[]{"bad:unknown_out", "minecraft:crafting", "minecraft:stone#1", "UNKNOWN", "0"},
                new String[]{"bad:empty_in", "minecraft:crafting", "", "minecraft:stonex1", "0"},
                new String[]{"good:dup", "minecraft:crafting", "minecraft:oak_planks|minecraft:spruce_planks#2", "minecraft:stickx4", "0"},
                new String[]{"good:dup", "minecraft:crafting", "minecraft:birch_planks#2", "minecraft:stickx4", "0"}
        );

        AstralJeiRecipe.SplitResult split = AstralJeiRecipe.split(raw);
        assertTrue(split.multiblock().isEmpty());
        assertEquals(1, split.normal().size());
        assertEquals(List.of("minecraft:oak_planks", "minecraft:spruce_planks"),
                split.normal().get(0).inputs().get(0).ids());
        assertEquals(2L, split.normal().get(0).inputs().get(0).amount());
    }

    @Test
    void gzipChunkRoundTripHandlesHugeTagSlotsWithoutEncoderLimit() throws Exception {
        // 构造超过 40,000 字节的巨型标签输入串（旧版 writeUtf(32767) 会直接抛 EncoderException）
        StringBuilder giantSlot = new StringBuilder();
        for (int i = 0; i < 1500; i++) {
            if (i > 0) giantSlot.append('|');
            giantSlot.append("mod_example:very_long_tagged_item_variant_").append(i);
        }
        giantSlot.append("#2");
        assertTrue(giantSlot.length() > 40_000);

        List<String[]> raw = new ArrayList<>();
        raw.add(new String[]{
                "mekanismgenerators:multiblock/fusion_dt_fe",
                "mekanismgenerators:fusion",
                "mekanismgenerators:fusion_fuel#1",
                "appflux:fex4000000",
                "1"
        });
        for (int i = 0; i < 600; i++) {
            raw.add(new String[]{
                    "pack:recipe_" + i,
                    "minecraft:crafting_shapeless",
                    giantSlot.toString(),
                    "minecraft:diamondx1",
                    "0"
            });
        }

        AstralJeiRecipe.SplitResult original = AstralJeiRecipe.split(raw);
        byte[] compressed = AstralJeiRecipesPayload.compress(original);
        List<byte[]> chunks = AstralJeiRecipesPayload.slice(compressed, 512);
        assertTrue(chunks.size() >= 2);
        for (byte[] chunk : chunks) {
            assertTrue(chunk.length <= 512);
        }

        ByteArrayOutputStream merged = new ByteArrayOutputStream();
        for (byte[] chunk : chunks) {
            merged.write(chunk);
        }
        AstralJeiRecipe.SplitResult restored = AstralJeiRecipesPayload.decompress(merged.toByteArray());
        assertEquals(original.multiblock(), restored.multiblock());
        assertEquals(original.normal(), restored.normal());
    }

    @Test
    void mapsCommonSerializersToLocalizedKeys() {
        assertEquals("jei.ae2_lunyi.astral.source.crafting_shaped",
                AstralJeiCategory.knownSourceKey("minecraft:crafting_shaped"));
        assertEquals("jei.ae2_lunyi.astral.source.crafting_shapeless",
                AstralJeiCategory.knownSourceKey("minecraft:crafting_shapeless"));
        assertEquals("jei.ae2_lunyi.astral.source.mek_fusion",
                AstralJeiCategory.knownSourceKey("mekanismgenerators:fusion"));
        assertEquals("jei.ae2_lunyi.astral.source.ae2_inscriber",
                AstralJeiCategory.knownSourceKey("ae2:inscriber"));
        assertEquals("jei.ae2_lunyi.astral.source.ae2cs_crystal_growth",
                AstralJeiCategory.knownSourceKey("ae2cs:crystal_growth"));
    }

    @Test
    void appendsAe2csGrowthRecipesWithoutDuplicatesAndBuildsCatalysisJei() {
        AstralJeiRecipe existing = new AstralJeiRecipe(
                "ae2cs:crystal_growth/certus_quartz_seed",
                "ae2cs:crystal_growth",
                List.of(new AstralJeiRecipe.SlotEntry(List.of("ae2cs:certus_quartz_seed"), 1L)),
                List.of(new AstralJeiRecipe.OutputEntry("ae2cs:pure_certus_quartz_crystal", 1L)),
                false);
        AstralJeiRecipe extraNew = new AstralJeiRecipe(
                "ae2cs:crystal_growth/fluix_crystal_seed",
                "ae2cs:crystal_growth",
                List.of(new AstralJeiRecipe.SlotEntry(List.of("ae2cs:fluix_crystal_seed"), 1L)),
                List.of(new AstralJeiRecipe.OutputEntry("ae2cs:pure_fluix_crystal", 1L)),
                false);

        List<AstralJeiRecipe> merged = AstralJeiSync.appendExtraRecipes(List.of(existing), List.of(existing, extraNew));
        assertEquals(2, merged.size());
        assertEquals("ae2cs:crystal_growth/certus_quartz_seed", merged.get(0).id());
        assertEquals("ae2cs:crystal_growth/fluix_crystal_seed", merged.get(1).id());

        // 原版紫水晶块默认可用，确保水晶催化 JEI 列表非空且包含紫水晶块 → 紫水晶碎片
        var catalysisRecipes = AstralCatalysisJeiCategory.buildRecipes(null);
        assertTrue(catalysisRecipes.stream().anyMatch(r ->
                "minecraft:amethyst_block".equals(r.blockItemId())
                        && "minecraft:amethyst_shard".equals(r.crystalItemId())));

        // 物质聚合器在 JEI 中对应奇点与物质球两条独立注册名，互不冲突
        var guiHelper = org.mockito.Mockito.mock(mezz.jei.api.helpers.IGuiHelper.class);
        var category = new AstralCatalysisJeiCategory(guiHelper);
        var singularityRecipe = new AstralCatalysisJeiCategory.CatalysisRecipe(
                com.dianzhong.lunyi.block.AstralCatalysisData.ITEM_CONDENSER,
                com.dianzhong.lunyi.block.AstralCatalysisData.ITEM_SINGULARITY);
        var matterBallRecipe = new AstralCatalysisJeiCategory.CatalysisRecipe(
                com.dianzhong.lunyi.block.AstralCatalysisData.ITEM_CONDENSER,
                com.dianzhong.lunyi.block.AstralCatalysisData.ITEM_MATTER_BALL);
        var amethystRecipe = new AstralCatalysisJeiCategory.CatalysisRecipe(
                "minecraft:amethyst_block", "minecraft:amethyst_shard");
        assertNotEquals(category.getRegistryName(singularityRecipe), category.getRegistryName(matterBallRecipe));
        assertEquals("ae2_lunyi:astral_catalysis/ae2/condenser/ae2/singularity",
                category.getRegistryName(singularityRecipe).toString());
        assertEquals("ae2_lunyi:astral_catalysis/ae2/condenser/ae2/matter_ball",
                category.getRegistryName(matterBallRecipe).toString());
        assertEquals("ae2_lunyi:astral_catalysis/minecraft/amethyst_block",
                category.getRegistryName(amethystRecipe).toString());
    }
}
