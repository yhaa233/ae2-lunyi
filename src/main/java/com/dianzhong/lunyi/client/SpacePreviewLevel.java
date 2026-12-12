package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.network.SpacePreviewPayload;
import com.dianzhong.lunyi.network.ScepterPreviewPayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.BitSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.Consumer;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/** Model neighbours come from the snapshot. Biome colours come from its destination. */
final class SpacePreviewLevel implements BlockAndTintGetter {
    BoundingBox bounds;
    private final BlockAndTintGetter destination;
    // Only allocate non-empty sections. Large jigsaw structures can have widely separated pieces.
    static final class Cells {
        final BlockState[] states = new BlockState[4096];
        final BitSet occupied = new BitSet(4096);
    }

    private final Long2ObjectLinkedOpenHashMap<Cells> sections = new Long2ObjectLinkedOpenHashMap<>();

    Cells cells(BlockPos base) {
        return sections.get(base.asLong());
    }
    private int received;
    private BlockPos origin = BlockPos.ZERO;
    private boolean usedTint;

    SpacePreviewLevel(BlockAndTintGetter destination) {
        this.destination = destination;
    }

    SpacePreviewLevel(BlockAndTintGetter destination, SpacePreviewPayload first) {
        this(destination);
        bounds = new BoundingBox(0, 0, 0, first.sizeX() - 1, first.sizeY() - 1, first.sizeZ() - 1);
    }

    private static long sectionKey(int x, int y, int z) {
        return BlockPos.asLong(x & ~15, y & ~15, z & ~15);
    }

    private static int index(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    private void put(int x, int y, int z, BlockState state) {
        var section = sections.computeIfAbsent(sectionKey(x, y, z), key -> new Cells());
        int i = index(x, y, z);
        section.states[i] = state;
        section.occupied.set(i);
    }

    void forEachSection(Consumer<BlockPos> consumer) {
        for (long key : sections.keySet()) consumer.accept(BlockPos.of(key));
    }

    LongSet append(ScepterPreviewPayload page) {
        var changed = new LongOpenHashSet();
        for (var block : page.blocks()) {
            var p = block.offset();
            if (bounds == null) bounds = BoundingBox.fromCorners(BlockPos.ZERO, p);
            else bounds.encapsulate(p);
            put(p.getX(), p.getY(), p.getZ(), block.state());
            changed.add(sectionKey(p.getX(), p.getY(), p.getZ()));
        }
        return changed;
    }

    boolean append(SpacePreviewPayload slice) {
        if (slice.start() != received || slice.sizeX() != bounds.getXSpan()
                || slice.sizeY() != bounds.getYSpan() || slice.sizeZ() != bounds.getZSpan()
                || slice.states().length > volume() - received) return false;
        for (var state : slice.states()) {
            int i = received++;
            if (state.isAir()) continue;
            int row = i / slice.sizeX();
            put(i % slice.sizeX(), row / slice.sizeZ(), row % slice.sizeZ(), state);
        }
        return true;
    }

    private int volume() {
        return bounds.getXSpan() * bounds.getYSpan() * bounds.getZSpan();
    }

    boolean complete() {
        return received == volume();
    }

    SpacePreviewLevel rotated(Rotation rotation) {
        if (rotation == Rotation.NONE) return this;
        var result = new SpacePreviewLevel(destination);
        var max = new BlockPos(bounds.maxX(), bounds.maxY(), bounds.maxZ());
        result.bounds = BoundingBox.fromCorners(BlockPos.ZERO, max.rotate(rotation));
        for (var entry : sections.long2ObjectEntrySet()) {
            var base = BlockPos.of(entry.getLongKey());
            var cells = entry.getValue();
            for (int i = cells.occupied.nextSetBit(0); i >= 0; i = cells.occupied.nextSetBit(i + 1)) {
                var p = base.offset(i & 15, i >> 8, (i >> 4) & 15).rotate(rotation);
                result.put(p.getX(), p.getY(), p.getZ(), cells.states[i].rotate(rotation));
            }
        }
        return result;
    }

    void beginSection(BlockPos origin) {
        this.origin = origin;
        usedTint = false;
    }

    boolean usedTint() {
        return usedTint;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        var section = sections.get(sectionKey(x, y, z));
        var state = section == null ? null : section.states[index(x, y, z)];
        return state == null ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver resolver) {
        usedTint = true;
        return destination.getBlockTint(origin.offset(pos), resolver);
    }

    @Override
    public float getShade(Direction direction, boolean shade) {
        return destination.getShade(direction, shade);
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        return 15;
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return destination.getLightEngine();
    }

    @Override
    @Nullable
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public int getHeight() {
        return bounds.getYSpan();
    }

    @Override
    public int getMinBuildHeight() {
        return 0;
    }
}
