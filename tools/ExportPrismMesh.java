package com.dianzhong.lunyi.client;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Export the same rotor geometry and signed tick periods used in the client. */
public final class ExportPrismMesh {
    public static void main(String[] args) throws Exception {
        boolean rift = args.length > 0 && args[0].equals("rift");
        int tick = args.length == 0 ? -1 : rift ? 300 : Integer.parseInt(args[0]);
        try (var out = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(Path.of(rift ? "build/prism_sea/rift.bin" :
                        "build/prism_ascent/"+(tick < 0 ? "rotors" : "jump")+".bin"))))) {
            if (!rift) for (var layer : PrismMesh.Layer.values()) {
                export(out,layer.name(),tick < 0 ? layer.period : 0,layer.build(),
                        PrismMesh.Motion.radial(tick < 0 ? 0 : layer.angle(tick,0,tick),1));
            }
            if (tick >= 0) for (var fx : PrismMesh.Effect.values()) {
                var motion = fx.motion(tick);
                if (motion != null) export(out,fx.name(),0,fx.build(),motion);
            }
        }
    }

    private static void export(DataOutputStream out,String name,int period,PrismMesh.Vertex[] mesh,
                               PrismMesh.Motion m) throws Exception {
        out.writeUTF(name);
        out.writeInt(period);
        out.writeInt(mesh.length);
        double c=Math.cos(m.angle()), s=Math.sin(m.angle());
        for (var v : mesh) {
            out.writeFloat((float)(c*m.x()*v.x()+s*m.z()*v.z()));
            out.writeFloat((float)(s*m.x()*v.x()-c*m.z()*v.z()));
            out.writeFloat(v.y()*m.y()+m.lift());
            out.writeInt(v.color());
        }
    }
}
