package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

/** Stationary collision volumes, in pedestal coordinates. Moving rings never leave blocks behind. */
public final class AstralVolume {
    public static final float EARTH_RADIUS = 12.5F;
    public static final float EARTH_OFFSET = 18.81F;
    private static final double CENTER = 9.5 + EARTH_OFFSET;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final int BATCH = 384;
    private static final String TAG = "astralCollisionCells";
    private record Cell(BlockPos offset, BlockState state) {}

    // Stable coordinate keys, independent of traversal order and facing. Only remove our own writes.
    private BitSet owned = new BitSet();
    private BitSet blueprint;
    private int cursor;
    private boolean pending;

    private static int index(BlockPos p) {
        return (p.getY()*35 + p.getZ()+17)*35 + p.getX()+17;
    }

    void save(CompoundTag tag) {
        if (!owned.isEmpty()) tag.putLongArray(TAG, owned.toLongArray());
    }

    void load(CompoundTag tag) {
        owned = BitSet.valueOf(tag.getLongArray(TAG));
    }

    private static class Layout {
        static final List<Cell> CELLS = build();
        static final EnumMap<Direction, BitSet> RESERVED = new EnumMap<>(Direction.class);

        static BitSet reserved(Direction facing) {
            var bits = new BitSet();
            var center = BlockPos.ZERO.relative(facing, 17);
            for (var cell : BuilderPlan.globe(facing).blocks()) {
                bits.set(index(cell.offset().subtract(center)));
            }
            return bits;
        }

        private static List<Cell> build() {
            var cells = new ArrayList<Cell>();
            var filler = ModBlocks.ASTRAL_COLLISION.get();
            for (int y = 0; y <= 40; y++) {
                int limit = y < 16 ? 17 : 12;
                for (int z = -limit; z <= limit; z++) {
                    for (int x = -limit; x <= limit; x++) {
                        int mask = mask(x,y,z);
                        if (mask != 0) cells.add(new Cell(new BlockPos(x,y,z), filler.forMask(mask)));
                    }
                }
            }
            return List.copyOf(cells);
        }
    }

    // Sample the eight half-block cells. Full interiors share one cached solid shape.
    static int mask(int x, int y, int z) {
        int mask = 0;
        for (int i = 0; i < 8; i++) {
            double dx = Math.abs(x + ((i & 1) == 0 ? -.25 : .25));
            double dy = y + ((i & 2) == 0 ? .25 : .75);
            double dz = Math.abs(z + ((i & 4) == 0 ? -.25 : .25));
            if (inside(Math.min(dx,dz), dy, Math.max(dx,dz))) mask |= 1 << i;
        }
        return mask;
    }

    private static boolean inside(double a, double y, double b) {
        double r2 = a*a + b*b;
        if (y >= 16) return r2 + (y-CENTER)*(y-CENTER) <= EARTH_RADIUS*EARTH_RADIUS;
        // Four octagonal towers, including the crystal cages.
        double x = Math.abs(a-10), z = Math.abs(b-10);
        double tower = Math.max(Math.max(x,z), (x+z)/Math.sqrt(2));
        double width = y < 3.5 ? 2.95 : y < 4.25 ? 2.65 : y < 7.75 ? 2.3 :
                y < 9.25 ? 2.65 : y < 10.5 ? 1.6 : 2.1;
        if (tower <= width) return true;
        if (y < 3) {
            // Leave all five lanes and both handrails to the template and the actual stairs.
            if (b >= 14.5 && a < 2.5) return false;
            double skirt = Math.max(b, (a+b)/Math.sqrt(2));
            return skirt <= (y < 1 ? 16.4 : y < 2 ? 15.7 : 15.2);
        }
        if (y < 4) return r2 <= 9.5*9.5;
        if (y < 8) return b <= (a < 3.8 ? 7.5 : 6.85);
        if (y < 9) return r2 <= (y < 8.5 ? 9*9 : 8.38*8.38);
        if (y < 10) return r2 <= 5.25*5.25 || (a <= 1.65 && b <= 7.7);
        return false;
    }

    void begin(Direction facing) {
        // Never fill in for a missing ingredient, even if broken during a batch.
        blueprint = Layout.RESERVED.computeIfAbsent(facing, Layout::reserved);
        cursor = 0;
        pending = true;
    }

    // Wait for players inside the part being filled to leave, including on old-world upgrades.
    private static boolean occupied(Level level, BlockPos floor, boolean globe) {
        for (var player : level.players()) {
            if (player.isSpectator()) continue;
            AABB box = player.getBoundingBox().move(-floor.getX(), -floor.getY(), -floor.getZ());
            if (!box.intersects(-17, globe ? 16 : 0, -17, 18, globe ? 41 : 16, 18)) continue;
            for (int y = Math.max(globe ? 16 : 0, (int)Math.floor(box.minY)); y < Math.min(globe ? 41 : 16, box.maxY); y++) {
                for (int x = (int)Math.floor(box.minX); x < box.maxX; x++) {
                    for (int z = (int)Math.floor(box.minZ); z < box.maxZ; z++) {
                        int bits = mask(x,y,z);
                        if (bits == 0 || !level.getBlockState(floor.offset(x,y,z)).isAir()) continue;
                        var shape = ModBlocks.ASTRAL_COLLISION.get().forMask(bits).getCollisionShape(level, floor.offset(x,y,z));
                        if (Shapes.joinIsNotEmpty(shape, Shapes.create(box.move(-x,-y,-z)), BooleanOp.AND)) return true;
                    }
                }
            }
        }
        return false;
    }

    boolean fillBatch(Level level, BlockPos anchor) {
        if (!pending) return false;
        var floor = anchor.below(9);
        var cells = Layout.CELLS;
        boolean globe = cells.get(cursor).offset.getY() >= 16;
        if (occupied(level, floor, globe)) return false;
        boolean changed = false;
        int end = Math.min(cursor + BATCH, cells.size());
        for (; cursor < end; cursor++) {
            var cell = cells.get(cursor);
            if ((cell.offset.getY() >= 16) != globe) break;
            if (blueprint.get(index(cell.offset))) continue;
            var pos = floor.offset(cell.offset);
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) break;
            var current = level.getBlockState(pos);
            if (!current.isAir() || !current.getFluidState().isEmpty() || current.hasBlockEntity()) continue;
            if (level.setBlock(pos, cell.state, FLAGS)) {
                owned.set(index(cell.offset));
                changed = true;
            }
        }
        pending = cursor < cells.size();
        return changed;
    }

    void clear(Level level, BlockPos anchor) {
        pending = false;
        var floor = anchor.below(9);
        for (int key = owned.nextSetBit(0); key >= 0 && key < 41*35*35; key = owned.nextSetBit(key+1)) {
            var pos = floor.offset(key%35-17, key/(35*35), (key/35)%35-17);
            if (level.getBlockState(pos).is(ModBlocks.ASTRAL_COLLISION.get())) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
            }
        }
        owned.clear();
    }
}
