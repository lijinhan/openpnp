// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import static org.openpnp.gui.twin.StudioStyle.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.openpnp.gui.MainFrame;
import org.openpnp.model.Configuration;
import org.openpnp.spi.Camera;
import org.openpnp.studio.pick.*;

/** Modeless inspection and replay. No driver, feeder, movement or live parameter writes. */
final class PickDesk extends JDialog {
    private static final Color AMBER=new Color(0x964310);
    private final MainFrame frame;
    private final JTabbedPane tabs=new JTabbedPane();
    private final JTextArea setup=editor(), height=editor(), trials=editor(), report=editor();
    private final JLabel badge=label("只读分析",13,true,GREEN);
    private final JLabel status=label("等待图像",18,true,INK);
    private final JLabel note=label(" ",13,false,MUTED);
    private final JLabel metrics=label("橙色十字为画面中心，绿色框为候选元件。",13,false,MUTED);
    private final Preview preview=new Preview();
    private final JComboBox<String> cases=new JComboBox<>(new String[]{
            "完整流程","高度未知","中心空穴","真空异常","偏差漂移","试放超限","0402 百颗试放","0402 重试一次"});
    private final List<JButton> buttons=new ArrayList<>();
    private PickSession current=PickSession.empty();
    private boolean busy;
    private long version;

    PickDesk(MainFrame owner) {
        super(owner,"智能取料 · 识别与校准验证",false);
        frame=owner;
        JPanel root=new JPanel(new BorderLayout(0,12));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(15,20,14,20));
        JPanel header=panel(new BorderLayout(12,0));
        JPanel heading=panel(new BorderLayout(12,0));
        heading.add(label("智能取料",23,true,INK),BorderLayout.WEST);
        heading.add(badge);
        header.add(heading);
        JPanel samples=row(4);
        samples.add(cases);
        samples.add(action("载入练习","只加载合成图像和模拟读数",false,() -> {
            var scenario=PickPractice.Case.values()[cases.getSelectedIndex()];
            analyze(() -> PickPractice.sample(scenario));
        }));
        samples.add(action("清空","清除窗口中的记录，保留磁盘文件",false,() -> reset()));
        header.add(samples,BorderLayout.EAST);
        root.add(header,BorderLayout.NORTH);

        JPanel body=panel(new BorderLayout(14,0));
        StudioTabs.apply(tabs);
        tabs.addTab("01   取料识别",imagePage());
        tabs.addTab("02   料位参数",dataPage(setup,"按批次填写 · 每行一个参数",
                "英制 0402 / 0603 / 0805。用 TAPE8、TRAY 或 LOOSE 选择场景。\n"
                +"深色元件用 DARK，浅色用 LIGHT。mmPerPixelX / Y 必须实测。\n"
                +"verified=YES 仅表示现场人员已核实参数。未知项保留默认值。"));
        tabs.addTab("03   顶面测高",dataPage(height,"两高度标定 · 同一顶面特征",
                "topZ=UNKNOWN 时阻止后续分析。示教值填顶面 Z，单位 mm。\n"
                +"用视差时设为 PARALLAX，A、B、CHECK、TARGET 分别至少三行。\n"
                +"只读取实测横移和像素记录。不可将料带孔高度作为元件顶面。"));
        tabs.addTab("04   试吸试放",dataPage(trials,"独立样本 · 同一吸嘴和批次",
                "使用英文逗号，保留表头。按 PICK、VERIFY、PLACE 顺序填写。\n"
                +"0402 试放用 P001 起连续编号。首次成功填 FIRST，重试填 RETRY。\n"
                +"仅分析记录。试吸、试放须在现场授权后按原有设备规程执行。"));
        body.add(tabs);
        JPanel details=card(false);
        details.setPreferredSize(new Dimension(380,460));
        details.add(status,BorderLayout.NORTH);
        report.setEditable(false);
        report.setLineWrap(true);
        report.setBackground(Color.WHITE);
        report.setForeground(INK);
        var scroll=new JScrollPane(report);
        scroll.setBorder(null);
        details.add(scroll);
        JPanel actions=panel(new GridLayout(1,2,8,0));
        actions.add(action("导出记录","新建独立目录，包含图像、参数、CSV 与报告",false,this::save));
        actions.add(action("重新分析","只重新计算本窗口数据",true,() -> {
            PickSession snapshot=snapshot();
            analyze(() -> snapshot);
        }));
        details.add(actions,BorderLayout.SOUTH);
        body.add(details,BorderLayout.EAST);
        root.add(body);
        JPanel bottom=panel(new GridLayout(2,1,0,3));
        bottom.add(note);
        bottom.add(label("仅测量图像与分析记录，不移动设备、不控制真空、不更改飞达或生产标定。",13,true,INK));
        root.add(bottom,BorderLayout.SOUTH);
        setContentPane(root);
        Dimension size=Toolkit.getDefaultToolkit().getScreenSize();
        setMinimumSize(new Dimension(950,600));
        setSize(Math.min(1190,size.width-20),Math.min(765,size.height-58));
        setLocationRelativeTo(owner);
        for (JTextArea area : List.of(setup,height,trials)) {
            area.getDocument().addDocumentListener(new DocumentListener() {
                public void insertUpdate(DocumentEvent e) { changed(); }
                public void removeUpdate(DocumentEvent e) { changed(); }
                public void changedUpdate(DocumentEvent e) { changed(); }
            });
        }
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                version++;
            }
        });
        reset();
    }

    private JButton action(String title,String hint,boolean primary,Runnable run) {
        JButton b=button(title,hint,primary,run);
        buttons.add(b);
        return b;
    }

    private static JTextArea editor() {
        JTextArea area=new JTextArea();
        area.setFont(font(14,false));
        area.setMargin(new Insets(7,7,7,7));
        area.setTabSize(4);
        return area;
    }

    private JPanel imagePage() {
        JPanel page=card(false);
        JPanel tools=panel(new GridLayout(1,3,7,0));
        tools.add(action("读取上相机","接收当前可见上相机的三帧新画面",true,this::camera));
        tools.add(action("导入照片","一张预览，三帧核对。换图会清空旧测量记录",false,() -> choose(false)));
        tools.add(action("打开记录目录","打开 setup.txt、height.csv、trials.csv 和图像",false,() -> choose(true)));
        page.add(tools,BorderLayout.NORTH);
        page.add(preview);
        page.add(metrics,BorderLayout.SOUTH);
        return page;
    }

    private JPanel dataPage(JTextArea input,String title,String hint) {
        JPanel page=card(false);
        JPanel titleBar=panel(new BorderLayout());
        titleBar.add(label(title,17,true,INK));
        if (input==setup) {
            titleBar.add(action("中文填写","用表单修改当前记录的参数",true,
                    () -> PickSetup.edit(this,setup)),BorderLayout.EAST);
        }
        if (input==height) {
            titleBar.add(action("匹配图像对","读取 pairs.csv 与同目录原图，生成视差测量行",false,
                    this::pairs),BorderLayout.EAST);
        }
        page.add(titleBar,BorderLayout.NORTH);
        page.add(new JScrollPane(input));
        JPanel tips=panel(new GridLayout(0,1,0,4));
        for (String line : hint.split("\n")) {
            tips.add(label(line,13,false,MUTED));
        }
        page.add(tips,BorderLayout.SOUTH);
        return page;
    }

    private void reset() {
        setInputs(PickSession.empty());
        tabs.setSelectedIndex(0);
        invalidateResult("等待图像","首次使用请先载入练习。\n\n现场采集前，请核对物料、料位、吸嘴及相机比例。\n\n读取上相机只接收已显示的下视相机画面。");
        notice("选择练习、照片或现场记录目录。尚未取得实机数据。",false);
    }

    private void notice(String text,boolean warn) {
        note.putClientProperty("html.disable",true);
        note.setText(text);
        note.setToolTipText(text);
        note.setForeground(warn ? AMBER : MUTED);
    }

    private void setInputs(PickSession data) {
        current=data;
        setup.setText(data.profile);
        height.setText(data.height);
        trials.setText(data.trials);
        for (var area : List.of(setup,height,trials)) {
            area.setCaretPosition(0);
        }
        badge.setText(data.practice ? "合成练习 · 禁止用于设备" : data.source+" · 只读");
        badge.setForeground(data.practice ? AMBER : GREEN);
        preview.image=data.frames.isEmpty() ? null : data.frames.get(0);
    }

    private PickSession snapshot() {
        return new PickSession(setup.getText(),height.getText(),trials.getText(),current.source,current.frames,current.practice);
    }

    private void changed() {
        if (!busy) {
            invalidateResult("参数已变化","旧结果已撤销。请检查后点击「重新分析」。");
            notice("分析结果仅对应当前输入。切换数据前请导出需保留的记录。",true);
        }
    }

    private void invalidateResult(String title,String detail) {
        preview.reading=null;
        preview.repaint();
        status.setText(title);
        status.setForeground(INK);
        report.setText(detail);
        metrics.setText("橙色十字为画面中心，绿色框为候选元件。");
    }

    private void lock(boolean active) {
        busy=active;
        for (JButton b : buttons) {
            b.setEnabled(!active);
        }
        for (var area : List.of(setup,height,trials)) {
            area.setEditable(!active);
        }
        cases.setEnabled(!active);
    }

    private <V> void work(Callable<V> task,Consumer<V> done) {
        long token=++version;
        lock(true);
        notice("正在读取和检查数据…",false);
        new SwingWorker<V,Void>() {
            @Override protected V doInBackground() throws Exception {
                return task.call();
            }
            @Override protected void done() {
                lock(false);
                if (token!=version) {
                    notice("本次操作期间窗口已关闭，请重新核对当前数据。",true);
                    return;
                }
                try {
                    done.accept(get());
                }
                catch (Exception e) {
                    Throwable cause=e;
                    while (cause.getCause()!=null) {
                        cause=cause.getCause();
                    }
                    String message=cause instanceof java.util.concurrent.TimeoutException ? "两秒内没有收到新图像。"
                            : cause.getMessage();
                    notice("操作未完成 · "+(message==null ? "请检查输入文件" : message),true);
                    invalidateResult("本次操作未完成","原输入保留，旧的分析结论已清除。");
                }
            }
        }.execute();
    }

    void analyze(Callable<PickSession> read) {
        invalidateResult("分析中","等待计算完成…");
        work(() -> {
            PickSession data=read.call();
            PickSession.Result result=data.evaluate();
            return (Runnable)() -> {
                setInputs(data);
                invalidateResult(result.title,result.report);
                status.setForeground(result.criteriaMet ? GREEN : AMBER);
                report.setCaretPosition(0);
                preview.reading=result.reading;
                preview.repaint();
                if (result.reading!=null) {
                    var m=result.reading;
                    metrics.setText("首帧   ΔX "+PickVision.format(m.dx)+"   ΔY "+PickVision.format(m.dy)
                            +" mm    θ "+PickVision.format(m.target.angle)+"°");
                }
                tabs.setSelectedIndex(0);
                notice(data.practice ? "练习只使用合成数据。换图时将清除示例参数。" :
                        "画面与数据是采集快照，不能代替当前机台位置。请勿直接用作运动坐标。",data.practice);
            };
        },Runnable::run);
    }

    private void choose(boolean directory) {
        JFileChooser file=new JFileChooser();
        if (directory) {
            file.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        }
        else {
            file.setFileFilter(new FileNameExtensionFilter("相机图像","png","jpg","jpeg"));
            file.setMultiSelectionEnabled(true);
        }
        if (file.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION) {
            return;
        }
        if (directory) {
            Path selected=file.getSelectedFile().toPath();
            analyze(() -> PickFiles.load(selected));
        }
        else {
            List<Path> paths=new ArrayList<>();
            Arrays.stream(file.getSelectedFiles()).forEach(f -> paths.add(f.toPath()));
            String config=forNewFrame();
            analyze(() -> fresh(config,"导入照片",PickFiles.images(paths)));
        }
    }

    private String forNewFrame() {
        if (snapshot().practice) {
            return PickProfile.TEMPLATE;
        }
        return setup.getText().replaceAll("(?m)^\\s*verified\\s*=.*$","verified=NO");
    }

    private static PickSession fresh(String profile,String source,List<BufferedImage> images) {
        return new PickSession(profile,HeightFit.HEADER+"\n",TrialReview.HEADER+"\n",source,images,false);
    }

    private void pairs() {
        if (!height.getText().strip().equals(HeightFit.HEADER)) {
            notice("请先保存已有记录，再清空测高数据行，仅保留表头。",true);
            return;
        }
        JFileChooser file=new JFileChooser();
        file.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (file.showOpenDialog(this)==JFileChooser.APPROVE_OPTION) {
            Path dir=file.getSelectedFile().toPath();
            String config=setup.getText();
            work(() -> PairTracker.extract(dir,new PickProfile(config)),data -> {
                height.setText(data);
                height.setCaretPosition(0);
                notice("已生成视差记录，请逐行核对实测横移和匹配点，再重新分析。原始图像对需单独保留。",false);
            });
        }
    }

    private void camera() {
        try {
            var machine=Configuration.get().getMachine();
            Camera camera=machine.getDefaultHead().getDefaultCamera();
            var view=frame.getCameraViews().getCameraView(camera);
            Runnable check=() -> {
                if (view==null || !view.isShowing() || view.getCamera()!=camera || camera.getLooking()!=Camera.Looking.Down
                        || machine!=Configuration.get().getMachine() || machine.isBusy()
                        || !"Stopped".equals(frame.getJobTab().getJobRunState()) || !isShowing()) {
                    throw new IllegalStateException("请先停止任务，保持上相机可见且机头静止。");
                }
            };
            check.run();
            String config=forNewFrame();
            boolean sim=machine.getDrivers().stream().anyMatch(d ->
                    d instanceof org.openpnp.machine.reference.driver.NullDriver);
            analyze(() -> {
                var frames=new ArrayList<BufferedImage>();
                for (int i=0; i<3; i++) {
                    SwingUtilities.invokeAndWait(check);
                    frames.add(view.nextEvidenceImage().get(2300,TimeUnit.MILLISECONDS));
                }
                SwingUtilities.invokeAndWait(check);
                return new PickSession(config,HeightFit.HEADER+"\n",TrialReview.HEADER+"\n",
                        sim ? "模拟相机" : "相机回调快照",frames,sim);
            });
        }
        catch (Exception ex) {
            invalidateResult("未采集","原有输入未更新。");
            notice("采图不可用 · "+ex.getMessage(),true);
        }
    }

    private void save() {
        JFileChooser file=new JFileChooser();
        file.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (file.showSaveDialog(this)==JFileChooser.APPROVE_OPTION) {
            PickSession session=snapshot();
            Path dir=file.getSelectedFile().toPath();
            work(() -> PickFiles.save(dir,session),path -> notice("已另存至 "+path,false));
        }
    }

    private static final class Preview extends JPanel {
        BufferedImage image;
        PickVision.Reading reading;
        Preview() {
            setOpaque(false);
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                int w=getWidth(), h=getHeight();
                g.setColor(new Color(0x163C40));
                g.fillRoundRect(0,0,w,h,22,22);
                if (image==null) {
                    g.setColor(Color.WHITE);
                    g.setFont(font(16,true));
                    String caption="将上相机大致对准一颗料，或导入照片";
                    g.drawString(caption,(w-g.getFontMetrics().stringWidth(caption))/2,h/2);
                    return;
                }
                double scale=Math.min((w-12.0)/image.getWidth(),(h-12.0)/image.getHeight());
                if (scale<=0) {
                    return;
                }
                g.translate(w/2.0,h/2.0);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int iw=(int)Math.round(image.getWidth()*scale), ih=(int)Math.round(image.getHeight()*scale);
                g.drawImage(image,-iw/2,-ih/2,iw,ih,null);
                g.setStroke(new BasicStroke(2));
                g.setColor(new Color(0xD34129));
                g.drawLine(-14,0,14,0);
                g.drawLine(0,-14,0,14);
                if (reading!=null) {
                    g.translate(-iw/2,-ih/2);
                    g.setColor(new Color(0x1ABDE8));
                    for (var hole : reading.holes) {
                        g.draw(new Ellipse2D.Double(hole.x*scale-8,hole.y*scale-8,16,16));
                    }
                    var t=reading.target;
                    g.translate(t.x*scale,t.y*scale);
                    g.setColor(new Color(0x00DF9D));
                    g.fill(new Ellipse2D.Double(-4,-4,8,8));
                    g.scale(scale/reading.sx,scale/reading.sy);
                    g.setStroke(new BasicStroke((float)(2*reading.sx/scale)));
                    g.rotate(-Math.toRadians(t.angle));
                    double a=t.length+10*reading.sx/scale, b=t.width+10*reading.sy/scale;
                    g.draw(new java.awt.geom.Rectangle2D.Double(-a/2,-b/2,a,b));
                }
            }
            finally {
                g.dispose();
            }
        }
    }
}
