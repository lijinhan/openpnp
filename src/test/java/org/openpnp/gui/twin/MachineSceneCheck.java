// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.openpnp.gui.twin.MachineScene.Bin;

/** Offline Java 11 regression checks. No hardware, configuration or native libraries needed. */
public final class MachineSceneCheck {
    private static int[] pixels(MachineScene scene, String output) {
        int w = scene.getWidth(), h = scene.getHeight();
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            scene.paint(g);
            if (output != null) {
                ImageIO.write(image, "png", new File(output));
            }
        }
        catch (Exception e) {
            throw new AssertionError(e);
        }
        finally {
            g.dispose();
        }
        return image.getRGB(0, 0, w, h, null, 0, w);
    }

    private static void check(boolean passed, String what) {
        if (!passed) {
            throw new AssertionError(what);
        }
    }

    public static void run(File folder) {
        MachineScene scene = new MachineScene();
        scene.setSize(1200, 900);
        int[] empty = pixels(scene, folder == null ? null : new File(folder, "scene-unknown.png").getPath());
        check(Arrays.stream(empty).distinct().count() > 100, "nonempty shaded model");
        scene.setCalibration(null, null, new double[] {0, 0, 0});
        check(Arrays.equals(empty, pixels(scene, null)), "unknown secondary must not be invented");
        scene.setPose(175, 222, 31.5, 0, 0);
        check(!Arrays.equals(empty, pixels(scene, null)), "pose draws moving parts");
        int[] nominal = pixels(scene, null);
        double[] adjusted = { -27, -59, 2.5 };
        scene.setNozzleOffsets(adjusted, null);
        adjusted[0] = -288;
        int[] shifted = pixels(scene, null);
        check(!Arrays.equals(nominal, shifted), "configured nozzle offsets applied");
        scene.setNozzleOffsets(new double[] { -27, -59, 2.5 }, null);
        check(Arrays.equals(shifted, pixels(scene, null)), "defensive copy of offset data");
        scene.setNozzleOffsets(null, null);
        check(Arrays.equals(nominal, pixels(scene, null)), "restore nominal offsets");
        scene.clearPose();
        check(Arrays.equals(empty, pixels(scene, null)), "clearing pose leaves no previous head or gantry");
        scene.setPose(175, 222, Double.NaN, 0, 0);
        check(Arrays.equals(empty, pixels(scene, null)), "unknown data rejected");
        scene.setCalibration(new double[] {228, 161, 6.0}, new double[] {226, 208, 6.0}, null);
        check(!Arrays.equals(empty, pixels(scene, null)), "configured camera and primary datum");
        scene.setCalibration(null, null, new double[] {218, 106, 0.6});
        check(!Arrays.equals(empty, pixels(scene, null)), "secondary fiducial configured");
        int[] bare = pixels(scene, null);
        for (String shape : List.of("rect", "round", "tray", "pcb")) {
            scene.setBins(List.of(new Bin(330, 262, 94, 51, 11, 19, shape, "Test")));
            int[] rotated = pixels(scene, null);
            check(!Arrays.equals(bare, rotated), "visible " + shape);
            scene.setBins(List.of(new Bin(330, 262, 94, 51, 11, 0, shape, "Test")));
            check(!Arrays.equals(rotated, pixels(scene, null)), "local rotation " + shape);
        }
        scene.setBins(List.of(
                new Bin(328, 269, 110, 73, 9, -8, "pcb", "PCB"),
                new Bin(105, 270, 96, 62, 11, 0, "tray", "Tray"),
                new Bin(79, 157, 43, 75, 18, -15, "rect", "Bin A"),
                new Bin(360, 157, 64, 64, 11, 0, "round", "Bin B")));
        scene.setPose(195, 305, 15, 35, 90);
        int[] view = pixels(scene, folder == null ? null : new File(folder, "scene-sample.png").getPath());
        scene.setView(0, 90, 1);
        int[] top = pixels(scene, folder == null ? null : new File(folder, "scene-top.png").getPath());
        check(!Arrays.equals(view, top), "orbit");
        scene.resetView();
        check(Arrays.equals(view, pixels(scene, null)), "reset");
        scene.setView(-16, 15, 2.25);
        int[] detail = pixels(scene, folder == null ? null : new File(folder, "scene-detail.png").getPath());
        scene.setPose(195, 305, 15, 125, 90);
        check(!Arrays.equals(detail, pixels(scene, null)), "A rotation");
        scene.setPose(195, 305, 15, 35, 180);
        check(!Arrays.equals(detail, pixels(scene, null)), "B rotation");
        scene.setPose(195, 305, 48, 35, 90);
        check(!Arrays.equals(detail, pixels(scene, null)), "opposing Z motion");
        scene.setBins(Collections.emptyList());
        scene.clearPose();
        scene.setCalibration(null, null, null);
        scene.resetView();
        check(Arrays.equals(empty, pixels(scene, null)), "restored empty scene");
        // A nearer cover wins in both draw orders.
        MachineSceneRenderer raster = new MachineSceneRenderer(200, 200);
        for (int reversed : new int[] { 0, 1 }) {
            raster.begin(0, 90, 1, 0, 0);
            for (int i = 0; i < 2; i++) {
                int j = i ^ reversed;
                raster.box(241, 256, 10 * j, 100, 100, 2, j == 1 ? 0x008877 : 0xee3333);
            }
            check(raster.image.getRGB(100, 100) == 0xff008877, "depth test");
        }
    }

    public static void main(String[] args) throws Exception {
        File folder = args.length == 0 ? null : new File(args[0]);
        if (folder != null) {
            folder.mkdirs();
        }
        SwingUtilities.invokeAndWait(() -> run(folder));
        System.out.println("MachineScene: all offline checks passed");
    }
}
