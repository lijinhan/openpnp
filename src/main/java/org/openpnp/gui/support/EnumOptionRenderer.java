// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.support;

import java.awt.Component;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import org.openpnp.Translations;

/** Localize the label without replacing the option instance used by the model and its listeners. */
public final class EnumOptionRenderer extends DefaultListCellRenderer {
    @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
            boolean selected, boolean focus) {
        return super.getListCellRendererComponent(list, value instanceof Enum<?>
                ? Translations.displayOption((Enum<?>) value) : value, index, selected, focus);
    }
}
