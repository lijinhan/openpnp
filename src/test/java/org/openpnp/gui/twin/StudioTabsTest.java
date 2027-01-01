// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioTabsTest {
    @Test
    void keepsTabOrderSelectionAndHtmlStatus() throws Exception {
        SwingUtilities.invokeAndWait(StudioTabsTest::run);
    }

    static void run() {
        JTabbedPane tabs=new JTabbedPane();
        JPanel jobs=new JPanel();
        JPanel issues=new JPanel();
        tabs.addTab("作业",jobs);
        tabs.addTab("<html>问题与解决方案 <span style='color:#FF4433'>&#9679;</span></html>",issues);
        AtomicInteger events=new AtomicInteger();
        tabs.addChangeListener(e -> events.incrementAndGet());
        StudioTabs.apply(tabs);
        tabs.setSelectedComponent(issues);
        assertSame(issues,tabs.getSelectedComponent());
        assertEquals(0,tabs.indexOfComponent(jobs));
        assertEquals(1,tabs.indexOfComponent(issues));
        assertEquals(1,events.get());
        for (int w : new int[] {160,640}) {
            tabs.setSize(w,230);
            tabs.doLayout();
            Graphics2D g=new BufferedImage(w,230,BufferedImage.TYPE_INT_RGB).createGraphics();
            tabs.printAll(g);
            g.dispose();
            assertTrue(tabs.getBoundsAt(1).height>0);
            assertTrue(tabs.getTitleAt(1).contains("&#9679;"));
        }
        tabs.setSelectedComponent(jobs);
        assertSame(jobs,tabs.getSelectedComponent());
        assertEquals(2,events.get());
    }
}
