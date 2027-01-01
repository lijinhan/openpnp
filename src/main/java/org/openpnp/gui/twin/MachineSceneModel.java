// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.util.List;

import org.openpnp.gui.twin.MachineScene.Bin;

/**
 * CAD-derived 4.1 assembly with a parametric fallback. Dimensions in mm.
 * Motion coordinates come from the 4.1 machine profile. Unmeasured mounts are schematic.
 * Neither this class nor the renderer has a dependency on machine control.
 */
final class MachineSceneModel {
    static final int SLATE = 0x33485a, INK = 0x142735, DARK = 0x223645, ALUMINUM = 0xd1dbe0;
    static final int STEEL = 0x91a6b2, WHITE = 0xf7fbfb, TEAL = 0x087c73, MINT = 0x71ebca;
    static final int AMBER = 0xffb058, RED = 0xdc6756, BLUE = 0x398bc4;
    static final double CX = 218.151, CY = 151.439;
    static final double BED = -4.3; // nominal primary Z 5.7 minus the 10 mm fixture height
    static final double[] BOTTOM = { CX, CY, 5.7 };
    static final double[] PRIMARY = { 217.287, 196.534, 5.7 };
    static final double[] N1 = { -23.444, -64.888, 0 };
    static final double[] N2 = { 23.922, -64.393, 0 };
    private final MachineSceneRenderer r;

    MachineSceneModel(MachineSceneRenderer renderer) {
        this.r = renderer;
    }

    void draw(double[] pose, double[] bottom, double[] primary, double[] secondary,
            double[] n1, double[] n2, List<Bin> bins) {
        if (CadAssembly.INSTANCE != null) {
            r.mesh(CadAssembly.FRAME, CX, CY, 0);
            // Camera Z is an optical working plane, not the mounting height.
            r.mesh(CadAssembly.CAMERA, bottom[0], bottom[1], 0);
            if (primary != null) {
                marker(primary, CadAssembly.PRIMARY);
            }
            if (secondary != null) {
                marker(secondary, CadAssembly.SECONDARY);
            }
        }
        else {
            frame();
            stage(CY);
            stage(CY + 120);
            lens(bottom[0], bottom[1], BED + 0.4, true);
            if (primary != null) {
                fiducial(primary, false);
            }
            if (secondary != null) {
                fiducial(secondary, true);
            }
        }
        for (Bin bin : bins) {
            bin(bin);
        }
        if (pose != null) {
            gantry(pose, n1, n2);
        }
    }

    private void marker(double[] p, int group) {
        r.mesh(group, p[0], p[1], p[2]);
        r.cylinder(p[0], p[1], p[2] + 0.05, 3.6, 0.15, INK);
        r.cylinder(p[0], p[1], p[2] + 0.21, 0.65, 0.1, WHITE);
    }

    private void frame() {
        for (int dir : new int[] { -1, 1 }) {
            double x = CX + dir * 290;
            for (int y : new int[] { -17, 540 }) {
                // Corner posts, rubber feet and end plates.
                r.box(x, y, -67, 37, 40, 7, INK);
                r.box(x, y, -60, 32, 38, 122, SLATE);
                r.box(x, y, -57, 34, 40, 5, TEAL);
                r.box(x, y, 55, 40, 47, 28, DARK);
                r.box(x, y, 83, 40, 47, 6, SLATE);
                r.cylinder(x, y, 89, 8, 5, STEEL);
                r.cylinder(x, y, 94, 4, 3, INK);
                for (int sign : new int[] { -1, 1 }) {
                    r.cylinder(x + 13 * sign, y - 15, 89, 2, 1, WHITE);
                }
            }
            // Each side supports a 600 mm V-slot and a 550 mm MGN12H linear guide.
            r.box(x, 261, -29, 20, 600, 20, ALUMINUM);
            r.box(x + dir * 10, 261, -21, 0.5, 600, 4, DARK);
            r.box(x, 261, 47, 20, 600, 20, ALUMINUM);
            for (int sign : new int[] { -1, 1 }) {
                r.box(x + sign * 10, 261, 55, 0.6, 600, 4, DARK);
                r.box(x + sign * 8, 261, 67, 1, 600, 0.3, STEEL);
            }
            r.box(x, 280, 67, 12, 550, 8, STEEL);
            r.box(x, 280, 75, 8, 550, 0.3, WHITE);
            r.box(x - dir * 15, 262, 69, 2, 558, 6, INK);
            for (int i = 0; i < 22; i++) {
                r.cylinder(x, 18 + i * 25, 75.4, 2, 0.3, DARK);
            }
            // Y stepper at rear.
            r.box(x, 540, 15, 42, 42, 37, DARK);
            r.box(x, 540, 10, 42, 42, 6, STEEL);
            r.box(x, 540, 49, 42, 42, 6, ALUMINUM);
        }
        for (int y : new int[] { 22, 418 }) {
            r.box(CX, y, -31, 600, 20, 20, ALUMINUM);
            r.box(CX, y - 10, -23, 600, 1, 4, INK);
            r.box(CX, y, -11, 560, 24, 4, DARK);
            for (int i = -12; i <= 12; i++) {
                double x = CX + i * 16;
                r.box(x, y, -7, 13, 19, 2, SLATE);
                for (int k = -1; k <= 1; k++) {
                    r.box(x + 3 * k, y, -5, 1.6, 6, 0.4, 0xcba870);
                }
            }
        }

        // Side-mounted electronics housing, recessed cover and vent banks.
        double x = CX + 345;
        for (int y : new int[] { 118, 316 }) {
            r.box(x - 39, y, -43, 17, 27, 23, SLATE);
            r.box(x, y, -66, 60, 19, 10, INK);
        }
        r.box(x, 217, -56, 72, 270, 83, DARK);
        r.box(x, 217, 27, 72, 270, 5, SLATE);
        r.box(x, 217, 32, 68, 266, 2, 0x4f6576);
        r.box(x, 115, 34, 68, 6, 1, TEAL);
        for (int d : new int[] { -1, 1 }) {
            for (int y : new int[] { 94, 337 }) {
                r.cylinder(x + 26 * d, y, 34, 2.5, 1, ALUMINUM);
            }
            for (int i = 0; i < 12; i++) {
                r.box(x + d * 14, 241 + i * 6, 34, 19, 3, 0.7, INK);
            }
        }
        r.cylinder(x, 148, 34, 15, 2, INK);
        r.cylinder(x, 148, 36, 11, 1.5, TEAL);
        r.cylinder(x, 148, 37.5, 5, 0.5, ALUMINUM);
        for (int i = -1; i <= 1; i++) {
            r.cylinder(x + i * 10, 190, 34, 2.3, 1, MINT);
        }
    }

    private void stage(double y) {
        // 600 x 120 PCB. KiCad: 15 mm staggered rows around (139,96), 3.2 mm drills.
        r.box(CX, y, BED - 3.2, 600, 119.3, 3.2, 0x486473);
        r.box(CX, y, BED, 598, 118, 0.15, 0x607c89);
        for (int row = -3; row <= 3; row++) {
            int first = row % 2 == 0 ? 18 : (Math.abs(row) == 1 ? 19 : 17);
            for (int column = -first; column <= first; column += 2) {
                if (Math.abs(row) == 1 && Math.abs(column) == 1) {
                    continue;
                }
                double x = CX + column * 15;
                double hy = y + row * 15;
                r.cylinder(x, hy, BED + 0.18, 2.8, 0, ALUMINUM);
                r.cylinder(x, hy, BED + 0.22, 1.6, 0, INK);
            }
        }
        for (int sign : new int[] { -1, 1 }) {
            r.box(CX, y + 56 * sign, BED + 0.2, 563, 0.6, 0.1, 0xa5bac3);
            for (int d : new int[] { -1, 1 }) {
                double x = CX + 290 * sign;
                r.cylinder(x, y + d * 50, BED, 4.6, 2, STEEL);
                r.cylinder(x, y + d * 50, BED + 2, 2, 0.5, DARK);
            }
        }
        r.cylinder(CX, y, BED + 0.3, 22, 0, INK);
    }

    private void lens(double x, double y, double z, boolean up) {
        // The camera Z in the profile is a viewing plane, not the lens mounting height.
        if (!up) {
            r.cylinder(x, y, z, 22, 4, TEAL);
            r.cylinder(x, y, z + 4, 21.5, 3, SLATE);
            r.cylinder(x, y, z + 7, 13, 36, INK);
            r.box(x, y, z + 43, 36, 36, 11, SLATE);
            return;
        }
        r.cylinder(x, y, z, 22, 3, DARK);
        r.cylinder(x, y, z + 3, 19.2, 1.3, TEAL);
        for (int i = 0; i < 14; i++) {
            double a = i * Math.PI / 7;
            r.cylinder(x + 16 * Math.cos(a), y + 16 * Math.sin(a), z + 4.3, 1.6, 0.8, WHITE);
        }
        r.cylinder(x, y, z + 4.3, 12, 1, ALUMINUM);
        r.cylinder(x, y, z + 5.3, 10, 1.5, INK);
        r.cylinder(x, y, z + 6.9, 6.4, 0, 0x174d60);
        r.cylinder(x - 2, y + 2, z + 7, 2.2, 0, MINT);
    }

    private void fiducial(double[] p, boolean secondary) {
        double x = p[0], y = p[1], z = p[2];
        double width = secondary ? 42 : 38;
        double depth = secondary ? 11 : 13;
        if (z > BED) {
            r.box(x, y, BED, width, depth, z - BED, secondary ? AMBER : TEAL);
        }
        r.box(x, y, z, width - 1, depth - 1, 0.15, WHITE);
        r.cylinder(x, y, z + 0.2, 3.8, 0.1, INK);
        r.cylinder(x, y, z + 0.32, 0.5, 0.1, WHITE);
        for (int d : new int[] { -1, 1 }) {
            r.cylinder(x + d * 15, y, z + 0.25, 2.4, 0.1, SLATE);
        }
    }

    void gantry(double[] p, double[] n1, double[] n2) {
        if (CadAssembly.INSTANCE != null) {
            r.mesh(CadAssembly.GANTRY, CX, p[1], 0);
            r.mesh(CadAssembly.HEAD, p[0], p[1], 0);
            spindle(CadAssembly.LEFT, p[0]+n1[0], p[1]+n1[1], p[2]+n1[2], p[3], RED);
            spindle(CadAssembly.RIGHT, p[0]+n2[0], p[1]+n2[1], 63-p[2]+n2[2], p[4], BLUE);
            return;
        }
        double x = p[0], y = p[1], gy = y + 32;
        for (int d : new int[] { -1, 1 }) {
            double sx = CX + 290 * d;
            r.box(sx, gy, 75, 27, 46, 11, TEAL);
            r.box(sx, gy, 86, 42, 55, 18, SLATE);
            r.box(sx, gy, 104, 38, 52, 4, STEEL);
            for (int t : new int[] { -1, 1 }) {
                r.cylinder(sx + 11 * t, gy - 18, 108, 3, 1, INK);
            }
        }
        r.box(CX, gy, 108, 600, 20, 20, ALUMINUM);
        r.box(CX, gy, 128, 600, 5, 0.5, DARK);
        r.box(CX, gy - 14, 112, 525, 8, 12, STEEL);
        r.box(CX, gy - 18, 115, 525, 1, 5, ALUMINUM);
        r.box(CX, gy + 12, 113, 569, 3, 6, INK);
        r.box(CX - 278, gy + 4, 126, 42, 42, 36, SLATE);
        r.box(CX - 278, gy + 4, 162, 42, 42, 5, ALUMINUM);
        r.cylinder(CX - 278, gy + 4, 167, 10, 2, DARK);
        r.cylinder(CX + 280, gy + 2, 128, 10, 6, DARK);
        // X carriage, top camera and central Z drive.
        r.box(x, y - 15, 96, 87, 55, 28, DARK);
        r.box(x, y - 20, 124, 84, 48, 6, STEEL);
        r.box(x, y - 42, 64, 87, 14, 103, SLATE);
        r.box(x, y - 18, 130, 42, 42, 38, DARK);
        r.box(x, y - 18, 168, 42, 42, 4, ALUMINUM);
        r.cylinder(x, y - 18, 172, 12, 2, INK);
        r.cylinder(x, y - 18, 174, 5, 2, STEEL);
        lens(x, y, 42, false);
        r.box(x, y - 50, 75, 8, 2, 79, INK);
        r.box(x, y - 52, 111, 6, 2, 23, MINT);
        nozzle(x + n1[0], y + n1[1], p[2] + n1[2], p[3], RED);
        nozzle(x + n2[0], y + n2[1], 63 - p[2] + n2[2], p[4], BLUE);
    }

    private void spindle(int side, double x, double y, double z, double angle, int color) {
        r.mesh(side, x, y, z);
        // Replaceable tip and angle witness are schematic. The slide body does not rotate.
        r.cylinder(x, y, z, 1.4, 5, STEEL);
        r.cylinder(x, y, z + 5, 5, 5, color);
        r.cylinder(x, y, z + 128.5, 6.5, 1, color);
        r.local(x, y, angle);
        r.box(0, -4, z + 129.5, 2, 7, 0.8, WHITE);
        r.box(0, -5, z + 5.5, 2, 3, 3.5, AMBER);
        r.local(0, 0, 0);
    }

    private void nozzle(double x, double y, double z, double angle, int color) {
        r.box(x, y + 13, 66, 10, 7, 100, ALUMINUM);
        r.box(x, y + 11, z + 50, 35, 6, 54, color);
        r.box(x, y, z + 59, 28, 28, 40, INK);
        r.box(x, y, z + 54, 28, 28, 5, STEEL);
        r.box(x, y, z + 99, 28, 28, 5, color);
        for (int sx : new int[] { -1, 1 }) {
            for (int sy : new int[] { -1, 1 }) {
                r.cylinder(x + sx * 10, y + sy * 10, z + 104, 1.6, 1, STEEL);
            }
        }
        r.box(x, y - 14, z + 62, 23, 0.3, 1.2, SLATE);
        r.box(x, y - 14, z + 95, 23, 0.3, 1.2, SLATE);
        r.cylinder(x, y, z + 104, 7, 15, STEEL);
        r.cylinder(x, y, z + 119, 5.2, 8, color);
        r.cylinder(x, y, z + 18, 5, 36, ALUMINUM);
        r.cylinder(x, y, z + 8, 7.5, 13, DARK);
        r.cylinder(x, y, z + 5, 8.6, 3, color);
        r.cylinder(x, y, z, 2.6, 5, STEEL);
        r.hose(x, y, z + 127, 127, color);
        // Independent A/B indicators rotate with the hollow shafts, not with the motor bodies.
        r.local(x, y, angle);
        r.box(0, -4.7, z + 127, 1.9, 6.2, 0.9, WHITE);
        r.box(0, -9.7, z + 104, 2, 7.6, 1, WHITE);
        r.box(0, -7.6, z + 8, 2.5, 3.3, 9, AMBER);
        r.local(0, 0, 0);
    }

    private void bin(Bin b) {
        double w = b.width, d = b.depth, h = b.height;
        double t = Math.min(2.5, Math.min(w, d) * 0.14);
        r.local(b.cx, b.cy, b.rotation);
        if (b.shape.equals("round") || b.shape.equals("circle")) {
            r.cup(w / 2, d / 2, BED, h, t, TEAL, 0xa4dcd1);
        }
        else if (b.shape.equals("pcb")) {
            r.box(0, 0, BED, w, d, h, TEAL);
            for (int sign : new int[] { -1, 1 }) {
                r.box(0, sign * (d / 2 - t), BED + h, w - 2 * t, t * 0.25, 0.1, MINT);
                r.box(sign * (w / 2 - t), 0, BED + h, t * 0.25, d - 2 * t, 0.1, MINT);
            }
        }
        else {
            r.box(0, 0, BED, w, d, h * 0.16, 0xa4dcd1);
            int nx = b.shape.equals("tray") ? b.columns : 1;
            int ny = b.shape.equals("tray") ? b.rows : 1;
            for (int i = 0; i <= nx; i++) {
                r.box((w - t) * (i / (double) nx - 0.5), 0, BED, t, d, h, TEAL);
            }
            for (int i = 0; i <= ny; i++) {
                r.box(0, (d - t) * (i / (double) ny - 0.5), BED, w, t, h, TEAL);
            }
        }
        r.local(0, 0, 0);
    }
}
