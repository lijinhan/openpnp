// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class CadAssemblyTest {
    @Test void productionAssetContainsAllIndependentFrames() {
        CadAssembly cad = CadAssembly.INSTANCE;
        assertNotNull(cad, "The packaged model must not silently fall back");
        int[] expected = {245, 6, 10, 6, 75, 51, 15, 16};
        int triangles = 0;
        for (int i=0; i<expected.length; i++) {
            CadAssembly.Mesh mesh = cad.group(i);
            assertEquals(expected[i], mesh.parts);
            assertEquals(mesh.indices.length, mesh.colors.length * 3);
            triangles += mesh.colors.length;
            for (float value : mesh.xyz) {
                assertTrue(Float.isFinite(value) && Math.abs(value) < 500);
            }
        }
        assertEquals(316618, triangles);
        assertNotSame(cad.group(CadAssembly.LEFT), cad.group(CadAssembly.RIGHT));
    }

    @Test void rejectCorruptOrOversizedRecordsBeforeRendering() throws Exception {
        for (byte[] bad : new byte[][]{{}, {1,2,3,4}, {'V','4','1','A',0,0,0,1,127,-1,-1,-1,0,0,0,4}}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (GZIPOutputStream compressed = new GZIPOutputStream(bytes)) {
                compressed.write(bad);
            }
            assertThrows(IOException.class, () -> new CadAssembly(new ByteArrayInputStream(bytes.toByteArray())));
        }
    }
}
