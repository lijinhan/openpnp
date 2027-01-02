// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import org.openpnp.studio.production.Catalog;
import org.openpnp.studio.production.ProductionPlan.Line;
import org.openpnp.studio.production.StockBook;
import org.openpnp.studio.production.StockBook.Item;

final class StockPanel extends JPanel {
    private final StockBook book;
    private final Runnable changed;
    private final JTextField filter = new JTextField(14);
    private final JTable table = ProductionDesk.table("物料编号","规格 / 型号","封装","库位","可用","预警线","状态");
    private final JCheckBox low = new JCheckBox("只看预警");
    private final JLabel total = label("",14,true,INK);
    private final List<Item> shown = new ArrayList<>();
    private final JTextArea quote = new JTextArea();
    private final JButton search = button("查询立创","仅发送立创 C 编号",true,this::lookup);
    private final JButton sheet = button("数据手册","使用浏览器打开商城提供的 PDF",false,() -> browse(pdf()));
    private final JButton shop = button("前往商城","在浏览器中搜索立创编号",false,() -> browse(shop()));
    private final JTextField code = new JTextField();
    private Catalog.Product product;

    StockPanel(StockBook book, Runnable changed) {
        super(new BorderLayout(12,0));
        this.book = book;
        this.changed = changed;
        setOpaque(false);
        JPanel left = card(false);
        JPanel actions = row(5);
        filter.putClientProperty("JTextField.placeholderText","搜索编号、规格或库位");
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { refresh(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { refresh(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { refresh(); }
        });
        low.addActionListener(e -> refresh());
        JPanel filterBar = panel(new BorderLayout());
        filterBar.add(filter);
        actions.add(low);
        actions.add(button("录入标签","支持扫码枪输入或粘贴含独立 C 编号的标签",false,this::scan));
        actions.add(button("＋ 新增","添加物料记录",true,() -> edit(null,null,"")));
        filterBar.add(actions,BorderLayout.EAST);
        left.add(filterBar,BorderLayout.NORTH);
        left.add(new JScrollPane(table));
        JPanel footer = panel(new BorderLayout());
        footer.add(total);
        JPanel tools = row(5);
        tools.add(button("重新读取","刷新本地物料库并清除生产确认",false,() -> {
            try {
                book.reload();
                refresh();
                changed.run();
            }
            catch (Exception ex) {
                ProductionDesk.error(this,ex);
            }
        }));
        tools.add(button("编辑库存","调整本地余量、库位和预警线",false,() -> {
            Item v = selected();
            if (v != null) {
                edit(v,null,"");
            }
        }));
        tools.add(button("移除","只移除本地记录，不修改飞达",false,this::remove));
        footer.add(tools,BorderLayout.EAST);
        left.add(footer,BorderLayout.SOUTH);
        add(left);
        JPanel right = card(false);
        right.setPreferredSize(new Dimension(258,300));
        JPanel head = panel(new GridLayout(0,1,0,7));
        head.add(label("立创商城",18,true,INK));
        code.putClientProperty("JTextField.placeholderText","选择物料或输入 C 编号");
        head.add(code);
        head.add(search);
        head.add(label("仅发送该编号，不上传项目和库存",12,false,MUTED));
        right.add(head,BorderLayout.NORTH);
        quote.setText("手动查询规格、品牌、库存与阶梯单价。\n\n商城封装名称可能与 PCB 库不同，请核对尺寸和焊盘。");
        quote.setFont(font(14,false));
        quote.setEditable(false);
        quote.setLineWrap(true);
        quote.setWrapStyleWord(true);
        quote.setForeground(INK);
        JScrollPane info = new JScrollPane(quote);
        info.setBorder(null);
        right.add(info);
        JPanel links = panel(new GridLayout(1,2,6,0));
        links.add(sheet);
        links.add(shop);
        sheet.setEnabled(false);
        right.add(links,BorderLayout.SOUTH);
        add(right,BorderLayout.EAST);
        table.getSelectionModel().addListSelectionListener(e -> {
            int i = table.getSelectedRow();
            if (!e.getValueIsAdjusting() && i >= 0 && i < shown.size()) {
                code.setText(shown.get(table.convertRowIndexToModel(i)).id);
            }
        });
        code.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent event) { clearQuote(); }
            public void removeUpdate(javax.swing.event.DocumentEvent event) { clearQuote(); }
            public void changedUpdate(javax.swing.event.DocumentEvent event) { clearQuote(); }
        });
        code.addActionListener(e -> search.doClick());
        refresh();
    }

    private void clearQuote() {
        product = null;
        sheet.setEnabled(false);
        quote.setText("点击「查询立创」获取当前编号的商城信息。");
    }

    private void refresh() {
        List<Object[]> data = new ArrayList<>();
        shown.clear();
        String keyword = filter.getText().strip().toLowerCase(Locale.ROOT);
        int warnings = 0;
        for (Item item : book.items().values()) {
            if (item.low()) {
                warnings++;
            }
            if ((low.isSelected() && !item.low()) || !String.join(" ",item.id,item.value,item.footprint,item.location)
                    .toLowerCase(Locale.ROOT).contains(keyword)) {
                continue;
            }
            shown.add(item);
            data.add(new Object[] {item.id,item.value,item.footprint,item.location,item.count,item.minimum,
                    item.low() ? "需补料" : "充足"});
        }
        ProductionDesk.rows(table,data);
        total.setText("显示 " + shown.size() + " / " + book.items().size() + " 种    ·    预警 " + warnings);
    }

    private void scan() {
        String raw = JOptionPane.showInputDialog(this,"扫码枪输入或粘贴包含立创 C 编号的物料标签");
        if (raw != null) {
            try {
                String id = StockBook.scan(raw);
                edit(book.items().get(id),null,id);
            }
            catch (IllegalArgumentException ex) {
                ProductionDesk.error(this,ex);
            }
        }
    }

    void fromBom(Line line) {
        Item existing = line.item == null ? book.items().get(line.part.code) : line.item;
        edit(existing,line,line.part.code);
    }

    private Item selected() {
        int index = table.getSelectedRow();
        if (index < 0) {
            JOptionPane.showMessageDialog(this,"请先选择一条物料记录。");
            return null;
        }
        return shown.get(table.convertRowIndexToModel(index));
    }

    private void remove() {
        Item item = selected();
        if (item != null && JOptionPane.showConfirmDialog(this,"确认移除 " + item.id + " 的库存记录？",
                "移除物料",JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            try {
                book.change(item.id,null);
                refresh();
                changed.run();
            }
            catch (Exception e) {
                ProductionDesk.error(this,e);
            }
        }
    }

    private void edit(Item item, Line line, String id) {
        String[] labels = {"物料编号","规格 / 型号","PCB 封装","实际库位","现存数量","库存预警线"};
        String[] data = item == null ? new String[] {id,line == null ? "" : line.part.value,
                line == null ? "" : line.part.footprint,"","0","0"} :
                new String[] {item.id,item.value,item.footprint,item.location,""+item.count,""+item.minimum};
        JPanel fields = panel(new GridLayout(0,2,10,8));
        JTextField[] boxes = new JTextField[labels.length];
        for (int i = 0; i < labels.length; i++) {
            fields.add(label(labels[i],14,false,INK));
            boxes[i] = new JTextField(data[i],18);
            boxes[i].getAccessibleContext().setAccessibleName(labels[i]);
            fields.add(boxes[i]);
        }
        boxes[0].setEditable(item == null);
        JPanel form = panel(new BorderLayout(0,14));
        form.add(fields);
        form.add(label("按实物清点填写，不会扣料、绑定飞达或修改取料点。",13,false,MUTED),BorderLayout.SOUTH);
        while (JOptionPane.showConfirmDialog(this,form,item == null ? "新增物料" : "调整物料",
                JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                Item updated = new Item(boxes[0].getText(),boxes[1].getText(),boxes[2].getText(),
                        boxes[3].getText(),Integer.parseInt(boxes[4].getText().strip()),
                        Integer.parseInt(boxes[5].getText().strip()));
                book.change(item == null ? null : item.id,updated);
                filter.setText("");
                low.setSelected(false);
                refresh();
                code.setText(updated.id);
                changed.run();
                return;
            }
            catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this,"数量和预警线必须是非负整数。");
            }
            catch (IllegalArgumentException invalid) {
                ProductionDesk.error(this,invalid);
            }
            catch (Exception io) {
                ProductionDesk.error(this,io);
                return;
            }
        }
    }

    private URI pdf() {
        return product == null ? null : product.datasheet();
    }

    private URI shop() {
        try {
            return URI.create("https://so.szlcsc.com/global.html?k=" + Catalog.id(code.getText()));
        }
        catch (IllegalArgumentException ex) {
            ProductionDesk.error(this,ex);
            return null;
        }
    }

    private void browse(URI uri) {
        if (uri != null) {
            try {
                Desktop.getDesktop().browse(uri);
            }
            catch (Exception ex) {
                quote.setText("请在浏览器中打开\n" + uri);
            }
        }
    }

    private void lookup() {
        String id;
        try {
            id = Catalog.id(code.getText());
        }
        catch (IllegalArgumentException invalid) {
            ProductionDesk.error(this,invalid);
            return;
        }
        clearQuote();
        quote.setText("正在查询 " + id + "…");
        search.setEnabled(false);
        new SwingWorker<Catalog.Product,Void>() {
            @Override protected Catalog.Product doInBackground() throws Exception {
                return Catalog.lookup(id);
            }
            @Override protected void done() {
                search.setEnabled(true);
                if (!id.equalsIgnoreCase(code.getText().strip())) {
                    return;
                }
                try {
                    product = get();
                    quote.setText(product.summary());
                    sheet.setEnabled(pdf() != null);
                }
                catch (Exception ex) {
                    quote.setText("未取得有效的商城资料，请核对编号和网络，或点击「前往商城」。本地库存未变化。");
                }
                quote.setCaretPosition(0);
            }
        }.execute();
    }
}
