// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.diagnostics;

import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.PaintEvent;
import java.awt.event.WindowEvent;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Passive Java 11 agent. No ClassFileTransformer, reflection into OpenPnP,
 * machine/config access or network. Only fixed categories and times go to disk.
 */
public final class StartupProbe implements Runnable {
    private static final int PERIOD_MS = 15;
    private static final long TIMEOUT_MS = 90_000L;
    private final long start = System.nanoTime();
    private final long wallStart = System.currentTimeMillis();
    private long launcherMillis = -1;
    private final Thread launcher = Thread.currentThread();
    private final String token;
    private final Map<String, Integer> samples = new LinkedHashMap<>();
    private volatile long opened = -1;
    private volatile long paintEvent = -1;

    private StartupProbe(String token) {
        this.token = token;
    }

    public static void premain(String token) {
        try {
            Thread observer = new Thread(new StartupProbe(token), "OpenPnP startup observer");
            observer.setDaemon(true);
            observer.start();
        } catch (RuntimeException ignored) {
            System.err.println("OpenPnP startup observer unavailable.");
        }
    }

    private long elapsed() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    // Install only after the application has started Swing itself. Never
    // create the toolkit on the launcher thread or post our own paint event.
    private void windowEvent(AWTEvent event) {
        if (!"org.openpnp.gui.MainFrame".equals(event.getSource().getClass().getName())) return;
        int id = event.getID();
        if (id == WindowEvent.WINDOW_OPENED && opened < 0) opened = elapsed();
        if ((id == PaintEvent.PAINT || id == PaintEvent.UPDATE) && paintEvent < 0) paintEvent = elapsed();
    }

    private static Thread eventThread() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) root = root.getParent();
        Thread[] threads = new Thread[Math.max(64, root.activeCount() * 2)];
        int n = root.enumerate(threads, true);
        for (int i = 0; i < n; i++) {
            if (threads[i].getName().startsWith("AWT-EventQueue-")) return threads[i];
        }
        return null;
    }

    // Samples indicate elapsed occupancy, including blocking/waits, not CPU time.
    static String stage(StackTraceElement[] stack) {
        String result = null;
        for (StackTraceElement frame : stack) {
            String type = frame.getClassName();
            String method = frame.getMethodName();
            if (type.equals("java.awt.Dialog") && ("show".equals(method) || "setVisible".equals(method)))
                return "模态对话框或等待确认";
            if (type.equals("org.openpnp.model.Configuration")) {
                switch (method) {
                    case "loadPackages": return "封装库 packages.xml";
                    case "loadParts": return "元件库 parts.xml";
                    case "loadBoards": return "电路板 boards.xml";
                    case "loadPanels": return "拼板 panels.xml";
                    case "loadMachine": return "机台 machine.xml";
                    case "loadVisionSettings": return "视觉参数 vision-settings.xml";
                    case "loadScriptState": return "脚本状态 script-state.xml";
                    case "save": return "写入配置";
                    case "initialize": return "初始化配置对象";
                    case "load": return "配置加载及其他回调";
                    default: break;
                }
            }
            if (type.startsWith("org.openpnp.")) {
                if ("configurationLoaded".equals(method)) return "配置加载回调";
                if ("configurationComplete".equals(method)) return "配置完成回调";
                if (type.equals("org.openpnp.Main")) {
                    if ("monkeyPatchBeansBinding".equals(method)) return "BeansBinding 初始化";
                    if ("configureLogging".equals(method)) return "日志初始化";
                    if ("main".equals(method) && result == null) result = "应用入口及类加载";
                }
                if (type.contains(".scripting.") && "on".equals(method)) return "启动脚本事件";
                if (type.endsWith(".IssuesAndSolutionsPanel")) return "问题与解决方案面板";
                if (type.endsWith(".JobPanel")) return "作业面板";
                if (type.endsWith(".MachineSetupPanel")) return "机器设置面板";
                if (type.endsWith(".FeedersPanel")) return "供料器面板";
                if (type.contains(".ScriptFileWatcher")) return "脚本菜单和文件监听";
                if (type.contains(".Theme")) return "主题与字体";
                if (type.equals("org.openpnp.gui.MainFrame")) result = "主窗体构造或布局";
                if (type.startsWith("org.openpnp.Main$") && result == null) result = "主窗体启动任务";
            }
            if (type.equals("javax.swing.UIManager") && "setLookAndFeel".equals(method))
                return "设置系统外观";
            if (type.equals("javax.swing.RepaintManager") || type.equals("javax.swing.JFrame")
                    && method.equals("paint")) result = "Swing 绘制或重绘";
        }
        return result;
    }

    private void observe(PrintWriter out) throws InterruptedException {
        Thread edt = null;
        Toolkit toolkit = null;
        AWTEventListener listener = this::windowEvent;
        String last = null;
        int count = 0;
        long nextFlush = 0;
        try {
            while (opened < 0 && elapsed() < TIMEOUT_MS) {
                if (edt == null || !edt.isAlive()) edt = eventThread();
                if (edt != null && toolkit == null) {
                    toolkit = Toolkit.getDefaultToolkit();
                    toolkit.addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK | AWTEvent.PAINT_EVENT_MASK);
                }
                String group = edt == null ? null : stage(edt.getStackTrace());
                if (group == null && launcher.isAlive()) group = stage(launcher.getStackTrace());
                if (group == null) group = "启动器、等待或未归类";
                if (opened >= 0) break;
                samples.merge(group, 1, Integer::sum);
                count++;
                long now = elapsed();
                if (!group.equals(last)) {
                    out.println(now + "\t" + group);
                    last = group;
                }
                if (now >= nextFlush) { out.flush(); nextFlush = now + 1000; }
                Thread.sleep(PERIOD_MS);
            }
            if (opened >= 0 && paintEvent < 0) Thread.sleep(250);
        } finally {
            if (toolkit != null) toolkit.removeAWTEventListener(listener);
        }
        out.println();
        if (opened >= 0 && launcherMillis >= 0) {
            out.println("启动器至主窗口打开估算（毫秒）\t" + (launcherMillis + opened));
        }
        out.println("主窗口打开事件（毫秒）\t" + (opened < 0 ? "未观测到" : opened));
        out.println("首次主窗口绘制事件分发（毫秒）\t" + (paintEvent < 0 ? "未观测到" : paintEvent));
        out.println("采样点数\t" + count);
        out.println("采样次数\t阶段（含阻塞等待，非 CPU 耗时）");
        samples.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
                .forEach(e -> out.println(e.getValue() + "\t" + e.getKey()));
        out.println("status=" + (opened < 0 ? "TIMEOUT" : "OPENED"));
    }

    @Override
    public void run() {
        try {
            Path dir = Path.of(StartupProbe.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
            String id = token != null && token.matches("[0-9-]{1,32}") ? token : Long.toString(System.currentTimeMillis());
            Path marker = dir.resolve("startup-" + id + ".marker");
            if (Files.isRegularFile(marker)) {
                long delay = wallStart - Files.getLastModifiedTime(marker).toMillis();
                if (delay >= 0 && delay < 600_000L) launcherMillis = delay;
            }
            Path report = dir.resolve("startup-" + id + ".txt");
            try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(report,
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW))) {
                out.println("\uFEFFOpenPnP 启动采样 | 从 Java 代理开始计时，窗口打开不代表绘制已完成");
                if (launcherMillis >= 0) out.println("启动器至 Java 探针估算（毫秒）\t" + launcherMillis);
                out.println("累计毫秒\t采样阶段（目标间隔 15 毫秒，只记录变化）");
                out.flush();
                try {
                    observe(out);
                } catch (Exception | LinkageError ignored) {
                    out.println("status=INCOMPLETE");
                }
            }
        } catch (Exception | LinkageError ignored) {
            System.err.println("OpenPnP startup report unavailable.");
        }
    }
}
