package com.dianzhong.lunyi.world;

import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;

public final class PrismGenerator extends ChunkGenerator {
    public static final MapCodec<PrismGenerator> CODEC = BiomeSource.CODEC.fieldOf("biome_source")
            .xmap(PrismGenerator::new, PrismGenerator::getBiomeSource);

    public PrismGenerator(BiomeSource source) { super(source); }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }

    // Height queries often sample several hundred columns from the same chunk.
    private record Sample(long seed, int cx, int cz, PrismTerrain terrain) {}
    private final ThreadLocal<Sample> last = new ThreadLocal<>();

    private PrismTerrain terrain(RandomState random, int cx, int cz) {
        long seed = random.getOrCreateRandomFactory(PrismRealm.ID).at(0,0,0).nextLong();
        var sample = last.get();
        if (sample == null || sample.cx != cx || sample.cz != cz || sample.seed != seed) {
            sample = new Sample(seed,cx,cz,new PrismTerrain(seed,cx,cz));
            last.set(sample);
        }
        return sample.terrain;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random,
                                                        StructureManager manager, ChunkAccess chunk) {
        var pos = chunk.getPos();
        var terrain = terrain(random,pos.x,pos.z);
        var ocean = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        var surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        var cursor = new BlockPos.MutableBlockPos();
        for (int y = 0; y < PrismTerrain.HEIGHT; y++) {
            for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                var m = terrain.at(x,y,z);
                if (m == PrismTerrain.Material.AIR) continue;
                var state = PrismRealm.state(m);
                chunk.setBlockState(cursor.set(pos.getMinBlockX()+x,y,pos.getMinBlockZ()+z),state,false);
                if (state.getBlock() instanceof EntityBlock entityBlock) {
                    // ProtoChunk does not create block entities from a raw noise-stage write.
                    chunk.setBlockEntity(entityBlock.newBlockEntity(cursor.immutable(),state));
                }
                ocean.update(x,y,z,state);
                surface.update(x,y,z,state);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        var sample = terrain(random,x>>4,z>>4);
        for (int y = Math.min(level.getMaxBuildHeight(),PrismTerrain.HEIGHT)-1;
             y >= Math.max(0,level.getMinBuildHeight()); y--) {
            var m = sample.at(x&15,y,z&15);
            if (m != PrismTerrain.Material.AIR && type.isOpaque().test(PrismRealm.state(m))) return y+1;
        }
        return level.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        var sample = terrain(random,x>>4,z>>4);
        var states = new BlockState[level.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = level.getMinBuildHeight()+i;
            states[i] = PrismRealm.state(y >= 0 && y < PrismTerrain.HEIGHT
                    ? sample.at(x&15,y,z&15) : PrismTerrain.Material.AIR);
        }
        return new NoiseColumn(level.getMinBuildHeight(),states);
    }

    @Override public int getMinY() { return 0; }
    @Override public int getGenDepth() { return PrismTerrain.HEIGHT; }
    @Override public int getSeaLevel() { return 0; }
    @Override public int getSpawnHeight(LevelHeightAccessor level) { return PrismTerrain.LANDING+1; }

    // All geometry is already part of the column sample. Never run overworld structures or biome features.
    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> structures, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random,seed,biomeSource,Stream.empty());
    }

    @Override public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                                       StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}
    @Override public void buildSurface(WorldGenRegion level, StructureManager manager, RandomState random, ChunkAccess chunk) {}
    @Override public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager manager) {}
    @Override public void spawnOriginalMobs(WorldGenRegion level) {}
    @Override public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {}
}
