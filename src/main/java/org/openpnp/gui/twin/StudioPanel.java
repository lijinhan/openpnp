// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;

import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.openpnp.gui.twin.MachineScene.Bin;

/** Completely read-only connection to the machine. All edits are visual annotations. */
public final class StudioPanel extends JPanel {
    public interface Observer {
        Reading latest();
        double[] crosshair();
        default long session() {
            return 0;
        }
    }

    public static final class Reading {
        public final String title, detail;
        private final double[] axes;
        public Reading(String title, String detail, double... axes) {
            this.title = title;
            this.detail = detail;
            this.axes = axes.length == 5 && Arrays.stream(axes).allMatch(Double::isFinite) ? axes.clone() : null;
        }
    }

    final MachineScene scene = new MachineScene();
    final List<Bin> items = new ArrayList<>();
    final DefaultListModel<String> titles = new DefaultListModel<>();
    final JList<String> list = new JList<>(titles);
    final JLabel status = label("位置未知",21,true,INK);
    final JLabel detail = label("等待有效回报",12,false,INK);
    final JLabel message = label(" ",12,false,GREEN);
    final JLabel[] values = new JLabel[5];
    final JButton add, edit, remove, center, edge, save, load;
    final JComboBox<String> shape = new JComboBox<>(new String[]{"矩形料盒","圆形料盒","分格料盘","电路板"});
    final JTextField[] fields = new JTextField[7];
    private static final String[] SHAPES = {"rect","round","tray","pcb"};
    private final CardLayout cards = new CardLayout();
    final JPanel side = panel(cards);
    private final JLabel editTitle = label("添加物件",17,true,INK);
    private final Observer observer;
    private final Path layoutFile;
    private final Timer poll;
    private double[] previous;
    private long centerSession;
    private String taughtX, taughtY;
    private StudioProfile profile = new StudioProfile();
    final JLabel calibration = label("校准信息待核对", 12, false, MUTED);
    private final JSpinner columns = new JSpinner(new SpinnerNumberModel(3, 1, 12, 1));
    private final JSpinner rows = new JSpinner(new SpinnerNumberModel(2, 1, 12, 1));
    private int editing = -1;
    private boolean dirty;
    long layoutRevision;

    boolean editingLayout() {
        return editTitle.getParent().isVisible();
    }

    private boolean showObjects;
    final JPanel main = panel(new BorderLayout(0,12));
    private final JLabel mode = label("只读监看",13,true,GREEN);
    final JButton switchView;
    private final boolean live;
    private final JPanel brand = row(8);
    private final JPanel nav = row(6);
    private final JLabel product = label("LumenPnP",21,true,INK);
    private final JLabel version = label(" /  4.1",14,false,MUTED);

    public StudioPanel(Observer observer, Path layoutFile, JButton previewAction) {
        super(new BorderLayout(0,12));
        this.observer = observer;
        live = previewAction==null;
        switchView=button("物件","在整机视图和台面物件之间切换",false,() -> {
            showObjects=!showObjects;
            revalidate();
            repaint();
        });
        switchView.setVisible(false);
        this.layoutFile = layoutFile;
        setBackground(BG);
        setBorder(new EmptyBorder(16,18,12,18));
        setPreferredSize(new Dimension(960,660));
        JPanel top = panel(new BorderLayout(6,0));
        brand.add(new Opal());
        brand.add(product);
        brand.add(version);
        top.add(brand,BorderLayout.WEST);
        if (previewAction != null) {
            nav.add(label("离线演示",13,true,new Color(0x9E4626)));
            nav.add(previewAction);
        }
        else {
            nav.add(mode);
            nav.add(switchView);
        }
        nav.add(button("复位视角","仅重置视角，不会移动设备",false,scene::resetView));
        top.add(nav,BorderLayout.EAST);
        add(top,BorderLayout.NORTH);
        JPanel body = panel(new BorderLayout(12,0));

        JPanel view = card(false);
        JPanel heading = panel(new BorderLayout());
        JLabel model = label(CadAssembly.INSTANCE == null ? "参考简模" : "整机视图",17,true,INK);
        model.setToolTipText(CadAssembly.INSTANCE == null ? "简化参考模型，仅供示意"
                : "原厂 v4.1.0 总装 · CAD 轻量模型 · 不用于碰撞检测");
        heading.add(model, BorderLayout.WEST);
        JPanel views=row(4);
        views.add(button("设备核对","只读检查驱动、相机、双吸嘴与校准片",false,() ->
                JOptionPane.showMessageDialog(this,new ProfileCheckPanel(profile),
                        "设备核对 · 只读",JOptionPane.PLAIN_MESSAGE)));
        views.add(button("俯视","查看料盒在台面上的分布",false,() -> scene.setView(0,89,1)));
        views.add(button("斜视","恢复立体视角",false,scene::resetView));
        heading.add(views,BorderLayout.EAST);
        view.add(heading,BorderLayout.NORTH);
        view.add(scene,BorderLayout.CENTER);
        JPanel hint=panel(new GridLayout(2,1,0,3));
        hint.add(calibration);
        hint.add(label("拖动旋转 · Shift 拖动平移 · 滚轮缩放 · 标注不控制设备",12,false,MUTED));
        view.add(hint,BorderLayout.SOUTH);
        main.add(view,BorderLayout.CENTER);

        JPanel axes = card(false);
        axes.add(label("控制轴位置     /     mm · °",13,true,MUTED),BorderLayout.NORTH);
        JPanel metrics = panel(new GridLayout(1,5,6,0));
        for (int i=0;i<5;i++) {
            JPanel cell=panel(new BorderLayout(0,1));
            cell.add(label(String.valueOf("XYZAB".charAt(i)),12,false,MUTED),BorderLayout.NORTH);
            values[i]=label("—",17,true,INK);
            cell.add(values[i],BorderLayout.CENTER);
            metrics.add(cell);
        }
        axes.add(metrics,BorderLayout.CENTER);
        main.add(axes,BorderLayout.SOUTH);
        body.add(main,BorderLayout.CENTER);
        side.setPreferredSize(new Dimension(292,440));
        JPanel normal=panel(new BorderLayout(0,12));
        JPanel summary=card(true);
        summary.add(label(previewAction == null ? "设备位置    /    控制器回报" : "演示数据    /    未连接设备",12,false,INK),BorderLayout.NORTH);
        summary.add(status,BorderLayout.CENTER);
        summary.add(detail,BorderLayout.SOUTH);
        normal.add(summary,BorderLayout.NORTH);
        JPanel layout=card(false);
        JPanel caption=panel(new BorderLayout());
        caption.add(label("台面物件",16,true,INK),BorderLayout.WEST);
        add=button("＋ 添加","添加局部的料盒或电路板模型",true,() -> begin(-1));
        caption.add(add,BorderLayout.EAST);
        layout.add(caption,BorderLayout.NORTH);
        list.setFont(font(13,false));
        list.setFixedCellHeight(50);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectionBackground(new Color(0xE9F4F2));
        list.setSelectionForeground(GREEN);
        list.setForeground(INK);
        list.setBackground(Color.WHITE);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object name,int i,boolean selected,boolean focus) {
                JLabel item=(JLabel)super.getListCellRendererComponent(l,name,i,selected,focus);
                item.setBorder(new EmptyBorder(3,8,3,5));
                if (i>=0 && i<items.size()) {
                    Bin b=items.get(i);
                    int n=Arrays.asList(SHAPES).indexOf(b.shape);
                    String safe=b.name.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
                    item.setText("<html><b>"+safe+"</b><br/><font color='#657181'>"
                            +shape.getItemAt(n)+"   ·   "+dec(b.width)+" × "+dec(b.depth)+" mm</font></html>");
                }
                return item;
            }
        });
        JScrollPane scroll=new JScrollPane(list);
        scroll.setBorder(null);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(230,100));
        JPanel collection=panel(new BorderLayout(0,6));
        collection.add(scroll,BorderLayout.CENTER);
        collection.add(label("仅保存物件布局，不保存机头位置",12,false,MUTED),BorderLayout.SOUTH);
        layout.add(collection,BorderLayout.CENTER);
        JPanel controls=panel(new GridLayout(2,2,7,7));
        edit=button("编辑物件","修改外形、尺寸或位置",false,() -> begin(list.getSelectedIndex()));
        remove=button("移除物件","从当前视图移除，可重新载入已保存的布局",false,() -> {
            int index=list.getSelectedIndex();
            if (index>=0) {
                items.remove(index);
                refresh(Math.min(index,items.size()-1),true);
            }
        });
        save=button("保存布局","单独保存模型布局，不写入机器配置",true,this::saveLayout);
        load=button("载入布局","载入上次保存的物件，使用前请核对实物位置",false,this::loadLayout);
        controls.add(edit);
        controls.add(remove);
        controls.add(load);
        controls.add(save);
        layout.add(controls,BorderLayout.SOUTH);
        normal.add(layout,BorderLayout.CENTER);
        side.add(normal,"list");
        JPanel form=card(false);
        form.add(editTitle,BorderLayout.NORTH);
        JPanel input=panel(new GridLayout(0,1,0,4));
        shape.setFont(font(13,false));
        input.add(field("外形",shape));
        String[] names={"名称","中心 X","中心 Y","长度 / 直径","宽度","高度","转角 °"};
        for (int i=0;i<fields.length;i++) {
            fields[i]=new JTextField();
            fields[i].setFont(font(13,false));
            fields[i].getAccessibleContext().setAccessibleName(names[i]);
            input.add(field(names[i],fields[i]));
        }
        JPanel grid=panel(new GridLayout(1,2,6,0));
        columns.getAccessibleContext().setAccessibleName("分格列数");
        rows.getAccessibleContext().setAccessibleName("分格行数");
        grid.add(columns);
        grid.add(rows);
        JPanel gridField=field("列数 / 行数",grid);
        gridField.setVisible(false);
        input.add(gridField);
        shape.addActionListener(e -> {
            fields[4].setEnabled(shape.getSelectedIndex()!=1);
            gridField.setVisible(shape.getSelectedIndex()==2);
            input.revalidate();
        });
        center=button("取中心","将机头相机十字线对准中心后读取已确认坐标",false,() -> teach(false));
        edge=button("取右边中点","用第二点计算长度和转角，宽度与高度手填",false,() -> teach(true));
        JPanel teachActions=panel(new GridLayout(1,2,5,0));
        teachActions.add(center);
        teachActions.add(edge);
        input.add(teachActions);
        input.add(label("位置未知时仅支持手动输入，单位 mm。",12,false,MUTED));
        form.add(input,BorderLayout.CENTER);
        JPanel apply=panel(new GridLayout(1,2,6,0));
        apply.add(button("取消","放弃本次编辑",false,() -> {
            cards.show(side,"list");
            notice(dirty?"布局尚未保存。":" ",false);
        }));
        apply.add(button("应用外形","只更新虚拟布局，不改变取料参数",true,this::apply));
        form.add(apply,BorderLayout.SOUTH);
        side.add(form,"edit");
        body.add(side,BorderLayout.EAST);
        add(body,BorderLayout.CENTER);
        add(message,BorderLayout.SOUTH);
        list.addListSelectionListener(e -> buttons());
        refresh(-1,false);
        poll=new Timer(100,e -> updateReading());
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED)!=0) {
                if (isShowing()) {
                    updateReading();
                    poll.start();
                }
                else {
                    poll.stop();
                    mode.setText("位置未知");
                    mode.setForeground(new Color(0x9E4626));
                    hidePose();
                }
            }
        });
        updateReading();
    }

    /** Keep the position warning visible even when the camera split leaves a narrow viewport. */
    @Override public void doLayout() {
        boolean narrow = live && getWidth()<790;
        switchView.setVisible(narrow);
        switchView.setText(showObjects ? "视图" : "物件");
        // Shrink branding before it could obscure the status or object controls.
        int space = getWidth()-getInsets().left-getInsets().right-nav.getPreferredSize().width-6;
        int productWidth = 60 + product.getPreferredSize().width;
        product.setVisible(space >= productWidth);
        version.setVisible(space >= productWidth + 8 + version.getPreferredSize().width);
        brand.setVisible(space >= 52);
        side.setVisible(!narrow || showObjects);
        main.setVisible(!narrow || !showObjects);
        int width = narrow ? Math.max(270, getWidth()-getInsets().left-getInsets().right) : 292;
        if (side.getPreferredSize().width!=width) {
            side.setPreferredSize(new Dimension(width,440));
        }
        super.doLayout();
    }

    void setProfile(StudioProfile next) {
        profile=next;
        calibration.setText(next.calibration());
        calibration.setToolTipText(next.calibration());
    }

    public void setCalibration(double[] bottom,double[] primary,double[] secondary) {
        scene.setCalibration(bottom,primary,secondary);
    }

    private JPanel field(String text,JComponent c) {
        JPanel p=panel(new BorderLayout(8,0));
        JLabel l=label(text,13,false,MUTED);
        l.setPreferredSize(new Dimension(78,20));
        l.setLabelFor(c);
        p.add(l,BorderLayout.WEST);
        p.add(c,BorderLayout.CENTER);
        return p;
    }

    private static String dec(double v) {
        return String.format(Locale.ROOT,"%.2f",v);
    }

    private static String number(double v) {
        return Double.toString(Math.rint(v*10000)/10000);
    }

    private void notice(String text,boolean error) {
        message.setText(text);
        message.setToolTipText(text);
        message.setForeground(error ? new Color(0xAA3D24) : GREEN);
    }

    private void buttons() {
        boolean selected=list.getSelectedIndex()>=0;
        edit.setEnabled(selected);
        remove.setEnabled(selected);
        add.setEnabled(items.size()<TrayLayout.LIMIT);
        save.setEnabled(dirty);
        load.setEnabled(Files.isRegularFile(layoutFile));
    }

    void refresh(int selected,boolean modified) {
        layoutRevision++;
        titles.clear();
        for (Bin b:items) {
            titles.addElement(b.name);
        }
        if (selected>=0) {
            list.setSelectedIndex(selected);
            list.ensureIndexIsVisible(selected);
        }
        scene.setBins(new ArrayList<>(items));
        dirty=modified;
        buttons();
        cards.show(side,"list");
        notice(dirty?"布局已更改，尚未保存。":items.isEmpty()?"点击“添加”创建料盒或电路板。":"请核对实际物件位置。",false);
    }

    void begin(int index) {
        editing=index;
        taughtX=null;
        taughtY=null;
        Bin b=index<0?TrayLayout.bin("料盒 "+(items.size()+1),"rect",215,210,60,35,6,0):items.get(index);
        editTitle.setText(index<0?"添加台面物件":"编辑台面物件");
        shape.setSelectedIndex(Arrays.asList(SHAPES).indexOf(b.shape));
        columns.setValue(index < 0 ? 3 : b.columns);
        rows.setValue(index < 0 ? 2 : b.rows);
        fields[0].setText(b.name);
        double[] v={b.cx,b.cy,b.width,b.depth,b.height,b.rotation};
        for (int i=0;i<v.length;i++) {
            fields[i+1].setText(number(v[i]));
        }
        if (index<0) {
            fields[1].setText("");
            fields[2].setText("");
        }
        cards.show(side,"edit");
        notice("先取中心，再取右边中点。手动输入也可，仅用于显示。",false);
    }

    private double value(int index) {
        return Double.parseDouble(fields[index].getText().strip());
    }

    void teach(boolean second) {
        try {
            long session=observer.session();
            double[] p=observer.crosshair();
            if (p==null || p.length<2 || !Double.isFinite(p[0]) || !Double.isFinite(p[1])
                    || p[0]<0 || p[0]>433 || p[1]<0 || p[1]>487 || session!=observer.session()) {
                notice("相机位置未确认，无法取点。请核对回零和坐标回报。",true);
                return;
            }
            if (second) {
                if (session!=centerSession || !fields[1].getText().equals(taughtX)
                        || !fields[2].getText().equals(taughtY)) {
                    notice("中心已改变或设备会话已切换，请重新取中心。",true);
                    return;
                }
                double[] size=TrayLayout.edge(value(1),value(2),p[0],p[1]);
                fields[3].setText(number(size[0]));
                fields[6].setText(number(size[1]));
            }
            else {
                fields[1].setText(number(p[0]));
                fields[2].setText(number(p[1]));
                taughtX=fields[1].getText();
                taughtY=fields[2].getText();
                centerSession=session;
            }
            notice(second?"已计算长度和转角。":"已记录中心，请核对相机十字线位置。",false);
        }
        catch (NumberFormatException ex) {
            notice("请先记录有效的中心坐标。",true);
        }
        catch (IllegalArgumentException ex) {
            notice(ex.getMessage(),true);
        }
    }

    void apply() {
        try {
            Bin result=TrayLayout.bin(fields[0].getText(),SHAPES[shape.getSelectedIndex()],value(1),value(2),
                    value(3),shape.getSelectedIndex()==1 ? value(3):value(4),value(5),value(6));
            if (shape.getSelectedIndex()==2) {
                columns.commitEdit();
                rows.commitEdit();
                result=result.withGrid((Integer)columns.getValue(), (Integer)rows.getValue());
            }
            if (editing<0) {
                items.add(result);
                editing=items.size()-1;
            }
            else {
                items.set(editing,result);
            }
            refresh(editing,true);
        }
        catch (NumberFormatException | java.text.ParseException ex) {
            notice("请填写完整的数字坐标、尺寸和角度。",true);
        }
        catch (IllegalArgumentException ex) {
            notice(ex.getMessage(),true);
        }
    }

    private boolean confirm(String msg) {
        return JOptionPane.showConfirmDialog(this,msg,"布局确认",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION;
    }

    void saveLayout() {
        try {
            if (Files.exists(layoutFile) && !confirm("要用当前物件覆盖上次保存的布局吗？")) {
                return;
            }
            writeLayout();
        }
        catch (Exception ex) {
            notice("保存失败，请检查目录权限。",true);
        }
    }

    void writeLayout() throws java.io.IOException {
        TrayLayout.write(layoutFile,items);
        layoutRevision++;
        dirty=false;
        buttons();
        notice("已保存虚拟布局。机器配置和取料点保持不变。",false);
    }

    void loadLayout() {
        try {
            if (dirty && !confirm("要放弃未保存的修改并载入上次布局吗？")) {
                return;
            }
            List<Bin> result=TrayLayout.read(layoutFile);
            items.clear();
            items.addAll(result);
            refresh(items.isEmpty()?-1:0,false);
        }
        catch (Exception ex) {
            notice("无法载入该布局，原有物件已保留。",true);
        }
    }

    private void hidePose() {
        previous=null;
        scene.clearPose();
        center.setEnabled(false);
        edge.setEnabled(false);
        for (JLabel l:values) {
            l.setText("—");
        }
    }

    void updateReading() {
        Reading reading;
        try {
            reading=java.util.Objects.requireNonNull(observer.latest());
        }
        catch (RuntimeException exception) {
            reading=new Reading("状态未知","无法读取设备，已隐藏机头");
        }
        mode.setText(reading.title);
        mode.setForeground(reading.axes==null ? new Color(0x9E4626) : GREEN);
        mode.setToolTipText(reading.detail);
        status.setText(reading.title);
        detail.setText(reading.detail);
        detail.setToolTipText(reading.detail);
        if (reading.axes==null) {
            if (previous!=null || center.isEnabled()) {
                hidePose();
            }
            return;
        }
        if (!Arrays.equals(previous,reading.axes)) {
            previous=reading.axes;
            double[] p=previous;
            scene.setPose(p[0],p[1],p[2],p[3],p[4]);
            for (int i=0;i<p.length;i++) {
                values[i].setText(dec(p[i]));
            }
        }
        center.setEnabled(live);
        edge.setEnabled(live);
    }

    private static final class Opal extends JComponent {
        Opal() {
            setPreferredSize(new Dimension(36,36));
        }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g=(Graphics2D)g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new LinearGradientPaint(4,4,30,33,new float[]{0,.5f,1},
                    new Color[]{new Color(0xFFB49E),new Color(0xBD91EE),new Color(0x78C7CB)}));
            g.setStroke(new BasicStroke(6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.drawOval(4,4,26,26);
            g.drawLine(12,22,23,13);
            g.dispose();
        }
    }
}
