package com.dianzhong.lunyi.block;

/** Server and renderer share one clock, measured in ticks from ignition. */
public final class PrismJump {
    public static final int PEAK = 240, OPEN = PEAK+20, REST = PEAK+60;
    public static final int CLOSE = OPEN+1200, END = CLOSE+20;
    public static final int DECK = 101, HEIGHT = 54;
    public static final int ROTATION_TICKS = 2400, BASE_SEGMENTS = 192;
    public static final double BASE_RADIUS = 54.7;

    private PrismJump() {}

    public static float baseAngle(long ticks, float partial, double elapsed) {
        return (float)((Math.floorMod(ticks,ROTATION_TICKS)+partial)*(2*Math.PI)/-ROTATION_TICKS) - spin(elapsed);
    }

    public static double baseAxis(double s) {
        return s*(.14+.86*s*s);
    }

    public static boolean open(double t) { return t >= OPEN && t < CLOSE; }

    private static double ease(double t) {
        t = Math.clamp(t,0,1);
        return t*t*(3-2*t);
    }

    public static float flare(double t) {
        return (float)(ease(t/PEAK)*(1-ease((t-PEAK)/(REST-PEAK))));
    }

    public static float aperture(double t) {
        return (float)(ease((t-PEAK)/(OPEN-PEAK))*(1-ease((t-CLOSE)/(END-CLOSE))));
    }

    // Integral of a smooth speed ramp. The extra six turns finish exactly on the idle path.
    public static float spin(double t) {
        if (t <= 0 || t >= REST) return 0;
        double u = t < PEAK ? t/PEAK : (REST-t)/(REST-PEAK);
        double full = 12*Math.PI;
        double turn = full*u*u*u*(2-u)/REST;
        return (float)(t < PEAK ? PEAK*turn : full-(REST-PEAK)*turn);
    }

    public static double center(double h) {
        return 1.5*Math.sin(h*.34)+.55*Math.sin(h*1.55)+.14*h;
    }

    public static double width(double h) {
        return 8*Math.pow(Math.max(0,Math.sin(Math.PI*h/HEIGHT)),.64)*(1+.13*Math.sin(h*1.9));
    }

    public static boolean touches(double x, double feet, double z) {
        double h = feet-DECK+.9;
        return Math.abs(z) <= 1.15 && h > 0 && h < HEIGHT && Math.abs(x-center(h)) <= width(h)+.3;
    }
}
