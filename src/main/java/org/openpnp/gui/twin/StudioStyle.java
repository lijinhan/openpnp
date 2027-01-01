// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Styling is opt-in for the original application. No replacement of machine actions or key bindings. */
public final class StudioStyle {
    static final Color BG = new Color(0xF1F2F4), INK = new Color(0x171A20), MUTED = new Color(0x5D6675);
    static final Color GREEN = new Color(0x086B56), LINE = new Color(0xE6E8EB);
    private static final String FAMILY = family();
    private static String family() {
        for (String f : new String[] {"Microsoft YaHei UI", "PingFang SC", "Noto Sans CJK SC", Font.DIALOG}) {
            Font candidate = new Font(f, Font.PLAIN, 14);
            if (candidate.canDisplay('机') && !candidate.getFamily().equalsIgnoreCase("Dialog")) {
                return f;
            }
        }
        return Font.DIALOG;
    }
    private StudioStyle() {
    }

    public static void install() {
        try {
            UIManager.setLookAndFeel("com.formdev.flatlaf.FlatLightLaf");
        }
        catch (Exception unsupported) {
            return;
        }
        UIManager.put("Button.arc", 24);
        UIManager.put("Component.arc", 14);
        UIManager.put("TextComponent.arc", 12);
        UIManager.put("Component.focusColor", new Color(0xAADBD2));
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Panel.background", BG);
        UIManager.put("TabbedPane.background", BG);
        UIManager.put("TabbedPane.selectedBackground", Color.WHITE);
        UIManager.put("TabbedPane.underlineColor", INK);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("ToolBar.background", Color.WHITE);
        UIManager.put("Table.selectionBackground", new Color(0xDDF3ED));
        UIManager.put("Table.selectionForeground", INK);
        UIManager.put("Table.gridColor", LINE);
        UIManager.put("TableHeader.background", new Color(0xF8F9FB));
        UIManager.put("TableHeader.foreground", MUTED);
        UIManager.put("Button.background", Color.WHITE);
        UIManager.put("ToolTip.background", INK);
        UIManager.put("ToolTip.foreground", Color.WHITE);
    }

    static JLabel label(String s, int size, boolean bold, Color color) {
        JLabel l = new JLabel(s);
        l.setFont(font(size,bold));
        l.setForeground(color);
        return l;
    }
    static Font font(int sz, boolean bold) {
        return new Font(FAMILY,bold ? Font.BOLD : Font.PLAIN,sz);
    }
    static JPanel row(int gap) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT,gap,0));
        p.setOpaque(false);
        return p;
    }
    static JPanel panel(LayoutManager layout) {
        JPanel p = new JPanel(layout);
        p.setOpaque(false);
        return p;
    }
    static JPanel card(boolean pearl) {
        JPanel p = new JPanel(new BorderLayout(0,10)) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g=(Graphics2D)graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int w=getWidth(), h=getHeight();
                g.setColor(new Color(0x0D182138,true));
                g.fillRoundRect(1,3,w-2,h-3,32,32);
                Shape clip = new RoundRectangle2D.Double(0,0,w,h-3,32,32);
                if (pearl) {
                    g.setPaint(new LinearGradientPaint(0,0,w+1,h+1,new float[]{0,.42f,.75f,1},
                            new Color[]{new Color(0xFFE4CD),new Color(0xF6D8E9),new Color(0xDAD4FF),new Color(0xC9EBFB)}));
                }
                else {
                    g.setColor(Color.WHITE);
                }
                g.fill(clip);
                g.dispose();
            }
        };
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(15,17,17,17));
        return p;
    }
    static JButton button(String text,String tip,boolean primary,Runnable action) {
        JButton b = new Pill(text,primary);
        b.setToolTipText(tip);
        b.getAccessibleContext().setAccessibleDescription(tip);
        b.addActionListener(e -> action.run());
        return b;
    }

    private static final class Pill extends JButton {
        private final boolean primary;
        private float hover;
        private final Timer fade;

        Pill(String text,boolean primary) {
            super(text);
            this.primary=primary;
            setFont(font(13,true));
            setOpaque(false);
            setBorder(new EmptyBorder(7,15,7,15));
            setContentAreaFilled(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            fade = new Timer(16,e -> {
                float next = getModel().isRollover() && isEnabled() ? 1 : 0;
                hover += (next-hover)*.32f;
                if (Math.abs(next-hover)<.02f) {
                    hover=next;
                    ((Timer)e.getSource()).stop();
                }
                repaint();
            });
            getModel().addChangeListener(e -> {
                if (isShowing() && !fade.isRunning() && !Boolean.getBoolean("openpnp.reduceMotion")) {
                    fade.start();
                }
            });
        }
        @Override public void removeNotify() {
            fade.stop();
            super.removeNotify();
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g=(Graphics2D)g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w=getWidth(),h=getHeight();
            boolean down=getModel().isPressed() && isEnabled();
            int inset=down ? 2 : 0;
            g.setColor(primary ? INK : new Color(0xF2F3F6));
            g.fillRoundRect(inset,inset,w-2*inset,h-2*inset,h,h);
            if (isEnabled()) {
                g.setColor(new Color(65,154,145,Math.round(hover*58)));
                g.fillRoundRect(inset,inset,w-2*inset,h-2*inset,h,h);
            }
            g.setColor(!isEnabled() ? new Color(0x9095A1) : (primary?Color.WHITE:INK));
            FontMetrics fm=g.getFontMetrics();
            g.drawString(getText(),(w-fm.stringWidth(getText()))/2,(h+fm.getAscent()-fm.getDescent())/2+(down?1:0));
            if (isFocusOwner()) {
                g.setStroke(new BasicStroke(2));
                g.setColor(new Color(0x4FB59E));
                g.drawRoundRect(2,2,w-5,h-5,h-5,h-5);
            }
            g.dispose();
        }
    }
}
