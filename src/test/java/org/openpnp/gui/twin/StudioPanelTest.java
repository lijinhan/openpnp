// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpnp.gui.twin.MachineScene.Bin;
import org.openpnp.gui.twin.StudioPanel.Reading;

/** Real Swing controls on the EDT. Only the machine observer is replaced. */
class StudioPanelTest {
    @TempDir
    Path directory;

    private static final class Feed implements StudioPanel.Observer {
        Reading reading = new Reading("等待回报", "未知");
        double[] point;
        int calls;
        long session;
        @Override public long session() {
            return session;
        }
        boolean fail;

        @Override public Reading latest() {
            assertTrue(SwingUtilities.isEventDispatchThread());
            if (fail) {
                throw new IllegalStateException("test observer disconnected");
            }
            return reading;
        }

        @Override public double[] crosshair() {
            assertTrue(SwingUtilities.isEventDispatchThread());
            calls++;
            return point;
        }
    }

    private StudioPanel panel(Feed feed) {
        assertTrue(SwingUtilities.isEventDispatchThread());
        return new StudioPanel(feed, directory.resolve("layout.properties"), null);
    }

    @Test
    void narrowWindowsKeepBothViewsReachable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            StudioPanel panel = panel(new Feed());
            panel.setSize(505, 600);
            panel.doLayout();
            assertTrue(panel.switchView.isVisible());
            assertTrue(panel.main.isVisible());
            assertFalse(panel.side.isVisible());
            panel.switchView.doClick(0);
            panel.doLayout();
            assertTrue(panel.side.isVisible());
            assertFalse(panel.main.isVisible());
            panel.setSize(975, 600);
            panel.doLayout();
            assertTrue(panel.side.isVisible());
            assertTrue(panel.main.isVisible());
            assertFalse(panel.switchView.isVisible());
        });
    }

    private static JButton action(Container component, String label) {
        for (Component child : component.getComponents()) {
            if (child instanceof JButton && label.equals(((JButton) child).getText())) {
                return (JButton) child;
            }
            if (child instanceof Container) {
                JButton result = action((Container) child, label);
                if (result != null) {
                    return result;
                }
            }
        }
        return null;
    }

    private static void click(StudioPanel panel, String text) {
        JButton button = action(panel, text);
        assertTrue(button != null && button.isEnabled(), text);
        button.doClick(0);
    }

    private static int[] render(StudioPanel panel) {
        BufferedImage canvas = new BufferedImage(480, 360, BufferedImage.TYPE_INT_RGB);
        panel.scene.setSize(canvas.getWidth(), canvas.getHeight());
        Graphics2D graphics = canvas.createGraphics();
        try {
            panel.scene.paint(graphics);
        }
        finally {
            graphics.dispose();
        }
        return canvas.getRGB(0, 0, 480, 360, null, 0, 480);
    }

    private static void unavailable(StudioPanel panel) {
        assertFalse(panel.center.isEnabled());
        assertFalse(panel.edge.isEnabled());
        for (JLabel label : panel.values) {
            assertEquals("—", label.getText());
        }
    }

    @Test
    void invalidReportsAndObserverFailuresRemoveThePreviousPose() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Feed feed = new Feed();
            StudioPanel panel = panel(feed);
            unavailable(panel);
            int[] empty = render(panel);
            double[] axes = {123.25, 211, 31.5, -12, 89};
            Reading valid = new Reading("已确认", "控制器", axes);
            axes[0] = 999;
            for (Reading missing : List.of(new Reading("移动中", "无当前值"),
                    new Reading("轴不全", "", 1, 2, 3, 4),
                    new Reading("轴过多", "", 1, 2, 3, 4, 5, 6),
                    new Reading("坐标无效", "", 1, 2, Double.NaN, 4, 5),
                    new Reading("角度无效", "", 1, 2, 3, 4, Double.NEGATIVE_INFINITY))) {
                feed.reading = valid;
                panel.updateReading();
                assertEquals("已确认", panel.status.getText());
                assertEquals("控制器", panel.detail.getToolTipText());
                assertTrue(panel.center.isEnabled());
                assertTrue(panel.edge.isEnabled());
                assertEquals("123.25", panel.values[0].getText());
                assertEquals("-12.00", panel.values[3].getText());
                assertFalse(Arrays.equals(empty, render(panel)));
                feed.reading = missing;
                panel.updateReading();
                unavailable(panel);
                assertArrayEquals(empty, render(panel));
            }
            feed.reading = valid;
            panel.updateReading();
            feed.fail = true;
            panel.updateReading();
            unavailable(panel);
            assertArrayEquals(empty, render(panel));
            feed.fail = false;
            panel.updateReading();
            assertTrue(panel.center.isEnabled());
            // Mimic a tab leaving the visible hierarchy without opening a native window.
            panel.dispatchEvent(new HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED,
                    panel, null, HierarchyEvent.SHOWING_CHANGED));
            unavailable(panel);
            assertArrayEquals(empty, render(panel));
        });
    }

    @Test
    void manualEditingWorksOfflineAndRejectsInvalidChangesWithoutMutatingTheList() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Feed feed = new Feed();
            StudioPanel panel = panel(feed);
            assertFalse(panel.save.isEnabled());
            assertFalse(panel.load.isEnabled());
            assertFalse(panel.edit.isEnabled());
            assertFalse(panel.remove.isEnabled());
            panel.add.doClick(0);
            panel.center.doClick(0);
            panel.edge.doClick(0);
            assertEquals(0, feed.calls);
            assertEquals("", panel.fields[1].getText());
            click(panel, "应用外形");
            assertTrue(panel.items.isEmpty());
            assertFalse(panel.save.isEnabled());
            panel.fields[0].setText("  圆盒 01  ");
            panel.fields[1].setText("100.55");
            panel.fields[2].setText("245.15");
            panel.fields[3].setText("52");
            panel.fields[4].setText("ignored");
            panel.shape.setSelectedIndex(1);
            assertFalse(panel.fields[4].isEnabled());
            click(panel, "应用外形");
            assertEquals(1, panel.items.size());
            Bin original = panel.items.get(0);
            assertEquals("圆盒 01", original.name);
            assertEquals("round", original.shape);
            assertEquals(52.0, original.depth, 1e-9);
            assertTrue(panel.edit.isEnabled());
            assertTrue(panel.remove.isEnabled());
            assertTrue(panel.save.isEnabled());
            assertEquals(0, panel.list.getSelectedIndex());
            panel.edit.doClick(0);
            panel.shape.setSelectedIndex(2);
            assertTrue(panel.fields[4].isEnabled());
            for (String value : List.of("NaN", "Infinity", "-1", "0", "501", "x")) {
                panel.fields[4].setText(value);
                click(panel, "应用外形");
                assertSame(original, panel.items.get(0));
                assertFalse(panel.message.getText().isBlank());
            }
            click(panel, "取消");
            assertSame(original, panel.items.get(0));
            panel.edit.doClick(0);
            panel.shape.setSelectedIndex(2);
            panel.fields[4].setText("20.25");
            click(panel, "应用外形");
            assertEquals(1, panel.items.size());
            assertEquals("tray", panel.items.get(0).shape);
            assertEquals(20.25, panel.items.get(0).depth, 1e-9);
            panel.remove.doClick(0);
            assertTrue(panel.items.isEmpty());
            assertTrue(panel.titles.isEmpty());
            assertFalse(panel.edit.isEnabled());
            assertFalse(panel.remove.isEnabled());
            assertEquals(0, feed.calls);
        });
    }

    @Test
    void twoPointTeachingUsesTheCrosshairAndRejectsStaleOrCoincidentPoints() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Feed feed = new Feed();
            feed.reading = new Reading("已确认", "", 175, 215, 30, 0, 0);
            StudioPanel panel = panel(feed);
            panel.add.doClick(0);
            feed.point = new double[] {223.25, 135.5};
            panel.edge.doClick(0);
            assertEquals("", panel.fields[1].getText());
            panel.center.doClick(0);
            assertEquals(223.25, Double.parseDouble(panel.fields[1].getText()), 1e-9);
            assertEquals(135.5, Double.parseDouble(panel.fields[2].getText()), 1e-9);
            String initialLength = panel.fields[3].getText();
            String initialAngle = panel.fields[6].getText();
            panel.edge.doClick(0);
            assertEquals(initialLength, panel.fields[3].getText());
            assertEquals(initialAngle, panel.fields[6].getText());
            // Current metadata may still show a confirmed sample when the next camera read fails.
            for (double[] bad : new double[][] {null, {1}, {Double.NaN, 2}, {1, Double.POSITIVE_INFINITY}}) {
                feed.point = bad;
                panel.center.doClick(0);
                panel.edge.doClick(0);
                assertEquals("223.25", panel.fields[1].getText());
                assertEquals("135.5", panel.fields[2].getText());
                assertEquals(initialLength, panel.fields[3].getText());
                assertEquals(initialAngle, panel.fields[6].getText());
            }
            feed.point = new double[] {235.25, 119.5};
            panel.edge.doClick(0);
            click(panel, "应用外形");
            Bin taught = panel.items.get(0);
            assertEquals(40, taught.width, 1e-9);
            assertEquals(-53.1301, taught.rotation, 1e-4);
            assertEquals(223.25, taught.cx, 1e-9);
            assertEquals(135.5, taught.cy, 1e-9);
            assertTrue(panel.save.isEnabled());
            assertFalse(Files.exists(directory.resolve("layout.properties")));
            panel.edit.doClick(0);
            int calls = feed.calls;
            feed.reading = new Reading("未确认", "");
            panel.updateReading();
            panel.center.doClick(0);
            panel.edge.doClick(0);
            assertEquals(calls, feed.calls);
            assertSame(taught, panel.items.get(0));
        });
    }

    @Test
    void saveAndLoadPersistOnlyObjectsAndBadImportPreservesThePreviousLayout() throws Exception {
        Path file = directory.resolve("layout.properties");
        Feed feed = new Feed();
        feed.reading = new Reading("已确认", "", 220, 310, 31.5, 11, 9);
        SwingUtilities.invokeAndWait(() -> {
            StudioPanel panel = panel(feed);
            panel.add.doClick(0);
            panel.fields[0].setText("电路板 A&B");
            panel.fields[1].setText("111.3456");
            panel.fields[2].setText("224.125");
            panel.fields[6].setText("-25.5");
            panel.shape.setSelectedIndex(3);
            click(panel, "应用外形");
            panel.save.doClick(0);
            assertTrue(Files.isRegularFile(file));
            assertTrue(panel.load.isEnabled());
            assertFalse(panel.save.isEnabled());
        });
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        assertEquals(Set.of("format", "count", "0.name", "0.shape", "0.geometry"),
                properties.stringPropertyNames());
        StudioPanel[] saved = new StudioPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            StudioPanel panel = panel(new Feed());
            saved[0] = panel;
            assertTrue(panel.items.isEmpty());
            panel.load.doClick(0);
            unavailable(panel);
            assertEquals(1, panel.items.size());
            Bin b = panel.items.get(0);
            assertEquals("电路板 A&B", b.name);
            assertEquals("pcb", b.shape);
            assertEquals(111.3456, b.cx, 1e-9);
            assertEquals(224.125, b.cy, 1e-9);
            assertEquals(-25.5, b.rotation, 1e-9);
            assertFalse(panel.save.isEnabled());
        });
        // Fail after one valid row. A partial import must not replace the prior in-memory list.
        Files.writeString(file, "format=LumenPnP-4.1-mm-1\ncount=2\n"
                + "0.name=first\n0.shape=rect\n0.geometry=10,20,30,40,5,0\n"
                + "1.name=bad\n1.shape=tray\n1.geometry=10,NaN,30,40,5,0\n");
        SwingUtilities.invokeAndWait(() -> {
            StudioPanel panel = saved[0];
            Bin before = panel.items.get(0);
            panel.load.doClick(0);
            assertEquals(1, panel.items.size());
            assertSame(before, panel.items.get(0));
            assertEquals(before.name, panel.titles.get(0));
            assertFalse(panel.save.isEnabled());
        });
    }

    @Test
    void geometryBoundariesOrientationAndInvalidLayoutsAreChecked() throws Exception {
        assertArrayEquals(new double[] {20, 90}, TrayLayout.edge(22, 35, 22, 45), 1e-9);
        assertArrayEquals(new double[] {20, 180}, TrayLayout.edge(22, 35, 12, 35), 1e-9);
        assertArrayEquals(new double[] {20, -90}, TrayLayout.edge(22, 35, 22, 25), 1e-9);
        assertArrayEquals(new double[] {0.5, 0}, TrayLayout.edge(1, 1, 1.25, 1), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.edge(1, 1, 1.1, 1));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.edge(1, 1, 227, 1));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.edge(1, 1, Double.NaN, 1));
        for (String name : List.of(" ", "<html>test", "x\ny", "x".repeat(33))) {
            assertThrows(IllegalArgumentException.class,
                    () -> TrayLayout.bin(name, "rect", 0, 0, 8, 8, 4, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "bad", 0, 0, 8, 8, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "rect", 434, 1, 8, 8, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "tray", 0, 488, 8, 8, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "round", 1, 2, 0, 8, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "pcb", 1, 2, 8, 8, 101, 0));
        assertThrows(IllegalArgumentException.class, () -> TrayLayout.bin("n", "rect", 1, 2, 8, 8, 4, -361));
        Path file = directory.resolve("geometry.properties");
        Bin boundary = TrayLayout.bin("边界", "rect", 433, 487, 450, 500, 100, 360);
        TrayLayout.write(file, Collections.nCopies(TrayLayout.LIMIT, boundary));
        assertEquals(TrayLayout.LIMIT, TrayLayout.read(file).size());
        assertThrows(IOException.class, () -> TrayLayout.write(file, Collections.nCopies(TrayLayout.LIMIT + 1, boundary)));
        assertEquals(TrayLayout.LIMIT, TrayLayout.read(file).size());
        for (String malformed : List.of("format=wrong\ncount=0\n",
                "format=LumenPnP-4.1-mm-1\ncount=-1\n",
                "format=LumenPnP-4.1-mm-1\ncount=81\n",
                "format=LumenPnP-4.1-mm-1\ncount=1\n0.geometry=1,2,3\n",
                "x".repeat(131073))) {
            Files.writeString(file, malformed);
            assertThrows(IOException.class, () -> TrayLayout.read(file));
        }
    }

    @Test
    void newHomingOrAnEditedCentreCannotCompleteAnOldMeasurement() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Feed feed = new Feed();
            feed.reading = new Reading("已确认", "", 175, 215, 30, 0, 0);
            StudioPanel panel = panel(feed);
            panel.add.doClick(0);
            feed.point = new double[] {100, 200};
            panel.center.doClick(0);
            String old = panel.fields[3].getText();
            feed.session++;
            feed.point = new double[] {112, 200};
            panel.edge.doClick(0);
            assertEquals(old, panel.fields[3].getText());
            panel.center.doClick(0);
            panel.fields[1].setText("90");
            panel.edge.doClick(0);
            assertEquals(old, panel.fields[3].getText());
        });
    }

    @Test
    void customTrayGridRoundTripsAndTruncatedCountsAreRejected() throws Exception {
        Path file = directory.resolve("grid.properties");
        Bin b = TrayLayout.bin("螺钉", "tray", 234, 150, 60, 42, 5, -27).withGrid(8, 4);
        TrayLayout.write(file, List.of(b));
        Bin result = TrayLayout.read(file).get(0);
        assertEquals(8, result.columns);
        assertEquals(4, result.rows);
        assertThrows(IllegalArgumentException.class, () -> b.withGrid(0, 5));
        String text = Files.readString(file);
        Files.writeString(file, text.replace("count=1","count=0"));
        assertThrows(java.io.IOException.class, () -> TrayLayout.read(file));
        Files.writeString(file, text.replace("0.grid=8,4", ""));
        assertEquals(3, TrayLayout.read(file).get(0).columns);
    }

    @Test
    void aChangeInTheProfileInvalidatesTheObservationEvenWithEqualCoordinates() {
        StudioProfile original = new StudioProfile();
        StudioProfile current = new StudioProfile();
        assertFalse(current.sameConfiguration(null));
        assertTrue(current.sameConfiguration(original));
        current.serial = "changed";
        assertFalse(current.sameConfiguration(original));
        current.serial = original.serial;
        current.downCamera = true;
        assertFalse(current.sameConfiguration(original));
        current.downCamera = false;
        current.geometry = null;
        assertFalse(current.sameConfiguration(original));
        current.geometry = original.geometry;
        current.left = new double[]{-24, 0, 0};
        assertFalse(current.sameConfiguration(original));
    }
}
