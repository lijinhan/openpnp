// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.openpnp.gui.MainFrame;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import org.openpnp.studio.production.ProductionPlan;
import org.openpnp.studio.production.ProductionPlan.Line;
import org.openpnp.studio.production.ProductionPlan.Point;
import org.openpnp.studio.production.StockBook;

/** Local-only modeless planner. No access to drivers, jobs, feeders or machine configuration. */
final class ProductionDesk extends JDialog {
    private final StockBook book;
    private final StockPanel inventory;
    private final JLabel message = label("选择两份文件，或载入内置练习。",13,false,MUTED);
    private final JLabel batch = label("未导入",14,true,GREEN);
    private final JLabel bomName = label("尚未选择",14,false,MUTED);
    private final JLabel cplName = label("尚未选择",14,false,MUTED);
    private final JLabel ready = label("等待核对",18,true,INK);
    private final JLabel detail = label(" ",13,false,MUTED);
    private final JLabel needs = label(" ",16,true,INK);
    private final JTabbedPane tabs = new JTabbedPane();
    private final JSpinner boards = new JSpinner(new SpinnerNumberModel(1,1,10000,1));
    private final JTable demand = table("物料编号","规格","封装","位号","需求","余量","缺口","实际库位","状态");
    private final JTable placements = table("位号","封装","中心 X","中心 Y","转角","面");
    private final JTable findings = table("核对记录");
    private final JComboBox<String> side = new JComboBox<>(new String[]{"顶面","底面"});
    private final PlacementMap map = new PlacementMap();
    private final List<Point> visible = new ArrayList<>();
    private final JCheckBox direction = new JCheckBox("已核对位号、极性、底面镜像、单位、原点与旋转方向");
    private final JCheckBox supply = new JCheckBox("已核对实物、规格、封装、吸嘴与供料位置");
    private final JButton output = button("导出 Reference CSV","另存为原版单板导入器可读的文件",true,() -> export(true));
    private final JButton purchase = button("导出缺料单","按批量导出缺口，不下单",false,() -> export(false));
    private final JButton load = button("开始核对","同时读取 BOM 和坐标文件",true,() -> read(false));
    private final JButton example = button("载入练习","仅演示，不允许导出为生产坐标",false,() -> read(true));
    private final JButton chooseBom = button("选择 BOM","选择物料清单 CSV",false,() -> choose(true));
    private final JButton chooseCpl = button("选择坐标文件","选择坐标 CSV",false,() -> choose(false));
    private Path bom, cpl;
    private ProductionPlan plan;
    private List<Line> lines = List.of();
    private boolean sample;
    private int lastPage;

    ProductionDesk(MainFrame owner, StockBook book, Runnable change) {
        super(owner,"生产工作台 · LumenPnP Studio",false);
        this.book = book;
        inventory = new StockPanel(book,() -> {
            change.run();
            if (plan != null) {
                reconcile();
            }
        });
        JPanel root = new JPanel(new BorderLayout(0,15));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(19,23,14,23));
        JPanel heading = panel(new BorderLayout(10,0));
        heading.add(label("生产工作台",24,true,INK));
        heading.add(batch,BorderLayout.EAST);
        root.add(heading,BorderLayout.NORTH);
        StudioTabs.apply(tabs);
        tabs.addTab("01   导入文件",inputs());
        tabs.addTab("02   物料核对",materials());
        tabs.addTab("03   贴装预览",preview());
        tabs.addTab("04   生产检查",check(owner));
        tabs.addTab("物料库",inventory);
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedIndex() < 4) {
                lastPage = tabs.getSelectedIndex();
            }
            if (tabs.getSelectedIndex() == 4) {
                notice("本地库存独立保存。修改后会重新计算当前项目的需求和缺口。",false);
            }
            else if (plan != null) {
                notice(sample ? "练习数据 · 不可作为生产坐标。手动修改物料库会真实保存。"
                        : "仅编制备料和单板坐标，不会覆盖任务、下发动作或改写飞达。",false);
            }
            else {
                notice("选择两份文件，或载入内置练习。",false);
            }
        });
        root.add(tabs);
        root.add(message,BorderLayout.SOUTH);
        setContentPane(root);
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        setSize(Math.min(1120,screen.width-28),Math.min(720,screen.height-65));
        setMinimumSize(new Dimension(900,570));
        setLocationRelativeTo(owner);
        reset();
    }

    void showPage(boolean library) {
        tabs.setSelectedIndex(library ? 4 : lastPage);
        setVisible(true);
        toFront();
    }

    private static final class PlanningTable extends DefaultTableModel {
        PlanningTable(String[] header) {
            super(header,0);
        }
        @Override public boolean isCellEditable(int row, int col) {
            return false;
        }
        @Override public Class<?> getColumnClass(int column) {
            return getRowCount() == 0 ? Object.class : getValueAt(0,column).getClass();
        }
        void replaceRows(List<Object[]> data) {
            dataVector.clear();
            for (Object[] row : data) {
                dataVector.add(convertToVector(row));
            }
            fireTableDataChanged();
        }
    }

    static JTable table(String... header) {
        JTable t = new JTable(new PlanningTable(header)) {
            @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                int row = rowAtPoint(e.getPoint()), col = columnAtPoint(e.getPoint());
                return row < 0 || col < 0 ? null : String.valueOf(getValueAt(row,col));
            }
        };
        t.setRowHeight(34);
        t.setFont(font(13,false));
        t.getTableHeader().setFont(font(13,true));
        t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setShowVerticalLines(false);
        t.setFillsViewportHeight(true);
        t.setAutoCreateRowSorter(true);
        return t;
    }

    static void rows(JTable table, List<Object[]> data) {
        table.clearSelection();
        ((PlanningTable)table.getModel()).replaceRows(data);
    }

    static void error(Component owner, Throwable e) {
        String message = e.getMessage();
        JLabel text = label("操作未完成，请核对文件与输入。",14,false,INK);
        text.putClientProperty("html.disable",true);
        if (message != null && !message.isBlank()) {
            text.setText(message);
        }
        JOptionPane.showMessageDialog(owner,text,"请检查",JOptionPane.WARNING_MESSAGE);
    }

    private void notice(String s, boolean failed) {
        message.setForeground(failed ? new Color(0xA34117) : MUTED);
        message.setText(s);
        message.setToolTipText(s);
    }

    private JPanel fileBox(String title,String subtitle,JLabel name,JButton choose) {
        JPanel card = card(false);
        card.add(label(title,19,true,INK),BorderLayout.NORTH);
        name.putClientProperty("html.disable",true);
        JPanel mid = panel(new GridLayout(2,1,0,4));
        mid.add(label(subtitle,13,false,MUTED));
        mid.add(name);
        card.add(mid);
        card.add(choose,BorderLayout.SOUTH);
        return card;
    }

    private JPanel inputs() {
        JPanel screen = panel(new BorderLayout(0,13));
        JPanel intro = card(true);
        intro.add(label("准备一次新贴装",22,true,INK),BorderLayout.NORTH);
        intro.add(label("导入同一版本的单板 BOM 和坐标表。坐标保留设计原点，板数只影响备料。",14,false,INK));
        screen.add(intro,BorderLayout.NORTH);
        JPanel pair = panel(new GridLayout(1,2,14,0));
        pair.add(fileBox("物料清单","位号、封装、规格或物料编号",bomName,chooseBom));
        pair.add(fileBox("贴装坐标","位号、中心 X / Y、层、转角（度）",cplName,chooseCpl));
        screen.add(pair);
        JPanel bottom = card(false);
        bottom.add(label("支持立创 EDA、KiCad 的 CSV。无单位按毫米读取，mil 请明确标注。",13,false,MUTED),BorderLayout.NORTH);
        JPanel actions = row(8);
        actions.add(label("计划板数",14,true,INK));
        actions.add(boards);
        actions.add(example);
        actions.add(load);
        JFormattedTextField editor = ((JSpinner.DefaultEditor)boards.getEditor()).getTextField();
        editor.setFocusLostBehavior(JFormattedTextField.COMMIT_OR_REVERT);
        boards.addChangeListener(e -> {
            if (plan != null) {
                reconcile();
            }
        });
        bottom.add(actions);
        screen.add(bottom,BorderLayout.SOUTH);
        return screen;
    }

    private JPanel materials() {
        JPanel area = card(false);
        area.add(needs,BorderLayout.NORTH);
        demand.getColumnModel().getColumn(8).setPreferredWidth(130);
        for (int i = 4; i <= 6; i++) {
            demand.getColumnModel().getColumn(i).setPreferredWidth(42);
        }
        area.add(new JScrollPane(demand));
        JPanel tools = row(5);
        tools.add(button("录入或调整库存","按选中行预填，清点后保存",false,() -> {
            int i = demand.getSelectedRow();
            if (i < 0) {
                notice("请先选中一行物料。",true);
                return;
            }
            inventory.fromBom(lines.get(demand.convertRowIndexToModel(i)));
        }));
        tools.add(purchase);
        tools.add(button("查看贴装位置","核对顶面和底面",true,() -> tabs.setSelectedIndex(2)));
        area.add(tools,BorderLayout.SOUTH);
        return area;
    }

    private JPanel preview() {
        JPanel area = card(false);
        JPanel head = row(8);
        head.add(label("单板位号",17,true,INK));
        head.add(side);
        head.add(label("按原始板坐标绘制 · 未镜像 · 单位 mm / ° · 标记不代表实际尺寸",13,false,MUTED));
        area.add(head,BorderLayout.NORTH);
        JPanel split = panel(new GridLayout(1,2,14,0));
        split.add(map);
        split.add(new JScrollPane(placements));
        area.add(split);
        side.addActionListener(e -> updatePreview());
        placements.getSelectionModel().addListSelectionListener(e -> {
            int row = placements.getSelectedRow();
            if (!e.getValueIsAdjusting() && row >= 0) {
                map.display(visible,layer(),visible.get(placements.convertRowIndexToModel(row)));
            }
        });
        JPanel controls = panel(new BorderLayout());
        controls.add(label("白线表示设计转角。请按实际板面核对基准和方向，不可用于判断行程或碰撞。",13,false,MUTED));
        controls.add(button("查看生产检查","检查冲突与人工核对项",true,() -> tabs.setSelectedIndex(3)),BorderLayout.EAST);
        area.add(controls,BorderLayout.SOUTH);
        return area;
    }

    private String layer() {
        return side.getSelectedIndex() == 0 ? "Top" : "Bottom";
    }

    private void updatePreview() {
        List<Object[]> data = new ArrayList<>();
        placements.clearSelection();
        visible.clear();
        if (plan != null) {
            for (Point p : plan.points()) {
                if (layer().equals(p.side)) {
                    visible.add(p);
                    data.add(new Object[] {p.ref,p.demand.footprint,p.x,p.y,p.angle,side.getSelectedItem()});
                }
            }
        }
        rows(placements,data);
        map.display(visible,layer(),null);
        if (!visible.isEmpty()) {
            placements.setRowSelectionInterval(0,0);
        }
    }

    private JPanel check(MainFrame owner) {
        JPanel area = card(false);
        JPanel title = panel(new GridLayout(2,1,0,5));
        title.add(ready);
        title.add(detail);
        area.add(title,BorderLayout.NORTH);
        area.add(new JScrollPane(findings));
        JPanel controls = panel(new BorderLayout(12,0));
        JPanel guards = panel(new GridLayout(2,1,0,3));
        direction.addActionListener(e -> enableOutput());
        supply.addActionListener(e -> enableOutput());
        guards.add(direction);
        guards.add(supply);
        controls.add(guards);
        JPanel transfer = row(5);
        transfer.add(output);
        transfer.add(button("前往单板","仅切换到原版单板页，不自动导入",false,() -> {
            int index = owner.getTabs().indexOfComponent(owner.getBoardsTab());
            if (index < 0 || !owner.getTabs().isEnabledAt(index)
                    || !"Stopped".equals(owner.getJobTab().getJobRunState())) {
                notice("请在任务停止且单板页可用时切换。",true);
                return;
            }
            owner.getTabs().setSelectedIndex(index);
            setVisible(false);
        }));
        controls.add(transfer,BorderLayout.EAST);
        area.add(controls,BorderLayout.SOUTH);
        return area;
    }

    private void choose(boolean selectBom) {
        JFileChooser picker = new JFileChooser();
        picker.setFileFilter(new FileNameExtensionFilter("带表头的表格文件","csv","tsv","txt"));
        if (picker.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            setFile(selectBom,picker.getSelectedFile().toPath());
        }
    }

    void setFile(boolean selectBom, Path file) {
        reset();
        if (selectBom) {
            bom = file;
        }
        else {
            cpl = file;
        }
        JLabel target = selectBom ? bomName : cplName;
        target.setText(file.getFileName().toString());
        target.setToolTipText(file.toString());
        load.setEnabled(bom != null && cpl != null);
    }

    private void reset() {
        plan = null;
        batch.setText("未导入");
        for (int i = 1; i <= 3; i++) {
            tabs.setEnabledAt(i,false);
        }
        output.setEnabled(false);
        load.setEnabled(bom != null && cpl != null);
        notice("请选择相同版本的单板文件，再开始核对。",false);
    }

    private void read(boolean demo) {
        reset();
        try {
            boards.commitEdit();
        }
        catch (java.text.ParseException invalid) {
            notice("请填写 1 至 10000 的整数板数。",true);
            return;
        }
        notice("正在检查表格、位号与坐标…",false);
        chooseBom.setEnabled(false);
        chooseCpl.setEnabled(false);
        load.setEnabled(false);
        example.setEnabled(false);
        new SwingWorker<ProductionPlan,Void>() {
            @Override protected ProductionPlan doInBackground() throws Exception {
                return demo ? ProductionPlan.example() : ProductionPlan.read(bom,cpl);
            }
            @Override protected void done() {
                chooseBom.setEnabled(true);
                chooseCpl.setEnabled(true);
                example.setEnabled(true);
                load.setEnabled(bom != null && cpl != null);
                try {
                    plan = get();
                    sample = demo;
                    reconcile();
                    side.setSelectedIndex(plan.points().stream().anyMatch(p -> p.side.equals("Top")) ? 0 : 1);
                    for (int i = 1; i <= 3; i++) {
                        tabs.setEnabledAt(i,true);
                    }
                    tabs.setSelectedIndex(plan.errors() == 0 ? 1 : 3);
                }
                catch (Exception e) {
                    reset();
                    error(ProductionDesk.this,e.getCause() == null ? e : e.getCause());
                }
            }
        }.execute();
    }

    private int count() {
        return (Integer)boards.getValue();
    }

    private void reconcile() {
        lines = plan.match(book.items(),count());
        List<Object[]> materials = new ArrayList<>(), checks = new ArrayList<>();
        direction.setSelected(false);
        supply.setSelected(false);
        int missing = 0, blocked = 0;
        for (String s : plan.findings()) {
            checks.add(new Object[] {s});
        }
        for (Line line : lines) {
            String id = line.item == null ? line.part.code : line.item.id;
            materials.add(new Object[] {id,line.part.value,line.part.footprint,String.join(", ",line.part.refs),
                    line.need,line.item == null ? 0 : line.item.count,line.shortage,
                    line.item == null ? "—" : line.item.location,line.status});
            if (line.shortage > 0) {
                missing++;
            }
            if (line.item == null || line.item.location.isBlank() || line.shortage > 0) {
                blocked++;
                checks.add(new Object[] {"备料  ·  " + id + "  " + line.part.value + "   " + line.status + "   缺口 " + line.shortage});
            }
            if (line.item != null && (line.part.code.isEmpty() || !line.item.value.equals(line.part.value))) {
                checks.add(new Object[] {"核对  ·  " + id + "    清单 " + line.part.value + "    物料库 " + line.item.value});
            }
        }
        rows(demand,materials);
        rows(findings,checks);
        batch.setText((sample ? "练习  ·  " : "单板  ·  ") + count() + " 块    /    "
                + plan.points().size() + " 个贴片位号    /    " + plan.manualCount() + " 个人工位号");
        needs.setText(lines.size() + " 种物料     ·     " + missing + " 种有缺口     ·     " + blocked + " 种待备料");
        ready.setText("文件阻断 " + plan.errors() + " 项     /     待备料 " + blocked + " 种");
        ready.setForeground(blocked+plan.errors() == 0 ? GREEN : new Color(0xA34117));
        detail.setText(sample ? "练习禁止导出生产坐标。可返回导入页选择自己的文件。"
                : "导出单板坐标后，请在原版单板页面导入并验证元件、基准和首件。此处不校准、不启动机器。");
        purchase.setEnabled(!sample && plan.errors() == 0 && missing > 0);
        supply.setEnabled(!sample && blocked+plan.errors() == 0);
        direction.setEnabled(supply.isEnabled());
        enableOutput();
    }

    private void enableOutput() {
        output.setEnabled(!sample && supply.isEnabled() && supply.isSelected() && direction.isSelected());
    }

    private void export(boolean reference) {
        JFileChooser file = new JFileChooser();
        file.setSelectedFile(new java.io.File(reference ? "board-reference.csv" : "shortages.csv"));
        if (file.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path target = file.getSelectedFile().toPath();
        try {
            if (!target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
                throw new IllegalArgumentException("请使用 .csv 后缀。");
            }
            try {
                plan.verifyInputs();
                book.verify();
            }
            catch (java.io.IOException stale) {
                reconcile();
                throw stale;
            }
            byte[] data = reference ? plan.referenceCsv(book.items(),count(),supply.isSelected() && direction.isSelected())
                    : plan.shopping(book.items(),count());
            Files.write(target,data,StandardOpenOption.CREATE_NEW);
            notice(reference ? "已导出。请在「单板」中使用 Reference CSV 导入，逐项核对元件、基准与方向。"
                    : "已导出缺料单，请在采购前核对规格与数量。",false);
        }
        catch (java.nio.file.FileAlreadyExistsException exists) {
            notice("文件已存在。为保留原文件，请换一个名称。",true);
        }
        catch (Exception ex) {
            error(this,ex);
        }
    }
}
