// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.util;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;

/**
 * Prepare immutable application resources in parallel with Swing construction.
 * Never instantiate a camera, parse a machine, open a user URL, or touch a device here.
 */
public final class StartupAssets {
    static final String SAMPLE = "samples/pnp-test/pnp-test.png";
    private static final AtomicReference<FutureTask<BufferedImage>> pending = new AtomicReference<>();

    private StartupAssets() {
    }

    public static void prepare(File directory) {
        if (!Boolean.getBoolean("openpnp.studio")
                || !Boolean.parseBoolean(System.getProperty("openpnp.studio.preload", "true"))) {
            return;
        }
        // OpenCV's own initialization-on-demand holder is shared with ReferenceCamera.
        // The regular caller still performs its load and reports any linkage failure.
        start("Studio OpenCV", new FutureTask<Void>(nu.pattern.OpenCV::loadLocally, null));
        start("Studio CAD", org.openpnp.gui.twin.CadAssembly::preload);
        prepareSample(directory);
    }

    static void prepareSample(File directory) {
        FutureTask<BufferedImage> task = new FutureTask<>(() -> {
            if (!usesSample(new File(directory, "machine.xml"))) {
                return null;
            }
            return decode(StartupAssets.class.getClassLoader(), SAMPLE);
        });
        if (pending.compareAndSet(null, task)) {
            start("Studio simulator image", task);
        }
    }

    private static void start(String name, Runnable work) {
        Thread loader = new Thread(work, name);
        loader.setDaemon(true);
        loader.start();
    }

    // A hint only. Only the exact classpath URI can consume the image. Bound the
    // scan so a large production profile cannot become a second configuration load.
    static boolean usesSample(File profile) throws IOException {
        if (!profile.exists()) {
            return true;
        }
        if (!profile.isFile() || profile.length() > 256 * 1024) {
            return false;
        }
        try (InputStream in = Files.newInputStream(profile.toPath())) {
            String xml = new String(in.readNBytes(256 * 1024), java.nio.charset.StandardCharsets.UTF_8);
            return xml.contains("org.openpnp.machine.reference.camera.ImageCamera")
                    && xml.contains(">classpath://" + SAMPLE + "</source-uri>");
        }
    }

    public static BufferedImage image(ClassLoader loader, String path) throws IOException {
        if (SAMPLE.equals(path) && loader == StartupAssets.class.getClassLoader()) {
            FutureTask<BufferedImage> task = pending.getAndSet(null);
            if (task != null) {
                try {
                    BufferedImage result = task.get();
                    if (result != null) {
                        return result;
                    }
                }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                catch (ExecutionException ignored) {
                    // Retry normally. Propagate the normal ImageIO exception to the caller.
                }
            }
        }
        return decode(loader, path);
    }

    private static BufferedImage decode(ClassLoader loader, String path) throws IOException {
        try (InputStream stream = loader.getResourceAsStream(path)) {
            return ImageIO.read(stream);
        }
    }

    public static void release() {
        // Don't retain 28 million pixels if a profile never opened its simulator.
        pending.set(null);
    }
}
