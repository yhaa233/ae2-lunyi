package com.dianzhong.lunyi.client;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Pass the actual Minecraft geometry to Blender without launching a game client. */
public final class ExportGlobeMesh {
    public static void main(String[] args) throws Exception {
        try (var output = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(Path.of("build/globe/orbits.bin"))))) {
            output.writeFloat(AstralGlobeMesh.HEIGHT);
            for (var mesh : new AstralGlobeMesh.Vertex[][] {
                    AstralGlobeMesh.EARTH, AstralGlobeMesh.INNER, AstralGlobeMesh.OUTER, AstralPedestal.build(false) }) {
                output.writeInt(mesh.length);
                for (var v : mesh) {
                    output.writeFloat(v.x());
                    output.writeFloat(-v.z());
                    output.writeFloat(v.y());
                    output.writeFloat(v.u());
                    output.writeFloat(1 - v.v());
                    output.writeInt(v.color());
                }
            }
        }
    }
}
