package com.dianzhong.lunyi.world;

import java.util.ArrayList;
import java.util.SplittableRandom;

import static java.lang.Math.*;
import static com.dianzhong.lunyi.world.PrismTerrain.Material.*;

/** Pure world-coordinate sampler. Geometry may cross a border, but writes never leave this chunk. */
public final class PrismTerrain {
    public enum Material {
        AIR(0,0),
        ROSE(0xfa89b7,3), APRICOT(0xffb28e,3), BUTTER(0xffe69a,3), MINT(0x8de9c8,3),
        SKY(0x84d8fb,3), IRIS(0x8898f6,3), ORCHID(0xd99bf6,3),
        OPAL(0xf8eaff,4), PERIWINKLE(0xb0a6e7,2), DUSK(0x66559e,1), ABYSS(0x382d68,0),
        STAR(0xfff1ba,15), HEARTWOOD(0x694877,2), BLOOM(0xffb2d9,6), FROST(0xa4f5ff,9),
        LAVENDER(0xd2baff,6), CACHE(0x735bb9,10), RIFT(0xaccfff,13);

        public final int rgb, light;
        Material(int rgb, int light) { this.rgb = rgb; this.light = light; }
        public String id() { return "prism_" + name().toLowerCase(java.util.Locale.ROOT); }
        public boolean tile() { return this != AIR && this != CACHE && this != RIFT; }
    }

    public static final int HEIGHT = 320, LANDING = 112;
    private static final int SPACING = 108;
    private static final double TAU = PI*2;
    private static final Material[] PALETTE = Material.values();
    private static final Material[] RAINBOW = {ROSE,APRICOT,BUTTER,MINT,SKY,IRIS,ORCHID};
    private static final Material[] PETALS = {BLOOM, FROST, LAVENDER};
    private final int x0, z0;
    private final long seed;
    private final byte[] blocks = new byte[256*HEIGHT];

    private record Island(int x, int y, int z, int radius, int shade, long key) {}

    public PrismTerrain(long seed, int chunkX, int chunkZ) {
        this.seed = seed;
        x0 = chunkX*16;
        z0 = chunkZ*16;
        // Include the start of each incoming bridge and all features from neighbouring islands.
        var islands = new ArrayList<Island>();
        int cx = floorDiv(x0+8+SPACING/2,SPACING), cz = floorDiv(z0+8+SPACING/2,SPACING);
        for (int i = cx-2; i <= cx+1; i++) {
            for (int j = cz-2; j <= cz+1; j++) {
                Island p = island(i,j);
                if (near(p.x,p.z,94)) islands.add(p);
            }
        }
        for (Island p : islands) land(p);
        for (Island p : islands) decorate(p);
        for (int i = cx-2; i <= cx+1; i++) {
            for (int j = cz-2; j <= cz+1; j++) {
                Island p = island(i,j);
                bridge(p,island(i+1,j),true);
                bridge(p,island(i,j+1),false);
            }
        }
        for (Island p : islands) {
            if (hasCourt(p.key)) courtyard(p);
            if (hasRift(p.key)) rift(p);
        }
        if (near(0,0,9)) landing();
    }

    /** Local X and Z, absolute Y. */
    public Material at(int x, int y, int z) {
        return PALETTE[blocks[(y << 8) | (z << 4) | x]];
    }

    private void put(int x, int y, int z, Material material) {
        int dx = x-x0, dz = z-z0;
        if ((dx | dz) >>> 4 == 0 && y >= 0 && y < HEIGHT)
            blocks[(y << 8) | (dz << 4) | dx] = (byte)material.ordinal();
    }

    private boolean near(int x, int z, int r) {
        return x+r >= x0 && x-r <= x0+15 && z+r >= z0 && z-r <= z0+15;
    }

    private static long mix(long value) {
        value = (value ^ value >>> 30)*0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27)*0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }

    private static long hash(long key, int x, int z) {
        return mix(key ^ (x*0x9e3779b97f4a7c15L) ^ (z*0xd1b54a32d192ed03L));
    }

    // Separate rolls per island so a chunk boundary can never split a landmark.
    static boolean hasCourt(long islandKey) {
        return new SplittableRandom(islandKey ^ 0x335d49a1743eL).nextInt(100) == 0;
    }

    static boolean hasRift(long islandKey) {
        return new SplittableRandom(islandKey ^ 0x7f4400d119bL).nextInt(5) == 0;
    }

    private Island island(int i, int j) {
        long key = hash(seed,i,j);
        if (i == 0 && j == 0) return new Island(0,LANDING,0,37,4,key);
        return new Island(i*SPACING+(int)(key & 31)-16, 93+(int)(key>>>5 & 63)%42,
                j*SPACING+(int)(key>>>11 & 31)-16, 26+(int)(key>>>16 & 15),
                (int)(key>>>20 & 7)%7,key);
    }

    private static double sample(long key, int x, int z) {
        return (hash(key,x,z) >>> 11)*0x1.0p-52 - 1;
    }

    private static double smooth(double t) { return t*t*(3-2*t); }

    private static double noise(long key, double x, double z) {
        int i = (int)floor(x), j = (int)floor(z);
        double u = smooth(x-i), v = smooth(z-j);
        return (1-v)*((1-u)*sample(key,i,j)+u*sample(key,i+1,j))
                +v*((1-u)*sample(key,i,j+1)+u*sample(key,i+1,j+1));
    }

    private static int surface(Island p, int x, int z) {
        double r = hypot(x-p.x,z-p.z)/p.radius;
        double h = noise(p.key, x*.065,z*.065)*7 + noise(~p.key,x*.16,z*.16)*2;
        return p.y + (int)round(h*min(1,r*1.5)) - (int)floor(4*r*r);
    }

    private void land(Island p) {
        if (!near(p.x,p.z,p.radius+16)) return;
        for (int x = x0; x < x0+16; x++) for (int z = z0; z < z0+16; z++) {
            double dx = x-p.x, dz = z-p.z;
            double a = atan2(dz,dx);
            double edge = p.radius*(1+.10*sin(3*a+p.shade)+.06*cos(5*a))
                    + 5*noise(p.key,x*.12,z*.12)+1.6*noise(~p.key,x*.41,z*.41);
            double r = hypot(dx,dz)/edge;
            if (r > 1) continue;
            int top = surface(p,x,z);
            double ridge = noise(p.key+17,x*.09,z*.09);
            int depth = 3 + (int)((1-r*r)*(20+13*ridge) + pow(1-r,3)*28);
            int sweep = (int)floor(2.5*noise(p.key,x*.035,z*.035)+r*2);
            Material coat = r > .94 ? OPAL : RAINBOW[floorMod(p.shade+sweep,7)];
            for (int d = 0; d <= depth; d++) {
                int stripe = floorMod((int)floor((top-d+ridge*3)/2.6)+p.shade,7);
                Material m = d == 0 ? coat : d == 1 ? OPAL : d <= 5 ? RAINBOW[stripe]
                        : d < depth*.42 ? PERIWINKLE : d < depth*.76 ? DUSK : ABYSS;
                if (d > 5 && (d+(int)(ridge*3))%11 == 0) m = RAINBOW[stripe];
                if (d == depth && depth > 29 && ridge > .25) m = FROST;
                put(x,top-d,z,m);
            }
        }
    }

    private void decorate(Island p) {
        var rng = new SplittableRandom(p.key);
        boolean court = hasCourt(p.key), returnPath = hasRift(p.key);
        // Alternate high constellations and low crystal roots around each island.
        for (int i = 0; i < 6; i++) {
            double a = TAU*(i+rng.nextDouble(.1,.9))/6;
            int d = rng.nextInt(43,69);
            int x = p.x+(int)round(d*cos(a)), z = p.z+(int)round(d*sin(a));
            int y = p.y+(i%2 == 0 ? rng.nextInt(24,59) : -rng.nextInt(32,56));
            int r = rng.nextInt(3,11);
            if (i == 0 && (p.key & 8) == 0) {
                planet(x,y+6,z,7+r/2,p.shade);
                continue;
            }
            if (i == 4 && (p.key & 16) == 0) {
                crescent(x,y+12,z,9+r/2,p.shade);
                continue;
            }
            if (near(x,z,r+1)) {
                for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++) {
                    double f = 1-hypot(u,v)/r;
                    if (f < 0) continue;
                    int depth = 1+(int)(f*f*r*2.1);
                    for (int k = 0; k <= depth; k++)
                        put(x+u,y-k,z+v,k == 0 ? PETALS[i%3] : k == 1 ? OPAL : k < 5 ? IRIS : DUSK);
                }
                spire(x,y,z,3+r/2,PETALS[i%3]);
            }
        }
        // Offset groves leave the radial paths and landing open.
        for (int i = 0; i < 12; i++) {
            double a = (i%4+.5)*PI/2+rng.nextDouble(-.28,.28);
            double r = p.radius*rng.nextDouble(.4,.77);
            int x = p.x+(int)round(r*cos(a)), z = p.z+(int)round(r*sin(a));
            int y = surface(p,x,z);
            // Consume the same random draws even when a landmark reserves a grove.
            boolean reserved = court && abs(x-p.x-16)<=18 && abs(z-p.z+16)<=18
                    || returnPath && abs(x-p.x+12)<=13 && abs(z-p.z-12)<=13;
            if (i < 4) {
                long key = rng.nextLong();
                if (!reserved) tree(x,y,z,key,PETALS[(i+p.shade)%3]);
            } else {
                int h = rng.nextInt(4,12);
                if (!reserved) spire(x,y,z,h,PETALS[i%3]);
            }
        }
        if ((p.key & 3) == 0 || p.x == 0 && p.z == 0) halo(p);
        for (int i = 0; i < 9; i++) {
            int x = p.x+rng.nextInt(-60,61), z = p.z+rng.nextInt(-60,61);
            int y = p.y+rng.nextInt(17,80);
            int r = rng.nextInt(1,4);
            for (int k = -r; k <= r; k++) {
                put(x+k,y,z,STAR);
                put(x,y,z+k,STAR);
                put(x,y+k,z,k == 0 ? OPAL : STAR);
            }
        }
    }

    private void planet(int x, int y, int z, int r, int shade) {
        if (!near(x,z,r*2+1)) return;
        for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++) {
            int q = r*r-u*u-v*v;
            if (q < 0) continue;
            int h = (int)sqrt(q);
            for (int k = -h; k <= h; k++) {
                int band = (int)floor((k+.32*u-.15*v+sin(v*.5))/3);
                put(x+u,y+k,z+v,band == 0 ? OPAL : RAINBOW[floorMod(shade+band,7)]);
            }
        }
        for (int i = 0; i < 240; i++) {
            double a = i*TAU/240;
            for (int j = r+4; j <= 2*r; j++) {
                if (j == r+6) continue;
                int u = (int)round(j*cos(a)), v = (int)round(j*sin(a));
                put(x+u,y+(int)round(.40*v-.28*u),z+v,j == 2*r ? STAR : LAVENDER);
            }
        }
    }

    private void crescent(int x, int y, int z, int r, int shade) {
        if (!near(x,z,r+2)) return;
        for (int u = -r; u <= r; u++) for (int k = -r; k <= r; k++) {
            double d = hypot(u,k);
            if (d > r || hypot(u-r*.36,k-r*.27) < r*.87) continue;
            int w = d > r-1 ? 0 : 1;
            for (int v = -w; v <= w; v++)
                put(x+(shade%2 == 0 ? u : v), y+k, z+(shade%2 == 0 ? v : u), w == 0 ? STAR : BUTTER);
        }
        for (int k = -3; k <= 3; k++) {
            put(x+3,y+2+k,z+3,STAR);
            put(x+3+k,y+2,z+3,FROST);
            put(x+3,y+2,z+3+k,FROST);
        }
    }

    private void spire(int x, int y, int z, int height, Material tip) {
        for (int h = 0; h < height; h++) {
            int r = (height-h)/4;
            for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
                if (abs(a)+abs(b) <= r)
                    put(x+a,y+h,z+b,h == height-1 ? STAR : a+b < 0 ? IRIS : tip);
            }
        }
    }

    private void tree(int x, int y, int z, long key, Material bloom) {
        if (!near(x,z,13)) return;
        var rng = new SplittableRandom(key);
        int h = rng.nextInt(7,14);
        for (int j = -2; j <= h; j++) {
            put(x,y+j,z,HEARTWOOD);
            if (j < 4) put(x+1,y+j,z,HEARTWOOD);
        }
        for (int i = 0; i < 5; i++) {
            double a = (i+rng.nextDouble(.35))*TAU/5;
            int len = rng.nextInt(3,7);
            int bx = x, bz = z, by = y+h-4;
            for (int k = 1; k <= len; k++) {
                bx = x+(int)round(k*cos(a));
                bz = z+(int)round(k*sin(a));
                by = y+h-4+k;
                put(bx,by-1,bz,HEARTWOOD);
                put(bx,by,bz,HEARTWOOD);
            }
            int r = rng.nextInt(3,6);
            for (int u = -r; u <= r; u++) for (int v = -r; v <= r; v++) {
                int q = r*r-u*u-v*v;
                if (q < 0) continue;
                int thick = (int)(.62*sqrt(q));
                for (int k = -thick; k <= thick; k++)
                    put(bx+u,by+k,bz+v,k == thick && q > 3 ? OPAL : bloom);
                if (q < r*2 && (hash(key,bx+u,bz+v)&7) == 0) {
                    int length = 2+floorMod(hash(~key,bx+u,bz+v),5);
                    for (int k = 1; k <= length; k++)
                        put(bx+u,by-thick-k,bz+v,k == length ? STAR : bloom);
                }
            }
        }
    }

    private void halo(Island p) {
        // Two inclined rings suspended beyond the island, with a suspended star at the centre.
        double yaw = p.x == 0 && p.z == 0 ? .22 : (p.key >>> 52)*TAU/4096;
        int x = p.x+(int)round(27*sin(yaw)), z = p.z+(int)round(27*cos(yaw));
        int y = p.y+48;
        if (!near(x,z,32)) return;
        for (int i = 0; i < 360; i++) {
            double a = TAU*i/360;
            for (int r = 23; r <= 28; r++) {
                if (r == 26 || r == 27 && i%12 > 2) continue;
                int u = (int)round(x+r*cos(a)*cos(yaw)+sin(a)*4*sin(yaw));
                int v = (int)round(z-r*cos(a)*sin(yaw)+sin(a)*4*cos(yaw));
                int h = (int)round(y+r*sin(a));
                put(u,h,v,r == 24 || r == 28 ? STAR : RAINBOW[i*7/360]);
            }
        }
        for (int i = -14; i <= 14; i++) {
            int w = (int)round(7*pow(1-abs(i)/14.,3));
            for (int k = -w; k <= w; k++) {
                put(x+k,y+i,z,abs(k) == w ? STAR : BLOOM);
                put(x,y+i,z+k,abs(k) == w ? STAR : FROST);
            }
        }
    }

    private void bridge(Island from, Island to, boolean east) {
        int start = east ? from.x : from.z, end = east ? to.x : to.z;
        // Meet the level rim of the arrival pad before climbing towards the next island.
        if (from.x == 0 && from.z == 0) start += 8;
        if (to.x == 0 && to.z == 0) end -= 8;
        int min = east ? x0 : z0;
        if (end < min || start > min+15) return;
        int side = east ? from.z : from.x, target = east ? to.z : to.x;
        double bend = ((from.key >>> (east ? 32 : 40)) & 31)-15.5;
        for (int i = max(start,min); i <= min(end,min+15); i++) {
            double t = (double)(i-start)/(end-start), u = smooth(t);
            int center = side+(int)round((target-side)*u + bend*sin(TAU*t)*sin(PI*t));
            // Keep the derivative below one block per step even on the steepest connection.
            double rise = min(8,.30*(end-start-1.5*abs(to.y-from.y)));
            int h = from.y+(int)round((to.y-from.y)*u+rise*pow(sin(PI*t),2));
            for (int k = -4; k <= 4; k++) {
                int x = east ? i : center+k, z = east ? center+k : i;
                if (abs(k) == 4) {
                    put(x,h,z,i%7 == 0 ? STAR : OPAL);
                } else {
                    put(x,h,z,RAINBOW[k+3]);
                    put(x,h-1,z,PERIWINKLE);
                }
                for (int j = 1; j <= 4; j++) put(x,h+j,z,AIR);
            }
        }
    }

    private void terrace(int x,int y,int z,Material cap,int clear) {
        if (!near(x,z,0)) return;
        // Carry the edge down to the terrain, with a tapered crystal footing above a drop.
        for (int h=3;h<=8 && at(x-x0,y-h,z-z0)==AIR;h++)
            put(x,y-h,z,h<6 ? DUSK : ABYSS);
        put(x,y-2,z,DUSK);
        put(x,y-1,z,PERIWINKLE);
        put(x,y,z,cap);
        for (int h=1; h<=clear; h++) put(x,y+h,z,AIR);
    }

    private void courtyard(Island p) {
        int x=p.x+16, y=p.y, z=p.z-16;
        if (!near(x,z,17)) return;
        // A short opal path from the junction to a walled garden with clipped corners.
        for (int i=5;i<=16;i++) for (int k=-1;k<=1;k++) {
            terrace(p.x+i,y,p.z-6+k,k==0 ? BUTTER : OPAL,5);
            if (i<=9) terrace(x+k,y,p.z-i,k==0 ? BUTTER : OPAL,5);
        }
        for (int dx=-7;dx<=7;dx++) for (int dz=-7;dz<=7;dz++) {
            int a=abs(dx), b=abs(dz), u=x+dx, v=z+dz;
            if (a+b>12) continue;
            boolean rim=a==7 || b==7 || a+b==12;
            boolean gate=dz==7 && a<=2;
            int r=a+b;
            Material floor = rim && !gate ? IRIS : r==4 ? RAINBOW[floorMod(dx-dz,7)] :
                    a<=1 || b<=1 ? OPAL : r<4 ? MINT : LAVENDER;
            terrace(u,y,v,floor,14);
            if (rim && !gate) {
                put(u,y+1,v,PERIWINKLE);
                put(u,y+2,v,OPAL);
            }
            if (a>=3 && a<=5 && b>=3 && b<=5) {
                put(u,y+1,v,dx*dz>0 ? BLOOM : FROST);
                if (a==4 && b==4) put(u,y+2,v,STAR);
            }
        }
        for (int s : new int[]{-1,1}) {
            for (int dz : new int[]{-6,6}) {
                for (int h=1;h<=4;h++) put(x+6*s,y+h,z+dz,h==3 ? STAR : OPAL);
                put(x+6*s,y+5,z+dz,IRIS);
            }
            // A matched pair of overhanging blossom trees and a lantern gate.
            gardenTree(x+5*s,y,z-5,s,s<0 ? BLOOM : FROST);
            for (int h=1;h<=5;h++) put(x+3*s,y+h,z+7,h==2 ? BUTTER : HEARTWOOD);
            put(x+2*s,y+4,z+7,STAR);
            put(x+4*s,y+6,z+7,ORCHID);
        }
        for (int i=-4;i<=4;i++) {
            put(x+i,y+5,z+7,abs(i)==4 ? IRIS : PERIWINKLE);
            if (abs(i)<3) put(x+i,y+6,z+7,abs(i)==0 ? STAR : ROSE);
        }
        // Keep a clear aisle through the gate and up to the central dais.
        for (int dx=-1;dx<=1;dx++) for (int dz=2;dz<=9;dz++)
            for (int h=1;h<=3;h++) put(x+dx,y+h,z+dz,AIR);
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) {
            put(x+i,y+1,z+j,abs(i)+abs(j)==1 ? STAR : IRIS);
            for (int h=2; h<=5; h++) put(x+i,y+h,z+j,AIR);
        }
        put(x,y+2,z,CACHE);
    }

    private void gardenTree(int x,int y,int z,int side,Material leaves) {
        for (int i=1;i<=6;i++) put(x,y+i,z,HEARTWOOD);
        for (int k=0;k<3;k++) {
            int cx=x+(k==1 ? -2*side : k==2 ? side : 0), cz=z+(k==2 ? 2 : 0);
            int cy=y+(k==0 ? 8 : 6);
            if (k>0) {
                put((x+cx)>>1,cy-2,(z+cz)>>1,HEARTWOOD);
                put(cx,cy-1,cz,HEARTWOOD);
            }
            for (int i=-2;i<=2;i++) for (int j=-2;j<=2;j++) {
                int q=i*i+j*j;
                if (q>5) continue;
                put(cx+i,cy,cz+j,leaves);
                if (q<=2) put(cx+i,cy+1,cz+j,k==0 ? OPAL : leaves);
                if (q==5 && floorMod(3*i+j+k,5)==0) {
                    put(cx+i,cy-1,cz+j,leaves);
                    put(cx+i,cy-2,cz+j,STAR);
                }
            }
        }
    }

    private void rift(Island p) {
        int x=p.x-12, y=p.y, z=p.z+12;
        if (!near(x,z,10)) return;
        for (int i=4;i<=10;i++) for (int k=-1;k<=1;k++)
            terrace(p.x-i+k,y,p.z+i,k==0 ? FROST : OPAL,5);
        for (int a=-5;a<=5;a++) for (int b=-5;b<=5;b++) {
            double r=hypot(a,b);
            if (r>5.25) continue;
            terrace(x+a,y,z+b,r>4.6 ? STAR : r>3.8 ? IRIS : r>2.6 ? OPAL : ABYSS,11);
        }
        for (int s : new int[]{-1,1}) {
            for (int h=1;h<=4;h++) put(x+4*s,y+h,z,h==4 ? STAR : LAVENDER);
            for (int b : new int[]{-1,1}) put(x+4*s,y+1,z+b,FROST);
        }
        put(x,y+1,z,RIFT);
    }

    private void landing() {
        for (int x = -9; x <= 9; x++) for (int z = -9; z <= 9; z++) {
            double r = hypot(x,z);
            if (r > 9) continue;
            boolean ray = pow(abs(x)/7.,.6)+pow(abs(z)/7.,.6) < 1.05;
            put(x,LANDING,z,r > 8 ? STAR : r > 7 ? IRIS : ray ? FROST : OPAL);
            for (int y = 1; y <= 8; y++) put(x,LANDING+y,z,AIR);
        }
    }
}
