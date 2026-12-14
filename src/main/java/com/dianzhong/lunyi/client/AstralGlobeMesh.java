package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.AstralVolume;
import java.util.ArrayList;
import java.util.List;

/** Static meshes in block units. Local +Y is north, +Z faces the viewer at longitude zero. */
final class AstralGlobeMesh {
    static final float RADIUS = AstralVolume.EARTH_RADIUS;
    static final float HEIGHT = AstralVolume.EARTH_OFFSET;
    static final int EARTH_PERIOD = 1200;
    static final int INNER_PERIOD = 800;
    static final int OUTER_PERIOD = 1600;
    static final Vertex[] EARTH = earth(96, 48);
    static final Vertex[] DISTANT_EARTH = earth(48, 24);
    static final Vertex[] INNER = ring(14.85F, 0.34F, 0.36F);
    static final Vertex[] OUTER = ring(17.05F, 0.52F, 0.55F);

    record Vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz, int color) {}

    private AstralGlobeMesh() {}

    static float angle(long ticks, float partial, int period) {
        return (float) ((ticks % period + partial) * (2 * Math.PI / period));
    }

    private static Vertex[] earth(int width, int height) {
        var grid = new Vertex[height + 1][width + 1];
        for (int row = 0; row <= height; row++) {
            float v = (float) row / height;
            double latitude = (.5 - v) * Math.PI;
            float y = (float) Math.sin(latitude);
            for (int col = 0; col <= width; col++) {
                float u = (float) col / width;
                double lon = (u - .5) * Math.PI * 2;
                float x = (float) (Math.sin(lon) * Math.cos(latitude));
                float z = (float) (Math.cos(lon) * Math.cos(latitude));
                grid[row][col] = new Vertex(x*RADIUS, y*RADIUS, z*RADIUS, u, v, x, y, z, 0xffffffff);
            }
        }
        var quads = new Vertex[width * height * 4];
        int n = 0;
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                quads[n++] = grid[row][col];
                quads[n++] = grid[row+1][col];
                quads[n++] = grid[row+1][col+1];
                quads[n++] = grid[row][col+1];
            }
        }
        return quads;
    }

    // Revolve a stepped metal profile into a solid band. The inlays and hour marks
    // travel with the band, so the rotation is visible even when viewed head-on.
    private static Vertex[] ring(float r, float w, float h) {
        var quads = new ArrayList<Vertex>();
        int gold = 0xffa78459, edge = 0xffe0c698, bronze = 0xff766148, blue = 0xff343c46;
        for (int i = 0; i < 192; i++) {
            double a = Math.PI * i / 96, b = Math.PI * (i+1) / 96;
            boolean major = i % 16 == 0;
            int inset = major ? 0xff8fd7e1 : blue;
            float inner = r-w, outer = r+w, lip = h*.66F;
            strip(quads,a,b,outer,-lip,outer,lip,inset);
            strip(quads,a,b,outer,lip,outer-w*.22F,h,edge);
            strip(quads,a,b,outer-w*.22F,h,r+w*.38F,h,gold);
            strip(quads,a,b,r+w*.38F,h,r-w*.38F,h,inset);
            strip(quads,a,b,r-w*.38F,h,inner,h,edge);
            strip(quads,a,b,inner,h,inner,-h,major ? 0xffd2f3ff : bronze);
            strip(quads,a,b,inner,-h,r-w*.38F,-h,edge);
            strip(quads,a,b,r-w*.38F,-h,r+w*.38F,-h,inset);
            strip(quads,a,b,r+w*.38F,-h,outer-w*.22F,-h,gold);
            strip(quads,a,b,outer-w*.22F,-h,outer,-lip,edge);
        }
        return quads.toArray(Vertex[]::new);
    }

    private static void strip(List<Vertex> out, double a, double b, float r0, float y0, float r1, float y1, int color) {
        double len = Math.hypot(y1-y0, r1-r0);
        float nr = (float)((y1-y0)/len), ny = (float)((r0-r1)/len);
        // A non-degenerate UV basis lets shader packs compute tangents even on plain metal.
        out.add(point(a, r0, y0, nr, ny, color, 0, 0));
        out.add(point(b, r0, y0, nr, ny, color, 1, 0));
        out.add(point(b, r1, y1, nr, ny, color, 1, 1));
        out.add(point(a, r1, y1, nr, ny, color, 0, 1));
    }

    private static Vertex point(double a, float radius, float y, float radial, float ny, int color, float u, float v) {
        float x = (float) Math.sin(a), z = (float) Math.cos(a);
        return new Vertex(radius*x, y, radius*z, u, v, x*radial, ny, z*radial, color);
    }
}
