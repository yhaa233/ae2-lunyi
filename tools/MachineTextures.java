import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

// Build the shell and surface textures for the 3D core. Pass one or eight square
// sources in creative-tab order. Run from project root with Java 21.
class MachineTextures {
    static final String[] names = {"holographic_core", "industrial_casing", "reinforced_casing", "precision_assembly", "brushed_steel_panel", "orbital_vent", "orbital_core", "orbital_casing"};
    static final Path out = Path.of("src/main/resources/assets/ae2_lunyi/textures/block");
    static final int size = 320, cols = 10, rows = 8;
    static final double TAU = PI * 2;

    static BufferedImage texture(String filename, int width) throws Exception {
        var input = ImageIO.read(new File(filename));
        if (input.getHeight() != input.getWidth()) throw new IllegalArgumentException(filename);
        var img = new BufferedImage(width, width, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.drawImage(input.getScaledInstance(width, width, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return img;
    }
    static double sat(double x) { return max(0, min(1, x)); }
    static double sq(double x) { return x*x; }
    static double wave(double t) {
        return exp(-sq((t - rint(t)) * 9));
    }
    static int rgb(double r, double g, double b) {
        return (int)min(255,r+.5) << 16 | (int)min(255,g+.5) << 8 | (int)min(255,b+.5);
    }
    // Guide the current along the original copper and blue traces. Coordinates
    // use the reference's 2048-unit square, independent of the final sprite size.
    static int panel(int c, double x, double y, double t, double hex) {
        int r=c>>16&255, g=c>>8&255, b=c&255;
        double cyan=sat((b-r-24)/62.) * sat((b-90)/65.);
        double amber=sat((r-b-34)/74.) * sat((r-115)/75.);
        if (cyan+amber==0) return c;
        double ax=abs(x), ay=abs(y), radius=hypot(x,y);
        double flow=wave(radius/505 + 3*t + (x*y>0?.12:0));
        double edge=wave(atan2(y,x)*4/TAU-3*t);
        double pulse=.5+.5*cos(2*TAU*t);
        if (ay>750 && ax<350) flow=wave(x/690 - 3*t);
        if (ax>675 && ax<810 && ay<205) flow=wave(y/375+copySign(3,x)*t);
        if (hex<390) flow=wave(atan2(y,x)*3/TAU-2*t);
        if (radius>978) flow=edge;
        double blue=cyan*(.70+.14*pulse+flow*.52);
        double gold=amber*(.68+.15*pulse+.47*edge);
        double light=1-cyan-amber+blue+gold;
        return rgb(r*light + cyan*flow*max(0,162-r)*.74, g*light + cyan*flow*48 + amber*edge*12,
                   b*light + cyan*flow*37 + amber*edge*27);
    }

    // Enlarge the opening while keeping all four edges of the source panel.
    // The center is transparent in every frame. Only the circuitry is animated.
    static void shell(BufferedImage source) throws Exception {
        int[] base = new int[size * size];
        double[] px = new double[base.length], py = new double[base.length];
        for (int i = 0; i < base.length; i++) {
            double x = (i % size + .5) * 2048 / size - 1024;
            double y = (i / size + .5) * 2048 / size - 1024;
            double hex = hex(x, y);
            if (hex < 680) continue;
            double outer = 1024 * hex / max(abs(x), abs(y));
            double scale = (342 + (hex - 680) * (outer - 342) / (outer - 680)) / hex;
            px[i] = x * scale;
            py[i] = y * scale;
            int r = 0, g = 0, b = 0;
            for (int a = -2; a <= 2; a++) for (int d = -2; d <= 2; d++) {
                int color = source.getRGB((int)(1024 + px[i]) + a, (int)(1024 + py[i]) + d);
                r += color >> 16 & 255;
                g += color >> 8 & 255;
                b += color & 255;
            }
            base[i] = 0xff000000 | rgb(r / 25., g / 25., b / 25.);
        }
        var sheet = new BufferedImage(cols * size, rows * size, BufferedImage.TYPE_INT_ARGB);
        IntStream.range(0, cols * rows).parallel().forEach(n -> {
            double t = n / (double)(cols * rows);
            int[] pixels = new int[base.length];
            for (int i = 0; i < base.length; i++) {
                if (base[i] != 0) {
                    pixels[i] = 0xff000000 | panel(base[i], px[i], py[i], t, hex(px[i], py[i]));
                }
            }
            synchronized (sheet) {
                sheet.setRGB(n % cols * size, n / cols * size, size, size, pixels, 0, size);
            }
        });
        ImageIO.write(sheet, "png", out.resolve(names[0] + ".png").toFile());
        Files.writeString(out.resolve(names[0] + ".png.mcmeta"), """
                {
                  "animation": {
                    "width": %d,
                    "height": %d,
                    "frametime": 1
                  }
                }
                """.formatted(size, size));
    }

    static double hex(double x, double y) {
        return max(abs(x), abs(x) * .5 + abs(y) * sqrt(.75));
    }

    // Two UV tiles for the renderer: the inside wall and a single flat circuit
    // face taken from the top rhombus of the isometric artwork.
    static void interior(BufferedImage source) throws Exception {
        int side = 256;
        var image = new BufferedImage(side * 2, side, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            double u = (x + .5) / side, v = (y + .5) / side;
            int pixel = source.getRGB((int)(1024 + 351 * (u - v)), (int)(619 + 202 * (u + v)));
            int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
            double edge = min(min(u, 1 - u), min(v, 1 - v));
            double line = exp(-sq(edge * 65)), glow = exp(-edge * 13);
            image.setRGB(side + x, y, rgb(1.04*r + 132*line + 12*glow,
                    1.13*g + 159*line + 74*glow, 1.13*b + 130*line + 90*glow));

            double h = hex(u - .5, v - .5);
            double trace = exp(-sq((h - .337) * 200)) + .45 * exp(-sq((h - .37) * 250));
            double shine = exp(-sq((h - .337) * 18));
            double detail = .04 + .12 * sat((h - .27) * 12);
            image.setRGB(x, y, rgb(5 + detail*r + 7*trace + 6*shine,
                    11 + detail*g + 89*trace + 24*shine, 29 + detail*b + 123*trace + 46*shine));
        }
        Path dir = Files.createDirectories(out.resolveSibling("entity"));
        ImageIO.write(image, "png", dir.resolve(names[0] + ".png").toFile());
    }

    public static void main(String[] files) throws Exception {
        if (files.length != 1 && files.length != names.length)
            throw new IllegalArgumentException("Expected just the core, or all 8 texture paths");
        Files.createDirectories(out);
        for (int i = 1; i < files.length; i++)
            ImageIO.write(texture(files[i], i < 5 ? 512 : 256), "png", out.resolve(names[i] + ".png").toFile());
        var source = texture(files[0], 2048);
        shell(source);
        interior(source);
    }
}
