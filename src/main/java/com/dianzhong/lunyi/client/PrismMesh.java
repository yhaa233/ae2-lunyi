package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.PrismJump;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static java.lang.Math.*;

/** Model space uses block units from the bottom centre. All rotors share a vertical axis. */
final class PrismMesh {
    private static final double TAU = 2 * PI;
    private static final int NAVY = 0xff1d2144, METAL = 0xff404368, BRONZE = 0xffac6038,
            GOLD = 0xffffbd56, CREAM = 0xffffedaa, PEARL = 0xfffffcf3, CYAN = 0xff8bf5ff,
            BLUE = 0xff538cff, PINK = 0xffff9fda, LILAC = 0xffba95ff;
    private static final int[] SPECTRUM = {0xffff85ac, 0xffffae85, 0xffffed96, 0xff95f2cf,
            0xff81dbff, 0xff918aff, 0xffe395ff};
    private static final int[] CLOUD = {PINK, LILAC, CYAN, 0xfff9cbff, 0xffa6adff};

    interface Geometry {
        Vertex[] build();
        boolean translucent();
    }

    record Motion(float angle,float x,float y,float z,float lift) {
        static Motion radial(float rotation, float size) {
            return new Motion(rotation,size,1,size,0);
        }
    }

    enum Effect implements Geometry {
        COLUMN, SWARM, RIFT, RIBBONS, CORONA, LANCE, BURST, VEIL;

        @Override public boolean translucent() { return ordinal() >= RIBBONS.ordinal(); }

        Motion motion(double t) {
            float f = PrismJump.flare(t), gap = PrismJump.aperture(t);
            float angle = (float)(.002*t+.000024*t*t);
            float burst = (float)((t-PrismJump.PEAK)/38);
            return switch (this) {
                case COLUMN, CORONA -> f < .002 ? null : Motion.radial(angle, f);
                case SWARM -> f < .002 ? null : new Motion(-angle,f,f,f,66*(1-f));
                case RIBBONS -> f < .002 ? null : Motion.radial(angle,f);
                case LANCE -> {
                    float h = (float)Math.clamp((t-PrismJump.PEAK)/10,0,1);
                    float w = (float)Math.clamp((PrismJump.OPEN-t)/12,0,1);
                    yield w*h <= .001 ? null : new Motion(angle,w,h,w,117*(1-h));
                }
                case BURST -> burst <= 0 || burst >= 1 ? null :
                        new Motion(0,burst,1-burst,burst,117*burst);
                case RIFT, VEIL -> gap <= .001 ? null :
                        new Motion(0,gap,gap,1,117*(1-gap));
            };
        }

        @Override public Vertex[] build() {
            var m = new PrismMesh();
            switch (this) {
                case COLUMN -> {
                    m.ring(4.4,66,8.8,100,PEARL,PEARL);
                    for (int i = 0; i < 7; i++)
                        m.ring(9+i*.25,66,.12,99-i*.75,SPECTRUM[i],SPECTRUM[i]);
                }
                case SWARM -> m.swarm();
                case RIBBONS -> m.waves();
                case RIFT, VEIL -> m.tear(this == VEIL);
                case CORONA -> {
                    for (int i = 0; i < 7; i++) {
                        int col = alpha(SPECTRUM[6-i],51-i*5);
                        m.ring(11+i*1.3,66,.36,99,col,col);
                    }
                }
                case LANCE -> {
                    for (int k=0; k<48; k++) {
                        double a = k*TAU/48, b=(k+1)*TAU/48;
                        m.gradient(polar(6,a,116),polar(6,b,116),polar(.25,b,171),polar(.25,a,171),
                                alpha(SPECTRUM[k%7],199),PEARL);
                    }
                    m.ring(.84,143,1.68,56,PEARL,PEARL);
                }
                case BURST -> {
                    for (int i = 0; i < 7; i++) {
                        int col = alpha(SPECTRUM[i],185);
                        m.ring(136-3*i,117,1.35,2+i*.15,col,col);
                    }
                    for (int i = 0; i < 110; i++) {
                        double a = TAU*i/110;
                        double h = 117+sin(i*17.)*34;
                        m.gradient(polar(22,a-.024,117),polar(22,a+.024,117),
                                polar(100+27*sin(i),a+.001,h),polar(100+27*sin(i),a-.001,h),PEARL,alpha(CYAN,0));
                    }
                }
            }
            return m.vertices.toArray(Vertex[]::new);
        }
    }

    private void swarm() {
        var rng = new Random(8218);
        for (int i=0;i<470;i++) {
            double a = rng.nextDouble(TAU), r = rng.nextDouble(42,125);
            double h = 67+sin(3*a+r*.05)*22+rng.nextDouble(-55,68);
            sparkle(polar(r,a,h),i%11 == 0 ? rng.nextDouble(2,4.2) : rng.nextDouble(.22,1.6),
                    i%3 == 0 ? PEARL : SPECTRUM[i%7]);
        }
    }

    private static P wave(int i, double t, double lane) {
        double a = TAU*i/11+(i%2 == 0 ? 1 : -1)*t*2.3;
        double r = 19+(67+18*cos(i*11))*sin(PI*t)+lane*.92;
        return polar(r,a,14+115*t+14*sin(TAU*t+i)+lane*.47);
    }

    private void waves() {
        for (int k=0;k<11;k++) for (int j=0;j<7;j++) for (int i=0;i<72;i++) {
            double t = i/72., u=(i+1)/72.;
            double a = j-3.44, b = j-2.56;
            gradient(wave(k,t,a),wave(k,t,b),wave(k,u,b),wave(k,u,a),
                    alpha(SPECTRUM[j],(int)(188*sin(PI*t))),alpha(SPECTRUM[j],(int)(188*sin(PI*u))));
        }
    }

    private static P rim(double h,int side,double edge) {
        return new P(PrismJump.center(h)+side*(PrismJump.width(h)+edge),117+h,0);
    }

    private void tear(boolean halo) {
        var rng = new Random(12126);
        for (int i=0; i<PrismJump.HEIGHT*4; i++) {
            double h=i*.25, k=h+.25;
            int tint = SPECTRUM[(i/14)%7];
            for (int side : new int[]{-1,1}) {
                var p = rim(h,side,0);
                var q = rim(k,side,0);
                if (halo) {
                    gradient(p,q,rim(k,side,4),rim(h,side,4),alpha(tint,155),alpha(tint,0));
                    continue;
                }
                // Deep indigo interior, white-hot seam and a broken chromatic outline.
                gradient(p,q,new P(PrismJump.center(k),117+k,0),new P(PrismJump.center(h),117+h,0),
                        mix(0xff4a36aa,tint,.27),0xff09072f);
                quad(p,q,rim(k,side,.36),rim(h,side,.36),PEARL);
                quad(rim(h,side,.36),rim(k,side,.36),rim(k,side,.75),rim(h,side,.75),tint);
                if (i%31 == (side == 1 ? 3 : 16)) {
                    P v = p;
                    for (int j=0;j<9;j++) {
                        var w = v.add(side*rng.nextDouble(.4,2.4),rng.nextDouble(-1.5,3),rng.nextDouble(-.55,.55));
                        quad(v,w,w.up(.23-.025*j),v.up(.27-.025*j),j<3 ? PEARL : tint);
                        v=w;
                    }
                    sparkle(v,.6,tint);
                }
            }
        }
        if (!halo) for (int i=0; i<160; i++) {
            double h = rng.nextDouble(1,PrismJump.HEIGHT-1);
            double x = PrismJump.center(h)+rng.nextDouble(-.93,.93)*PrismJump.width(h);
            double r = i%19 == 0 ? .62 : rng.nextDouble(.04,.2);
            for (int side : new int[]{-1,1}) sparkle(new P(x,117+h,side*.26),r,i%3==0 ? PEARL : CYAN);
        }
    }

    enum Layer implements Geometry {
        BASE(-PrismJump.ROTATION_TICKS), LENS(0), CROWN(PrismJump.ROTATION_TICKS), THREADS(600), STARS(-800), DUST(480),
        HAZE(-1200, true), GLOW(600, true);

        final int period;
        final boolean translucent;

        Layer(int period) { this(period, false); }
        Layer(int period, boolean translucent) {
            this.period = period;
            this.translucent = translucent;
        }

        float angle(long ticks, float partial) {
            return period == 0 ? 0 : (float) ((Math.floorMod(ticks, abs(period)) + partial) * TAU / period);
        }

        @Override public boolean translucent() { return translucent; }

        float angle(long ticks,float partial,double elapsed) {
            if (this == BASE) return PrismJump.baseAngle(ticks,partial,elapsed);
            return angle(ticks,partial) + (this == CROWN ? PrismJump.spin(elapsed) : 0);
        }

        @Override public Vertex[] build() {
            var mesh = new PrismMesh();
            switch (this) {
                case BASE -> mesh.base();
                case LENS -> mesh.lens();
                case CROWN -> mesh.crown();
                case THREADS, GLOW -> mesh.threads(translucent);
                case HAZE -> mesh.clouds();
                case STARS, DUST -> mesh.starfield(this == DUST);
            }
            return mesh.vertices.toArray(Vertex[]::new);
        }
    }

    record Vertex(float x, float y, float z, int color) {}
    private final List<Vertex> vertices = new ArrayList<>();

    private record P(double x, double y, double z) {
        P add(double dx, double dy, double dz) { return new P(x+dx, y+dy, z+dz); }
        P up(double h) { return add(0, h, 0); }
        Vertex color(int c) { return new Vertex((float)x, (float)y, (float)z, c); }
    }

    private static P polar(double r, double a, double y) {
        return new P(r*sin(a), y, r*cos(a));
    }

    private static int mix(int a, int b, double t) {
        double u = 1-t;
        return 0xff000000 | ((int)((a>>16 & 255)*u+(b>>16 & 255)*t)<<16)
                | ((int)((a>>8 & 255)*u+(b>>8 & 255)*t)<<8) | (int)((a & 255)*u+(b & 255)*t);
    }

    private static int alpha(int color, int a) {
        return (color & 0xffffff) | a << 24;
    }

    private void quad(P a, P b, P c, P d, int color) {
        gradient(a,b,c,d,color,color);
    }

    private void gradient(P a, P b, P c, P d, int first, int second) {
        vertices.add(a.color(first));
        vertices.add(b.color(first));
        vertices.add(c.color(second));
        vertices.add(d.color(second));
    }

    // Turn a stepped cross-section into an annular solid.
    private void ring(double r, double y, double width, double height, int edge, int face) {
        int n = r > 32 ? 160 : 80;
        double lo = y-height/2, hi = y+height/2, in = r-width/2, out = r+width/2;
        for (int i = 0; i < n; i++) {
            double a = i*TAU/n, b = (i+1)*TAU/n;
            var p = polar(in,a,lo); var q = polar(in,b,lo);
            var s = polar(out,a,lo); var t = polar(out,b,lo);
            int side = alpha(mix(edge, face, .19+.16*cos(a*4)), face >>> 24);
            quad(p,q,t,s,face);
            quad(s.up(height),t.up(height),q.up(height),p.up(height),face);
            quad(s,t,t.up(height),s.up(height),side);
            quad(q,p,p.up(height),q.up(height),side);
        }
    }

    // Solid beam with a separate central light strip on both broad faces.
    private void bar(P a, P b, double w, double h, int edge, int face) {
        double len = hypot(b.z-a.z,b.x-a.x);
        double x = (b.z-a.z)*w/(2*len), z = (a.x-b.x)*w/(2*len);
        P l = a.add(-x,-h/2,-z), r = a.add(x,-h/2,z), s = b.add(x,-h/2,z), t = b.add(-x,-h/2,-z);
        quad(l,r,s,t,face);
        quad(l.up(h),t.up(h),s.up(h),r.up(h),face);
        quad(l,t,t.up(h),l.up(h),edge);
        quad(s,r,r.up(h),s.up(h),edge);
        quad(r,l,l.up(h),r.up(h),edge);
        quad(t,s,s.up(h),t.up(h),edge);
    }

    private static P cusp(double a, double radius, double h) {
        return new P(radius*PrismJump.baseAxis(sin(a)), h, radius*PrismJump.baseAxis(cos(a)));
    }

    private static int enamel(double a) {
        double k = (sin(a)+cos(a))*.7;
        return k < 0 ? mix(LILAC, BLUE,-k) : mix(LILAC,PINK,k);
    }

    private void base() {
        // Nested continuous four-cusped shells. The inlaid colour band runs around the vertical rim too.
        double[] radii = {0,49,53,54,PrismJump.BASE_RADIUS,PrismJump.BASE_RADIUS,54,53,52,49,46,41,39,29,0};
        double[] levels = {0,0,1.2,2,3,6.5,7.4,8,8.3,8.35,8.6,8.7,8.5,8.5,8.5};
        int[] bands = {NAVY,METAL,BRONZE,GOLD,0,PEARL,GOLD,CREAM,NAVY,0,0,PEARL,METAL,NAVY};
        for (int i = 0; i < PrismJump.BASE_SEGMENTS; i++) {
            double a = i*TAU/PrismJump.BASE_SEGMENTS, b = (i+1)*TAU/PrismJump.BASE_SEGMENTS;
            for (int j = 0; j < bands.length; j++) {
                int col = bands[j];
                int ca = col == 0 ? enamel(a) : col;
                int cb = col == 0 ? enamel(b) : col;
                gradient(cusp(a,radii[j],levels[j]),cusp(a,radii[j+1],levels[j+1]),
                        cusp(b,radii[j+1],levels[j+1]),cusp(b,radii[j],levels[j]),ca,cb);
            }
        }
        for (int i = 0; i < 4; i++) {
            double a = i*PI/2;
            bar(polar(16,a,8.7),polar(49,a,8.7),1.15,.44,BRONZE,GOLD);
            bar(polar(16,a,9),polar(48,a,9),.43,.25,CYAN,PEARL);
            for (int k = 0; k < 4; k++) sparkle(polar(23+6*k,a,9.3),1.25-.17*k,CREAM);
            sparkle(polar(51,a,8.9),1.7,enamel(a));
        }
    }

    private void lens() {
        ring(9.4,9.2,18.8,1.5,METAL,NAVY);
        ring(16.4,10,2.9,1.2,BRONZE,GOLD);
        ring(13,12,5.6,4,NAVY,METAL);
        ring(14,13.3,3.9,.55,BLUE,CYAN);
        ring(12.3,14.8,3.4,1.5,BRONZE,GOLD);
        ring(11.3,15.8,2.2,1.25,METAL,NAVY);
        ring(5.1,15.7,10.2,1.55,BLUE,CYAN);
        ring(8,16.55,.55,.25,LILAC,PEARL);
        ring(10.3,16.5,.65,.3,CREAM,GOLD);
        for (int i = 0; i < 16; i++) {
            double a = i*TAU/16;
            bar(polar(12,a,13.2),polar(17.6,a,13.2),2.4,5.8,NAVY,CREAM);
            bar(polar(12.3,a,16.2),polar(17,a,16.2),1.65,.47,BRONZE,i%2 == 0 ? CYAN : LILAC);
            bar(polar(12,a,11),polar(17.7,a,11),2.6,.5,GOLD,GOLD);
        }
    }

    private void crown() {
        ring(50,116,2.7,1.9,BRONZE,GOLD);
        ring(50,116,1.1,2.25,CREAM,PEARL);
        ring(55.9,116,.71,.68,BLUE,CYAN);
        ring(58,116,.32,.38,LILAC,PINK);
        ring(10.7,116,1.7,2,BRONZE,GOLD);
        ring(8.6,116,.75,1.8,BLUE,CYAN);
        ring(4,116,8,1.5,LILAC,PEARL);
        for (int i = 0; i < 100; i++) {
            double a = i*TAU/100;
            boolean major = i%5 == 0;
            bar(polar(52,a,116),polar(major ? 55.6 : 53.25,a,116),
                    major ? .63 : .28,.54,GOLD,major ? PEARL : GOLD);
        }
        for (int i = 0; i < 5; i++) {
            double a = PI+i*TAU/5, b = a+2*TAU/5;
            // Slightly offset overlapping faces to avoid depth fighting at chord crossings.
            double h = 2+i*.05;
            bar(polar(49,a,116),polar(49,b,116),4.4,h,BRONZE,GOLD);
            bar(polar(49,a,116),polar(49,b,116),2.8,h+.36,CREAM,CREAM);
            bar(polar(49,a,116),polar(49,b,116),1.28,h+.7,PEARL,PEARL);
            sparkle(polar(50,a,116),5,CYAN);
            double mid = a+PI/5;
            for (int s : new int[]{-1,1}) {
                var p = polar(38,mid+s*.113,116);
                bar(polar(28,mid,116),p,.67,.6,PINK,LILAC);
                bar(p,polar(48,mid,116),.67,.6,PINK,LILAC);
            }
            sparkle(polar(38,mid,116),2.15,PINK);
            sparkle(polar(55.9,mid,116),2.6,CREAM);
        }
    }

    // Pinch the waist of each ray so a sparkle reads from the side as well as from above.
    private void sparkle(P p, double r, int tint) {
        for (int i = 0; i < 8; i++) {
            double a = i*TAU/8, b = (i+1)*TAU/8;
            double ra = (i%2 == 0 ? .79 : .18)*r, rb = .97*r-ra;
            P u = p.add(ra*sin(a),0,ra*cos(a)), v = p.add(rb*sin(b),0,rb*cos(b));
            int c = i%2 == 0 ? tint : mix(tint,PEARL,.63);
            P s = p.add(.17*r*sin(a),0,.17*r*cos(a));
            P t = p.add(.17*r*sin(b),0,.17*r*cos(b));
            for (int sign : new int[]{-1,1}) {
                double h = sign*.17*r;
                int shade = sign < 0 ? mix(c,LILAC,.23) : c;
                quad(u,v,t.up(h),s.up(h),shade);
                quad(s.up(h),t.up(h),p.up(sign*r),p.up(sign*r),shade);
            }
        }
    }

    private void starfield(boolean dust) {
        var random = new Random(dust ? 7482 : 1425);
        for (int i = 0; i < (dust ? 720 : 138); i++) {
            double t = random.nextDouble(.05,.89), a = random.nextDouble(TAU);
            double r = (7 + random.nextDouble(39)) * (.38+.62*sin(t*PI));
            var p = polar(r,a,16+100*t);
            int tint = i%5 == 0 ? CREAM : CLOUD[i%CLOUD.length];
            if (dust) {
                double size = random.nextDouble(.055,.31);
                for (int k = 0; k < 4; k++) {
                    var u = p.add(size*sin(k*PI/2),0,size*cos(k*PI/2));
                    var v = p.add(size*sin((k+1)*PI/2),0,size*cos((k+1)*PI/2));
                    quad(p.up(size*1.65),u,p.up(-size*1.65),v,tint);
                }
            } else sparkle(p,i < 19 ? random.nextDouble(2.1,4.1) : random.nextDouble(.48,1.9),tint);
        }
    }

    private static P path(int k, double lane, double t) {
        double w = pow(sin(PI*t),1.48)*min(1,(1-t)*2.4);
        double a = k*TAU/10+(k%2 == 0 ? -.51 : .83)*PI*t+.18*sin(t*TAU+k)+lane*(.07+.025*w);
        double r = 7-4.6*t+(19+5*sin(k*7)+3*sin(t*TAU+k)+(k%5==2 ? 8 : 0))*w;
        return polar(r,a,16+100*t);
    }

    private void threads(boolean glow) {
        if (!glow) {
            ring(1.1,66,2.2,99.6,PEARL,PEARL);
            ring(2.4,17.1,2.5,1.1,CYAN,PEARL);
        } else {
            ring(2.65,66,.15,99,CYAN,alpha(CYAN,45));
        }
        for (int k = 0; k < 10; k++) {
            int[] colors = k%5 == 2 ? SPECTRUM : CLOUD;
            for (int j = 0; j < colors.length; j++) {
                double lane = j-(colors.length-1)*.5;
                int tint = colors[(j+(colors == CLOUD ? k : 0))%colors.length];
                for (int i = 0; i < 64; i++) {
                    double t = i/64., u = (i+1)/64.;
                    double width = glow ? .64 : .102+.09*sin(PI*t);
                    var a = path(k,lane-width,t); var b = path(k,lane+width,t);
                    var c = path(k,lane+width,u); var d = path(k,lane-width,u);
                    if (glow) {
                        var p = path(k,lane,t); var q = path(k,lane,u);
                        gradient(a,d,q,p,alpha(tint,0),alpha(tint,70));
                        gradient(p,q,c,b,alpha(tint,70),alpha(tint,0));
                    } else {
                        quad(a,b,c,d,tint);
                    }
                }
            }
        }
    }

    private void clouds() {
        // Soft-edged, interleaved curtains curve in depth, with a clear opening below the crown.
        for (int k = 0; k < 9; k++) {
            for (int i = 0; i < 64; i++) {
                double t = i/64., u = (i+1)/64.;
                P p = path(k,0,t), q = path(k,0,u);
                double w = 8*sin(PI*t), v = 8*sin(PI*u);
                double a = k*TAU/9+t*TAU;
                double dx = cos(a), dz = sin(a);
                for (int sign : new int[]{-1,1}) {
                    int color = CLOUD[k%CLOUD.length];
                    gradient(p,q,q.add(sign*v*dx,0,sign*v*dz),p.add(sign*w*dx,0,sign*w*dz),
                            alpha(color,(int)(88*sin(PI*t))),alpha(color,0));
                }
            }
        }
    }
}
