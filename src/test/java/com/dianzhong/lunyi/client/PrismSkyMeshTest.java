package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.world.PrismTerrain.Material;
import java.util.ArrayList;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PrismSkyMeshTest {
    @Test
    void overlayKeepsScreenCoordinatesAndOnlyPassesAtClearDepth() {
        for (int fov : new int[]{35,70,110}) {
            var projection = new Matrix4f().perspective((float)Math.toRadians(fov),16f/9,.05f,768)
                    .rotateZ(.04f).translate(.01f,-.03f,0);
            var original = new Matrix4f(projection);
            var sky = PrismSkyMesh.atFarPlane(projection);
            assertEquals(original,projection);
            for (float z : new float[]{-1,-40,-512}) {
                var p = new Vector4f(.13f*z,-.07f*z,z,1);
                var scene = projection.transform(new Vector4f(p));
                var overlay = sky.transform(p);
                assertEquals(scene.x,overlay.x);
                assertEquals(scene.y,overlay.y);
                assertEquals(scene.w,overlay.w);
                assertEquals(overlay.w,overlay.z);
                assertTrue(scene.z < overlay.z);
            }
        }
    }

    private record Vertex(float x,float y,float z,int color) {}

    private static List<Vertex> mesh(boolean overlay) {
        var vertices = new ArrayList<Vertex>();
        PrismSkyMesh.emit((x,y,z,color) -> vertices.add(new Vertex(x,y,z,color)),overlay);
        return vertices;
    }

    @Test
    void shaderToggleKeepsStarsAndAllSevenRibbonsWhileLettingCloudsThrough() {
        var plain = mesh(false);
        var pack = mesh(true);
        assertEquals(0,pack.size()%4);
        assertTrue(pack.stream().allMatch(v -> (v.color >>> 24) < 255));
        assertEquals(255,plain.getFirst().color >>> 24);
        var stars = plain.stream().filter(v -> (v.color & 0xffffff) == 0xfff7ff).toList();
        assertFalse(stars.isEmpty());
        assertEquals(stars,pack.stream().filter(v -> (v.color & 0xffffff) == 0xfff7ff).toList());
        for (var band : List.of(Material.ROSE,Material.APRICOT,Material.BUTTER,Material.MINT,
                Material.SKY,Material.IRIS,Material.ORCHID)) {
            var strand = plain.stream().filter(v -> (v.color & 0xffffff) == band.rgb).findFirst().orElseThrow();
            assertTrue(pack.stream().anyMatch(v -> (v.color & 0xffffff) == band.rgb
                    && v.x == strand.x && v.y == strand.y && v.z == strand.z
                    && (v.color >>> 24) > (strand.color >>> 24)));
        }
    }
}
