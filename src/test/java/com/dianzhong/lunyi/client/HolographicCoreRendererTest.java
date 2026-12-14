package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class HolographicCoreRendererTest {
    private static final class Mesh implements VertexConsumer {
        final List<Vector3f> points = new ArrayList<>();

        public VertexConsumer addVertex(float x, float y, float z) {
            points.add(new Vector3f(x, y, z));
            return this;
        }
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }

    private static List<Vector3f> frame(long tick, float partial) {
        var mesh = new Mesh();
        var stack = new PoseStack();
        HolographicCoreRenderer.emitInterior(stack, mesh, tick, partial, 0);
        assertTrue(stack.clear());
        assertEquals(48, mesh.points.size());
        return mesh.points;
    }

    @Test
    void oneRotatingSolidInsideStationaryInwardFacingWalls() {
        var start = frame(0, 0);
        assertNotEquals(start.get(24), frame(0, .5F).get(24));
        assertEquals(start, frame(80, 0));
        for (int tick = 0; tick < 80; tick++) {
            var p = frame(tick, .25F);
            assertEquals(start.subList(0, 24), p.subList(0, 24));
            for (int i = 0; i < 48; i += 4) {
                var a = p.get(i);
                var ab = new Vector3f(p.get(i + 1)).sub(a);
                var ad = new Vector3f(p.get(i + 3)).sub(a);
                var normal = ab.cross(ad, new Vector3f()).normalize();
                float winding = normal.dot(new Vector3f(a).sub(.5F, .5F, .5F));
                assertTrue(i < 24 ? winding < 0 : winding > 0);
                assertEquals(i < 24 ? .98F : .39F, ab.length(), 1e-5F);
                assertEquals(0, ab.dot(ad), 1e-5F);
            }
            for (var v : p.subList(24, 48)) {
                assertTrue(v.distance(.5F, .5F, .5F) < .49F);
            }
        }
    }

    @Test
    void exactlyOneRotorIsCenteredAndClearsBothDrums() {
        var stack = new PoseStack();
        var start = new Mesh();
        HolographicCoreRenderer.emitCentralCube(stack, start, 0, 0);
        for (int tick = 0; tick < 80; tick++) {
            var mesh = new Mesh();
            HolographicCoreRenderer.emitCentralCube(stack, mesh, tick, .5F);
            assertTrue(stack.clear());
            assertEquals(24, mesh.points.size());
            assertNotEquals(start.points, mesh.points);
            var center = new Vector3f();
            for (var p : mesh.points) {
                assertTrue(p.y > 4.09 && p.y < 7.91);
                center.add(p);
            }
            center.div(24);
            assertEquals(0, center.x, 1e-5);
            assertEquals(0, center.z, 1e-5);
            assertEquals(6, center.y, .123);
            for (var p : mesh.points) assertEquals(.195*5.1*Math.sqrt(3), p.distance(center), .00001);
        }
    }

    @Test
    void packPassSubmitsBaseSphereAndBothBandsAndRestoresPose() {
        for (boolean ghost : new boolean[]{false, true}) {
            var stack = new PoseStack();
            var parts = new ArrayList<Mesh>();
            AstralPackRenderer.draw(stack, type -> {
                var mesh = new Mesh();
                parts.add(mesh);
                return mesh;
            }, 119, .75F, 0, ghost);
            assertTrue(stack.clear());
            assertEquals(ghost ? 2 : 3, parts.size());
            if (!ghost) assertEquals(AstralPedestal.build(false).length + 4 * AstralPedestal.crystal().length,
                    parts.get(0).points.size());
            var sphere = parts.get(parts.size()-2).points;
            assertEquals((ghost ? AstralGlobeMesh.DISTANT_EARTH : AstralGlobeMesh.EARTH).length, sphere.size());
            float center = 9.5F + AstralGlobeMesh.HEIGHT;
            for (var v : sphere) assertEquals(AstralGlobeMesh.RADIUS, v.distance(0, center, 0), .0001);
            var bands = parts.getLast().points;
            assertEquals(AstralGlobeMesh.INNER.length + AstralGlobeMesh.OUTER.length, bands.size());
            for (var v : bands) assertTrue(v.distance(0, center, 0) > AstralGlobeMesh.RADIUS);
        }
    }

    @Test
    void fourCrystalsSpinInPlaceInBothDetailLevels() {
        var crystal = AstralPedestal.crystal();
        assertEquals(4, AstralPedestal.PYLONS.stream().distinct().count());
        for (int distance : new int[]{0, 256}) {
            int casing = AstralPedestal.build(distance > 96).length;
            var first = pedestalFrame(distance, 0, 0);
            var next = pedestalFrame(distance, 0, .5F);
            assertEquals(first, pedestalFrame(distance, AstralPedestal.CRYSTAL_PERIOD, 0));
            assertEquals(first.subList(0, casing), next.subList(0, casing));
            for (var pivot : AstralPedestal.PYLONS) {
                assertNotEquals(first.subList(casing, casing + crystal.length),
                        next.subList(casing, casing + crystal.length));
                for (var vertex : crystal) {
                    var v = next.get(casing++);
                    assertEquals(vertex.y(), v.y);
                    double radius = Math.hypot(v.x - pivot.x(), v.z - pivot.z() - distance);
                    assertEquals(Math.hypot(vertex.x(), vertex.z()), radius, .00005);
                    assertTrue(radius < 1.76 && v.y > 11.84 && v.y < 15.1);
                }
            }
            assertEquals(casing, first.size());
        }
    }

    private static List<Vector3f> pedestalFrame(int distance, long tick, float partial) {
        var stack = new PoseStack();
        stack.translate(0, 0, distance);
        var parts = new ArrayList<Mesh>();
        AstralPackRenderer.draw(stack, type -> {
            var mesh = new Mesh();
            parts.add(mesh);
            return mesh;
        }, tick, partial, 0, false);
        assertTrue(stack.clear());
        return parts.getFirst().points;
    }

    @Test
    void packGeometryHasValidNormalsAndTextureCoordinates() {
        for (boolean far : new boolean[]{false, true}) {
            for (var v : AstralPackRenderer.panels(far)) {
                assertTrue(Float.isFinite(v.u()) && Float.isFinite(v.v()));
                assertEquals(1, v.nx()*v.nx()+v.ny()*v.ny()+v.nz()*v.nz(), .00001);
            }
        }
    }

    @Test
    void guiGlobePassSubmitsEarthAndBothBandsAndRestoresPose() {
        var stack = new PoseStack();
        var parts = new ArrayList<Mesh>();
        AstralPackRenderer.drawGuiGlobe(stack, type -> {
            var mesh = new Mesh();
            parts.add(mesh);
            return mesh;
        }, 240, .25F, 180F, 90F, 2.05F);
        assertTrue(stack.clear());
        assertEquals(2, parts.size());
        assertEquals(AstralGlobeMesh.EARTH.length, parts.get(0).points.size());
        assertEquals(AstralGlobeMesh.INNER.length + AstralGlobeMesh.OUTER.length, parts.get(1).points.size());
    }

    @Test
    void everyShellFrameHasAnOpenWindow() throws Exception {
        try (var in = getClass().getResourceAsStream("/assets/ae2_lunyi/textures/block/holographic_core.png")) {
            var shell = ImageIO.read(in);
            for (int y = 0; y < shell.getHeight(); y += 320) {
                for (int x = 0; x < shell.getWidth(); x += 320) {
                    assertEquals(0, shell.getRGB(x + 160, y + 160) >>> 24);
                    assertEquals(255, shell.getRGB(x + 20, y + 160) >>> 24);
                }
            }
        }
    }
}
