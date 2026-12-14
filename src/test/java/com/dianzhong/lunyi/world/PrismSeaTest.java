package com.dianzhong.lunyi.world;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.google.gson.JsonElement;
import com.dianzhong.lunyi.block.PrismCacheBlock;
import com.dianzhong.lunyi.block.PrismRiftBlock;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.util.RandomSource;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import org.junit.jupiter.api.Test;

class PrismSeaTest {
    private JsonElement json(String folder) throws Exception {
        try (var in = getClass().getResourceAsStream("/data/ae2_lunyi/"+folder+"/prism_sea.json")) {
            assertNotNull(in);
            return JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8));
        }
    }

    @Test
    void decodeDimensionAndGenerateRealChunks() throws Exception {
        var biomes = new MappedRegistry<>(Registries.BIOME,Lifecycle.stable());
        var types = new MappedRegistry<>(Registries.DIMENSION_TYPE,Lifecycle.stable());
        var biome = Biome.DIRECT_CODEC.parse(JsonOps.INSTANCE,json("worldgen/biome")).getOrThrow();
        // Minecraft allocates an empty section with a plains holder before running the biome source.
        biomes.register(Biomes.PLAINS,Biome.DIRECT_CODEC.parse(JsonOps.INSTANCE,json("worldgen/biome")).getOrThrow(),
                RegistrationInfo.BUILT_IN);
        biomes.register(ResourceKey.create(Registries.BIOME,PrismRealm.ID),biome,RegistrationInfo.BUILT_IN);
        var type = DimensionType.DIRECT_CODEC.parse(JsonOps.INSTANCE,json("dimension_type")).getOrThrow();
        types.register(ResourceKey.create(Registries.DIMENSION_TYPE,PrismRealm.ID),type,RegistrationInfo.BUILT_IN);
        biomes.freeze();
        types.freeze();
        var ops = RegistryOps.create(JsonOps.INSTANCE,HolderLookup.Provider.create(Stream.of(biomes.asLookup(),types.asLookup())));
        var stem = LevelStem.CODEC.parse(ops,json("dimension")).getOrThrow();
        var generator = assertInstanceOf(PrismGenerator.class,stem.generator());
        assertSame(type,stem.type().value());
        assertSame(biome,generator.getBiomeSource().possibleBiomes().iterator().next().value());
        assertEquals(type.height(),generator.getGenDepth());
        assertEquals(type.minY(),generator.getMinY());
        assertEquals(PrismRealm.ID,type.effectsLocation());
        var random = mock(RandomState.class);
        when(random.getOrCreateRandomFactory(PrismRealm.ID)).thenReturn(new XoroshiroRandomSource(70241L).forkPositional());
        var height = LevelHeightAccessor.create(type.minY(),type.height());
        var cursor = new BlockPos.MutableBlockPos();
        for (var pos : new ChunkPos[]{new ChunkPos(0,0),new ChunkPos(-1,-1),new ChunkPos(3,-2),new ChunkPos(6,1)}) {
            var chunk = new ProtoChunk(pos,UpgradeData.EMPTY,height,biomes,null);
            chunk.fillBiomesFromNoise(generator.getBiomeSource(),null);
            assertSame(biome,chunk.getSection(0).getNoiseBiome(0,0,0).value());
            generator.fillFromNoise(null,random,null,chunk).join();
            for (int x = pos.getMinBlockX(); x <= pos.getMaxBlockX(); x++) {
                for (int z = pos.getMinBlockZ(); z <= pos.getMaxBlockZ(); z++) {
                    int top = 0;
                    var column = generator.getBaseColumn(x,z,height,random);
                    for (int y = 0; y < type.height(); y++) {
                        var block = chunk.getBlockState(cursor.set(x,y,z));
                        assertSame(column.getBlock(y),block);
                        if (block.isAir()) continue;
                        top = y+1;
                        assertEquals("ae2_lunyi",BuiltInRegistries.BLOCK.getKey(block.getBlock()).getNamespace());
                    }
                    assertEquals(top,generator.getBaseHeight(x,z,Heightmap.Types.WORLD_SURFACE_WG,height,random));
                    assertEquals(top,chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG,x&15,z&15)+1);
                }
            }
        }
        // Seed 38 places a chest on the corner of four chunks and a rift on the same island.
        var factory = mock(PositionalRandomFactory.class);
        var source = mock(RandomSource.class);
        when(random.getOrCreateRandomFactory(PrismRealm.ID)).thenReturn(factory);
        when(factory.at(0,0,0)).thenReturn(source);
        when(source.nextLong()).thenReturn(38L);
        int chests=0, rifts=0;
        for (int x=-1;x<=1;x++) for (int z=-2;z<=1;z++) {
            var chunk = new ProtoChunk(new ChunkPos(x,z),UpgradeData.EMPTY,height,biomes,null);
            generator.fillFromNoise(null,random,null,chunk).join();
            for (var entity : chunk.getBlockEntities().values()) {
                var anchor = entity.getBlockPos();
                assertSame(entity.getBlockState(),chunk.getBlockState(anchor));
                assertSame(entity.getBlockState(),generator.getBaseColumn(anchor.getX(),anchor.getZ(),height,random)
                        .getBlock(anchor.getY()));
                assertTrue(chunk.getBlockState(anchor.above()).isAir());
                if (entity instanceof PrismCacheBlock.Cache) {
                    assertEquals(new BlockPos(16,114,-16),anchor);
                    chests++;
                } else {
                    assertInstanceOf(PrismRiftBlock.Anchor.class,entity);
                    assertEquals(new BlockPos(-12,113,12),anchor);
                    rifts++;
                }
            }
        }
        assertEquals(1,chests);
        assertEquals(1,rifts);
    }

    @Test void allHarvestablePrismMaterialsRequireAPickaxeAndDropThemselves() throws Exception {
        try (var tag = getClass().getResourceAsStream("/data/minecraft/tags/block/mineable/pickaxe.json")) {
            assertNotNull(tag);
            var values = JsonParser.parseReader(new InputStreamReader(tag,StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values");
            for (var m : PrismTerrain.Material.values()) {
                if (m == PrismTerrain.Material.AIR) continue;
                var id = "ae2_lunyi:"+m.id();
                assertEquals(m.tile(),values.contains(new JsonPrimitive(id)),id);
                if (!m.tile()) continue;
                assertTrue(PrismRealm.state(m).requiresCorrectToolForDrops(),id);
                try (var loot = getClass().getResourceAsStream("/data/ae2_lunyi/loot_table/blocks/"+m.id()+".json")) {
                    assertNotNull(loot,id);
                    var pool = JsonParser.parseReader(new InputStreamReader(loot,StandardCharsets.UTF_8))
                            .getAsJsonObject().getAsJsonArray("pools").get(0).getAsJsonObject();
                    assertEquals(id,pool.getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString());
                }
            }
        }
    }

    @Test void landmarkFrequencyAndAccessAreStable() {
        int courts=0, rifts=0;
        for (long i=0;i<100000;i++) {
            if (PrismTerrain.hasCourt(i)) courts++;
            if (PrismTerrain.hasRift(i)) rifts++;
        }
        assertTrue(courts>850 && courts<1150);
        assertTrue(rifts>19000 && rifts<21000);
        for (long seed : new long[]{38,1585,1613,2382}) {
            var garden = new PrismTerrain(seed,1,-1);
            for (int z=2;z<=9;z++) {
                assertNotEquals(PrismTerrain.Material.AIR,garden.at(0,112,z));
                assertEquals(PrismTerrain.Material.AIR,garden.at(0,113,z));
                assertEquals(PrismTerrain.Material.AIR,garden.at(0,114,z));
            }
        }
    }

    @Test
    void seedChangesGeographyButKeepsLandingOpenAndPaletteExclusive() {
        int changes = 0;
        for (var m : PrismTerrain.Material.values()) {
            var state = PrismRealm.state(m);
            if (m == PrismTerrain.Material.AIR) assertTrue(state.isAir());
            else assertEquals("ae2_lunyi:"+m.id(),BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        }
        for (int i = -5; i <= 5; i++) {
            var a = new PrismTerrain(20,i,0);
            var b = new PrismTerrain(21,i,0);
            var repeat = new PrismTerrain(20,i,0);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < PrismTerrain.HEIGHT; y++) {
                assertSame(a.at(x,y,z),repeat.at(x,y,z));
                if (a.at(x,y,z) != b.at(x,y,z)) changes++;
            }
        }
        assertTrue(changes > 10000);
        for (long seed : new long[]{1,-7,91239,Long.MAX_VALUE}) {
            var start = new PrismTerrain(seed,0,0);
            assertEquals(PrismTerrain.Material.FROST,start.at(0,112,0));
            for (int y = 113; y <= 120; y++) assertEquals(PrismTerrain.Material.AIR,start.at(0,y,0));
        }
    }

    @Test
    void landingSearchAvoidsBlockedAndUnsupportedDestinations() {
        var level = mock(ServerLevel.class,withSettings().stubOnly());
        var p = new BlockPos(0,113,0);
        var states = Map.of(p.below(),Blocks.STONE.defaultBlockState(),p.above(),Blocks.STONE.defaultBlockState(),
                p.east().below(),PrismRealm.state(PrismTerrain.Material.OPAL));
        when(level.getWorldBorder()).thenReturn(new WorldBorder());
        when(level.getBlockState(any())).thenAnswer(call -> states.getOrDefault(call.getArgument(0),Blocks.AIR.defaultBlockState()));
        assertEquals(p.east(),PrismTravel.findLanding(level,p));
        assertNull(PrismTravel.findLanding(level,p.above(30)));
    }
}
