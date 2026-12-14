import com.dianzhong.lunyi.world.PrismTerrain;
import com.dianzhong.lunyi.world.PrismTerrain.Material;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/** Generate the tile textures and optional scene data from the same palette as worldgen. */
public final class PrismSeaAssets {
    private static final Path ROOT = Path.of("src/main/resources");
    private static final Path ASSETS = ROOT.resolve("assets/ae2_lunyi");
    private static final Path WORK = Path.of("build/prism_sea");
    private static final int SIZE = 32;

    private static int shift(int rgb, double value) {
        int result = 0;
        for (int n : new int[]{0,8,16}) {
            double c = rgb >> n & 255;
            double edge = value > 0 ? 255-c : c;
            result |= (int)clamp(round(c+edge*value),0,255) << n;
        }
        return result;
    }

    private static void tile(Material mat, BufferedImage chart, int index) throws IOException {
        var image = new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_RGB);
        var random = new java.util.Random(7241L+index);
        for (int i = 0; i < SIZE; i++) for (int j = 0; j < SIZE; j++) {
            double x = i*2*PI/SIZE, y = j*2*PI/SIZE;
            double wave = sin(x+y*2+.8*sin(x*2-y))+.42*cos(3*x+y);
            double faceted = sin(x*2-y*3)+sin(3*x+y*2)+cos(x*4+y*4);
            double sparkle = abs(i-15.5)*abs(j-15.5);
            double shade = switch (mat) {
                case HEARTWOOD -> .12*round(2*sin(x*4+cos(y)))+.07*cos(9*x+1.4*sin(y));
                case BLOOM, FROST, LAVENDER -> .085*round(faceted)+.11*sin(6*x+cos(y*4))*cos(6*y);
                case ABYSS, DUSK, PERIWINKLE -> .08*round(1.8*sin(y*3+cos(x)+.25*sin(3*x)))+.04*faceted;
                case STAR -> sparkle <= 5 ? .99 : .24*sin(x*2+y*2)+.1;
                case OPAL -> .044*round(wave*1.8)+.044*faceted;
                default -> .055*round(wave*1.6)+.017*faceted;
            };
            shade += random.nextDouble(-.04,.04);
            if (mat != Material.HEARTWOOD && mat != Material.ABYSS && abs(wave-.72) < .046) shade += .21;
            int color = shift(mat.rgb,shade);
            if (mat == Material.STAR && sparkle > 95) color = 0xffcf8b;
            if (mat == Material.FROST || mat == Material.BLOOM || mat == Material.LAVENDER) {
                if ((abs(i-10)+abs(j-8) < 3 && (i == 10 || j == 8)) || random.nextDouble() < .012)
                    color = 0xfff9ed;
            }
            image.setRGB(i,j,color);
            for (int u = 0; u < 3; u++) for (int v = 0; v < 3; v++)
                chart.setRGB((index%4)*104+4+i*3+u,(index/4)*104+4+j*3+v,color);
        }
        ImageIO.write(image,"png",ASSETS.resolve("textures/block/"+mat.id()+".png").toFile());
    }

    private static void write(Path file, String json, String id) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file,json.replace("@",id)+"\n");
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(WORK);
        var chart = new BufferedImage(416,416,BufferedImage.TYPE_INT_RGB);
        for (var m : Material.values()) {
            if (!m.tile()) continue;
            String id = m.id();
            tile(m,chart,m.ordinal()-1);
            write(ASSETS.resolve("blockstates/"+id+".json"),
                    "{ \"variants\": { \"\": { \"model\": \"ae2_lunyi:block/@\" } } }",id);
            write(ASSETS.resolve("models/block/"+id+".json"),
                    "{ \"parent\": \"minecraft:block/cube_all\", \"textures\": { \"all\": \"ae2_lunyi:block/@\" } }",id);
            write(ASSETS.resolve("models/item/"+id+".json"),"{ \"parent\": \"ae2_lunyi:block/@\" }",id);
            write(ROOT.resolve("data/ae2_lunyi/loot_table/blocks/"+id+".json"),"""
                    {
                      "type": "minecraft:block",
                      "pools": [{
                        "rolls": 1,
                        "entries": [{ "type": "minecraft:item", "name": "ae2_lunyi:@" }],
                        "conditions": [{ "condition": "minecraft:survives_explosion" }]
                      }]
                    }""",id);
        }
        ImageIO.write(chart,"png",WORK.resolve("tiles.png").toFile());
        if (args.length == 0) return;
        long seed = Long.parseLong(args[0]);
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(WORK.resolve("scene.bin"))))) {
            int n = 12;
            out.writeInt(n);
            out.writeInt(PrismTerrain.HEIGHT);
            out.writeInt(Material.values().length);
            for (var m : Material.values()) {
                out.writeUTF(m.id());
                out.writeInt(m.light);
            }
            for (int cx = -n; cx < n; cx++) for (int cz = -n; cz < n; cz++) {
                var chunk = new PrismTerrain(seed,cx,cz);
                for (int y = 0; y < PrismTerrain.HEIGHT; y++)
                    for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) out.writeByte(chunk.at(x,y,z).ordinal());
            }
        }
    }
}
