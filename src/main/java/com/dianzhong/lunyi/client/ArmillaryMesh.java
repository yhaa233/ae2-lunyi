package com.dianzhong.lunyi.client;

import java.util.ArrayList;
import java.util.List;

/**
 * 曜轮浑仪成型后的高精 3D 展示模型网格（局部坐标原点位于底座几何中心地面 {@code (0, 0, 0)}）。
 * <p>
 * 严格遵循 4 重中心对称暖金美学：
 * <ul>
 *   <li>四翼悬挑象牙石与暗青铜基座，带玫瑰铜散热翼片、熔金能量槽、下沉发光圆井与四角对称菱形拱门；</li>
 *   <li>四道双肋暗青铜+熔金光轨大穹拱托起顶部日冕金环；</li>
 *   <li>三轴嵌套太阳金刻度浑天星环，围绕中央悬浮星形八面体晶核差速运转；</li>
 *   <li>贯穿底座圆井、晶核与顶环的垂向圣金光柱，在顶环上方绽放悬浮几何星轨多面体冠。</li>
 * </ul>
 */
public final class ArmillaryMesh {
    public static final float CORE_CENTER_Y = 27.5F;
    public static final float HALO_Y = 45.2F;

    public record Vertex(float x, float y, float z, float nx, float ny, float nz, int color) {}

    public enum Layer {
        PEDESTAL(false, false),
        ARCHES(false, false),
        OUTER_RING(false, false),
        MID_RING(false, false),
        EQUATOR_RING(false, false),
        CORE_SOLID(false, true),
        CORE_AURA(true, true),
        BEAM(true, true),
        CONSTELLATION(true, true);

        private final boolean translucent;
        private final boolean emissive;

        Layer(boolean translucent, boolean emissive) {
            this.translucent = translucent;
            this.emissive = emissive;
        }

        public boolean translucent() { return translucent; }
        public boolean emissive() { return emissive; }

        public Vertex[] build() {
            return switch (this) {
                case PEDESTAL -> buildPedestal();
                case ARCHES -> buildArchesAndHalo();
                case OUTER_RING -> buildGraduatedRing(11.45, 0.56, 0.52, 72, true);
                case MID_RING -> buildGraduatedRing(9.65, 0.46, 0.44, 64, true);
                case EQUATOR_RING -> buildGraduatedRing(10.65, 0.62, 0.48, 72, false);
                case CORE_SOLID -> buildCoreSolid();
                case CORE_AURA -> buildCoreAura();
                case BEAM -> buildCentralBeam();
                case CONSTELLATION -> buildConstellation();
            };
        }
    }

    // 暖金、青铜、象牙石与熔岩琥珀色板
    private static final int BRONZE_DARK  = 0xFF281C15;
    private static final int BRONZE_MID   = 0xFF4B3527;
    private static final int BRONZE_LIGHT = 0xFF6E4F3A;
    private static final int COPPER_DARK  = 0xFF914D2D;
    private static final int COPPER_WARM  = 0xFFC56F3E;
    private static final int IVORY_SHADE  = 0xFFCDB99E;
    private static final int IVORY_LIGHT  = 0xFFEADBC4;
    private static final int IVORY_TOP    = 0xFFF6ECDD;
    private static final int GOLD_DEEP    = 0xFFB07824;
    private static final int GOLD_MID     = 0xFFDE9E36;
    private static final int GOLD_BRIGHT  = 0xFFFFCF6E;
    private static final int AMBER_DEEP   = 0xFFFF7A18;
    private static final int AMBER_GLOW   = 0xFFFFAC38;
    private static final int GOLD_GLOW    = 0xFFFFDF82;
    private static final int CORE_WHITE   = 0xFFFFF8E2;

    private ArmillaryMesh() {}

    // -----------------------------------------------------------------------
    // 1. 中心对称四翼基座 + 下沉圆井 + 四角菱形拱门
    // -----------------------------------------------------------------------

    private static Vertex[] buildPedestal() {
        Builder b = new Builder();

        // 底部稳固暗青铜八角基盘与中心下沉井外壁
        b.turn(32, 0.0, 0.0,
                BRONZE_DARK, 11.2, 0.0,
                BRONZE_MID,  11.2, 1.4,
                GOLD_DEEP,   10.6, 2.2,
                BRONZE_DARK, 9.6,  4.5,
                IVORY_SHADE, 8.8,  5.6,
                IVORY_TOP,   7.2,  6.7,
                GOLD_MID,    5.6,  6.95,
                BRONZE_MID,  5.0,  6.95,
                BRONZE_DARK, 4.7,  6.2,
                AMBER_GLOW,  4.6,  5.0,
                GOLD_GLOW,   4.5,  4.25,
                CORE_WHITE,  0.0,  4.25);

        // 下沉圆井内部发光同心环与井口金箍
        b.flatRing(0, 4.30, 0, 2.1, 2.55, AMBER_GLOW, 32, true);
        b.flatRing(0, 4.32, 0, 3.4, 3.85, GOLD_GLOW, 32, true);
        b.flatRing(0, 6.98, 0, 5.15, 5.75, GOLD_BRIGHT, 32, true);
        b.flatRing(0, 6.72, 0, 7.15, 7.55, BRONZE_MID, 32, false);

        // 四方向中心对称（0° / 90° / 180° / 270°）：四座悬挑主翼 + 四座斜角菱形拱门
        for (int i = 0; i < 4; i++) {
            b.yaw = i * Math.PI * 0.5;
            buildCardinalWing(b);

            // 斜角 45° 对称拱门，位于四个对角象限 (±12.2, 0..8.6, ±12.2)
            b.yaw = i * Math.PI * 0.5 + Math.PI * 0.25;
            buildCornerGateway(b);
        }
        return b.toArray();
    }

    private static void buildCardinalWing(Builder b) {
        // 翼下暗青铜悬挑斜撑桁架（左/中/右三道斜梁）
        for (double side : new double[]{-3.2, 0.0, 3.2}) {
            b.strut(side, 0.3, 10.6, side, 4.8, 21.8, 0.58, BRONZE_DARK, false);
            b.strut(side, 1.4, 13.8, side, 4.7, 17.5, 0.42, BRONZE_MID, false);
        }
        b.box(0.0, 14.5, 0.0, 4.3, 1.0, 4.9, BRONZE_DARK, false);
        b.box(0.0, 14.5, 4.5, 4.5, 1.15, 4.95, GOLD_DEEP, false);

        // 象牙石悬挑翼身主甲板（多层阶梯收边）
        b.box(0.0, 15.2, 4.7, 5.4, 8.1, 5.5, IVORY_SHADE, false);
        b.box(0.0, 15.0, 5.5, 5.1, 8.3, 6.45, IVORY_LIGHT, false);
        b.box(0.0, 14.8, 6.45, 4.75, 8.35, 6.75, IVORY_TOP, false);

        // 翼端金铜装饰包头与竖向发光琥珀灯柱
        b.box(0.0, 23.2, 4.55, 2.1, 0.55, 6.85, BRONZE_MID, false);
        b.box(0.0, 23.45, 4.95, 0.95, 0.35, 6.55, GOLD_DEEP, false);
        b.box(0.0, 23.62, 5.15, 0.42, 0.22, 6.35, AMBER_GLOW, true);
        for (int s : new int[]{-1, 1}) {
            b.box(s * 3.85, 23.0, 5.2, 1.15, 0.45, 6.55, BRONZE_DARK, false);
            b.box(s * 3.85, 23.22, 5.45, 0.55, 0.25, 6.25, COPPER_WARM, false);
        }

        // 中轴暗青铜双轨与连续熔金能量通道（直通下沉圆井）
        b.box(0.0, 14.5, 6.65, 1.55, 8.2, 7.05, BRONZE_DARK, false);
        b.box(0.0, 14.5, 6.95, 0.86, 8.25, 7.18, AMBER_GLOW, true);
        b.box(0.0, 14.5, 7.15, 0.36, 8.22, 7.24, GOLD_GLOW, true);

        // 两侧玫瑰铜阶梯散热翼片排（每翼左右各 9 片）
        for (int s : new int[]{-1, 1}) {
            b.box(s * 3.05, 14.8, 6.68, 1.25, 7.5, 6.88, BRONZE_DARK, false);
            for (int f = 0; f < 9; f++) {
                double fz = 8.4 + f * 1.58;
                b.box(s * 3.10, fz, 6.86, 1.12, 0.42, 7.32, (f % 2 == 0) ? COPPER_WARM : COPPER_DARK, false);
                b.box(s * 3.10, fz, 7.30, 0.96, 0.26, 7.42, GOLD_MID, false);
            }
            // 侧缘细长琥珀灯带
            b.box(s * 4.55, 14.8, 6.65, 0.16, 7.6, 6.82, AMBER_DEEP, true);
        }
    }

    private static void buildCornerGateway(Builder b) {
        // 位于斜角半径 r = 17.2 处（即 (±12.2, y, ±12.2)）
        double r = 17.2;

        // 阶梯基座与外框柱
        b.box(0.0, r, 0.0, 3.2, 1.25, 0.9, BRONZE_DARK, false);
        b.box(0.0, r, 0.9, 2.85, 1.05, 1.4, BRONZE_MID, false);
        for (int s : new int[]{-1, 1}) {
            b.box(s * 2.25, r, 1.2, 0.62, 0.95, 6.0, BRONZE_DARK, false);
            b.box(s * 2.25, r + 0.38, 1.5, 0.34, 0.55, 5.7, COPPER_DARK, false);
            // 侧柱竖向发光琥珀灯条
            b.box(s * 1.72, r + 0.68, 1.75, 0.15, 0.22, 5.15, AMBER_GLOW, true);
        }

        // 中央黑曜青铜门板 + 发光菱形徽记 + 细金电路纹
        b.box(0.0, r - 0.15, 1.2, 1.85, 0.72, 6.6, BRONZE_DARK, false);
        b.box(0.0, r + 0.55, 2.8, 0.10, 0.10, 5.4, GOLD_MID, false);
        b.box(0.0, r + 0.55, 4.2, 1.45, 0.10, 4.35, GOLD_MID, false);
        // 发光菱形核心（双层旋转菱形）
        double cy = 4.25;
        b.diamondFront(0.0, cy, r + 0.66, 1.08, 1.28, AMBER_GLOW, true);
        b.diamondFront(0.0, cy, r + 0.72, 0.56, 0.68, CORE_WHITE, true);

        // 拱门顶部半圆阶梯拱券（12 段平滑弧形青铜 + 金边 + 内沿发光）
        int segs = 12;
        double archR = 2.25;
        double archY = 5.95;
        for (int i = 0; i < segs; i++) {
            double a0 = Math.PI * i / segs;
            double a1 = Math.PI * (i + 1) / segs;
            double x0 = Math.cos(a0), y0 = Math.sin(a0);
            double x1 = Math.cos(a1), y1 = Math.sin(a1);
            b.archQuad(x0 * (archR + 0.62), archY + y0 * (archR + 0.62), r,
                    x1 * (archR + 0.62), archY + y1 * (archR + 0.62), r,
                    x1 * (archR - 0.18), archY + y1 * (archR - 0.18), r,
                    x0 * (archR - 0.18), archY + y0 * (archR - 0.18), r,
                    0.95, BRONZE_MID, false);
            b.archQuad(x0 * (archR - 0.12), archY + y0 * (archR - 0.12), r + 0.12,
                    x1 * (archR - 0.12), archY + y1 * (archR - 0.12), r + 0.12,
                    x1 * (archR - 0.36), archY + y1 * (archR - 0.36), r + 0.12,
                    x0 * (archR - 0.36), archY + y0 * (archR - 0.36), r + 0.12,
                    0.78, AMBER_GLOW, true);
        }
        // 拱顶金冠基石
        b.box(0.0, r, archY + archR + 0.35, 0.52, 0.75, archY + archR + 0.95, GOLD_BRIGHT, false);
    }

    // -----------------------------------------------------------------------
    // 2. 四道扫掠双肋大穹拱 + 顶部日冕金环
    // -----------------------------------------------------------------------

    private static Vertex[] buildArchesAndHalo() {
        Builder b = new Builder();

        for (int i = 0; i < 4; i++) {
            b.yaw = i * Math.PI * 0.5;
            buildSweepingArch(b);
        }

        // 顶部水平发光日冕金环 (y = 45.2, R = 7.8)
        b.yaw = 0.0;
        buildCoronaHalo(b, HALO_Y, 7.85);

        return b.toArray();
    }

    private static void buildSweepingArch(Builder b) {
        // 沿 2D 曲线 (r(t), y(t)) 从主翼 (16.4, 6.8) 优雅攀升并向内汇入顶环 (7.9, 45.0)
        int steps = 28;
        double[] rs = new double[steps + 1];
        double[] ys = new double[steps + 1];
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            // 三次贝塞尔曲线：P0=(16.4, 6.8), P1=(17.6, 22.0), P2=(16.8, 43.2), P3=(8.1, 45.1)
            double u = 1.0 - t;
            rs[i] = u * u * u * 16.4 + 3 * u * u * t * 17.6 + 3 * u * t * t * 16.8 + t * t * t * 8.1;
            ys[i] = u * u * u * 6.8 + 3 * u * u * t * 22.0 + 3 * u * t * t * 43.2 + t * t * t * 45.1;
        }

        // 底部拱座
        b.box(0.0, 16.4, 6.5, 2.0, 1.85, 8.6, BRONZE_DARK, false);
        b.box(0.0, 16.4, 8.4, 2.15, 1.95, 8.85, GOLD_MID, false);

        for (int i = 0; i < steps; i++) {
            double r0 = rs[i], y0 = ys[i];
            double r1 = rs[i + 1], y1 = ys[i + 1];
            double dr = r1 - r0, dy = y1 - y0;
            double len = Math.max(0.001, Math.hypot(dr, dy));
            // 指向弧外的单位法向 (nr, ny)
            double nr = dy / len;
            double ny = -dr / len;

            // 外侧深青铜主肋 + 两侧玫瑰铜护轨
            b.archSegment(r0, y0, r1, y1, nr, ny, 0.0, 1.35, 1.25, BRONZE_DARK, false);
            b.archSegment(r0, y0, r1, y1, nr, ny, -0.35, 0.35, 1.48, BRONZE_MID, false);
            // 内沿高光熔金灯轨
            b.archSegment(r0, y0, r1, y1, nr, ny, -0.68, -0.22, 0.62, AMBER_GLOW, true);
            b.archSegment(r0, y0, r1, y1, nr, ny, -0.74, -0.50, 0.28, GOLD_GLOW, true);

            // 每隔 2 段添加横向太阳金箍筋，强化精致机械质感
            if (i % 2 == 1 && i < steps - 1) {
                b.archSegment(r0, y0, r0 + dr * 0.32, y0 + dy * 0.32, nr, ny, -0.45, 1.48, 1.56, GOLD_DEEP, false);
            }
        }
    }

    private static void buildCoronaHalo(Builder b, double cy, double r) {
        int segs = 48;
        double w = 0.92;
        double h = 0.56;
        for (int i = 0; i < segs; i++) {
            double a = 2.0 * Math.PI * i / segs;
            double c = 2.0 * Math.PI * (i + 1) / segs;
            boolean tick = (i % 3 == 0);
            int topCol = tick ? GOLD_BRIGHT : GOLD_MID;
            int sideCol = tick ? GOLD_GLOW : AMBER_GLOW;
            // 外环面、上下倒角金面、内环强烈发光面
            b.ringStrip(a, c, r + w, cy - h * 0.6, r + w, cy + h * 0.6, BRONZE_MID, false);
            b.ringStrip(a, c, r + w, cy + h * 0.6, r + w * 0.55, cy + h, GOLD_BRIGHT, false);
            b.ringStrip(a, c, r + w * 0.55, cy + h, r - w * 0.45, cy + h, topCol, false);
            b.ringStrip(a, c, r - w * 0.45, cy + h, r - w, cy + h * 0.65, GOLD_GLOW, true);
            b.ringStrip(a, c, r - w, cy + h * 0.65, r - w, cy - h * 0.65, sideCol, true);
            b.ringStrip(a, c, r - w, cy - h * 0.65, r - w * 0.45, cy - h, GOLD_GLOW, true);
            b.ringStrip(a, c, r - w * 0.45, cy - h, r + w * 0.55, cy - h, GOLD_DEEP, false);
            b.ringStrip(a, c, r + w * 0.55, cy - h, r + w, cy - h * 0.6, BRONZE_DARK, false);
        }
    }

    // -----------------------------------------------------------------------
    // 3. 三轴太阳金刻度浑天星环（居中于原点，渲染时平移至 CORE_CENTER_Y 并差速旋转）
    // -----------------------------------------------------------------------

    private static Vertex[] buildGraduatedRing(double r, double w, double h, int segs, boolean vertical) {
        Builder b = new Builder();
        for (int i = 0; i < segs; i++) {
            double a = 2.0 * Math.PI * i / segs;
            double c = 2.0 * Math.PI * (i + 1) / segs;
            boolean major = (i % 6 == 0);
            int rimCol = major ? GOLD_BRIGHT : GOLD_MID;
            int grooveCol = major ? AMBER_GLOW : BRONZE_DARK;
            boolean grooveEmissive = major;
            double inner = r - w;
            double outer = r + w;
            double lip = h * 0.62;

            b.ringStripOriented(a, c, outer, -lip, outer, lip, BRONZE_MID, false, vertical);
            b.ringStripOriented(a, c, outer, lip, outer - w * 0.25, h, GOLD_BRIGHT, false, vertical);
            b.ringStripOriented(a, c, outer - w * 0.25, h, r + w * 0.30, h, rimCol, false, vertical);
            b.ringStripOriented(a, c, r + w * 0.30, h, r - w * 0.30, h, grooveCol, grooveEmissive, vertical);
            b.ringStripOriented(a, c, r - w * 0.30, h, inner, h, GOLD_BRIGHT, false, vertical);
            b.ringStripOriented(a, c, inner, h, inner, -h, major ? GOLD_GLOW : AMBER_DEEP, true, vertical);
            b.ringStripOriented(a, c, inner, -h, r - w * 0.30, -h, GOLD_BRIGHT, false, vertical);
            b.ringStripOriented(a, c, r - w * 0.30, -h, r + w * 0.30, -h, grooveCol, grooveEmissive, vertical);
            b.ringStripOriented(a, c, r + w * 0.30, -h, outer - w * 0.25, -h, GOLD_DEEP, false, vertical);
            b.ringStripOriented(a, c, outer - w * 0.25, -h, outer, -lip, BRONZE_DARK, false, vertical);
        }
        return b.toArray();
    }

    // -----------------------------------------------------------------------
    // 4. 中央悬浮八面体星形晶核（实体金棱骨架 + 炽白内核 + 琥珀半透晶面）
    // -----------------------------------------------------------------------

    private static Vertex[] buildCoreSolid() {
        Builder b = new Builder();
        // 炽白耀金内核心八面体
        b.octahedron(0, 0, 0, 2.25, CORE_WHITE, true);
        // 内层金芒旋转八面体
        b.octahedronRotated45(0, 0, 0, 3.15, GOLD_GLOW, true);
        // 外层双星八面体（Merkaba）高光金棱边框架，重现图片中央锐利的发光晶棱！
        double r = 5.45;
        addOctahedronWireframe(b, 0, 0, 0, r, 0.20, GOLD_GLOW, false);
        addOctahedronWireframe(b, 0, 0, 0, r * 0.94, 0.16, AMBER_GLOW, true);
        return b.toArray();
    }

    private static Vertex[] buildCoreAura() {
        Builder b = new Builder();
        // 半透明熔金晶面（双交错八面体 + 外层柔光晶壳）
        b.octahedron(0, 0, 0, 5.38, 0x92FFAE38, true);
        b.octahedronRotated45(0, 0, 0, 5.05, 0x76FFD875, true);
        b.octahedron(0, 0, 0, 6.25, 0x34FF9C24, true);
        return b.toArray();
    }

    private static void addOctahedronWireframe(Builder b, double cx, double cy, double cz,
                                               double r, double thick, int col, boolean rot45) {
        double[][] v = {
                {0, r, 0}, {0, -r, 0},
                {r, 0, 0}, {-r, 0, 0},
                {0, 0, r}, {0, 0, -r}
        };
        if (rot45) {
            double c = Math.cos(Math.PI / 4), s = Math.sin(Math.PI / 4);
            for (double[] p : v) {
                double nx = p[0] * c - p[2] * s;
                double nz = p[0] * s + p[2] * c;
                double ny = p[1] * c - nx * s;
                double fx = p[1] * s + nx * c;
                p[0] = fx; p[1] = ny; p[2] = nz;
            }
        }
        int[][] edges = {
                {0, 2}, {0, 3}, {0, 4}, {0, 5},
                {1, 2}, {1, 3}, {1, 4}, {1, 5},
                {2, 4}, {4, 3}, {3, 5}, {5, 2}
        };
        for (int[] e : edges) {
            b.strut(cx + v[e[0]][0], cy + v[e[0]][1], cz + v[e[0]][2],
                    cx + v[e[1]][0], cy + v[e[1]][1], cz + v[e[1]][2],
                    thick, col, true);
        }
    }

    // -----------------------------------------------------------------------
    // 5. 垂向圣金能量光柱 + 井面光晕
    // -----------------------------------------------------------------------

    private static Vertex[] buildCentralBeam() {
        Builder b = new Builder();
        // 内芯高能白金光柱
        b.cylinder(0, 4.3, 0, 0.36, 54.0, 12, 0xDCFFF6D4, true);
        // 外层柔和熔金光晕柱
        b.cylinder(0, 4.3, 0, 0.96, 53.5, 16, 0x54FFAC36, true);
        // 下沉圆井底部柔和辐射光盘
        b.flatRing(0, 4.38, 0, 0.01, 4.45, 0x62FFC452, 24, true);
        // 顶环中央柔和聚能光环
        b.flatRing(0, HALO_Y, 0, 1.0, 6.8, 0x30FFD46E, 24, true);
        return b.toArray();
    }

    // -----------------------------------------------------------------------
    // 6. 顶环上方悬浮几何星轨多面体冠（完美复刻图片顶部星群连线！）
    // -----------------------------------------------------------------------

    private static Vertex[] buildConstellation() {
        Builder b = new Builder();
        // 坐标相对于中心 (0, 53.2, 0)
        double[][] nodes = {
                { 0.0,  0.2,  0.0, 1.55},  // 0: 中心主星晶
                { 0.0,  5.3,  0.0, 1.35},  // 1: 顶点高冠多面体
                {-4.6,  0.8,  2.1, 1.20},  // 2: 左前多面体
                { 4.4,  0.5, -2.2, 1.15},  // 3: 右后多面体
                { 3.6,  3.1,  3.2, 1.05},  // 4: 右前上多面体
                {-3.4,  3.4, -3.1, 1.00},  // 5: 左后上多面体
                { 2.5, -2.8,  3.8, 0.85},  // 6: 下沿右前节点
                {-2.8, -2.5, -3.4, 0.85},  // 7: 下沿左后节点
                { 5.5,  1.8,  0.4, 0.78},  // 8: 外翼星晶
                {-5.4,  2.0, -0.5, 0.78}   // 9: 外翼星晶
        };

        for (int i = 0; i < nodes.length; i++) {
            double x = nodes[i][0], y = nodes[i][1], z = nodes[i][2], r = nodes[i][3];
            // 发光线框棱柱 + 半透内晶
            addOctahedronWireframe(b, x, y, z, r, 0.095, 0xF0FFDC82, i % 2 == 1);
            b.octahedron(x, y, z, r * 0.72, 0x62FFBA48, true);
            b.octahedron(x, y, z, r * 0.30, 0xD8FFF6D4, true);
        }

        // 星轨连线（纤细发光金丝连接各几何节点）
        int[][] links = {
                {0, 1}, {0, 2}, {0, 3}, {0, 4}, {0, 5}, {0, 6}, {0, 7},
                {1, 4}, {1, 5}, {2, 5}, {2, 9}, {3, 4}, {3, 8},
                {4, 8}, {5, 9}, {2, 7}, {3, 6}
        };
        for (int[] lk : links) {
            double[] a = nodes[lk[0]], c = nodes[lk[1]];
            b.strut(a[0], a[1], a[2], c[0], c[1], c[2], 0.065, 0xA8FFCE68, true);
        }

        // 漂浮星尘光点（16 颗细小金菱晶）
        for (int i = 0; i < 16; i++) {
            double ang = i * Math.PI * 2.0 / 16.0 + 0.25;
            double rad = 2.2 + (i % 4) * 1.45;
            double yy = -3.4 + (i % 5) * 2.15;
            b.octahedron(Math.cos(ang) * rad, yy, Math.sin(ang) * rad, 0.24, 0xD0FFE594, true);
        }
        return b.toArray();
    }

    // -----------------------------------------------------------------------
    // 内部几何构建器（带方向光照烘焙 + 零退化法向，兼容原版 VBO 与 Iris 光影）
    // -----------------------------------------------------------------------

    private static final class Builder {
        final List<Vertex> out = new ArrayList<>(4096);
        double yaw = 0.0;

        Vertex[] toArray() {
            return out.toArray(Vertex[]::new);
        }

        void quad(double x0, double y0, double z0,
                  double x1, double y1, double z1,
                  double x2, double y2, double z2,
                  double x3, double y3, double z3,
                  int color, boolean emissive) {
            double c = Math.cos(yaw), s = Math.sin(yaw);
            double ax = c * x0 + s * z0, az = c * z0 - s * x0;
            double bx = c * x1 + s * z1, bz = c * z1 - s * x1;
            double cx = c * x2 + s * z2, cz = c * z2 - s * x2;
            double dx = c * x3 + s * z3, dz = c * z3 - s * x3;

            double ux = bx - ax, uy = y1 - y0, uz = bz - az;
            double vx = dx - ax, vy = y3 - y0, vz = dz - az;
            double nx = uy * vz - uz * vy;
            double ny = uz * vx - ux * vz;
            double nz = ux * vy - uy * vx;
            double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nLen < 1e-6) {
                nx = 0; ny = 1; nz = 0;
            } else {
                nx /= nLen; ny /= nLen; nz /= nLen;
            }
            int shaded = emissive ? color : shadeColor(color, nx, ny, nz);
            float fnx = (float) nx, fny = (float) ny, fnz = (float) nz;
            out.add(new Vertex((float) ax, (float) y0, (float) az, fnx, fny, fnz, shaded));
            out.add(new Vertex((float) bx, (float) y1, (float) bz, fnx, fny, fnz, shaded));
            out.add(new Vertex((float) cx, (float) y2, (float) cz, fnx, fny, fnz, shaded));
            out.add(new Vertex((float) dx, (float) y3, (float) dz, fnx, fny, fnz, shaded));
        }

        void box(double cx, double cz, double y0, double hw, double hd, double y1, int color, boolean emissive) {
            double x0 = cx - hw, x1 = cx + hw, z0 = cz - hd, z1 = cz + hd;
            // +Z, +X, -Z, -X, +Y, -Y
            quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, color, emissive);
            quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, color, emissive);
            quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, color, emissive);
            quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, color, emissive);
            quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, color, emissive);
            quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, color, emissive);
        }

        void strut(double x0, double y0, double z0, double x1, double y1, double z1,
                   double halfW, int color, boolean emissive) {
            double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-5) return;
            dx /= len; dy /= len; dz /= len;
            double rx = Math.abs(dy) < 0.9 ? 0.0 : 1.0;
            double ry = Math.abs(dy) < 0.9 ? 1.0 : 0.0;
            double rz = 0.0;
            double px = dy * rz - dz * ry, py = dz * rx - dx * rz, pz = dx * ry - dy * rx;
            double plen = Math.sqrt(px * px + py * py + pz * pz);
            px = px / plen * halfW; py = py / plen * halfW; pz = pz / plen * halfW;
            double qx = (dy * pz - dz * py), qy = (dz * px - dx * pz), qz = (dx * py - dy * px);

            double[][] a = {
                    {x0 - px - qx, y0 - py - qy, z0 - pz - qz},
                    {x0 + px - qx, y0 + py - qy, z0 + pz - qz},
                    {x0 + px + qx, y0 + py + qy, z0 + pz + qz},
                    {x0 - px + qx, y0 - py + qy, z0 - pz + qz}
            };
            double[][] b = {
                    {x1 - px - qx, y1 - py - qy, z1 - pz - qz},
                    {x1 + px - qx, y1 + py - qy, z1 + pz - qz},
                    {x1 + px + qx, y1 + py + qy, z1 + pz + qz},
                    {x1 - px + qx, y1 - py + qy, z1 - pz + qz}
            };
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                quad(a[i][0], a[i][1], a[i][2], a[j][0], a[j][1], a[j][2],
                        b[j][0], b[j][1], b[j][2], b[i][0], b[i][1], b[i][2], color, emissive);
            }
        }

        void diamondFront(double cx, double cy, double z, double rx, double ry, int color, boolean emissive) {
            quad(cx, cy - ry, z, cx + rx, cy, z, cx, cy + ry, z, cx - rx, cy, z, color, emissive);
        }

        void archQuad(double x0, double y0, double z,
                      double x1, double y1, double z1,
                      double x2, double y2, double z2,
                      double x3, double y3, double z3,
                      double halfDepth, int color, boolean emissive) {
            double zf = z + halfDepth, zb = z - halfDepth;
            quad(x0, y0, zf, x1, y1, zf, x2, y2, zf, x3, y3, zf, color, emissive);
            quad(x3, y3, zb, x2, y2, zb, x1, y1, zb, x0, y0, zb, color, emissive);
            quad(x0, y0, zb, x1, y1, zb, x1, y1, zf, x0, y0, zf, color, emissive);
            quad(x2, y2, zf, x3, y3, zf, x3, y3, zb, x2, y2, zb, color, emissive);
        }

        void archSegment(double r0, double y0, double r1, double y1, double nr, double ny,
                         double innerOff, double outerOff, double halfW, int color, boolean emissive) {
            double aiR = r0 + nr * innerOff, aiY = y0 + ny * innerOff;
            double aoR = r0 + nr * outerOff, aoY = y0 + ny * outerOff;
            double biR = r1 + nr * innerOff, biY = y1 + ny * innerOff;
            double boR = r1 + nr * outerOff, boY = y1 + ny * outerOff;
            // 外面、内面、左右侧面
            quad(-halfW, aoY, aoR, halfW, aoY, aoR, halfW, boY, boR, -halfW, boY, boR, color, emissive);
            quad(halfW, aiY, aiR, -halfW, aiY, aiR, -halfW, biY, biR, halfW, biY, biR, color, emissive);
            quad(halfW, aiY, aiR, halfW, biY, biR, halfW, boY, boR, halfW, aoY, aoR, color, emissive);
            quad(-halfW, aoY, aoR, -halfW, boY, boR, -halfW, biY, biR, -halfW, aiY, aiR, color, emissive);
        }

        void turn(int sides, double radius, double y, double... profile) {
            double step = Math.PI * 2.0 / sides;
            double scale = 1.0 / Math.cos(step * 0.5);
            for (int j = 0; j < profile.length; j += 3) {
                int col = (int) profile[j];
                double next = profile[j + 1], top = profile[j + 2];
                boolean em = (col == AMBER_GLOW || col == GOLD_GLOW || col == CORE_WHITE);
                for (int i = 0; i < sides; i++) {
                    double a = step * (i - 0.5), b = a + step;
                    double ax = Math.sin(a) * scale, az = Math.cos(a) * scale;
                    double bx = Math.sin(b) * scale, bz = Math.cos(b) * scale;
                    quad(ax * radius, y, az * radius,
                            bx * radius, y, bz * radius,
                            bx * next, top, bz * next,
                            ax * next, top, az * next, col, em);
                }
                radius = next;
                y = top;
            }
        }

        void flatRing(double cx, double y, double cz, double rIn, double rOut, int color, int segs, boolean emissive) {
            for (int i = 0; i < segs; i++) {
                double a = 2.0 * Math.PI * i / segs;
                double b = 2.0 * Math.PI * (i + 1) / segs;
                double sa = Math.sin(a), ca = Math.cos(a);
                double sb = Math.sin(b), cb = Math.cos(b);
                quad(cx + sa * rIn, y, cz + ca * rIn,
                        cx + sb * rIn, y, cz + cb * rIn,
                        cx + sb * rOut, y, cz + cb * rOut,
                        cx + sa * rOut, y, cz + ca * rOut, color, emissive);
            }
        }

        void ringStrip(double a, double b, double r0, double y0, double r1, double y1, int color, boolean emissive) {
            double sa = Math.sin(a), ca = Math.cos(a);
            double sb = Math.sin(b), cb = Math.cos(b);
            quad(sa * r0, y0, ca * r0, sb * r0, y0, cb * r0, sb * r1, y1, cb * r1, sa * r1, y1, ca * r1, color, emissive);
        }

        void ringStripOriented(double a, double b, double r0, double t0, double r1, double t1,
                               int color, boolean emissive, boolean vertical) {
            if (!vertical) {
                ringStrip(a, b, r0, t0, r1, t1, color, emissive);
                return;
            }
            // 竖直平面 (XY 平面，厚度沿 Z 轴)
            double sa = Math.sin(a), ca = Math.cos(a);
            double sb = Math.sin(b), cb = Math.cos(b);
            quad(sa * r0, ca * r0, t0, sb * r0, cb * r0, t0, sb * r1, cb * r1, t1, sa * r1, ca * r1, t1, color, emissive);
        }

        void cylinder(double cx, double y0, double cz, double r, double height, int segs, int color, boolean emissive) {
            double y1 = y0 + height;
            for (int i = 0; i < segs; i++) {
                double a = 2.0 * Math.PI * i / segs;
                double b = 2.0 * Math.PI * (i + 1) / segs;
                double sa = Math.sin(a), ca = Math.cos(a);
                double sb = Math.sin(b), cb = Math.cos(b);
                quad(cx + sa * r, y0, cz + ca * r,
                        cx + sb * r, y0, cz + cb * r,
                        cx + sb * r, y1, cz + cb * r,
                        cx + sa * r, y1, cz + ca * r, color, emissive);
            }
        }

        void octahedron(double cx, double cy, double cz, double r, int color, boolean emissive) {
            double[][] eq = {{r, 0}, {0, r}, {-r, 0}, {0, -r}};
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                // 上四面（用退化四角形表示三角面）
                quad(cx, cy + r, cz,
                        cx + eq[i][0], cy, cz + eq[i][1],
                        cx + eq[j][0], cy, cz + eq[j][1],
                        cx, cy + r, cz, color, emissive);
                // 下四面
                quad(cx, cy - r, cz,
                        cx + eq[j][0], cy, cz + eq[j][1],
                        cx + eq[i][0], cy, cz + eq[i][1],
                        cx, cy - r, cz, color, emissive);
            }
        }

        void octahedronRotated45(double cx, double cy, double cz, double r, int color, boolean emissive) {
            double d = r * 0.70710678;
            double[][] eq = {{d, d}, {-d, d}, {-d, -d}, {d, -d}};
            for (int i = 0; i < 4; i++) {
                int j = (i + 1) % 4;
                quad(cx, cy + r, cz,
                        cx + eq[i][0], cy, cz + eq[i][1],
                        cx + eq[j][0], cy, cz + eq[j][1],
                        cx, cy + r, cz, color, emissive);
                quad(cx, cy - r, cz,
                        cx + eq[j][0], cy, cz + eq[j][1],
                        cx + eq[i][0], cy, cz + eq[i][1],
                        cx, cy - r, cz, color, emissive);
            }
        }

        private static int shadeColor(int argb, double nx, double ny, double nz) {
            // 暖太阳主光方向 (0.42, 0.80, 0.42)
            double dot = nx * 0.42 + ny * 0.80 + nz * 0.42;
            double factor = 0.72 + 0.28 * Math.max(-0.35, Math.min(1.0, dot));
            int a = (argb >>> 24) & 0xFF;
            int r = Math.clamp((int) Math.round(((argb >>> 16) & 0xFF) * factor), 0, 255);
            int g = Math.clamp((int) Math.round(((argb >>> 8) & 0xFF) * factor), 0, 255);
            int b = Math.clamp((int) Math.round((argb & 0xFF) * factor), 0, 255);
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
    }
}
