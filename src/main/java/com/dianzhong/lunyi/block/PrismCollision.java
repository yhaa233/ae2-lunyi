package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.registry.ModBlocks;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collision for the rotating floor and the stationary, stepped emitter housing. */
final class PrismCollision {
    private static final int QUADRANT = PrismJump.BASE_SEGMENTS/4;
    private static final double[] EDGE = new double[QUADRANT+1];
    private static final ConcurrentHashMap<Integer,VoxelShape> MASKS = new ConcurrentHashMap<>();
    static {
        for (int i=0; i<=QUADRANT; i++)
            EDGE[i] = PrismJump.BASE_RADIUS*PrismJump.baseAxis(Math.sin(i*Math.PI/(2*QUADRANT)));
    }

    private PrismCollision() {}

    static VoxelShape shape(Level level, BlockPos pos) {
        var type = ModBlocks.PRISM_CORES.get();
        if (!level.hasData(type)) return Shapes.block();
        for (var core : level.getData(type)) {
            var center = core.getBlockPos();
            int y = pos.getY()-center.getY();
            if ((y != -8 && y != 0) || !core.active()) continue;
            int x = pos.getX()-center.getX(), z = pos.getZ()-center.getZ();
            if (Math.abs(x)>55 || Math.abs(z)>55) continue;
            int radiusSq = x*x+z*z;
            if (y == 0 && radiusSq <= 18*18) return housing(x,y,z) ? Shapes.block() : Shapes.empty();
            if (y != -8 || radiusSq > 55*55) continue;
            long now = level.getGameTime();
            // All four placement directions differ by a quarter turn, a symmetry of the base.
            return base(x,z,PrismJump.baseAngle(now,0,core.charge().elapsed(now)));
        }
        // A client may receive the outer chunks first. Keep support until the controller arrives.
        return Shapes.block();
    }

    // Relative to the core at model height 16. The 16 ribs project beyond the round casing.
    static boolean housing(int x, int y, int z) {
        double radius = switch (y) {
            case -7 -> 18.8;
            case -6 -> 17.85;
            case -5,-4,-3 -> 15.95;
            case -2,-1 -> 14;
            case 0 -> 12.4;
            default -> 0;
        };
        double r = Math.hypot(x,z);
        if (r <= radius) return true;
        if (r > 18) return false;
        double angle = Math.IEEEremainder(Math.atan2(x,z),Math.PI/8);
        return r*Math.cos(angle) <= 17.75 && Math.abs(r*Math.sin(angle)) <= 1.3;
    }

    static VoxelShape base(int x, int z, float angle) {
        if (x*x+z*z <= 30*30) return Shapes.block();
        double c = Math.cos(angle), s = Math.sin(angle);
        int mask = 0;
        // Inverse of the renderer's Y rotation. Sample at quarter-block resolution along the rim.
        for (int j=0; j<4; j++) for (int i=0; i<4; i++) {
            double dx = x+(i-1.5)*.25, dz = z+(j-1.5)*.25;
            if (inside(Math.abs(c*dx-s*dz),Math.abs(s*dx+c*dz))) mask |= 1 << (j*4+i);
        }
        if (mask == 0) return Shapes.empty();
        if (mask == 0xffff) return Shapes.block();
        return MASKS.computeIfAbsent(mask,PrismCollision::shapeForMask);
    }

    // The model's x coordinates increase monotonically in one quadrant. Interpolate its exact edges.
    private static boolean inside(double x, double z) {
        if (x > EDGE[QUADRANT]) return false;
        int low = 0, high = QUADRANT;
        while (high-low > 1) {
            int mid = (high+low)/2;
            if (x < EDGE[mid]) high = mid; else low = mid;
        }
        double t = (x-EDGE[low])/(EDGE[high]-EDGE[low]);
        return z <= EDGE[QUADRANT-low]*(1-t)+EDGE[QUADRANT-high]*t;
    }

    private static VoxelShape shapeForMask(int mask) {
        var result = Shapes.empty();
        for (int j=0; j<4; j++) for (int i=0; i<4; i++)
            if ((mask & (1 << (j*4+i))) != 0)
                result = Shapes.or(result,Shapes.box(i*.25,0,j*.25,(i+1)*.25,1,(j+1)*.25));
        return result;
    }
}
