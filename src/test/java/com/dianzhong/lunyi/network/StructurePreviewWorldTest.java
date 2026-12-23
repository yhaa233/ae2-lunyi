package com.dianzhong.lunyi.network;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureEntityInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece;
import org.junit.jupiter.api.Test;

class StructurePreviewWorldTest {
    @Test
    void biomeMarkersAndTaigaTreesCanQueryTheWorldAndPreviewWrites() {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        var view = new StructurePreviewWorld(level, 1);
        var pos = new BlockPos(-33, 72, 1);
        var biome = level.getBiomeManager().getBiome(pos);
        assertSame(biome, view.getBiome(pos));
        assertTrue(TreeFeature.validTreePos(view, pos));
        assertTrue(view.setBlock(pos, Blocks.STONE.defaultBlockState(), 2));
        assertFalse(TreeFeature.validTreePos(view, pos));
        assertTrue(view.setBlock(pos, Blocks.WATER.defaultBlockState(), 2));
        assertTrue(view.isFluidAtPosition(pos, fluid -> fluid.isSource()));
        assertThrows(StructurePreviewWorld.NeedsServerLevel.class, view::getLevel);
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test
    void itemFrameProcessorRunsOnlyAtTheRotatedDestination() {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getLevel()).thenReturn(level);
        var view = new StructurePreviewWorld(level, 42);
        var source = new BlockPos(50, 60, 25);
        var target = new BlockPos(-11, 80, 21);
        var calls = new java.util.ArrayList<BlockPos>();
        var settings = new StructurePlaceSettings().addProcessor(new StructureProcessor() {
            @Override protected StructureProcessorType<?> getType() { return null; }

            @Override
            public StructureEntityInfo processEntity(LevelReader world, BlockPos seedPos, StructureEntityInfo raw,
                    StructureEntityInfo placed, StructurePlaceSettings placement, StructureTemplate template) {
                assertSame(level, ((ServerLevelAccessor) world).getLevel());
                calls.add(placed.blockPos);
                placed.nbt.putString("Item", "gem");
                return placed;
            }
        });
        var data = new CompoundTag();
        data.putString("id", "minecraft:item_frame");
        var raw = new StructureEntityInfo(new Vec3(2.5, 1, 1.5), new BlockPos(2, 1, 1), data);
        assertTrue(StructurePreviewWorld.captureEntities(view, new StructureTemplate(), source, settings, List.of(raw)));
        assertEquals(1, view.entities.size());
        assertTrue(calls.isEmpty());
        var spawn = view.entities.getFirst();
        var result = spawn.processors().process(level, Vec3.atBottomCenterOf(target), Rotation.CLOCKWISE_90, spawn.data().copy());
        assertEquals(List.of(target), calls);
        assertEquals("gem", result.nbt.getString("Item"));
        assertFalse(spawn.data().contains("Item"));
        assertFalse(raw.nbt.contains("Item"));
    }

    @Test
    void largeRotatedTemplatesOnlyProcessTheirOwnChunkWithoutDroppingBlocks() {
        var world = new StructurePreviewWorld(mock(ServerLevel.class), 42);
        var offset = new BlockPos(-16, 60, -32);
        var settings = new StructurePlaceSettings().setRotation(Rotation.CLOCKWISE_90)
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK);
        var blocks = new java.util.ArrayList<StructureBlockInfo>();
        for (int x = 0; x < 64; x++) {
            for (int z = 1; z <= 64; z++) {
                blocks.add(new StructureBlockInfo(new BlockPos(x, 0, z), Blocks.STONE.defaultBlockState(), null));
            }
        }
        var seen = new java.util.HashSet<BlockPos>();
        for (int x = -80; x < -16; x += 16) {
            for (int z = -32; z < 32; z += 16) {
                var box = new BoundingBox(x, -64, z, x + 15, 319, z + 15);
                settings.setBoundingBox(box);
                var slice = StructurePreviewWorld.chunkBlocks(world, offset, settings, blocks);
                assertEquals(256, slice.size());
                for (var info : slice) {
                    assertTrue(box.isInside(offset.offset(info.pos().rotate(Rotation.CLOCKWISE_90))));
                    assertTrue(seen.add(info.pos()));
                }
            }
        }
        assertEquals(blocks.size(), seen.size());
        settings.addProcessor(mock(StructureProcessor.class));
        assertSame(blocks, StructurePreviewWorld.chunkBlocks(world, offset, settings, blocks));
    }

    @Test
    void outOfHeightPlacementLeavesTheWorldUntouched() {
        var level = mock(ServerLevel.class);
        var origin = new BlockPos(0, 253, 0);
        var stone = Blocks.STONE.defaultBlockState();
        var blueprint = CreationBlueprint.normalize(List.of(
                new ScepterPreviewPayload.GhostBlock(BlockPos.ZERO, stone),
                new ScepterPreviewPayload.GhostBlock(new BlockPos(6, 67, 3), stone)),
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(), List.of(), List.of());
        when(level.isOutsideBuildHeight(new BlockPos(-3, 320, 6))).thenReturn(true);
        assertFalse(blueprint.place(level, origin, Rotation.CLOCKWISE_90));
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test
    void fullStructurePagesReassembleAndPlaceFromSameFixedCorner() {
        var writes = new java.util.ArrayList<ScepterPreviewPayload.GhostBlock>();
        var start = new BlockPos(-325, 46, 188);
        var state = Blocks.OAK_STAIRS.defaultBlockState();
        for (int i = 0; i < 35000; i++) {
            writes.add(new ScepterPreviewPayload.GhostBlock(start.offset(i % 100, i / 10000, i / 100 % 100), state));
        }
        var plan = CreationBlueprint.normalize(writes, new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(), List.of(), List.of());
        var pages = new java.util.ArrayList<ScepterPreviewPayload>();
        plan.send(11, pages::add);
        assertEquals(3, pages.size());
        int count = 0;
        for (var page : pages) {
            var buf = io.netty.buffer.Unpooled.buffer();
            try {
                ScepterPreviewPayload.STREAM_CODEC.encode(buf, page);
                assertTrue(buf.readableBytes() < 1048576);
                var decoded = ScepterPreviewPayload.STREAM_CODEC.decode(buf);
                for (var b : decoded.blocks()) {
                    assertEquals(writes.get(count++).offset(), b.offset().offset(start));
                    assertSame(state, b.state());
                }
                assertEquals(count == writes.size(), decoded.last());
            } finally {
                buf.release();
            }
        }
        assertEquals(writes.size(), count);
        var level = mock(ServerLevel.class);
        var origin = new BlockPos(-10, 62, 42);
        var small = CreationBlueprint.normalize(List.of(writes.getFirst(), writes.getLast()),
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(), List.of(), List.of());
        for (var rotation : Rotation.values()) {
            assertTrue(small.place(level, origin, rotation));
            verify(level).setBlock(eq(origin), eq(state.rotate(rotation)), anyInt());
            var last = writes.getLast().offset().subtract(start).rotate(rotation);
            verify(level).setBlock(eq(origin.offset(last)), eq(state.rotate(rotation)), anyInt());
        }
    }


    @Test
    void rotatedJigsawProjectsTheTemplateStateAtItsWorldPosition() throws Exception {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        var template = new StructureTemplate();
        template.load(BuiltInRegistries.BLOCK.asLookup(), TagParser.parseTag(
                "{size:[2,1,1],palette:[{Name:'minecraft:oak_stairs',Properties:{facing:'north'}}],blocks:[{pos:[1,0,0],state:0}],entities:[{pos:[1.5d,0.0d,0.5d],blockPos:[1,0,0],nbt:{id:\"minecraft:pig\"}}]}"));
        var manager = mock(StructureTemplateManager.class);
        when(manager.getOrCreate(any())).thenReturn(template);
        var element = StructurePoolElement.single("test:stairs").apply(StructureTemplatePool.Projection.RIGID);
        var origin = new BlockPos(-8, 90, 18);
        var rotation = Rotation.CLOCKWISE_90;
        var box = element.getBoundingBox(manager, origin, rotation);
        var piece = new PoolElementStructurePiece(manager, element, origin, 0, rotation, box, LiquidSettings.IGNORE_WATERLOGGING);
        var start = mock(StructureStart.class);
        when(start.getPieces()).thenReturn(List.of(piece));
        when(start.getBoundingBox()).thenReturn(box);
        var world = new StructurePreviewWorld(level, 22L);
        var blocks = world.project(start, new ChunkPos(origin));
        assertEquals(1, world.entities.size());
        assertEquals("minecraft:pig", world.entities.getFirst().data().getString("id"));
        assertEquals(1, blocks.size());
        assertEquals(origin.south(), blocks.getFirst().offset());
        assertEquals(Direction.EAST, blocks.getFirst().state().getValue(StairBlock.FACING));
    }

    @Test
    void jigsawFinalStateUsesEnabledFeaturesInThePreviewWorld() throws Exception {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.registryAccess()).thenReturn(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        when(level.enabledFeatures()).thenReturn(FeatureFlags.DEFAULT_FLAGS);
        var template = new StructureTemplate();
        template.load(BuiltInRegistries.BLOCK.asLookup(), TagParser.parseTag("""
                {size:[1,1,1],palette:[{Name:'minecraft:jigsaw'}],
                 blocks:[{pos:[0,0,0],state:0,nbt:{final_state:'minecraft:oak_stairs[facing=east]'}}],entities:[]}
                """));
        var manager = mock(StructureTemplateManager.class);
        when(manager.getOrCreate(any())).thenReturn(template);
        var element = StructurePoolElement.single("test:connector").apply(StructureTemplatePool.Projection.RIGID);
        var origin = new BlockPos(3, 70, -11);
        var box = element.getBoundingBox(manager, origin, Rotation.NONE);
        var piece = new PoolElementStructurePiece(manager, element, origin, 0, Rotation.NONE, box, LiquidSettings.IGNORE_WATERLOGGING);
        var start = mock(StructureStart.class);
        when(start.getPieces()).thenReturn(List.of(piece));
        when(start.getBoundingBox()).thenReturn(box);
        var blocks = new StructurePreviewWorld(level, 42).project(start, new ChunkPos(origin));
        assertEquals(1, blocks.size());
        assertTrue(blocks.getFirst().state().is(Blocks.OAK_STAIRS));
        assertEquals(Direction.EAST, blocks.getFirst().state().getValue(StairBlock.FACING));
        verify(level, atLeastOnce()).enabledFeatures();
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test
    void markerRequiringRealWorldIsDeferredUntilRotatedPlacement() throws Exception {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getLevel()).thenReturn(level);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        var template = new StructureTemplate();
        template.load(BuiltInRegistries.BLOCK.asLookup(), TagParser.parseTag("""
                {size:[4,1,1],palette:[{Name:'minecraft:stone'},{Name:'minecraft:structure_block'}],
                 blocks:[{pos:[0,0,0],state:0},{pos:[3,0,0],state:0},
                         {pos:[1,0,0],state:1,nbt:{mode:'DATA',metadata:'revenant'}},
                         {pos:[2,0,0],state:1,nbt:{mode:'DATA',metadata:'revenant'}}],entities:[]}
                """));
        var manager = mock(StructureTemplateManager.class);
        when(manager.getOrCreate(any())).thenReturn(template);
        var origin = new BlockPos(3, 70, -11);
        var calls = new java.util.ArrayList<BlockPos>();
        var piece = new TemplateStructurePiece(StructurePieceType.DESERT_PYRAMID_PIECE, 0, manager,
                ResourceLocation.parse("test:markers"), "test:markers",
                new StructurePlaceSettings().addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK), origin) {
            @Override
            protected void handleDataMarker(String name, BlockPos pos, ServerLevelAccessor world,
                                            RandomSource random, BoundingBox box) {
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                assertSame(level, world.getLevel());
                assertTrue(box.isInside(pos));
                calls.add(pos);
            }
        };
        var start = mock(StructureStart.class);
        when(start.getPieces()).thenReturn(List.of(piece));
        when(start.getBoundingBox()).thenReturn(piece.getBoundingBox());
        var preview = new StructurePreviewWorld(level, 42);
        var writes = preview.project(start, new ChunkPos(origin));
        assertEquals(2, preview.markers.size());
        assertTrue(calls.isEmpty());
        verify(level, never()).setBlock(any(), any(), anyInt());
        var plan = CreationBlueprint.normalize(writes, preview.saveBlockEntities(), preview.entities, preview.markers);
        var target = new BlockPos(-42, 80, 15);
        assertTrue(plan.place(level, target, Rotation.CLOCKWISE_90));
        assertEquals(List.of(target.south(), target.south(2)), calls);
    }

    @Test
    void monumentRetainsAllThreeGuardiansWithoutSpawningThemInThePreview() {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getHeight()).thenReturn(384);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getSeaLevel()).thenReturn(63);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        var piece = new net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces.MonumentBuilding(
                RandomSource.create(42L), 0, 0, Direction.SOUTH);
        var start = mock(StructureStart.class);
        when(start.getPieces()).thenReturn(List.of(piece));
        when(start.getBoundingBox()).thenReturn(piece.getBoundingBox());
        var world = new StructurePreviewWorld(level, 42L);
        var blocks = world.project(start, new ChunkPos(0, 0));
        assertEquals(3, world.entities.size());
        assertTrue(blocks.stream().anyMatch(b -> b.state().is(Blocks.PRISMARINE)));
        verify(level, never()).addFreshEntity(any());
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test
    void proceduralPyramidProjectsItsBlocksWithoutPlacingThemInTheServerLevel() {
        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.getHeight()).thenReturn(384);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getChunkSource().getGenerator().getFirstFreeHeight(anyInt(), anyInt(), any(), eq(level), any())).thenReturn(70);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);
        var piece = new DesertPyramidPiece(RandomSource.create(42L), -16, 16);
        var start = mock(StructureStart.class);
        when(start.getPieces()).thenReturn(List.of(piece));
        when(start.getBoundingBox()).thenReturn(piece.getBoundingBox());

        var blocks = new StructurePreviewWorld(level, 42L).project(start, new ChunkPos(-1, 1));
        assertTrue(blocks.stream().anyMatch(block -> block.state().is(Blocks.SANDSTONE)));
        assertTrue(blocks.stream().anyMatch(block -> block.offset().getY() > 70));
        assertTrue(blocks.stream().filter(b -> !b.state().isAir()).count() > 2048);
        verify(level, never()).setBlock(any(), any(), anyInt());
    }

    @Test
    void prismImpactProjectsCraterAndCentralLootChestInPreviewWorld() throws Exception {
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var biomes = new net.minecraft.core.MappedRegistry<>(net.minecraft.core.registries.Registries.BIOME, com.mojang.serialization.Lifecycle.stable());
        var plains = biomes.register(net.minecraft.world.level.biome.Biomes.PLAINS,
                mock(net.minecraft.world.level.biome.Biome.class), net.minecraft.core.RegistrationInfo.BUILT_IN);
        biomes.freeze();
        biomes.bindTags(java.util.Map.of(net.minecraft.tags.BiomeTags.IS_OVERWORLD, List.of(plains)));
        var ops = net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                net.minecraft.core.HolderLookup.Provider.create(java.util.stream.Stream.of(biomes.asLookup())));
        com.dianzhong.lunyi.world.PrismImpactStructure impact;
        try (var in = getClass().getResourceAsStream("/data/ae2_lunyi/worldgen/structure/prism_impact.json")) {
            assertNotNull(in);
            var parsed = net.minecraft.world.level.levelgen.structure.Structure.DIRECT_CODEC
                    .parse(ops, com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)))
                    .getOrThrow();
            impact = assertInstanceOf(com.dianzhong.lunyi.world.PrismImpactStructure.class, parsed);
        }

        var level = mock(ServerLevel.class, RETURNS_DEEP_STUBS);
        when(level.dimension()).thenReturn(net.minecraft.world.level.Level.NETHER);
        when(level.getMinBuildHeight()).thenReturn(-64);
        when(level.getMaxBuildHeight()).thenReturn(320);
        when(level.getSeaLevel()).thenReturn(63);
        when(level.getSeed()).thenReturn(2026L);
        when(level.registryAccess()).thenReturn(registries);
        when(level.getChunkSource().getChunkNow(anyInt(), anyInt())).thenReturn(null);

        var start = impact.createSummonStart(level, new ChunkPos(0, 0));
        assertTrue(start.isValid());
        var world = new StructurePreviewWorld(level, 2026L);
        var writes = world.project(start, new ChunkPos(0, 0));
        var blueprint = CreationBlueprint.normalize(writes, world.saveBlockEntities(), world.entities, world.markers);

        assertNotNull(blueprint);
        assertTrue(blueprint.blocks().size() > 4000, "Crater blueprint should contain thousands of blocks");
        assertFalse(blueprint.air().isEmpty(), "Crater blueprint should carve bowl and interior chamber air");
        assertEquals(1, blueprint.blocks().stream().filter(b -> b.state().is(Blocks.CHEST)).count());
        assertTrue(blueprint.tags().values().stream()
                .anyMatch(tag -> "ae2_lunyi:chests/prism_impact".equals(tag.getString("LootTable"))));
        verify(level, never()).setBlock(any(), any(), anyInt());
    }
}
