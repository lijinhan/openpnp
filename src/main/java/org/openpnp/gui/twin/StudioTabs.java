// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.*;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.JTabbedPane;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.text.View;

/** Custom painting only. The actual components, model, listeners, keyboard and order stay intact. */
public final class StudioTabs extends BasicTabbedPaneUI {
    public static void apply(JTabbedPane tabs) {
        tabs.setUI(new StudioTabs());
    }

    @Override protected void installDefaults() {
        super.installDefaults();
        tabInsets = new Insets(9,13,9,13);
        tabAreaInsets = new Insets(2,4,4,4);
        selectedTabPadInsets = new Insets(0,0,0,0);
        contentBorderInsets = new Insets(3,3,3,3);
        tabRunOverlay=0;
    }

    @Override protected void setRolloverTab(int index) {
        int old = getRolloverTab();
        super.setRolloverTab(index);
        if (old!=index && tabPane!=null) {
            tabPane.repaint();
        }
    }

    @Override protected void paintTabBackground(Graphics graphics,int placement,int index,
            int x,int y,int w,int h,boolean selected) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        Color highlight = getTextViewForTab(index)==null ? StudioStyle.INK : new Color(0xCAE9E3);
        g.setColor(selected ? highlight : getRolloverTab()==index ? new Color(0xDDF3ED) : Color.WHITE);
        g.fillRoundRect(x+2,y+2,w-4,h-4,h-4,h-4);
        g.dispose();
    }

    @Override protected void paintText(Graphics graphics,int placement,Font font,FontMetrics metrics,
            int index,String title,Rectangle rect,boolean selected) {
        Graphics2D g=(Graphics2D)graphics.create();
        g.setFont(font);
        g.setColor(!tabPane.isEnabledAt(index) ? Color.GRAY : selected ? Color.WHITE : StudioStyle.INK);
        View html=getTextViewForTab(index);
        if (html!=null) {
            // Keep the original coloured Issues & Solutions indicator, which is in the HTML title.
            html.paint(g,rect);
        }
        else {
            BasicGraphicsUtils.drawStringUnderlineCharAt(g,title,tabPane.getDisplayedMnemonicIndexAt(index),
                    rect.x,rect.y+metrics.getAscent());
        }
        g.dispose();
    }

    @Override protected void paintTabBorder(Graphics g,int place,int i,int x,int y,int w,int h,boolean selected) {
        if (selected && tabPane.isFocusOwner()) {
            g.setColor(new Color(0x329983));
            g.drawRoundRect(x,y,w-1,h-1,h-1,h-1);
        }
    }

    @Override protected void paintFocusIndicator(Graphics g,int place,Rectangle[] bounds,int i,
            Rectangle icon,Rectangle text,boolean selected) {
        // Focus is drawn around the selected pill.
    }

    @Override protected void paintContentBorder(Graphics g,int place,int selected) {
        // Leave the content area to the original panel.
    }
}
