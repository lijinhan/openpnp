// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static org.openpnp.gui.twin.StudioStyle.*;

/** A snapshot of local settings. This dialog does not connect or change the machine. */
final class ProfileCheckPanel extends JPanel {
    ProfileCheckPanel(StudioProfile profile) {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(18, 18, 18, 18));
        setBackground(BG);
        JPanel overview = card(true);
        overview.add(label("首次调试   /   LumenPnP 4.1", 20, true, INK), BorderLayout.NORTH);
        overview.add(label("只读配置快照 · 不检测实机，不会发送指令", 13, false, INK), BorderLayout.SOUTH);
        add(overview, BorderLayout.NORTH);
        JPanel checks = panel(new GridLayout(0, 1, 0, 7));
        for (String[] row : profile.checks()) {
            JPanel item = panel(new BorderLayout(12, 0));
            JLabel key = label(row[0], 13, true, INK);
            key.setPreferredSize(new Dimension(108, 24));
            item.add(key, BorderLayout.WEST);
            boolean attention = row[1].contains("未设置") || row[1].contains("核对") || row[1].contains("需要");
            item.add(label(row[1], 13, false, attention ? new Color(0x914110) : INK), BorderLayout.CENTER);
            checks.add(item);
        }
        JPanel body = card(false);
        body.add(checks, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);
        JPanel guide = card(false);
        guide.add(label("建议顺序", 14, true, GREEN), BorderLayout.NORTH);
        guide.add(label("<html>1　先备份配置，在「问题与解决方案」核对连接、运动学及双吸嘴。<br>"
                + "2　分别核对主片、底部上视相机、次级片，参考位不参与标定。<br>"
                + "3　回零和取点须由现场确认。无可靠回报时只能手动编辑布局。<br>"
                + "4　上次记录或目标位置不能代替真实反馈；三维视图不判断碰撞。</html>",
                13, false, INK), BorderLayout.CENTER);
        add(guide, BorderLayout.SOUTH);
    }
}
