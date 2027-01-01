// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpnp.gui.lan.LanServer.Conflict;

class LanDesktopTest {
    @TempDir Path directory;

    @Test void editsAreBoundedAndCannotOverwriteAnOpenEditorOrStaleLayout() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            StudioPanel panel = new StudioPanel(new StudioPanel.Observer() {
                @Override public StudioPanel.Reading latest() {
                    return new StudioPanel.Reading("未连接", "测试");
                }
                @Override public double[] crosshair() {
                    throw new AssertionError("Remote editing must not teach positions");
                }
            }, directory.resolve("example.properties"), null);
            Map<String,String> fields = new HashMap<>(Map.of("name", "试验板", "cx", "50", "cy", "100",
                    "width", "30", "depth", "20", "height", "1.6", "rotation", "-15",
                    "shape", "pcb", "index", "-1", "revision", Long.toString(panel.layoutRevision)));
            LanDesktop.layout(panel, "update", fields);
            assertEquals(1, panel.items.size());
            assertThrows(Conflict.class, () -> LanDesktop.layout(panel, "update", fields));
            fields.put("revision", Long.toString(panel.layoutRevision));
            fields.put("index", "0");
            fields.put("cx", "NaN");
            assertThrows(IllegalArgumentException.class, () -> LanDesktop.layout(panel, "update", fields));
            assertEquals(50, panel.items.get(0).cx);
            assertThrows(Conflict.class, () -> LanDesktop.layout(panel, "load", fields));
            assertThrows(Conflict.class, () -> LanDesktop.layout(panel, "save", fields));
            assertThrows(IllegalArgumentException.class, () -> LanDesktop.layout(panel, "home", fields));
            fields.put("confirm", "yes");
            LanDesktop.layout(panel, "save", fields);
            assertFalse(panel.save.isEnabled());
            fields.put("revision", Long.toString(panel.layoutRevision));
            panel.begin(0);
            assertThrows(Conflict.class, () -> LanDesktop.layout(panel, "remove", fields));
            assertEquals("试验板", panel.items.get(0).name);
        });
    }
}
