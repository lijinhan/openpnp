// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;

/** Small orthographic triangle rasterizer. Z is tested per pixel, even at intersecting parts. */
final class MachineSceneRenderer {
    private final int width, height;
    private final float[] depth;
    private final int[] pixels;
    final BufferedImage image;
    // Only the static scene may be cached. Never retain a past head in this buffer.
    private int[] staticPixels;
    private float[] staticDepth;

    void rememberBase() {
        if (pixels.length > 2_000_000) {
            return;
        }
        if (staticPixels == null) {
            staticPixels = new int[pixels.length];
            staticDepth = new float[depth.length];
        }
        System.arraycopy(pixels, 0, staticPixels, 0, pixels.length);
        System.arraycopy(depth, 0, staticDepth, 0, depth.length);
    }

    void restoreBase() {
        System.arraycopy(staticPixels, 0, pixels, 0, pixels.length);
        System.arraycopy(staticDepth, 0, depth, 0, depth.length);
        local(0, 0, 0);
    }

    boolean hasBase() {
        return staticPixels != null;
    }

    private double c, s, up, forward, scale, ox, oy;
    private double tx, ty, cos = 1, sin;

    MachineSceneRenderer(int width, int height) {
        this.width = width;
        this.height = height;
        image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        depth = new float[pixels.length];
    }

    void begin(double azimuth, double elevation, double zoom, double panX, double panY) {
        Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        Arrays.fill(pixels, 0);
        c = Math.cos(Math.toRadians(azimuth));
        s = Math.sin(Math.toRadians(azimuth));
        up = Math.sin(Math.toRadians(elevation));
        forward = Math.cos(Math.toRadians(elevation));
        double w = 715 * Math.abs(c) + 630 * Math.abs(s);
        double h = (715 * Math.abs(s) + 630 * Math.abs(c)) * up + 282 * forward;
        scale = 0.93 * zoom * Math.min(width / w, height / h);
        ox = width * 0.5 + panX;
        oy = height * 0.5 + panY;
        local(0, 0, 0);
    }

    // Local assembly rotation about world Z. Positive angles follow right-handed XY.
    void local(double cx, double cy, double angle) {
        tx = cx;
        ty = cy;
        cos = Math.cos(Math.toRadians(angle));
        sin = Math.sin(Math.toRadians(angle));
    }

    static final class Point {
        final double x, y, z;

        Point(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    Point project(double x, double y, double z) {
        double dx = tx + x * cos - y * sin - 241;
        double dy = ty + x * sin + y * cos - 256;
        double dz = z - 58;
        double front = dx * s - dy * c;
        return new Point(ox + (dx * c + dy * s) * scale,
                oy + (front * up - dz * forward) * scale, front * forward + dz * up);
    }

    private static int tone(int rgb, double amount) {
        int r = Math.min(255, (int) (((rgb >> 16) & 255) * amount));
        int g = Math.min(255, (int) (((rgb >> 8) & 255) * amount));
        int b = Math.min(255, (int) ((rgb & 255) * amount));
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    private void triangle(Point a, Point b, Point d, int color) {
        double bx = b.x - a.x, by = b.y - a.y;
        double dx = d.x - a.x, dy = d.y - a.y;
        double area = bx * dy - by * dx;
        // Model faces have outward winding. Screen Y points down, so back faces are positive.
        if (area > -0.00001) {
            return;
        }
        int x0 = Math.max(0, (int) Math.ceil(Math.min(a.x, Math.min(b.x, d.x))));
        int x1 = Math.min(width - 1, (int) Math.floor(Math.max(a.x, Math.max(b.x, d.x))));
        int y0 = Math.max(0, (int) Math.ceil(Math.min(a.y, Math.min(b.y, d.y))));
        int y1 = Math.min(height - 1, (int) Math.floor(Math.max(a.y, Math.max(b.y, d.y))));
        if (x1 < x0 || y1 < y0) {
            return;
        }
        double uStep = dy / area, vStep = -by / area;
        double dz1 = b.z - a.z, dz2 = d.z - a.z;
        for (int y = y0; y <= y1; y++) {
            double u = ((x0 - a.x) * dy - (y - a.y) * dx) / area;
            double v = ((y - a.y) * bx - (x0 - a.x) * by) / area;
            int p = y * width + x0;
            for (int x = x0; x <= x1; x++, p++, u += uStep, v += vStep) {
                if (u < -1e-7 || v < -1e-7 || u + v > 1.0000001) {
                    continue;
                }
                float z = (float) (a.z + dz1 * u + dz2 * v);
                if (z >= depth[p]) {
                    depth[p] = z;
                    pixels[p] = color;
                }
            }
        }
    }

    private void quad(Point p, Point q, Point r, Point t, int color) {
        triangle(p, q, r, color);
        triangle(p, r, t, color);
    }

    private int side(int rgb, double nx, double ny) {
        double light = -0.13 * (nx * cos - ny * sin) - 0.17 * (nx * sin + ny * cos);
        return tone(rgb, 0.74 + light);
    }

    /** Box centred in XY, specified by bottom height and three dimensions, in millimetres. */
    void box(double x, double y, double z, double w, double d, double h, int color) {
        double l = x - w / 2, r = x + w / 2, f = y - d / 2, b = y + d / 2;
        Point p = project(l, f, z), q = project(r, f, z);
        Point u = project(r, b, z), v = project(l, b, z);
        Point p1 = project(l, f, z + h), q1 = project(r, f, z + h);
        Point u1 = project(r, b, z + h), v1 = project(l, b, z + h);
        quad(p1, q1, u1, v1, color | 0xff000000);
        quad(p, q, q1, p1, side(color, 0, -1));
        quad(q, u, u1, q1, side(color, 1, 0));
        quad(u, v, v1, u1, side(color, 0, 1));
        quad(v, p, p1, v1, side(color, -1, 0));
    }

    void cylinder(double x, double y, double z, double r, double height, int color) {
        oval(x, y, z, r, r, height, color);
    }

    void oval(double x, double y, double z, double rx, double ry, double h, int color) {
        int steps = Math.min(64, Math.max(10, (int) (Math.max(rx, ry) * scale * 0.9)));
        Point top = project(x, y, z + h);
        Point a = project(x + rx, y, z);
        Point b = project(x + rx, y, z + h);
        for (int i = 1; i <= steps; i++) {
            double angle = i * (2 * Math.PI / steps);
            double dx = Math.cos(angle), dy = Math.sin(angle);
            Point q = project(x + rx * dx, y + ry * dy, z + h);
            triangle(top, b, q, color | 0xff000000);
            if (h > 0) {
                Point p = project(x + rx * dx, y + ry * dy, z);
                quad(a, p, q, b, side(color, dx, dy));
                a = p;
            }
            b = q;
        }
    }

    /** Hollow receptacle with inner walls so the farther lip remains visible when orbiting. */
    void cup(double rx, double ry, double z, double h, double t, int rim, int floor) {
        int steps = Math.min(96, Math.max(24, (int) (Math.max(rx, ry) * scale)));
        double base = z + 0.16 * h;
        Point center = project(0, 0, base);
        Point a = project(rx, 0, z), b = project(rx, 0, z + h);
        Point c = project(rx - t, 0, z + h), d = project(rx - t, 0, base);
        for (int i = 1; i <= steps; i++) {
            double angle = i * (2 * Math.PI / steps);
            double dx = Math.cos(angle), dy = Math.sin(angle);
            Point p = project(rx * dx, ry * dy, z);
            Point q = project(rx * dx, ry * dy, z + h);
            Point u = project((rx - t) * dx, (ry - t) * dy, z + h);
            Point v = project((rx - t) * dx, (ry - t) * dy, base);
            quad(a, p, q, b, side(rim, dx, dy));
            quad(b, q, u, c, rim | 0xff000000);
            quad(c, u, v, d, side(rim, -dx, -dy));
            triangle(center, d, v, floor | 0xff000000);
            a = p;
            b = q;
            c = u;
            d = v;
        }
    }

    /** A 4 mm tube swept along an illustrative arch between the swivel and the carriage. */
    void hose(double x, double y, double startZ, double endZ, int color) {
        Point[] previous = new Point[10];
        Point[] current = new Point[10];
        double crest = Math.max(startZ, endZ) + 52;
        for (int i = 0; i <= 24; i++) {
            double t = i / 24.0, u = 1 - t;
            double py = y + 67 * t * t * (3 - 2 * t);
            double pz = u * u * u * startZ + 3 * u * t * crest + t * t * t * endZ;
            double dy = 134 * t * u;
            double dz = u * u * (crest - startZ) + t * t * (endZ - crest);
            double normal = 2 / Math.hypot(dy, dz);
            for (int k = 0; k < current.length; k++) {
                double arc = 2 * Math.PI * k / current.length;
                double offset = normal * Math.sin(arc);
                current[k] = project(x + 2 * Math.cos(arc), py + dz * offset, pz - dy * offset);
            }
            if (i > 0) {
                for (int k = 0; k < current.length; k++) {
                    int j = (k + 1) % current.length;
                    double arc = 2 * Math.PI * k / current.length;
                    int shade = tone(color, 0.9 - 0.15 * Math.cos(arc) - 0.12 * Math.sin(arc));
                    quad(previous[k], previous[j], current[j], current[k], shade);
                }
            }
            Point[] swap = previous;
            previous = current;
            current = swap;
        }
    }
}
