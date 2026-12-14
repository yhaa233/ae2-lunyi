package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.item.BuilderPlan;
import java.util.Arrays;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class AstralGlobeMeshTest {
    @Test
    void visibleProjectorBeyondTwelveChunksStillRenders() {
        var block = com.dianzhong.lunyi.registry.ModBlocks.ASTRAL_PROJECTOR.get();
        var projector = block.newBlockEntity(net.minecraft.core.BlockPos.ZERO, block.defaultBlockState()
                .setValue(com.dianzhong.lunyi.block.AstralProjectorBlock.ACTIVE, true));
        var renderer = new AstralGlobeRenderer();
        assertTrue(renderer.shouldRenderOffScreen(projector));
        assertTrue(renderer.shouldRender(projector, new net.minecraft.world.phys.Vec3(0, 32, 400)));
    }

    @Test
    void globeWrapsOnceWithNorthPoleAtTopAndEastOnRight() {
        var mesh = AstralGlobeMesh.EARTH;
        for (var v : mesh) {
            assertEquals(12.5, distance(v), 0.00001);
            assertEquals(1, v.nx()*v.nx()+v.ny()*v.ny()+v.nz()*v.nz(), .00001);
            assertEquals(12.5*Math.cos(v.v()*Math.PI), v.y(), .00001);
            assertTrue(v.u() >= 0 && v.u() <= 1);
            if (Math.abs(v.x()) > .001) assertEquals(v.u() > .5, v.x() > 0);
        }
        assertTrue(Arrays.stream(mesh).anyMatch(v -> v.u() == 0));
        assertTrue(Arrays.stream(mesh).anyMatch(v -> v.u() == 1));
    }

    private static double distance(AstralGlobeMesh.Vertex v) {
        return Math.sqrt(v.x()*v.x()+v.y()*v.y()+v.z()*v.z());
    }

    @Test
    void theEntireOrbitClearsEveryBlockOfTheBase() {
        double reach = Arrays.stream(AstralGlobeMesh.OUTER).mapToDouble(AstralGlobeMeshTest::distance)
                .max().orElseThrow();
        double center = 9.5 + AstralGlobeMesh.HEIGHT;
        assertTrue(center + reach <= 46);
        for (var cell : BuilderPlan.globe(Direction.NORTH).blocks()) {
            var pos = cell.offset();
            double dx = Math.max(0, Math.abs(pos.getX()) - .5);
            double dz = Math.max(0, Math.abs(pos.getZ() + 17) - .5);
            double dy = center - pos.getY() - 1;
            assertTrue(dx*dx + dy*dy + dz*dz > reach*reach, pos::toShortString);
        }
    }

    @Test
    void bothCasingsFitThePreviewAndLeaveTheOuterRingFree() {
        double reach = Arrays.stream(AstralGlobeMesh.OUTER).mapToDouble(AstralGlobeMeshTest::distance)
                .max().orElseThrow();
        for (boolean far : new boolean[]{false,true}) {
            var vertices = AstralPedestal.build(far);
            assertTrue(vertices.length > 0 && vertices.length % 4 == 0);
            for (var p : vertices) {
                assertTrue(Math.abs(p.x()) <= 18.5 && Math.abs(p.z()) <= 18.5 && p.y() < 16);
                double dy = 9.5 + AstralGlobeMesh.HEIGHT - p.y();
                assertTrue(p.x()*p.x()+p.z()*p.z()+dy*dy > reach*reach, p::toString);
            }
        }
    }

    @Test
    void ringsRemainSeparatedAtAllAnglesAndClearTheProjector() {
        for (var v : AstralGlobeMesh.INNER) {
            assertTrue(distance(v) > AstralGlobeMesh.RADIUS && distance(v) < 16);
        }
        for (var v : AstralGlobeMesh.OUTER) {
            assertTrue(distance(v) > 16 && distance(v) < AstralGlobeMesh.HEIGHT - .5);
        }
        for (int period : new int[]{1200, 800, 1600}) {
            assertEquals(AstralGlobeMesh.angle(0, .25F, period), AstralGlobeMesh.angle(period, .25F, period));
            assertEquals(Math.PI, AstralGlobeMesh.angle(period/2, 0, period), .000001);
        }
    }
}
