package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.item.BuilderPlan;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Persistent carriers for the rotating base, the emitter housing and the upper deck. */
final class PrismPlatforms {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final String TAG = "prismPlatforms";
    private static final int BATCH = 2048;
    private static final int WIDTH = 117;
    private static final int AREA = WIDTH * WIDTH;
    // Heights relative to the core. Persisted layer numbers must not change.
    private static final int[] HEIGHTS = {-8, 0, 100, -7, -6, -5, -4, -3, -2, -1};
    private static final List<BlockPos> CELLS = cells();
    private static final EnumMap<Direction, BitSet> RESERVED = new EnumMap<>(Direction.class);
    private BitSet owned = new BitSet();
    private int cursor;
    private final ArrayDeque<BlockPos> retry = new ArrayDeque<>();

    private static int index(BlockPos p) {
        for (int i = 0; i < HEIGHTS.length; i++) {
            if (p.getY() == HEIGHTS[i]) return i*AREA + (p.getZ()+58)*WIDTH + p.getX()+58;
        }
        return -1;
    }

    static boolean walkable(BlockPos p) {
        int x = p.getX(), z = p.getZ();
        int r2 = x*x+z*z;
        return switch (p.getY()) {
            case -8 -> r2 <= 55*55;
            case 0 -> r2 <= 18*18;
            case 100 -> r2 <= 58.5*58.5;
            case -7,-6,-5,-4,-3,-2,-1 -> PrismCollision.housing(x,p.getY(),z);
            default -> false;
        };
    }

    private static List<BlockPos> cells() {
        var result = new ArrayList<BlockPos>();
        for (int dy : HEIGHTS) {
            for (int z = -58; z <= 58; z++) {
                for (int x = -58; x <= 58; x++) {
                    var p = new BlockPos(x,dy,z);
                    if (walkable(p) && !p.equals(BlockPos.ZERO)) result.add(p);
                }
            }
        }
        return List.copyOf(result);
    }

    private static BitSet reserved(Direction facing) {
        var result = new BitSet();
        var anchor = BlockPos.ZERO.relative(facing, BuilderPlan.PRISM_FRONT).above(16);
        for (var cell : BuilderPlan.prism(facing).blocks()) {
            int key = index(cell.offset().subtract(anchor));
            if (key >= 0) result.set(key);
        }
        return result;
    }

    void save(CompoundTag tag) {
        if (!owned.isEmpty()) tag.putLongArray(TAG, owned.toLongArray());
    }

    void load(CompoundTag tag) {
        owned = BitSet.valueOf(tag.getLongArray(TAG));
        cursor = 0;
        retry.clear();
    }

    boolean pending() {
        return cursor < CELLS.size() || !retry.isEmpty();
    }

    boolean fill(Level level, BlockPos core, Direction facing) {
        var reserved = RESERVED.computeIfAbsent(facing, PrismPlatforms::reserved);
        var filler = PrismPartBlock.hide(Blocks.AIR.defaultBlockState(), true);
        boolean changed = false;
        // Recheck only occupied cells instead of rescanning the entire platform while a player is inside.
        int count = Math.min(BATCH, CELLS.size()-cursor+retry.size());
        boolean checkedHousing = false;
        for (int i=0; i<count; i++) {
            if (!checkedHousing && cursor < CELLS.size() && isHousingLayer(CELLS.get(cursor).getY())) {
                // An old save can have a player standing inside the hollow emitter. Leave an exit.
                if (insideHousing(level,core)) break;
                checkedHousing = true;
            }
            var delta = cursor < CELLS.size() ? CELLS.get(cursor++) : retry.removeFirst();
            int key = index(delta);
            var pos = core.offset(delta);
            var state = level.getBlockState(pos);
            if (reserved.get(key)) {
                // Upgrade pre-existing formed machines without hiding a missing ingredient.
                if (!(state.getBlock() instanceof PrismPartBlock) || PrismPartBlock.withFloor(state) == state) continue;
            } else if (!state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()) {
                continue;
            }
            if (occupied(level, pos)) {
                retry.add(delta);
                continue;
            }
            if (reserved.get(key)) {
                level.setBlock(pos, PrismPartBlock.withFloor(state), FLAGS);
            } else if (level.setBlock(pos, filler, FLAGS)) {
                owned.set(key);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean isHousingLayer(int y) {
        return y >= -7 && y < 0;
    }

    private static boolean insideHousing(Level level, BlockPos core) {
        var volume = new AABB(-19,-7,-19,20,0,20).move(core);
        for (var player : level.players()) {
            if (player.isSpectator()) continue;
            var box = player.getBoundingBox();
            if (!box.intersects(volume)) continue;
            var overlap = box.intersect(volume);
            var min = BlockPos.containing(overlap.minX,overlap.minY,overlap.minZ);
            var max = BlockPos.containing(overlap.maxX,overlap.maxY,overlap.maxZ);
            for (var cell : BlockPos.betweenClosed(min,max)) {
                int y = cell.getY()-core.getY();
                if (isHousingLayer(y) && box.intersects(new AABB(cell))
                        && PrismCollision.housing(cell.getX()-core.getX(),y,cell.getZ()-core.getZ())) return true;
            }
        }
        return false;
    }

    private static boolean occupied(Level level, BlockPos pos) {
        for (var player : level.players()) {
            if (!player.isSpectator() && player.getBoundingBox().intersects(new AABB(pos))) return true;
        }
        return false;
    }

    void clear(Level level, BlockPos core) {
        var filler = PrismPartBlock.hide(Blocks.AIR.defaultBlockState(), true);
        for (int key = owned.nextSetBit(0); key >= 0 && key < AREA*HEIGHTS.length; key = owned.nextSetBit(key+1)) {
            var pos = core.offset(key%WIDTH-58, HEIGHTS[key/AREA], key%AREA/WIDTH-58);
            if (level.getBlockState(pos) == filler) level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
        }
        owned.clear();
        cursor = 0;
        retry.clear();
    }
}
