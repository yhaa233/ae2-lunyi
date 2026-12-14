package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.client.AstralGlobeMesh.Vertex;
import java.util.ArrayList;
import java.util.List;

/** A single opaque casing around the assembled blocks. Local zero is the centre of the floor. */
final class AstralPedestal {
    record Pylon(int x, int z) {}
    static final List<Pylon> PYLONS = List.of(new Pylon(10,10), new Pylon(10,-10),
            new Pylon(-10,-10), new Pylon(-10,10));
    static final int CRYSTAL_PERIOD = 320;
    private static final int INK = 0xff1e242b, TITANIUM = 0xff414953, SLATE = 0xff697680, STEEL = 0xffb1bfca;
    private static final int GOLD = 0xff9b7750, RIM = 0xffdfc396, OCHRE = 0xff49382f;
    private static final int ARC = 0xff8fd7e1, ICE = 0xffd2f3ff;
    private final List<Vertex> out = new ArrayList<>();
    private double x, z, yaw;

    static Vertex[] build(boolean distant) {
        var base = new AstralPedestal();
        base.assemble(distant);
        return base.out.toArray(Vertex[]::new);
    }

    // One local mesh shared by all four cages. Its swept radius stays below the collar's 1.76.
    static Vertex[] crystal() {
        var gem = new AstralPedestal();
        gem.turn(8,0,11.91, 0xff262536,1.57,13.19, 0xff413e59,1.57,13.75,
                0xff54516c,0,15.04);
        return gem.out.toArray(Vertex[]::new);
    }

    private void assemble(boolean far) {
        // Each row follows the outside of the octagonal foundation, up to the dial.
        turn(8, 0, -.018, INK,16.36,-.018, INK,16.36,.44, GOLD,16.42,.56, OCHRE,16.42,.91,
                RIM,16.34,1.06, TITANIUM,15.69,1.35, INK,15.69,1.94, ARC,15.65,2.02,
                STEEL,15.22,2.18, TITANIUM,15.22,2.71, GOLD,15.16,2.96, RIM,14.92,3.06,
                SLATE,14.5,3.06, TITANIUM,13.95,3.06, INK,0,3.06);
        int n = far ? 32 : 72;
        turn(n, 13.1,3.062, GOLD,12.9,3.08, TITANIUM,11.42,3.08, ARC,11.32,3.08,
                SLATE,10.05,3.08, GOLD,9.76,3.08);
        if (!far) {
            for (int i=0; i<96; i++) {
                yaw = i*Math.PI/48;
                box(0,12.38,3.065,.07,i%4==0?.45:.20,3.115,i%4==0?ARC:RIM);
            }
        }
        yaw = 0;
        // Open chamber between the lower and upper drums. Both have real inward-facing caps.
        turn(n,9.55,3, INK,9.55,3.55, TITANIUM,9.48,3.87, GOLD,9.37,4.02,
                SLATE,8.88,4.055, ARC,8.78,4.055, TITANIUM,7.35,4.055,
                INK,4.15,4.055, GOLD,3.95,4.065, SLATE,3.6,4.065,
                ARC,3.49,4.08, INK,2.42,4.08, ARC,2.32,4.09, INK,0,4.09);
        turn(n,0,7.91, INK,2.32,7.91, ARC,2.42,7.92, INK,3.49,7.92,
                ARC,3.6,7.935, SLATE,3.95,7.935, GOLD,4.15,7.945, INK,7.35,7.945,
                TITANIUM,8.78,7.945, ARC,8.88,7.945, GOLD,9.05,8.04,
                TITANIUM,9.05,8.34, STEEL,8.83,8.54, SLATE,8.38,8.67, INK,8.38,9.09,
                GOLD,5.21,9.29, INK,5.21,9.92, RIM,5.12,10.04, TITANIUM,4.38,10.04,
                ARC,4.22,10.04, INK,3.4,10.04, GOLD,3.18,10.04, ARC,2.9,10.04,
                TITANIUM,1.64,10.04, ICE,0,10.04);
        if (!far) {
            for (int i=0; i<64; i++) {
                yaw = i*Math.PI/32;
                box(0,8.38,8.68,.105,.055,9.06,i%4==0?ARC:TITANIUM);
                box(0,5.21,9.37,.085,.05,9.85,i%4==0?ARC:SLATE);
            }
        }
        for (int i=0; i<4; i++) {
            yaw = i*Math.PI/2;
            entrance();
            window();
            box(0,6.25,9.06,1.64,1.44,10.025,TITANIUM);
            box(0,6.35,10.025,.075,1.28,10.065,ARC);
            if (!far) {
                for (int j=-4; j<=4; j++) box(j*.32,7.71,9.13,.075,.10,9.93,STEEL);
            }
            for (int j=0; j<5; j++) {
                double top = Math.min(j+2.1,5.1);
                for (int side : new int[]{-1,1}) {
                    box(side*3,16-j,-.01,.61,.61,top,TITANIUM);
                    box(side*3,16-j,top-.14,.66,.67,top+.07,GOLD);
                    box(side*3,16-j,top+.07,.48,.47,top+.16,INK);
                    box(side*3,16.51-j,top+.07,.32,.035,top+.15,ICE);
                }
            }
            // Only diagonal load-bearing piers remain. The four ports open into the same volume.
            box(5.04,5.04,4,1.65,1.65,8,TITANIUM);
            for (int j=0; j<2; j++) {
                box(5.04,5.04,4.04+3.53*j,1.76,1.76,4.43+3.53*j,INK);
                box(5.04,5.04,4.19+3.53*j,1.82,1.82,4.28+3.53*j,GOLD);
            }
            for (double edge : new double[]{3.43,6.65}) {
                box(edge,5.04,4.28,.14,1.72,7.72,INK);
                box(5.04,edge,4.28,1.72,.14,7.72,INK);
                box(edge,edge,4.32,.2,.2,7.68,GOLD);
                box(edge,5.04,4.55,.155,.075,7.45,ARC);
                box(5.04,edge,4.55,.075,.155,7.45,ARC);
            }
            yaw += Math.PI/4;
            x = PYLONS.get(i).x();
            z = PYLONS.get(i).z();
            pylon(far);
            x = z = 0;
        }
    }

    // Recessed between the two drum lips. Nothing spans the aperture or covers its back.
    private void window() {
        for (int sign : new int[]{-1,1}) {
            double x = sign*3.36;
            box(x,7.02,4.03,.42,.58,7.97,TITANIUM);
            box(x,7.61,4.18,.36,.055,7.82,INK);
            box(x+.24*sign,7.68,4.29,.055,.05,7.71,GOLD);
            box(x-.23*sign,7.68,4.66,.045,.045,7.34,ARC);
            for (double y : new double[]{4.16,7.48}) {
                box(x,7.10,y,.55,.65,y+.36,SLATE);
                box(x,7.76,y+.07,.46,.025,y+.29,RIM);
            }
        }
        for (double y : new double[]{4.04,7.72}) {
            box(0,7.2,y,3.84,.43,y+.24,INK);
            box(0,7.65,y+.04,3.05,.035,y+.20,GOLD);
            box(0,7.69,y+.09,1.35,.025,y+.15,ARC);
        }
    }

    private void entrance() {
        // Five blocks wide, with one uninterrupted face across all three rises.
        double w = 2.55, top = 3.085;
        box(0,13.99,-.01,w,.51,top,SLATE);
        box(0,16,-.01,w,1.5,.025,INK);
        for (int side : new int[]{-1,1}) {
            double a = side*w;
            double near = side>0 ? 17.5 : 14.5, back = 32-near;
            point(a,0,near,TITANIUM);
            point(a,0,back,TITANIUM);
            point(a,back==14.5 ? top : .025,back,TITANIUM);
            point(a,near==14.5 ? top : .025,near,TITANIUM);
            slope(1.88*side,2.12*side,INK);
            slope(2.12*side,2.20*side,ARC);
            slope(2.20*side,2.44*side,TITANIUM);
            slope(2.44*side,w*side,GOLD);
        }
        slope(-1.88,1.88,SLATE);
    }

    private void slope(double a, double b, int color) {
        double left = Math.min(a,b), right = Math.max(a,b);
        point(left,.025,17.5,color);
        point(right,.025,17.5,color);
        point(right,3.085,14.5,color);
        point(left,3.085,14.5,color);
    }

    private void pylon(boolean far) {
        turn(8,0,-.014, INK,2.95,-.014, INK,2.95,1.02, GOLD,2.97,1.4, TITANIUM,2.97,2.87,
                RIM,2.85,3.15, SLATE,2.65,3.57, GOLD,2.65,4.11, INK,2.22,4.4,
                TITANIUM,2.19,7.78, OCHRE,2.67,8.03, SLATE,2.67,8.87, RIM,2.59,9.09,
                TITANIUM,1.64,9.43, STEEL,1.64,10.06, GOLD,1.21,10.29, INK,1.21,10.58,
                ARC,.93,11.08, ICE,0,11.23);
        if (!far) {
            double initial = yaw;
            for (int i=0; i<8; i++) {
                yaw = initial+i*Math.PI/4;
                box(0,2.2,4.24,.29,.12,7.93,INK);
                box(0,2.32,4.75,.048,.035,7.46,ARC);
                box(0,2.67,8.18,.23,.055,8.72,INK);
                box(0,2.73,8.27,.12,.025,8.63,ARC);
            }
            yaw = initial;
        }
        // Close the inner wall of the stationary collar around the spinning crystal.
        turn(12,1.76,13.27, INK,2.04,13.35, STEEL,2.04,13.43, ARC,2.04,13.5,
                INK,2.04,13.67, RIM,1.77,13.72, INK,1.76,13.27);
        turn(12,1.2,10.45, SLATE,2.13,10.81, INK,2.13,11.26, GOLD,2,11.41,
                STEEL,1.44,11.48, TITANIUM,1.09,11.78, ARC,.89,11.84, INK,0,11.84);
        turn(12,.6,15.1, STEEL,2.02,15.16, INK,2.02,15.41, GOLD,1.86,15.52,
                TITANIUM,1.46,15.6, SLATE,1.28,15.86, STEEL,.96,15.96, INK,0,15.96);
        // Keep the four uprights off the diagonal swept by the outer ring.
        yaw += Math.PI/4;
        for (int i=0; i<4; i++) {
            yaw += Math.PI/2;
            box(0,1.96,11.18,.245,.19,15.41,SLATE);
            box(0,2.15,11.52,.14,.045,15.15,INK);
            box(0,2.2,13.08,.055,.02,13.89,ARC);
            box(0,2.01,11.21,.36,.25,11.92,GOLD);
            box(0,2.01,14.78,.36,.25,15.52,TITANIUM);
        }
    }

    // Profile triples are the strip colour, apothem and height of the next edge.
    private void turn(int sides, double radius, double y, double... profile) {
        double step = Math.PI*2/sides, scale = 1/Math.cos(step*.5);
        for (int j=0; j<profile.length; j+=3) {
            int color = (int)profile[j];
            double next = profile[j+1], top = profile[j+2];
            for (int i=0; i<sides; i++) {
                double a = step*(i-.5), b = a+step;
                double ax = Math.sin(a)*scale, az = Math.cos(a)*scale;
                double bx = Math.sin(b)*scale, bz = Math.cos(b)*scale;
                // Leave a slot through the four straight skirt faces for the full ramp width.
                if (sides == 8 && i%2 == 0 && radius >= 14.5 && next >= 14.5) {
                    double half = 2.52 / Math.tan(step*.5);
                    double mx = (ax+bx)*.5, mz = (az+bz)*.5;
                    for (int side : new int[]{-1,1}) {
                        double l = side < 0 ? radius : -half, r = side > 0 ? radius : -half;
                        double l2 = side < 0 ? next : -half, r2 = side > 0 ? next : -half;
                        point(mx*radius+(ax-mx)*l,y,mz*radius+(az-mz)*l,color);
                        point(mx*radius+(bx-mx)*r,y,mz*radius+(bz-mz)*r,color);
                        point(mx*next+(bx-mx)*r2,top,mz*next+(bz-mz)*r2,color);
                        point(mx*next+(ax-mx)*l2,top,mz*next+(az-mz)*l2,color);
                    }
                    continue;
                }
                point(ax*radius,y,az*radius,color);
                point(bx*radius,y,bz*radius,color);
                point(bx*next,top,bz*next,color);
                point(ax*next,top,az*next,color);
            }
            radius = next;
            y = top;
        }
    }

    private void box(double cx, double cz, double bottom, double w, double d, double top, int color) {
        double[] xs = {cx-w,cx+w,cx+w,cx-w}, zs = {cz+d,cz+d,cz-d,cz-d};
        for (int i=0; i<4; i++) {
            int j=(i+1)%4;
            point(xs[i],bottom,zs[i],color);
            point(xs[j],bottom,zs[j],color);
            point(xs[j],top,zs[j],color);
            point(xs[i],top,zs[i],color);
        }
        for (int i=0; i<4; i++) point(xs[i],top,zs[i],color);
        for (int i=3; i>=0; i--) point(xs[i],bottom,zs[i],color);
    }

    private void point(double dx, double y, double dz, int color) {
        double c=Math.cos(yaw), s=Math.sin(yaw);
        out.add(new Vertex((float)(x+c*dx+s*dz), (float)y, (float)(z+c*dz-s*dx),
                .5F,.5F,0,0,0,color));
    }
}
