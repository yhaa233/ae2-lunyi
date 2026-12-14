package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.world.PrismTerrain.Material;
import java.util.SplittableRandom;
import org.joml.Matrix4f;

import static java.lang.Math.*;

/** One star field and ribbon path for both the standalone sky and the shader-pack overlay. */
final class PrismSkyMesh {
    private static final double TAU = PI*2;

    private PrismSkyMesh() {}

    interface Sink {
        void vertex(float x, float y, float z, int argb);
    }

    // Clip z = w gives depth 1. Only untouched sky pixels pass LEQUAL after the world has rendered.
    static Matrix4f atFarPlane(Matrix4f projection) {
        return new Matrix4f(projection).m02(projection.m03()).m12(projection.m13())
                .m22(projection.m23()).m32(projection.m33());
    }

    private static void point(Sink b, double a, double h, int color) {
        double r = 40*cos(h);
        b.vertex((float)(r*sin(a)),(float)(40*sin(h)),(float)(r*cos(a)),color);
    }

    private static void strip(Sink b, double a, double c, double low, double nextLow,
                              double high, double nextHigh, int bottom, int top) {
        point(b,a,low,bottom);
        point(b,c,nextLow,bottom);
        point(b,c,nextHigh,top);
        point(b,a,high,top);
    }

    private static double wave(double a) { return .47+.12*sin(3*a)+.052*cos(7*a); }

    static void emit(Sink b, boolean overlay) {
        double[] heights = {-PI/2,-.68,-.22,0,.14,.52,1.14,PI/2};
        int[] colors = {0xff292660,0xff6359b2,0xffd89adf,0xffbfa1ed,0xff9c8ae8,0xff4849a1,0xff201f59,0xff171540};
        if (overlay) {
            // Let the pack's clouds and atmospheric scattering show through, especially near the horizon.
            int[] opacity = {160,126,82,56,72,116,144,156};
            for (int i = 0; i < colors.length; i++)
                colors[i] = (opacity[i] << 24) | (colors[i] & 0xffffff);
        }
        for (int i = 0; i < 80; i++) {
            double a = i*TAU/80, c = (i+1)*TAU/80;
            for (int k = 0; k < heights.length-1; k++)
                strip(b,a,c,heights[k],heights[k],heights[k+1],heights[k+1],colors[k],colors[k+1]);
        }
        var random = new SplittableRandom(52372);
        for (int i = 0; i < 1800; i++) {
            double a = random.nextDouble(TAU), y = asin(random.nextDouble(-.98,.98));
            double size = random.nextDouble(.0007,.0027);
            double width = size/cos(y);
            int tint = (random.nextInt(80,240)<<24) | 0xfff7ff;
            strip(b,a-width,a+width,y-size,y-size,y+size,y+size,tint,tint);
            if (i%23 == 0) {
                strip(b,a-width*6,a+width*6,y-size*.52,y-size*.52,y+size*.52,y+size*.52,tint,tint);
                strip(b,a-width*.52,a+width*.52,y-size*6,y-size*6,y+size*6,y+size*6,tint,tint);
            }
        }
        var palette = new Material[]{Material.ROSE,Material.APRICOT,Material.BUTTER,Material.MINT,
                Material.SKY,Material.IRIS,Material.ORCHID};
        for (int i = 0; i < 256; i++) {
            double a = i*TAU/256, c = (i+1)*TAU/256;
            for (int k = 0; k < palette.length; k++) {
                double y = wave(a)+k*.024, z = wave(c)+k*.024;
                int color = palette[k].rgb;
                int alpha = (int)(52+25*cos(4*a)+12*sin(17*a));
                if (overlay) {
                    // Feather both edges and keep a brighter strand visible against sunlit clouds.
                    alpha += 66;
                    int halo = (alpha/5)<<24 | color;
                    strip(b,a,c,y-.012,z-.012,y,z,color,alpha<<24 | color);
                    strip(b,a,c,y,z,y+.021,z+.021,alpha<<24 | color,halo);
                    strip(b,a,c,y+.021,z+.021,y+.19,z+.19,halo,color);
                } else {
                    strip(b,a,c,y,z,y+.021,z+.021,alpha<<24 | color,color);
                    strip(b,a,c,y+.02,z+.02,y+.19,z+.19,(alpha/4)<<24 | color,color);
                }
            }
        }
    }
}
