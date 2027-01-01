// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.swing.SwingUtilities;

/** Standalone renderer benchmark. Never opens a driver, a configuration or a production window. */
public final class SceneBenchmark {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(SceneBenchmark::measure);
    }

    private static void measure() {
        MachineScene scene = new MachineScene();
        scene.setSize(720, 490);
        BufferedImage view = new BufferedImage(720, 490, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = view.createGraphics();
        CRC32 checksum = new CRC32();
        long[] elapsed = new long[100];
        try {
            for (int i = -35; i < elapsed.length; i++) {
                long start = System.nanoTime();
                if (i % 5 == 0) {
                    scene.clearPose();
                }
                else {
                    scene.setPose(216 + i * 0.1, 251.5, 31.5, i, -i);
                }
                scene.paint(graphics);
                if (i >= 0) {
                    elapsed[i] = System.nanoTime() - start;
                    for (int pixel : ((DataBufferInt) view.getRaster().getDataBuffer()).getData()) {
                        checksum.update(pixel);
                        checksum.update(pixel >>> 8);
                        checksum.update(pixel >>> 16);
                    }
                }
            }
        }
        finally {
            graphics.dispose();
        }
        Arrays.sort(elapsed);
        System.out.println("median_ns=" + elapsed[49] + " p95_ns=" + elapsed[94] + " crc32=" + checksum.getValue());
    }
}
