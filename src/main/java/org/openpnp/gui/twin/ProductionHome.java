// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.HierarchyEvent;
import java.nio.file.Path;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.openpnp.gui.MainFrame;
import org.openpnp.studio.production.StockBook;

/** A compact home inside the existing 3D page. Planning UI is created on first use. */
final class ProductionHome extends JPanel {
    private final JLabel machine = label("—",15,true,INK);
    private final JLabel task = label("—",15,true,INK);
    private final JLabel stock = label("读取中",15,true,INK);
    private final MainFrame frame;
    private final Path directory;
    private StockBook book;
    private ProductionDesk desk;
    private PickDesk assistant;
    private String failure;
    private final JButton inventory = button("物料库","查看本地库存与商城资料",false,() -> open(true));
    private final JButton wizard = button("生产向导","导入 BOM 和坐标，检查用料与贴装方向",true,() -> open(false));

    ProductionHome(MainFrame frame, Path directory) {
        super(new BorderLayout(8,0));
        this.frame = frame;
        this.directory = directory;
        setOpaque(false);
        JPanel summary = panel(new GridLayout(1,3,7,0));
        summary.add(metric("设备",machine,true));
        summary.add(metric("当前任务",task,false));
        summary.add(metric("库存预警",stock,false));
        add(summary);
        JPanel actions = panel(new GridLayout(3,1,0,3));
        actions.add(wizard);
        actions.add(inventory);
        actions.add(button("智能取料","分析相机新帧或回放记录，不移动机器",false,() -> {
            if (assistant == null) {
                assistant = new PickDesk(frame);
            }
            assistant.setVisible(true);
            assistant.toFront();
        }));
        add(actions,BorderLayout.EAST);
        Timer timer = new Timer(1000,e -> refresh());
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (isShowing()) {
                    refresh();
                    timer.start();
                }
                else {
                    timer.stop();
                }
            }
        });
        load();
    }

    private static JPanel metric(String title, JLabel info, boolean accent) {
        JPanel view = card(accent);
        view.setBorder(new EmptyBorder(8,13,11,8));
        view.add(label(title,12,false,MUTED),BorderLayout.NORTH);
        view.add(info);
        info.putClientProperty("html.disable",true);
        return view;
    }

    private void refresh() {
        var job = frame.getJobTab().getJob();
        var device = org.openpnp.model.Configuration.get().getMachine();
        machine.setText(!device.isEnabled() ? "未启用" : device.isBusy() ? "设备忙" : "已启用");
        String name = job == null || job.getFile() == null ? "未命名" : job.getFile().getName();
        String state;
        switch (frame.getJobTab().getJobRunState()) {
            case "Stopped": state = "已停止";
                break;
            case "Running": state = "运行中";
                break;
            case "Paused": state = "已暂停";
                break;
            case "Pausing": state = "暂停中";
                break;
            case "Stopping": state = "停止中";
                break;
            default: state = "未知";
                break;
        }
        task.setText("未命名".equals(name) ? state : state + " · " + name);
        task.setToolTipText(state + " · " + name + "  " + frame.studioProgress());
    }

    private void load() {
        inventory.setEnabled(false);
        wizard.setEnabled(false);
        new SwingWorker<StockBook,Void>() {
            @Override protected StockBook doInBackground() throws Exception {
                return new StockBook(directory);
            }
            @Override protected void done() {
                try {
                    book = get();
                    failure = null;
                    updateStock();
                }
                catch (Exception ex) {
                    failure = "物料库无法读取，请检查目录权限和 studio-stock-v1.tsv。点击后重试。";
                    stock.setText("读取失败");
                    stock.setToolTipText(failure);
                }
                inventory.setEnabled(true);
                wizard.setEnabled(true);
            }
        }.execute();
    }

    private void updateStock() {
        int total = book.items().size();
        long low = book.items().values().stream().filter(StockBook.Item::low).count();
        stock.setText(total == 0 ? "待建库" : low + " / " + total + " 种");
        stock.setForeground(low > 0 ? new java.awt.Color(0xA34117) : INK);
        stock.setToolTipText("余量不高于预警线的物料种数 / 总种数");
    }

    private void open(boolean library) {
        if (failure != null) {
            JOptionPane.showMessageDialog(frame,failure,"读取失败",JOptionPane.WARNING_MESSAGE);
            load();
            return;
        }
        if (desk == null) {
            desk = new ProductionDesk(frame,book,this::updateStock);
        }
        desk.showPage(library);
    }
}
