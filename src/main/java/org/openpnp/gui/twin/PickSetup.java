// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.*;
import org.openpnp.studio.pick.PickProfile;

/** Localises the editable file schema without keeping a second copy of the active configuration. */
final class PickSetup {
    private PickSetup() {
    }

    static void edit(Component owner,JTextArea area) {
        String[] names={"本次批次","物料编号","料位编号","吸嘴 / 嘴尖编号","标定版本","场景","英制封装","元件颜色",
                "横向 mm / px","纵向 mm / px","现场参数已核实","顶面 Z（mm）","测高不确定度","安全余量","机械误差上界",
                "材料公差上界","真空下限","真空上限","平面容差（mm）","角度容差（°）"};
        Map<String,String> values=new LinkedHashMap<>();
        for (String line : PickProfile.TEMPLATE.split("\n")) {
            String[] fields=line.split("=");
            values.put(fields[0],fields[1]);
        }
        try {
            new PickProfile(area.getText());
        }
        catch (IllegalArgumentException e) {
            ProductionDesk.error(owner,e);
            return;
        }
        for (String line : area.getText().split("\\R")) {
            String[] fields=line.split("=",2);
            if (fields.length==2 && values.containsKey(fields[0].strip())) {
                values.put(fields[0].strip(),fields[1].strip());
            }
        }
        Map<String,JComponent> editors=new LinkedHashMap<>();
        JPanel grid=panel(new GridLayout(0,4,9,8));
        int index=0;
        for (var entry : values.entrySet()) {
            String key=entry.getKey();
            JComponent field;
            String[] options=null;
            switch (key) {
                case "mode": options=new String[]{"TAPE8","TRAY","LOOSE"};
                    break;
                case "body": options=new String[]{"0402","0603","0805"};
                    break;
                case "contrast": options=new String[]{"DARK","LIGHT"};
                    break;
                case "verified": options=new String[]{"NO","YES"};
                    break;
                case "topZ": options=new String[]{"UNKNOWN","PARALLAX"};
                    break;
                default: break;
            }
            if (options==null) {
                field=new JTextField(entry.getValue(),11);
            }
            else {
                var box=new JComboBox<>(options);
                box.setEditable(key.equals("topZ"));
                box.setSelectedItem(entry.getValue());
                field=box;
            }
            String name=names[index++];
            field.getAccessibleContext().setAccessibleName(name);
            field.setToolTipText(key);
            grid.add(label(name,13,true,INK));
            grid.add(field);
            editors.put(key,field);
        }
        JPanel box=panel(new BorderLayout(0,10));
        box.add(grid);
        JPanel hints=panel(new GridLayout(0,1,0,4));
        hints.add(label("TAPE8 固定料带    TRAY 托盘    LOOSE 平铺散料    DARK 深色    LIGHT 浅色",13,false,MUTED));
        hints.add(label("顶面 Z 可输入示教值或选择 UNKNOWN 未知、PARALLAX 视差。误差、余量和公差均用 mm。",13,false,MUTED));
        hints.add(label("更换吸嘴、镜头、料位或实物后请更新批次和标定版本，重新测量。",13,true,GREEN));
        box.add(hints,BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(owner,box,"填写取料参数 · 只修改当前记录",
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
            StringBuilder text=new StringBuilder();
            for (var entry : editors.entrySet()) {
                JComponent field=entry.getValue();
                String value=field instanceof JTextField ? ((JTextField)field).getText()
                        : String.valueOf(((JComboBox<?>)field).isEditable() ? ((JComboBox<?>)field).getEditor().getItem()
                        : ((JComboBox<?>)field).getSelectedItem());
                text.append(entry.getKey()).append('=').append(value.strip()).append('\n');
            }
            try {
                new PickProfile(text.toString());
                area.setText(text.toString());
                area.setCaretPosition(0);
                return;
            }
            catch (IllegalArgumentException ex) {
                ProductionDesk.error(owner,ex);
            }
        }
    }
}
