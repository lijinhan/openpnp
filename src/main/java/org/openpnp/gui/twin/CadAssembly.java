// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.zip.GZIPInputStream;

/**
 * Immutable reference meshes, in machine millimetres relative to their individual pivots.
 * See tools/cad-v41 for upstream notices, registration and simplification. This is a
 * display asset only. It must never be used to infer home, travel or safe clearance.
 */
public final class CadAssembly {
    static final int FRAME = 0, CAMERA = 1, PRIMARY = 2, SECONDARY = 3;
    static final int GANTRY = 4, HEAD = 5, LEFT = 6, RIGHT = 7;
    static final CadAssembly INSTANCE = load();
    private final Mesh[] groups = new Mesh[8];

    public static void preload() {
        // Class initialization reads and validates the one shared asset.
    }

    private static CadAssembly load() {
        if (Boolean.getBoolean("openpnp.studio.simpleModel")) {
            return null;
        }
        try (InputStream in = CadAssembly.class.getResourceAsStream("v41.mesh.gz")) {
            if (in != null) {
                return new CadAssembly(in);
            }
        }
        catch (IOException ex) {
            System.err.println("CAD v4.1: " + ex.getMessage());
        }
        return null;
    }

    CadAssembly(InputStream source) throws IOException {
        try (InputStream gzip = new GZIPInputStream(source)) {
            int limit = 10 * 1024 * 1024;
            ByteBuffer data = ByteBuffer.wrap(gzip.readNBytes(limit));
            if (data.remaining() >= limit || data.getInt() != 0x56343141) {
                throw new IOException("Invalid CAD asset");
            }
            for (int i = 0; i < groups.length; i++) {
                groups[i] = new Mesh(data);
            }
            if (data.hasRemaining()) {
                throw new IOException("Unexpected CAD data");
            }
        }
        catch (BufferUnderflowException invalid) {
            throw new IOException("Truncated CAD data", invalid);
        }
    }

    static final class Mesh {
        final int parts;
        final float[] xyz;
        final int[] indices, colors;

        Mesh(ByteBuffer data) throws IOException {
            parts = data.getInt();
            int vertices = data.getInt(), faces = data.getInt();
            if (parts < 1 || parts > 1000 || vertices < 3 || vertices > 200000
                    || faces < 1 || faces > 400000 || 6 * vertices + 15 * faces > data.remaining()) {
                throw new IOException("Invalid CAD group");
            }
            xyz = new float[vertices * 3];
            indices = new int[faces * 3];
            colors = new int[faces];
            for (int i = 0; i < xyz.length; i++) {
                xyz[i] = data.getShort() / 40f;
            }
            for (int i = 0; i < indices.length; i++) {
                int index = data.getInt();
                if (index < 0 || index >= vertices) {
                    throw new IOException("Invalid CAD vertex");
                }
                indices[i] = index * 3;
            }
            for (int i = 0; i < colors.length; i++) {
                colors[i] = 0xff000000 | ((data.get() & 255) << 16)
                        | ((data.get() & 255) << 8) | (data.get() & 255);
            }
        }
    }

    Mesh group(int index) {
        return groups[index];
    }
}
