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

    @Test
    void layoutShowsAllOutputsBeyondNineWithoutClippingOrOverlap() {
        // 1. 常规配方保持 4×3 输入 + 3×3 输出
        var std = AstralJeiCategory.computeLayout(12, 9, true);
        assertEquals(AstralJeiCategory.LayoutMode.STANDARD, std.mode());
        assertEquals(12, std.inputCapacity());
        assertEquals(9, std.outputCapacity());
        assertFalse(std.scrollOutputs());

        // 2. 输出 > 9（如 UFO / 多方块 10..36 项输出）自动切换 6×6 扩展输出模式，全部直接可见
        for (int outputs : new int[]{10, 12, 16, 24, 36}) {
            var expanded = AstralJeiCategory.computeLayout(6, outputs, true);
            assertEquals(AstralJeiCategory.LayoutMode.OUTPUT_EXPANDED, expanded.mode());
            assertFalse(expanded.scrollOutputs());
            assertTrue(expanded.inputCapacity() >= 6);
            assertTrue(expanded.outputCapacity() >= outputs);
        }

        // 3. 输入 > 12 且输出 <= 7 保持原有 10×5 输入矩阵 + 7 输出栏
        var inMatrix = AstralJeiCategory.computeLayout(48, 1, true);
        assertEquals(AstralJeiCategory.LayoutMode.INPUT_MATRIX, inMatrix.mode());
        assertEquals(50, inMatrix.inputCapacity());
        assertEquals(7, inMatrix.outputCapacity());

        // 4. 多输入 + 多输出（如 16 输入 + 12 输出、10 输入 + 50 输出）进入双矩阵模式，全部输出可见
        var dualBoth = AstralJeiCategory.computeLayout(16, 12, true);
        assertEquals(AstralJeiCategory.LayoutMode.DUAL_MATRIX, dualBoth.mode());
        assertFalse(dualBoth.scrollOutputs());
        assertTrue(dualBoth.inputCapacity() >= 16);
        assertTrue(dualBoth.outputCapacity() >= 12);

        var fiftyOut = AstralJeiCategory.computeLayout(10, 50, true);
        assertEquals(AstralJeiCategory.LayoutMode.DUAL_MATRIX, fiftyOut.mode());
        assertFalse(fiftyOut.scrollOutputs());
        assertTrue(fiftyOut.outputCapacity() >= 50);

        // 5. 超大量输出（> 50 项或与多输入共存 > 40 项）自动启用 JEI 滚动输出网格，支持无限种输出
        var hugeOut = AstralJeiCategory.computeLayout(4, 72, true);
        assertEquals(AstralJeiCategory.LayoutMode.DUAL_MATRIX, hugeOut.mode());
        assertTrue(hugeOut.scrollOutputs());
        assertEquals(Integer.MAX_VALUE, hugeOut.outputCapacity());

        var hugeBoth = AstralJeiCategory.computeLayout(24, 48, true);
        assertEquals(AstralJeiCategory.LayoutMode.DUAL_MATRIX, hugeBoth.mode());
        assertTrue(hugeBoth.scrollOutputs());
        assertEquals(Integer.MAX_VALUE, hugeBoth.outputCapacity());

        // 6. 穷举校验 1..80 × 1..80：全部边界严格落在 176×122 面板内、输入输出不重叠、且 setRecipe/draw 判定完全幂等
        for (boolean scrollSupported : new boolean[]{true, false}) {
            for (int in = 1; in <= 80; in++) {
                for (int out = 1; out <= 80; out++) {
                    var plan = AstralJeiCategory.computeLayout(in, out, scrollSupported);
                    int displayedIn = Math.min(in, plan.inputCapacity());
                    var drawPlan = AstralJeiCategory.computeLayout(displayedIn, out, scrollSupported);
                    assertEquals(plan, drawPlan,
                            "Layout mismatch between setRecipe and draw for in=" + in + ", out=" + out + ", scroll=" + scrollSupported);

                    // 启用滚动支持时，任何数量的输出都不会被截断隐藏
                    if (scrollSupported) {
                        assertTrue(plan.outputCapacity() >= out,
                                "Output truncated for in=" + in + ", out=" + out);
                    }

                    // 校验输入区域不越界（面板内框 x: 1..175, y: 17..121）
                    int inRight = plan.inX() + plan.inCols() * plan.inStep();
                    int inBottom = plan.inY() + plan.inRows() * plan.inStep();
                    assertTrue(plan.inX() >= 1 && inRight <= AstralJeiCategory.WIDTH - 1,
                            "Input X out of bounds for in=" + in + ", out=" + out + ": " + plan);
                    assertTrue(plan.inY() >= 18 && inBottom <= AstralJeiCategory.HEIGHT - 1,
                            "Input Y out of bounds for in=" + in + ", out=" + out + ": " + plan);

                    // 校验输出区域不越界，且与输入区域完全不重叠
                    int outLeft = plan.scrollOutputs() ? plan.scrollX() : plan.outX();
                    int outTop = plan.scrollOutputs() ? plan.scrollY() : plan.outY();
                    int outRight = plan.scrollOutputs()
                            ? plan.scrollX() + plan.scrollCols() * 18 + 16
                            : plan.outX() + plan.outCols() * plan.outStep();
                    int outBottom = plan.scrollOutputs()
                            ? plan.scrollY() + plan.scrollRows() * 18
                            : plan.outY() + plan.outRows() * plan.outStep();
                    assertTrue(outLeft >= 1 && outRight <= AstralJeiCategory.WIDTH - 1,
                            "Output X out of bounds for in=" + in + ", out=" + out + ": " + plan);
                    assertTrue(outTop >= 18 && outBottom <= AstralJeiCategory.HEIGHT - 1,
                            "Output Y out of bounds for in=" + in + ", out=" + out + ": " + plan);

                    boolean separatedX = inRight < outLeft || outRight < plan.inX();
                    boolean separatedY = inBottom < outTop || outBottom < plan.inY();
                    assertTrue(separatedX || separatedY,
                            "Input and output areas overlap for in=" + in + ", out=" + out + ": " + plan);
                }
            }
        }
    }
}
