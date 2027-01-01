// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.support;

import java.awt.Component;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import org.openpnp.Translations;

/** Retain the original combo-box items for preference restoration and action dispatch. */
public final class MountableRenderer extends DefaultListCellRenderer {
    @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
            boolean selected, boolean focus) {
        Object display = value;
        if (value instanceof HeadMountableItem) {
            display = ((HeadMountableItem) value).displayName();
        }
        else if ("Show None".equals(value)) {
            display = Translations.getString("Selector.None");
        }
        else if ("Show All Horizontal".equals(value)) {
            display = Translations.getString("Selector.AllHorizontal");
        }
        else if ("Show All Vertical".equals(value)) {
            display = Translations.getString("Selector.AllVertical");
        }
        return super.getListCellRendererComponent(list, display, index, selected, focus);
    }
}
