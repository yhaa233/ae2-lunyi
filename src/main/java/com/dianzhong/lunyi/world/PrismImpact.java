package com.dianzhong.lunyi.world;

import com.dianzhong.lunyi.world.PrismTerrain.Material;
import java.util.SplittableRandom;

import static com.dianzhong.lunyi.world.PrismTerrain.Material.*;
import static java.lang.Math.*;

/** Block coordinates are relative to the original surface at the impact centre. */
public final class PrismImpact {
    public static final int EXTENT = 36, BOTTOM = -20, TOP = 32;
    public static final int CENTER_Y = 2;
    private static final Material[] COLORS = {ROSE, APRICOT, BUTTER, MINT, SKY, IRIS, ORCHID};
    private final double cosYaw, sinYaw, tilt, phase;
    private final int radius, shade;
    private final long seed;

    public PrismImpact(long seed) {
        this.seed = seed;
        var random = new SplittableRandom(seed);
        double yaw = random.nextDouble(2*PI);
        cosYaw = cos(yaw);
        sinYaw = sin(yaw);
        tilt = random.nextDouble(.38,.6);
        phase = random.nextDouble(2*PI);
        radius = random.nextInt(10,13);
        shade = random.nextInt(7);
    }

    private Material color(int i) { return COLORS[floorMod(i+shade,7)]; }

    private static double smooth(double value) {
        double t = clamp(value,0,1);
        return t*t*(3-2*t);
    }

    /** Null cells leave the local landscape untouched. Air inside the bowl removes displaced terrain. */
    public Material[] column(int x,int z,int ground) {
        double distance = hypot(x,z);
        if (distance > EXTENT) return null;
        double u = x*cosYaw+z*sinYaw, v = z*cosYaw-x*sinYaw;
        double a = atan2(v,u);
        var random = new SplittableRandom(seed ^ (x*0x9e3779b97f4a7c15L) ^ (z*0xd1b54a32d192ed03L));
        double edge = 31+1.8*sin(5*a+phase)+1.3*cos(9*a)+random.nextDouble(-1,1);
        double r = distance/edge;
        if (r>=1) return null;
        double lip = -10+13.5*pow(min(1,r/.83),2.35);
        double blend = smooth((r-.68)/.32);
        double height = lip*(1-blend)+ground*blend+random.nextDouble(-1.3,1.3)*r;
        int floor = clamp((int)round(height),BOTTOM+4,TOP-6);
        var cells = new Material[TOP-BOTTOM+1];
        double fissure = abs(sin(a*7+phase+.6*sin(distance*.46+a*3)));
        boolean vein = fissure < .14+.083*cos(3*a+distance*.18);
        Material cap = r>.82 ? PERIWINKLE : r>.61 ? DUSK : ABYSS;
        if (vein) cap = r<.58 ? STAR : color((int)floor(a*3));
        else if (r>.77 && r<.84) cap = OPAL;
        else if (random.nextInt(11)==0) cap = color((int)floor(a*5+r*4));
        for (int i=max(BOTTOM,min(floor-3,ground-1));i<=floor;i++) {
            cells[i-BOTTOM] = i==floor ? cap : i==floor-1 && vein ? FROST : i==floor-2 ? IRIS : DUSK;
        }
        // Small prisms follow radial faults and break up the silhouette of the rim.
        int crystal = 0;
        if (r>.61 && r<.9 && fissure<.26) {
            crystal = (int)round((1-fissure/.26)*max(0,1-abs(r-.77)*8)*(5+3*cos(a*5)));
        }
        double ringHeight = 3+v*tilt;
        double orbit = hypot(u,v*sqrt(1+tilt*tilt));
        int band = (int)floor(orbit-radius);
        double d2 = u*u+v*v;
        double swirl = .64*sin(.35*u+.12*v+phase)+.42*cos(.41*v)+.24*sin(.55*(u+v));
        for (int h=floor+1;h<=TOP;h++) {
            Material m = AIR;
            if (h<=floor+crystal) m = h==floor+crystal ? STAR : color((int)floor(a*2));
            // Two tilted, split orbits disappear into the lower lip of the impact.
            if (abs(h-ringHeight)<=.5 && band>=4 && band<=10 && band!=8) {
                if (band==10) m = STAR;
                else if (band==9) m = LAVENDER;
                else m = band==4 ? OPAL : color((int)floor(a*1.2)+band);
            }
            int y=h-CENTER_Y;
            if (d2+y*y<=radius*radius) {
                double lat = y-.29*v*tilt+.23*u+swirl;
                int stripe = (int)floor((lat+radius)/2.8);
                m = color(stripe);
                if (abs(lat)<.67 || abs(lat-7)<.52) m=OPAL;
                if (abs(lat+5.6)<.55) m=FROST;
                if (d2+y*y<(radius-3)*(radius-3)) m = d2+y*y<=9 ? STAR : DUSK;
                // A lit 3x3 chamber with headroom above the chest and space to stand beside it.
                if (abs(x)<=1 && abs(z)<=1 && y>=0 && y<=2) m=AIR;
            }
            cells[h-BOTTOM] = m;
        }
        return cells;
    }
}
