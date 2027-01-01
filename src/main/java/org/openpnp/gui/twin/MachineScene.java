// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.openpnp.gui.twin.MachineSceneRenderer.Point;

/**
 * Read-only 4.1 model. All setters and painting run on the Swing EDT.
 * Drag to orbit, shift-drag or right-drag to pan, scroll to zoom, double click to reset.
 * This panel does not issue machine commands, infer movement or carry a last-known pose forward.
 */
public final class MachineScene extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final double DEFAULT_AZ = 26, DEFAULT_EL = 35;
    private double az = DEFAULT_AZ, el = DEFAULT_EL, zoom = 1, panX, panY;
    private double[] pose;
    private double[] bottom = MachineSceneModel.BOTTOM, primary = MachineSceneModel.PRIMARY, secondary;
    private double[] n1 = MachineSceneModel.N1, n2 = MachineSceneModel.N2;
    private List<Bin> bins = Collections.emptyList();
    private transient MachineSceneRenderer renderer;
    private boolean dirty = true;
    private boolean baseDirty = true;
    private double factorX, factorY;

    /** Centre, dimensions and orientation in the machine XY plane. The base sits on the staging plate. */
    public static final class Bin {
        public final double cx, cy, width, depth, height, rotation;
        public final String shape, name;
        public final int columns, rows;

        public Bin(double cx, double cy, double width, double depth, double height, double rotation,
                String shape, String name) {
            this(cx, cy, width, depth, height, rotation, shape, name,
                    Math.min(12, Math.max(2, (int)(width / 18))),
                    Math.min(12, Math.max(2, (int)(depth / 18))));
        }

        Bin withGrid(int columns, int rows) {
            if (!"tray".equals(shape) || columns < 1 || columns > 12 || rows < 1 || rows > 12) {
                throw new IllegalArgumentException("分格行列数应在 1 至 12 之间。");
            }
            return new Bin(cx, cy, width, depth, height, rotation, shape, name, columns, rows);
        }

        private Bin(double cx, double cy, double width, double depth, double height, double rotation,
                String shape, String name, int columns, int rows) {
            this.columns = columns;
            this.rows = rows;
            if (!finite(cx, cy, width, depth, height, rotation) || width <= 0 || height <= 0 || depth <= 0) {
                throw new IllegalArgumentException("Invalid scene geometry");
            }
            this.cx = cx;
            this.cy = cy;
            this.width = width;
            this.depth = depth;
            this.height = height;
            this.rotation = rotation;
            this.shape = shape == null ? "rect" : shape;
            this.name = name == null ? "" : name;
        }
    }

    public MachineScene() {
        setBackground(Color.WHITE);
        setOpaque(true);
        setPreferredSize(new Dimension(820, 600));
        setToolTipText("");
        MouseAdapter orbit = new MouseAdapter() {
            private int startX, startY;
            private boolean pan;

            @Override public void mousePressed(MouseEvent e) {
                startX = e.getX();
                startY = e.getY();
                pan = e.isShiftDown() || !SwingUtilities.isLeftMouseButton(e);
            }

            @Override public void mouseDragged(MouseEvent e) {
                int dx = e.getX() - startX, dy = e.getY() - startY;
                startX = e.getX();
                startY = e.getY();
                if (pan) {
                    panX += dx;
                    panY += dy;
                }
                else {
                    az = (az - dx * 0.5) % 360;
                    el = clamp(el + dy * 0.38, 7, 90);
                }
                refresh();
            }

            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                double next = clamp(zoom * Math.pow(1.13, -e.getPreciseWheelRotation()), 0.45, 12);
                double ratio = next / zoom;
                panX = panX * ratio + (1 - ratio) * (e.getX() - getWidth() * 0.5);
                panY = panY * ratio + (1 - ratio) * (e.getY() - getHeight() * 0.5);
                zoom = next;
                refresh();
            }

            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    resetView();
                }
            }
        };
        addMouseListener(orbit);
        addMouseMotionListener(orbit);
        addMouseWheelListener(orbit);
    }

    private static boolean finite(double... values) {
        for (double v : values) {
            if (!Double.isFinite(v)) {
                return false;
            }
        }
        return true;
    }

    private static double clamp(double v, double min, double max) {
        return Math.min(max, Math.max(min, v));
    }

    private void refresh() {
        baseDirty = true;
        refreshPose();
    }

    private void refreshPose() {
        dirty = true;
        repaint();
    }

    /** Raw X,Y,Z (mm) and A,B (degrees). A missing or invalid sample hides the moving assembly. */
    public void setPose(double x, double y, double z, double a, double b) {
        double[] next = { x, y, z, a, b };
        if (!finite(next)) {
            clearPose();
        }
        else if (!Arrays.equals(pose, next)) {
            pose = next;
            refreshPose();
        }
    }

    public void clearPose() {
        if (pose != null) {
            pose = null;
            refreshPose();
        }
    }

    public void setBins(List<Bin> bins) {
        this.bins = bins == null ? Collections.emptyList() : List.copyOf(bins);
        refresh();
    }

    private static double[] coordinate(double[] v, double[] fallback) {
        if (v == null || v.length < 3 || !finite(v[0], v[1], v[2])
                || (v[0] == 0 && v[1] == 0 && v[2] == 0)) {
            return fallback;
        }
        return Arrays.copyOf(v, 3);
    }

    /** Null/unset data use the nominal 4.1 bottom/primary. No secondary placement is invented. */
    public void setCalibration(double[] bottom, double[] primary, double[] secondary) {
        this.bottom = coordinate(bottom, MachineSceneModel.BOTTOM);
        this.primary = coordinate(primary, MachineSceneModel.PRIMARY);
        this.secondary = coordinate(secondary, null);
        refresh();
    }

    /** Configured XYZ offsets of each nozzle relative to the carriage, in mm. */
    public void setNozzleOffsets(double[] n1, double[] n2) {
        this.n1 = coordinate(n1, MachineSceneModel.N1);
        this.n2 = coordinate(n2, MachineSceneModel.N2);
        refresh();
    }

    public void setView(double azimuthDeg, double elevationDeg, double zoom) {
        if (!finite(azimuthDeg, elevationDeg, zoom)) {
            throw new IllegalArgumentException("Invalid view");
        }
        az = azimuthDeg % 360;
        el = clamp(elevationDeg, 7, 90);
        this.zoom = clamp(zoom, 0.45, 12);
        panX = panY = 0;
        refresh();
    }

    public void resetView() {
        setView(DEFAULT_AZ, DEFAULT_EL, 1);
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int w = getWidth(), h = getHeight();
        if (w <= 1 || h <= 1) {
            return;
        }
        // Supersample ordinary views. Bound the sum of the ARGB and depth buffers to 32 MB.
        double aa = Math.min(2.0, Math.sqrt(4000000.0 / w / h));
        int rw = Math.max(1, (int) (w * aa)), rh = Math.max(1, (int) (h * aa));
        if (renderer == null || rw != renderer.image.getWidth() || rh != renderer.image.getHeight()) {
            renderer = new MachineSceneRenderer(rw, rh);
            baseDirty = true;
            dirty = true;
        }
        factorX = w / (double) rw;
        factorY = h / (double) rh;
        if (dirty) {
            MachineSceneModel model = new MachineSceneModel(renderer);
            if (baseDirty || !renderer.hasBase()) {
                renderer.begin(az, el, zoom, panX / factorX, panY / factorY);
                model.draw(null, bottom, primary, secondary, n1, n2, bins);
                if (pose != null) {
                    renderer.rememberBase();
                    baseDirty = false;
                }
            }
            else {
                renderer.restoreBase();
            }
            if (pose != null) {
                model.gantry(pose, n1, n2);
            }
            dirty = false;
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            floor(g);
            g.drawImage(renderer.image, 0, 0, w, h, null);
            if (pose != null) {
                nozzleLabels(g);
            }
            axes(g);
        }
        finally {
            g.dispose();
        }
    }

    private Point project(double x, double y, double z) {
        Point p = renderer.project(x, y, z);
        return new Point(p.x * factorX, p.y * factorY, p.z);
    }

    private void floor(Graphics2D g) {
        double floor = CadAssembly.INSTANCE == null ? -68 : -148;
        g.setStroke(new BasicStroke(0.65f));
        for (int i = 0; i <= 16; i++) {
            g.setColor(new Color(0xebf0f1));
            int v = -150 + i * 50;
            line(g, project(v, -100, floor), project(v, 650, floor));
            if (i < 16) {
                line(g, project(-150, v + 50, floor), project(650, v + 50, floor));
            }
        }
        // Translucent contact shadows on the floor, behind the depth-tested model.
        for (int step = 0; step < 10; step++) {
            double spread = (step - 2) * 2.5;
            g.setColor(new Color(20, 44, 54, 3));
            Path2D shape = new Path2D.Double();
            for (int i = 0; i < 4; i++) {
                Point p = project(i == 0 || i == 3 ? -65 - spread : 537 + spread,
                        i < 2 ? 2 - spread : 554 + spread, floor);
                if (i == 0) {
                    shape.moveTo(p.x, p.y);
                }
                else {
                    shape.lineTo(p.x, p.y);
                }
            }
            shape.closePath();
            g.fill(shape);
        }
        for (int i : new int[] { -1, 1 }) {
            for (int y : new int[] { -42, 548 }) {
                Point p = project(MachineSceneModel.CX + i * 290, y, floor + 1);
                Point edge = project(MachineSceneModel.CX + i * 290 + 45, y, floor + 1);
                double radius = Math.hypot(p.x - edge.x, p.y - edge.y);
                for (int j = 0; j < 7; j++) {
                    double a = radius * (1 - j * 0.09);
                    double b = a * Math.sin(Math.toRadians(el));
                    g.setColor(new Color(20, 40, 55, 8));
                    g.fill(new Ellipse2D.Double(p.x - a, p.y - b, a * 2, b * 2));
                }
            }
        }
    }

    private static void line(Graphics2D g, Point p, Point q) {
        g.draw(new Line2D.Double(p.x, p.y, q.x, q.y));
    }

    private void nozzleLabels(Graphics2D g) {
        Point left = project(pose[0] + n1[0], pose[1] + n1[1], pose[2] + n1[2] + 76);
        Point right = project(pose[0] + n2[0], pose[1] + n2[1], 63 - pose[2] + n2[2] + 76);
        int dir = left.x < right.x ? -1 : 1;
        tag(g, left, dir, MachineSceneModel.RED, "N1");
        tag(g, right, -dir, MachineSceneModel.BLUE, "N2");
    }

    private void tag(Graphics2D g, Point p, int dir, int accent, String title) {
        int x = (int) Math.round(p.x), y = (int) Math.round(p.y);
        if (x < 0 || x >= getWidth() || y < 0 || y >= getHeight()) {
            return;
        }
        int cx = x + dir * 50, cy = y + 25;
        g.setColor(new Color(255, 255, 255, 230));
        g.setStroke(new BasicStroke(3));
        g.drawLine(x, y, cx, cy);
        g.fillOval(x - 4, y - 4, 8, 8);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(new Color(accent));
        g.drawLine(x, y, cx, cy);
        g.fillOval(x - 3, y - 3, 6, 6);
        g.setColor(new Color(0x1a3041));
        g.fillRoundRect(cx - 16, cy - 10, 32, 20, 10, 10);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        g.drawString(title, cx - g.getFontMetrics().stringWidth(title) / 2, cy + 4);
    }

    private void axes(Graphics2D g) {
        if (getWidth() < 230 || getHeight() < 160) {
            return;
        }
        int x = 51, y = getHeight() - 45;
        Point o = project(0, 0, 0);
        g.setColor(new Color(255, 255, 255, 218));
        g.fillOval(x - 42, y - 42, 84, 84);
        double distance = Math.hypot(project(1, 0, 0).x - o.x, project(0, 1, 0).x - o.x);
        double unit = 25 / distance;
        Point[] ends = { project(unit, 0, 0), project(0, unit, 0), project(0, 0, unit) };
        int[] colors = { 0xc8543b, MachineSceneModel.TEAL, 0x3b78bc };
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        for (int i = 0; i < 3; i++) {
            double dx = ends[i].x - o.x, dy = ends[i].y - o.y;
            if (Math.hypot(dx, dy) < 6) {
                continue;
            }
            g.setColor(new Color(colors[i]));
            g.setStroke(new BasicStroke(1.8f));
            g.draw(new Line2D.Double(x, y, x + dx, y + dy));
            g.fill(new Ellipse2D.Double(x + dx - 2.6, y + dy - 2.6, 5.2, 5.2));
            g.drawString("XYZ".substring(i, i + 1), x + (int)(dx * 1.46) - 4, y + (int)(dy * 1.46) + 4);
        }
    }

    @Override public String getToolTipText(MouseEvent e) {
        if (renderer == null || dirty) {
            return null;
        }
        for (int i = bins.size() - 1; i >= 0; i--) {
            Bin b = bins.get(i);
            Point center = project(b.cx, b.cy, MachineSceneModel.BED + b.height);
            double a = Math.toRadians(b.rotation);
            Point u = project(b.cx + Math.cos(a) * b.width / 2,
                    b.cy + Math.sin(a) * b.width / 2, MachineSceneModel.BED + b.height);
            Point v = project(b.cx - Math.sin(a) * b.depth / 2,
                    b.cy + Math.cos(a) * b.depth / 2, MachineSceneModel.BED + b.height);
            double ux = u.x - center.x, uy = u.y - center.y, vx = v.x - center.x, vy = v.y - center.y;
            double dx = e.getX() - center.x, dy = e.getY() - center.y;
            double det = ux * vy - uy * vx;
            double fx = (dx * vy - dy * vx) / det, fy = (dy * ux - dx * uy) / det;
            if (b.shape.equals("round") ? fx * fx + fy * fy <= 1 : Math.max(Math.abs(fx), Math.abs(fy)) <= 1) {
                return b.name;
            }
        }
        if (near(e, bottom)) {
            return "底部上视相机 · Bottom";
        }
        if (near(e, primary)) {
            return "主校准基准点";
        }
        if (near(e, secondary)) {
            return "次级校准基准点";
        }
        return null;
    }

    private boolean near(MouseEvent event, double[] xyz) {
        if (xyz == null) {
            return false;
        }
        Point p = project(xyz[0], xyz[1], xyz[2]);
        return Math.hypot(p.x - event.getX(), p.y - event.getY()) < 13;
    }
}
