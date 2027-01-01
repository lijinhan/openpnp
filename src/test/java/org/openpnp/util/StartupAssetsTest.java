// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.util;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StartupAssetsTest {
    @TempDir Path dir;

    @Test void profilesAreOnlyHintsAndAreBounded() throws Exception {
        Path file = dir.resolve("machine.xml");
        assertTrue(StartupAssets.usesSample(file.toFile()));
        try (InputStream in = getClass().getResourceAsStream("/config/machine.xml")) {
            Files.copy(in, file);
        }
        assertTrue(StartupAssets.usesSample(file.toFile()));
        Files.writeString(file, "<source-uri>http://localhost/custom</source-uri>");
        assertFalse(StartupAssets.usesSample(file.toFile()));
        Files.writeString(file, " ".repeat(262145));
        assertFalse(StartupAssets.usesSample(file.toFile()));
    }

    @Test void simulatorPixelsMatchImageIOAndAreNotShared() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        try {
            StartupAssets.prepareSample(dir.toFile());
            BufferedImage result = StartupAssets.image(loader, StartupAssets.SAMPLE);
            BufferedImage original;
            try (InputStream in = loader.getResourceAsStream(StartupAssets.SAMPLE)) {
                original = ImageIO.read(in);
            }
            assertNotSame(original, result);
            assertEquals(original.getType(), result.getType());
            assertEquals(original.getWidth(), result.getWidth());
            assertEquals(original.getHeight(), result.getHeight());
            int w = original.getWidth();
            int[] a = new int[w], b = new int[w];
            for (int y = 0; y < result.getHeight(); y++) {
                original.getRGB(0, y, w, 1, a, 0, w);
                result.getRGB(0, y, w, 1, b, 0, w);
                assertArrayEquals(a, b);
            }
            result.setRGB(0, 0, original.getRGB(0, 0) ^ 0xffffff);
            assertNotEquals(original.getRGB(0, 0), result.getRGB(0, 0));
        }
        finally {
            StartupAssets.release();
        }
    }
}
