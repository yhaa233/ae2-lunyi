package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import com.dianzhong.lunyi.block.PrismJump;

class PrismMeshTest {
    @Test void surgeExpandsOutsideTheDisksThenBlendsBackIntoTheIdleLoop() {
        float previous = 0;
        for (int t=1; t<=PrismJump.PEAK; t++) {
            float speed = PrismJump.spin(t)-PrismJump.spin(t-1);
            assertTrue(speed >= previous-.00001);
            previous = speed;
            assertEquals(-PrismMesh.Layer.BASE.angle(t,0,t),PrismMesh.Layer.CROWN.angle(t,0,t));
        }
        assertEquals(1,PrismJump.flare(PrismJump.PEAK));
        assertEquals(0,PrismJump.flare(PrismJump.REST));
        assertEquals(0,PrismJump.spin(PrismJump.REST));
        assertEquals(0,Math.sin(PrismJump.spin(PrismJump.REST-.1)),.0001);
        for (var fx : PrismMesh.Effect.values()) {
            assertNull(fx.motion(-1));
            assertNull(fx.motion(PrismJump.END));
            var mesh = fx.build();
            assertTrue(mesh.length > 0);
            assertEquals(0,mesh.length%4);
            double max = 0;
            for (var v : mesh) {
                max = Math.max(max,Math.hypot(v.x(),v.z()));
                assertTrue(v.y() >= -16 && v.y() < 180);
            }
            assertTrue(max < 140);
            if (fx == PrismMesh.Effect.RIBBONS || fx == PrismMesh.Effect.SWARM) assertTrue(max > 100);
        }
    }
    @Test
    void layersFitBoundsAndShareAContinuousTwoMinuteLoop() {
        for (var layer : PrismMesh.Layer.values()) {
            var vertices = layer.build();
            assertTrue(vertices.length > 0);
            assertEquals(0, vertices.length % 4);
            for (var v : vertices) {
                assertTrue(Math.hypot(v.x(), v.z()) < 60);
                assertTrue(v.y() >= 0 && v.y() <= 122);
                if (!layer.translucent) assertEquals(255, v.color() >>> 24);
            }
            assertEquals(layer.angle(42,.5F), layer.angle(2442,.5F));
            assertEquals(Math.sin(layer.angle(2399,1)), Math.sin(layer.angle(2400,0)), 1e-5);
            if (layer != PrismMesh.Layer.LENS) assertNotEquals(0, layer.angle(0,.5F));
        }
        assertEquals(2400, PrismMesh.Layer.CROWN.period);
        assertEquals(-PrismMesh.Layer.CROWN.angle(170,.4F), PrismMesh.Layer.BASE.angle(170,.4F));
    }
}
