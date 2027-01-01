// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.border.EmptyBorder;

/** Offline guidance only. Opening the guide must not start a machine or change a setting. */
public final class StudioWelcomePanel extends JScrollPane {
    public StudioWelcomePanel(boolean simulation) {
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBackground(BG);
        content.setBorder(new EmptyBorder(10, 12, 10, 12));
        JPanel intro = card(true);
        intro.add(label(simulation ? "先在模拟器熟悉工作台" : "接入设备前，先核对配置",
                21, true, INK), BorderLayout.NORTH);
        intro.add(label(simulation ? "当前配置使用模拟驱动。可以编辑台面布局，不能确认实机位置。"
                : "请先备份配置、脚本和校准数据。此向导不会启用设备或发送运动指令。",
                14, false, INK), BorderLayout.CENTER);
        content.add(intro, BorderLayout.NORTH);
        JPanel steps = panel(new GridLayout(0, 1, 0, 7));
        step(steps, "01", "查看整机与台面", "在「3D · LumenPnP」添加料盒或电路板。窄屏先点「物件」。"
                + "布局只用于标注，不改变取料点。");
        step(steps, "02", "核对 v4.1 硬件", "点击「设备核对」，检查相机是否在主、次校准片之间。"
                + "再到「问题与解决方案」逐项检查驱动、双吸嘴和相机。");
        step(steps, "03", "识别未知位置", "没有可信回报时，三维页会隐藏机头，轴读数显示为横线。"
                + "请勿依据示意模型判断安全间距。");
        content.add(steps, BorderLayout.CENTER);
        setViewportView(content);
        setBorder(null);
        getVerticalScrollBar().setUnitIncrement(18);
    }

    private static void step(JPanel parent, String number, String title, String body) {
        JPanel row = card(false);
        row.setLayout(new BorderLayout(22, 0));
        row.add(label(number + "   " + title, 15, true, GREEN), BorderLayout.WEST);
        row.add(label("<html><div style='width:312px'>" + body + "</div></html>", 13, false, INK),
                BorderLayout.CENTER);
        parent.add(row);
    }
}
