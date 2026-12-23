package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.client.ArmillaryMesh;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SolarArmillaryShowcaseTest {

    private static final List<String> RENAMED_BLOCKS = List.of(
            "armillary_keystone",
            "armillary_amber_vault",
            "armillary_gyro_drum",
            "armillary_corona_beacon",
            "armillary_solar_truss",
            "armillary_wing_plating"
    );

    @Test
    void solarArmillaryNbtIsStrictlyFourFoldSymmetricAtBaseAndCenteredKeystone() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/data/ae2_lunyi/structure/solar_armillary.nbt")) {
            assertNotNull(in, "solar_armillary.nbt should exist on classpath");
            var tag = NbtIo.readCompressed(in, NbtAccounter.create(32L * 1024 * 1024));
            var size = tag.getList("size", Tag.TAG_INT);
            assertEquals(49, size.getInt(0));
            assertEquals(59, size.getInt(1));
            assertEquals(49, size.getInt(2));

            var blocks = tag.getList("blocks", Tag.TAG_COMPOUND);
            assertEquals(6270, blocks.size());

            var palette = tag.getList("palette", Tag.TAG_COMPOUND);
            assertEquals(22, palette.size());
            List<String> paletteNames = new ArrayList<>();
            Set<String> names = new LinkedHashSet<>();
            for (int i = 0; i < palette.size(); i++) {
                String name = palette.getCompound(i).getString("Name");
                paletteNames.add(name);
                names.add(name);
                assertFalse(name.contains("wheel_nexus"), "Old proposal name must not appear: " + name);
                assertFalse(name.contains("sundial_conduit"), "Old proposal name must not appear: " + name);
                assertFalse(name.contains("gilded_astrolabe"), "Old proposal name must not appear: " + name);
                assertFalse(name.contains("parallel_wheel"), "Old proposal name must not appear: " + name);
                assertFalse(name.contains("planner_resonance"), "Old proposal name must not appear: " + name);
                assertFalse(name.contains("wheelchair_storage_matrix"), "Old proposal name must not appear: " + name);
            }
            for (String stem : RENAMED_BLOCKS) {
                assertTrue(names.contains("ae2_lunyi:" + stem), "Missing renamed block in NBT palette: " + stem);
            }

            // 验证底座 (y <= 14) 严格满足 4 重中心对称，且唯一主控位于几何中心 (0, 4, 0)
            Map<String, String> byCenter = new HashMap<>();
            int keystones = 0;
            for (int i = 0; i < blocks.size(); i++) {
                var entry = blocks.getCompound(i);
                var p = entry.getList("pos", Tag.TAG_INT);
                int dx = p.getInt(0) - 24;
                int y = p.getInt(1);
                int dz = p.getInt(2) - 24;
                String bid = paletteNames.get(entry.getInt("state"));
                byCenter.put(dx + "," + y + "," + dz, bid);
                if ("ae2_lunyi:armillary_keystone".equals(bid)) {
                    keystones++;
                    assertEquals(0, dx);
                    assertEquals(4, y);
                    assertEquals(0, dz);
                }
            }
            assertEquals(1, keystones, "Exactly one centered armillary_keystone controller expected");

            // 确认四角斜角拱门 (±12, 4, ±12) 全部存在且对称
            for (int sx : new int[]{-12, 12}) {
                for (int sz : new int[]{-12, 12}) {
                    assertEquals("ae2_lunyi:armillary_corona_beacon", byCenter.get(sx + ",4," + sz),
                            "Corner diagonal gateway must be symmetrically present at (" + sx + ",4," + sz + ")");
                }
            }

            int baseAsym = 0;
            for (var e : byCenter.entrySet()) {
                String[] c = e.getKey().split(",");
                int x = Integer.parseInt(c[0]);
                int y = Integer.parseInt(c[1]);
                int z = Integer.parseInt(c[2]);
                if (y > 14) continue;
                String bid = e.getValue();
                if (!bid.equals(byCenter.get((-z) + "," + y + "," + x))
                        || !bid.equals(byCenter.get((-x) + "," + y + "," + (-z)))
                        || !bid.equals(byCenter.get(z + "," + y + "," + (-x)))) {
                    baseAsym++;
                }
            }
            assertEquals(0, baseAsym, "Entire base (y <= 14) must be 100% 4-fold centrally symmetric");
        }
    }

    @Test
    void allRenamedArmillaryAssetsAndMeshLayersBuildCleanly() {
        for (String stem : RENAMED_BLOCKS) {
            assertNotNull(getClass().getResource("/assets/ae2_lunyi/blockstates/" + stem + ".json"), stem + " blockstate");
            assertNotNull(getClass().getResource("/assets/ae2_lunyi/models/block/" + stem + ".json"), stem + " block model");
            assertNotNull(getClass().getResource("/assets/ae2_lunyi/models/item/" + stem + ".json"), stem + " item model");
            assertNotNull(getClass().getResource("/assets/ae2_lunyi/textures/block/" + stem + ".png"), stem + " side texture");
            assertNotNull(getClass().getResource("/assets/ae2_lunyi/textures/block/" + stem + "_top.png"), stem + " top texture");
            assertNotNull(getClass().getResource("/data/ae2_lunyi/loot_table/blocks/" + stem + ".json"), stem + " loot table");
            assertNotNull(getClass().getResource("/data/ae2_lunyi/recipe/" + stem + ".json"), stem + " recipe");
        }
        assertNotNull(getClass().getResource("/assets/ae2_lunyi/blockstates/armillary_part.json"));
        assertNotNull(getClass().getResource("/assets/ae2_lunyi/models/block/armillary_part.json"));
        assertNotNull(getClass().getResource("/assets/ae2_lunyi/models/item/armillary_builder.json"));
        assertNotNull(getClass().getResource("/assets/ae2_lunyi/textures/item/armillary_builder.png"));
        assertNotNull(getClass().getResource("/data/ae2_lunyi/recipe/armillary_builder.json"));

        // 验证 3D 成型动画网格的每个图层都能无异常生成有效四边形顶点
        for (ArmillaryMesh.Layer layer : ArmillaryMesh.Layer.values()) {
            ArmillaryMesh.Vertex[] verts = layer.build();
            assertNotNull(verts, "Layer " + layer + " returned null");
            assertTrue(verts.length > 0 && verts.length % 4 == 0,
                    "Layer " + layer + " must produce non-empty quad vertices, got " + verts.length);
        }
    }
}
