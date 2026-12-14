package com.dianzhong.lunyi.world;

import com.dianzhong.lunyi.ae2lunyi;
import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static com.dianzhong.lunyi.world.PrismImpact.*;

/** A random-spread Overworld structure. All its chunks share a single saved impact centre and seed. */
public final class PrismImpactStructure extends Structure {
    public static final MapCodec<PrismImpactStructure> CODEC = simpleCodec(PrismImpactStructure::new);
    private static final StructureType<PrismImpactStructure> TYPE = () -> CODEC;
    private static final StructurePieceType PIECE = (context,tag) -> new ImpactPiece(tag);
    static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID,"chests/prism_impact"));

    public static void register(IEventBus bus) {
        var types = DeferredRegister.create(Registries.STRUCTURE_TYPE,ae2lunyi.MODID);
        types.register("prism_impact",() -> TYPE);
        types.register(bus);
        var pieces = DeferredRegister.create(Registries.STRUCTURE_PIECE,ae2lunyi.MODID);
        pieces.register("prism_impact",() -> PIECE);
        pieces.register(bus);
    }

    private PrismImpactStructure(StructureSettings settings) { super(settings); }
    @Override public StructureType<?> type() { return TYPE; }

    private static int ground(GenerationContext context,int x,int z) {
        return context.chunkGenerator().getFirstOccupiedHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,
                context.heightAccessor(),context.randomState());
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        int x=context.chunkPos().getMiddleBlockX(), z=context.chunkPos().getMiddleBlockZ();
        int y=ground(context,x,z);
        int sea=context.chunkGenerator().getSeaLevel();
        if (y<sea || y+BOTTOM<context.heightAccessor().getMinBuildHeight()
                || y+TOP>=context.heightAccessor().getMaxBuildHeight()) return Optional.empty();
        // Avoid underwater centres, sheer cliffs and deep drops at the rim.
        for (int i=0;i<4;i++) {
            int edge=ground(context,x+(i==0 ? -24 : i==1 ? 24 : 0),z+(i==2 ? -24 : i==3 ? 24 : 0));
            if (edge<sea-2 || Math.abs(edge-y)>10) return Optional.empty();
        }
        var center=new BlockPos(x,y,z);
        long seed=context.random().nextLong();
        return Optional.of(new GenerationStub(center,builder -> builder.addPiece(new ImpactPiece(center,seed))));
    }

    static final class ImpactPiece extends StructurePiece {
        private final long seed;
        private final PrismImpact impact;

        ImpactPiece(BlockPos p,long seed) {
            super(PIECE,0,new BoundingBox(p.getX()-EXTENT,p.getY()+BOTTOM,p.getZ()-EXTENT,
                    p.getX()+EXTENT,p.getY()+TOP,p.getZ()+EXTENT));
            this.seed=seed;
            this.impact=new PrismImpact(seed);
        }

        ImpactPiece(CompoundTag tag) {
            super(PIECE,tag);
            seed=tag.getLong("ImpactSeed");
            impact=new PrismImpact(seed);
        }

        @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag) {
            tag.putLong("ImpactSeed",seed);
        }

        private static boolean soft(BlockState s) {
            return s.isAir() || s.canBeReplaced() || s.is(BlockTags.LEAVES) || s.is(BlockTags.OVERWORLD_NATURAL_LOGS)
                    || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE);
        }

        private static boolean natural(BlockState s) {
            return soft(s) || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.BASE_STONE_OVERWORLD)
                    || s.is(BlockTags.TERRACOTTA) || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE)
                    || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD);
        }

        @Override public void postProcess(WorldGenLevel world,StructureManager manager,ChunkGenerator generator,
                                           RandomSource random,BoundingBox clip,ChunkPos chunk,BlockPos origin) {
            if (!world.getLevel().dimension().equals(Level.OVERWORLD)) return;
            int cx=boundingBox.minX()+EXTENT, cz=boundingBox.minZ()+EXTENT, cy=boundingBox.minY()-BOTTOM;
            var p = new BlockPos.MutableBlockPos();
            // Never read or write across the current chunk's decoration boundary.
            for (int x=Math.max(boundingBox.minX(),clip.minX());x<=Math.min(boundingBox.maxX(),clip.maxX());x++) {
                for (int z=Math.max(boundingBox.minZ(),clip.minZ());z<=Math.min(boundingBox.maxZ(),clip.maxZ());z++) {
                    if (Math.hypot(x-cx,z-cz)>EXTENT) continue;
                    int top=world.getHeight(Heightmap.Types.WORLD_SURFACE_WG,x,z)-1;
                    int ground=Math.min(top,cy+TOP);
                    while (ground>cy+BOTTOM && soft(world.getBlockState(p.set(x,ground,z)))) ground--;
                    var column=impact.column(x-cx,z-cz,ground-cy);
                    if (column==null) continue;
                    int bottom=Math.max(clip.minY(),cy+BOTTOM);
                    int ceiling=Math.min(clip.maxY(),cy+TOP);
                    for (int y=ceiling;y>=bottom;y--) {
                        var material=column[y-cy-BOTTOM];
                        boolean chest=x==cx && z==cz && y==cy+CENTER_Y;
                        if (material==null || !chest && material==PrismTerrain.Material.AIR && y>top) continue;
                        var old=world.getBlockState(p.set(x,y,z));
                        if (old.hasBlockEntity() || old.is(BlockTags.FEATURES_CANNOT_REPLACE) || !natural(old)) continue;
                        if (chest) {
                            // Explicit facing avoids neighbour lookups outside the generating chunk.
                            createChest(world,clip,RandomSource.create(seed),p.immutable(),LOOT,Blocks.CHEST.defaultBlockState());
                            continue;
                        }
                        var next=PrismRealm.state(material);
                        if (old!=next) world.setBlock(p,next,Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
    }
}
