package com.dianzhong.lunyi.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class GoldenScepterMeshTest {
    @Test
    void meshResourceExistsAndHasValidSmoothNormals() throws Exception {
        try (InputStream raw = getClass().getResourceAsStream("/assets/ae2_lunyi/models/item/golden_scepter_mesh.bin")) {
            assertNotNull(raw, "golden_scepter_mesh.bin must exist on classpath");
            try (DataInputStream dis = new DataInputStream(new BufferedInputStream(raw))) {
                assertEquals(0x47534332, dis.readInt(), "mesh magic should be GSC2");
                float gemCx = dis.readFloat();
                float gemCy = dis.readFloat();
                float gemRadius = dis.readFloat();
                assertTrue(gemCx > 0.5f && gemCx < 0.9f, "gemCx out of range: " + gemCx);
                assertTrue(gemCy > 0.5f && gemCy < 0.9f, "gemCy out of range: " + gemCy);
                assertTrue(gemRadius > 0.04f && gemRadius < 0.15f, "gemRadius out of range: " + gemRadius);

                int mainQuads = dis.readInt();
                assertTrue(mainQuads > 1000, "expected detailed smooth mesh quads");
                verifyQuads(dis, mainQuads, true);

                int emisQuads = dis.readInt();
                assertTrue(emisQuads > 100, "expected emissive sun gem quads");
                verifyQuads(dis, emisQuads, false);
            }
        }
    }

    private static void verifyQuads(DataInputStream dis, int quads, boolean checkSmoothTransition) throws Exception {
        int seamVerts = 0;
        int frontVerts = 0;
        int backVerts = 0;
        for (int i = 0; i < quads * 4; i++) {
            float x = dis.readShort() / 32000.0f;
            float y = dis.readShort() / 32000.0f;
            float z = dis.readShort() / 128000.0f;
            float u = dis.readShort() / 32000.0f;
            float v = dis.readShort() / 32000.0f;
            float nx = dis.readByte() / 127.0f;
            float ny = dis.readByte() / 127.0f;
            float nz = dis.readByte() / 127.0f;

            assertTrue(x >= -0.01f && x <= 1.01f, "x out of bounds: " + x);
            assertTrue(y >= -0.01f && y <= 1.01f, "y out of bounds: " + y);
            assertTrue(Math.abs(z) <= 0.12f, "z thickness out of bounds: " + z);
            assertTrue(u >= 0.0f && u <= 1.0f, "u out of bounds: " + u);
            assertTrue(v >= 0.0f && v <= 1.0f, "v out of bounds: " + v);
            float nlen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            assertTrue(nlen > 0.9f && nlen < 1.1f, "normal should be approximately unit length: " + nlen);

            if (Math.abs(z) < 1e-4f && Math.abs(nz) < 0.05f) seamVerts++;
            else if (z > 0) frontVerts++;
            else backVerts++;
        }
        if (checkSmoothTransition) {
            assertTrue(frontVerts > 0 && backVerts > 0, "mesh must be double-sided");
            assertTrue(seamVerts > 100, "mesh must have welded horizontal-normal seam vertices for smooth front-to-back transition");
        }
    }
}
