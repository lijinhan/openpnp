// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.util.List;
import javax.swing.JPanel;
import org.openpnp.studio.production.ProductionPlan.Point;

/** Board-local position preview only. Never mirrors or projects into machine space. */
final class PlacementMap extends JPanel {
    private List<Point> points = List.of();
    private String side;
    private Point selected;

    PlacementMap() {
        setOpaque(false);
        setPreferredSize(new Dimension(340,280));
    }

    void display(List<Point> data, String layer, Point highlighted) {
        points = data;
        side = layer;
        selected = highlighted;
        repaint();
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth(), height = getHeight();
            g.setColor(new Color(0x153D40));
            g.fillRoundRect(0,0,width,height,24,24);
            g.setColor(new Color(0x336266));
            for (int x = 14; x < width; x += 18) {
                for (int y = 14; y < height; y += 18) {
                    g.fillOval(x,y,2,2);
                }
            }
            if (points.isEmpty()) {
                return;
            }
            var xs = points.stream().mapToDouble(p -> p.x).summaryStatistics();
            var ys = points.stream().mapToDouble(p -> p.y).summaryStatistics();
            double scale = Math.max(0.001,Math.min((width-92)/Math.max(1,xs.getMax()-xs.getMin()),
                    (height-80)/Math.max(1,ys.getMax()-ys.getMin())));
            for (Point p : points) {
                if (!p.side.equals(side)) {
                    continue;
                }
                int x = (int)Math.round(width/2.0 + (p.x-(xs.getMin()+xs.getMax())/2)*scale);
                int y = (int)Math.round(height/2.0 - (p.y-(ys.getMin()+ys.getMax())/2)*scale);
                AffineTransform original = g.getTransform();
                g.translate(x,y);
                g.rotate(-Math.toRadians(p.angle));
                int r = p == selected ? 9 : points.size() > 80 ? 2 : 6;
                g.setColor(p == selected ? new Color(0xFFCE86) : new Color(0x97E8CD));
                g.fillRoundRect(-r,-r,2*r,2*r,4,4);
                g.setColor(Color.WHITE);
                g.drawLine(0,0,2*r,0);
                g.setTransform(original);
                if (points.size() < 30 || p == selected) {
                    g.drawString(p.ref,x-8,y+24);
                }
            }
        }
        finally {
            g.dispose();
        }
    }
}
