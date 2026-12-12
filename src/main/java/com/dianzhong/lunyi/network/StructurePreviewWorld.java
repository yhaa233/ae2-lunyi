package com.dianzhong.lunyi.network;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.BlackholeTickAccess;
import net.minecraft.world.ticks.LevelTickAccess;

/** Runs a disposable structure start against a local block overlay. Never hands a piece a writable server world. */
public final class StructurePreviewWorld implements WorldGenLevel {
    final List<CreationBlueprint.Spawn> entities = new ArrayList<>();
    final List<CreationBlueprint.Marker> markers = new ArrayList<>();

    /** A preview must never give a marker a real ServerLevel to mutate. */
    public static final class NeedsServerLevel extends UnsupportedOperationException {
        private NeedsServerLevel() {
            super("getLevel");
        }
    }

    @FunctionalInterface
    public interface MarkerAction {
        void run(BlockPos pos, ServerLevel level, RandomSource random, BoundingBox box);
    }

    public static void deferMarker(ServerLevelAccessor level, BlockPos pos, MarkerAction action) {
        var world = (StructurePreviewWorld) level;
        world.markers.add(new CreationBlueprint.Marker(pos.immutable(), world.terrain.getSeed() ^ pos.asLong(), action));
    }


    public static boolean captureElder(ServerLevelAccessor level, BoundingBox box, BlockPos pos) {
        if (!(level instanceof StructurePreviewWorld world)) return false;
        if (box.isInside(pos)) {
            var data = new CompoundTag();
            data.putString("id", "minecraft:elder_guardian");
            world.entities.add(new CreationBlueprint.Spawn(Vec3.atBottomCenterOf(pos), data,
                    Mirror.NONE, Rotation.NONE, true, null));
        }
        return true;
    }

    public static boolean captureEntities(ServerLevelAccessor level, StructureTemplate template, BlockPos offset,
                                          StructurePlaceSettings settings, List<StructureTemplate.StructureEntityInfo> infos) {
        if (!(level instanceof StructurePreviewWorld world)) return false;
        // Entity processors (e.g. Apotheosis' frame loot) may require a live level and a nearby player.
        // Resolve only template coordinates here. Run the processors once at the final destination.
        for (var info : infos) {
            var block = StructureTemplate.calculateRelativePosition(settings, info.blockPos).offset(offset);
            if (settings.getBoundingBox() != null && !settings.getBoundingBox().isInside(block)) continue;
            var pos = StructureTemplate.transformedVec3d(settings, info.pos).add(Vec3.atLowerCornerOf(offset));
            var processors = settings.getProcessors().isEmpty() ? null :
                    new CreationBlueprint.TemplateEntity(template, settings.copy(), info.pos, info.blockPos.immutable());
            world.entities.add(new CreationBlueprint.Spawn(pos, info.nbt.copy(), settings.getMirror(),
                    settings.getRotation(), settings.shouldFinalizeEntities(), processors));
        }
        return true;
    }

    private record Transform(BlockPos offset, Rotation rotation, Mirror mirror, BlockPos pivot) {}
    private final Map<List<StructureBlockInfo>, Map<Transform, Long2ObjectOpenHashMap<List<StructureBlockInfo>>>> partitions =
            new IdentityHashMap<>();

    /** Vanilla processes an entire template once per intersecting chunk before clipping it.
     * Index only independent, position-preserving processors. Custom processors keep the full list. */
    public static List<StructureBlockInfo> chunkBlocks(ServerLevelAccessor level, BlockPos offset,
            StructurePlaceSettings settings, List<StructureBlockInfo> blocks) {
        if (blocks.size() < 1024 || !(level instanceof StructurePreviewWorld world)) return blocks;
        var box = settings.getBoundingBox();
        if (box == null || (box.minX() >> 4) != (box.maxX() >> 4) || (box.minZ() >> 4) != (box.maxZ() >> 4)) return blocks;
        for (var processor : settings.getProcessors()) {
            if (processor.getClass() != BlockIgnoreProcessor.class
                    && processor.getClass() != JigsawReplacementProcessor.class) return blocks;
        }
        var key = new Transform(offset.immutable(), settings.getRotation(), settings.getMirror(),
                settings.getRotationPivot().immutable());
        var byTransform = world.partitions.computeIfAbsent(blocks, ignored -> new HashMap<>());
        var byChunk = byTransform.computeIfAbsent(key, ignored -> {
            var result = new Long2ObjectOpenHashMap<List<StructureBlockInfo>>();
            for (var info : blocks) {
                var pos = StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(offset);
                long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                result.computeIfAbsent(chunk, unused -> new ArrayList<>()).add(info);
            }
            return result;
        });
        return byChunk.getOrDefault(ChunkPos.asLong(box.minX() >> 4, box.minZ() >> 4), List.of());
    }

    private final Long2ObjectOpenHashMap<BlockEntity> blockEntities = new Long2ObjectOpenHashMap<>();
    private final ServerLevel terrain;
    private final int minY, maxY, seaLevel;
    private final Long2ObjectOpenHashMap<LevelChunk> terrainChunks =
            new Long2ObjectOpenHashMap<>();
    private final RandomSource random;
    // Preserve chunk-local write order for packet encoding and subsequent placement.
    private final Long2ObjectLinkedOpenHashMap<BlockState> writes =
            new Long2ObjectLinkedOpenHashMap<>();
    private ProtoChunk scratchChunk;

    StructurePreviewWorld(ServerLevel terrain, long seed) {
        this.terrain = terrain;
        this.minY = terrain.getMinBuildHeight();
        this.maxY = terrain.getMaxBuildHeight();
        this.seaLevel = terrain.getSeaLevel();
        this.random = RandomSource.create(seed);
    }

    List<GhostBlock> project(StructureStart start, ChunkPos origin) {
        BoundingBox bounds = start.getBoundingBox();
        BoundingBox first = start.getPieces().getFirst().getBoundingBox();
        var pivot = new BlockPos(first.getCenter().getX(), first.minY(), first.getCenter().getZ());
        var generator = terrain.getChunkSource().getGenerator();
        var manager = new net.minecraft.world.level.StructureManager(this,
                terrain.getServer().getWorldData().worldGenOptions(), null);
        var pieces = new PiecesContainer(start.getPieces());
        for (int cz = bounds.minZ() >> 4; cz <= bounds.maxZ() >> 4; cz++) {
            for (int cx = bounds.minX() >> 4; cx <= bounds.maxX() >> 4; cx++) {
                var chunk = new ChunkPos(cx, cz);
                var box = new BoundingBox(chunk.getMinBlockX(), terrain.getMinBuildHeight(), chunk.getMinBlockZ(),
                        chunk.getMaxBlockX(), terrain.getMaxBuildHeight() - 1, chunk.getMaxBlockZ());
                var placementRandom = GoldenScepterItem.structurePlacementRandom(terrain.getSeed(), origin, chunk);
                for (var piece : start.getPieces()) {
                    if (!piece.getBoundingBox().intersects(box)) continue;
                    int before = writes.size();
                    try {
                        piece.postProcess(this, manager, generator, placementRandom, box, chunk, pivot);
                    } catch (RuntimeException ex) {
                        // Some templates require a ServerLevel for their marker callbacks.
                        if (writes.size() == before && piece instanceof TemplateStructurePiece template) {
                            template.template().placeInWorld(this, template.templatePosition(), pivot,
                                    template.placeSettings().copy().setBoundingBox(box)
                                            .setKnownShape(true), placementRandom, 2);
                        } else {
                            throw ex;
                        }
                    }
                }
                if (start.getStructure() != null) {
                    start.getStructure().afterPlace(this, manager, generator, placementRandom, box, chunk, pieces);
                }
            }
        }
        partitions.clear();
        var result = new ArrayList<GhostBlock>(writes.size());
        for (var entry : writes.long2ObjectEntrySet()) {
            result.add(new GhostBlock(BlockPos.of(entry.getLongKey()), entry.getValue()));
        }
        return result;
    }

    Long2ObjectOpenHashMap<CompoundTag> saveBlockEntities() {
        var tags = new Long2ObjectOpenHashMap<CompoundTag>();
        blockEntities.forEach((pos, entity) -> tags.put(pos.longValue(), entity.saveWithFullMetadata(terrain.registryAccess())));
        return tags;
    }

    private LevelChunk terrainChunk(int x, int z) {
        long key = ChunkPos.asLong(x >> 4, z >> 4);
        if (!terrainChunks.containsKey(key)) {
            terrainChunks.put(key, terrain.getChunkSource().getChunkNow(x >> 4, z >> 4));
        }
        return terrainChunks.get(key);
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        var written = writes.get(pos.asLong());
        if (written != null) return written;
        var chunk = terrainChunk(pos.getX(), pos.getZ());
        return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags, int recursionLeft) {
        if (!ensureCanWrite(pos)) return false;
        long key = pos.asLong();
        var previous = writes.put(key, state);
        if (previous == null || !previous.is(state.getBlock())) {
            blockEntities.remove(key);
            if (state.getBlock() instanceof EntityBlock block) {
                var entity = block.newBlockEntity(pos.immutable(), state);
                if (entity != null) blockEntities.put(key, entity);
            }
        }
        return true;
    }

    @Override
    public boolean removeBlock(BlockPos pos, boolean moving) {
        return setBlock(pos, getFluidState(pos).createLegacyBlock(), 0);
    }

    @Override
    public boolean destroyBlock(BlockPos pos, boolean drop, Entity cause, int recursionLeft) {
        return !getBlockState(pos).isAir() && removeBlock(pos, false);
    }

    @Override
    public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
        return predicate.test(getBlockState(pos));
    }

    @Override
    public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
        return predicate.test(getFluidState(pos));
    }

    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { return blockEntities.get(pos.asLong()); }
    @Override public boolean ensureCanWrite(BlockPos pos) { return pos.getY() >= minY && pos.getY() < maxY; }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        var chunk = terrainChunk(x, z);
        if (chunk != null) return chunk.getHeight(type, x & 15, z & 15) + 1;
        var source = terrain.getChunkSource();
        return source.getGenerator().getFirstFreeHeight(x, z, type, terrain, source.randomState());
    }

    @Override
    public ProtoChunk getChunk(int x, int z, ChunkStatus status, boolean requireChunk) {
        if (scratchChunk == null || scratchChunk.getPos().x != x || scratchChunk.getPos().z != z) {
            scratchChunk = new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, terrain,
                    terrain.registryAccess().registryOrThrow(Registries.BIOME), null);
        }
        return scratchChunk;
    }

    @Override public boolean hasChunk(int x, int z) { return terrain.hasChunk(x, z); }
    @Override public int getHeight() { return maxY - minY; }
    @Override public int getMinBuildHeight() { return minY; }
    @Override public int getSeaLevel() { return seaLevel; }
    @Override public long getSeed() { return terrain.getSeed(); }
    @Override public RandomSource getRandom() { return random; }
    @Override public BiomeManager getBiomeManager() { return terrain.getBiomeManager(); }
    @Override public Holder<Biome> getNoiseBiome(int x, int y, int z) { return terrain.getNoiseBiome(x, y, z); }
    @Override public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) { return terrain.getUncachedNoiseBiome(x, y, z); }
    @Override public FeatureFlagSet enabledFeatures() { return terrain.enabledFeatures(); }
    @Override public RegistryAccess registryAccess() { return terrain.registryAccess(); }
    @Override public DimensionType dimensionType() { return terrain.dimensionType(); }
    @Override public boolean isClientSide() { return false; }
    @Override public LevelData getLevelData() { return terrain.getLevelData(); }
    @Override public WorldBorder getWorldBorder() { return terrain.getWorldBorder(); }
    @Override public DifficultyInstance getCurrentDifficultyAt(BlockPos pos) { return terrain.getCurrentDifficultyAt(pos); }
    @Override public int getSkyDarken() { return terrain.getSkyDarken(); }
    @Override public float getShade(Direction face, boolean shade) { return terrain.getShade(face, shade); }
    @Override public LevelLightEngine getLightEngine() { return terrain.getLightEngine(); }

    // Keep preview-only ticks, notifications and entity queries isolated from the destination.
    @Override public ServerLevel getLevel() { throw new NeedsServerLevel(); }
    @Override public MinecraftServer getServer() { return null; }
    @Override public ChunkSource getChunkSource() { throw new UnsupportedOperationException("preview chunk source"); }
    @Override public LevelTickAccess<Block> getBlockTicks() { return BlackholeTickAccess.emptyLevelList(); }
    @Override public LevelTickAccess<Fluid> getFluidTicks() { return BlackholeTickAccess.emptyLevelList(); }
    @Override public long nextSubTickCount() { return 0; }
    @Override public void scheduleTick(BlockPos pos, Block block, int delay) {}
    @Override public void scheduleTick(BlockPos pos, Fluid fluid, int delay) {}
    @Override public void scheduleTick(BlockPos pos, Block block, int delay, net.minecraft.world.ticks.TickPriority priority) {}
    @Override public void scheduleTick(BlockPos pos, Fluid fluid, int delay, net.minecraft.world.ticks.TickPriority priority) {}
    @Override public boolean addFreshEntity(Entity entity) { return false; }
    @Override public List<Player> players() { return List.of(); }
    @Override public List<Entity> getEntities(Entity except, AABB box, Predicate<? super Entity> test) { return List.of(); }
    @Override public <T extends Entity> List<T> getEntities(EntityTypeTest<Entity, T> type, AABB box, Predicate<? super T> test) {
        return List.of();
    }
    @Override public void playSound(Player player, BlockPos pos, SoundEvent sound, SoundSource source, float volume, float pitch) {}
    @Override public void addParticle(ParticleOptions data, double x, double y, double z, double dx, double dy, double dz) {}
    @Override public void levelEvent(Player player, int type, BlockPos pos, int data) {}
    @Override public void gameEvent(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context) {}
}
