import com.dianzhong.lunyi.world.PrismImpact;
import com.dianzhong.lunyi.world.PrismTerrain.Material;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Export the actual structure on a sample hillside. Meadow colors are preview-only. */
public final class ExportPrismImpact {
    public static void main(String[] args) throws Exception {
        var shape = new PrismImpact(Long.parseLong(args[0]));
        var path = Path.of("build/prism_sea/impact.bin");
        Files.createDirectories(path.getParent());
        try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path)))) {
            int n = 10, height = 54;
            out.writeInt(n);
            out.writeInt(height);
            out.writeInt(Material.CACHE.ordinal()+4);
            for (var m : Material.values()) {
                if (m.ordinal() >= Material.CACHE.ordinal()) break;
                out.writeUTF(m.id());
                out.writeInt(m.light);
            }
            for (int k=0;k<4;k++) {
                out.writeUTF("meadow"+k);
                out.writeInt(0);
            }
            for (int cx=-n;cx<n;cx++) for (int cz=-n;cz<n;cz++) {
                var data = new byte[height*256];
                for (int i=0;i<256;i++) {
                    int x=cx*16+(i&15), z=cz*16+(i>>4);
                    int h=(int)Math.round(1.6*Math.sin(x*.14)+1.3*Math.sin(z*.19)+.4*Math.cos(x*.23+z*.34));
                    var column=shape.column(x,z,h);
                    for (int j=0;j<height;j++) {
                        var mat=column==null || j>=column.length ? null : column[j];
                        int y=j+PrismImpact.BOTTOM;
                        int meadow = y<h ? 3 : Math.floorMod(x*3511^z*7613,3);
                        int id=mat!=null ? mat.ordinal() : y<=h ? Material.CACHE.ordinal()+meadow : 0;
                        data[j*256+i]=(byte)id;
                    }
                }
                out.write(data);
            }
        }
    }
}
