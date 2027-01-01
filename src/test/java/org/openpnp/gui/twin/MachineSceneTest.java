// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class MachineSceneTest {
    @Test
    void rendersPoseAndLayoutWithoutHardware() throws Exception {
        SwingUtilities.invokeAndWait(() -> MachineSceneCheck.run(null));
    }
}
