// SPDX-License-Identifier: GPL-3.0-or-later
// Run only in an isolated Windows GitHub Actions runner. No machine operation.
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.openpnp.Main;
import org.openpnp.gui.MainFrame;
import org.openpnp.gui.IssuesAndSolutionsPanel;
import org.openpnp.gui.twin.StudioPanel;
import org.openpnp.machine.reference.ReferenceMachine;
import org.openpnp.model.Configuration;
import org.openpnp.model.Solutions;

public final class StudioSmoke {
    static final boolean studio = Boolean.getBoolean("openpnp.studio");
    static final Path results = Path.of("gui-results");
    static final List<String> timings = new ArrayList<>();
    static final CountDownLatch done = new CountDownLatch(1);
    static final AtomicReference<Throwable> failure = new AtomicReference<>();
    static final PrintStream console = System.out;
    static final PrintStream errors = System.err;
    static String prefix;
    static int step;
    static int rowCount;
    static boolean closedWelcome;
    static volatile boolean painted;

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void isolate() throws Exception {
        check("true".equals(System.getenv("GITHUB_ACTIONS"))
                && "true".equals(System.getenv("CI"))
                && "Windows".equals(System.getenv("RUNNER_OS"))
                && System.getProperty("os.name").startsWith("Windows")
                && Boolean.getBoolean("openpnp.startupTiming"), "CI only, startup timing required");
        Path runner = Path.of(System.getenv("RUNNER_TEMP")).toRealPath();
        Path home = Files.createTempDirectory(runner, "openpnp-gui-");
        System.setProperty("user.home", home.toString());
        System.setProperty("configDir", Files.createDirectory(home.resolve("blank")).toString());
        // GitHub-hosted Windows runners use an ephemeral user registry.
        Preferences settings = Preferences.userNodeForPackage(Configuration.class);
        if (studio) settings.node("studioV41").clear();
        settings.put("Configuration.locale.lang", studio ? "en" : "zh");
        settings.put("Configuration.locale.country", studio ? "US" : "CN");
        String id = System.getProperty("smoke.run", "");
        check(id.matches("[0-9]{0,6}"), "smoke.run must be numeric");
        prefix = (studio ? "studio" : "baseline") + (id.isEmpty() ? "" : "-" + id);
        Files.createDirectories(results);
        try (InputStream in = ClassLoader.getSystemResourceAsStream("config/machine.xml")) {
            check(in != null, "Missing default machine");
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            check(xml.contains("org.openpnp.machine.reference.driver.NullDriver")
                    && xml.contains(".camera.ImageCamera") && xml.contains(".camera.SimulatedUpCamera")
                    && !xml.contains("GcodeDriver") && !xml.contains("GcodeAsyncDriver"),
                    "Default machine must be the simulated profile");
        }
        check(!GraphicsEnvironment.isHeadless(), "No Windows desktop");
    }

    static int unknownAxes(Component c) {
        int count = c instanceof JLabel && "—".equals(((JLabel)c).getText()) ? 1 : 0;
        if (c instanceof Container) {
            for (Component item : ((Container)c).getComponents()) count += unknownAxes(item);
        }
        return count;
    }

    static StudioPanel studioPanel(JTabbedPane tabs) {
        Component tab = tabs.getSelectedComponent();
        if (!(tab instanceof JScrollPane)) return null;
        Component view = ((JScrollPane)tab).getViewport().getView();
        return view instanceof StudioPanel ? (StudioPanel)view : null;
    }

    static void openStudio(MainFrame frame) {
        JMenuBar bar = frame.getJMenuBar();
        for (int i = 0; i < bar.getMenuCount(); i++) {
            JMenu menu = bar.getMenu(i);
            if (menu == null) continue;
            for (int j = 0; j < menu.getItemCount(); j++) {
                JMenuItem item = menu.getItem(j);
                if (item != null && "3D · LumenPnP 4.1".equals(item.getText())) {
                    item.doClick(0);
                    return;
                }
            }
        }
        throw new AssertionError("Studio menu missing");
    }

    static void capture(MainFrame frame, String tag) throws Exception {
        // Paint the application client area only. No other CI desktop content.
        Container pane = frame.getContentPane();
        BufferedImage image = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { pane.printAll(graphics); } finally { graphics.dispose(); }
        check(ImageIO.write(image, "png", results.resolve(prefix + "-" + tag + ".png").toFile()),
                "PNG encoder unavailable");
    }

    static boolean localized(String text) {
        return text != null && !text.contains("!Issues.") && text.codePoints().anyMatch(ch ->
                Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN);
    }

    static void milestones(ReferenceMachine machine, IssuesAndSolutionsPanel issues) {
        Solutions model = machine.getSolutions();
        Solutions.Milestone original = model.getTargetMilestone();
        try {
            for (Solutions.Milestone stage : Solutions.Milestone.values()) {
                model.setTargetMilestone(stage);
                issues.findIssuesAndSolutions();
                check(model.getRowCount() > 0 && model.getIssues().stream()
                        .anyMatch(issue -> issue.getSubject() == stage), "Stage not published: " + stage);
                for (Solutions.Issue issue : model.getIssues()) {
                    check(localized(issue.getIssue()), "Untranslated task: " + issue.getIssue());
                    check(issue.getSolution().isBlank() || localized(issue.getSolution()),
                            "Untranslated solution: " + issue.getSolution());
                }
                console.println("MILESTONE PASS " + prefix + " " + stage.name() + " rows=" + model.getRowCount());
            }
        }
        finally {
            model.setTargetMilestone(original);
            issues.findIssuesAndSolutions();
        }
    }

    static void tick(Timer timer) throws Exception {
        for (Window w : Window.getWindows()) {
            if (!w.isShowing() || !(w instanceof Dialog) || !((Dialog)w).isModal()) continue;
            check(w.getClass().getName().equals("org.openpnp.gui.Welcome2_0Dialog")
                    && w.getOwner() instanceof MainFrame && !closedWelcome,
                    "Unexpected modal dialog: " + w.getClass().getName());
            closedWelcome = true;
            w.dispose();
            return;
        }
        MainFrame frame = MainFrame.get();
        if (frame == null || !frame.isShowing() || !painted) return;
        ReferenceMachine machine = (ReferenceMachine)Configuration.get().getMachine();
        check(!machine.isEnabled() && !machine.getDrivers().isEmpty()
                && machine.getDrivers().stream().allMatch(d -> d.getClass().getName().endsWith(".NullDriver")),
                "Expected disabled simulated machine");
        JTabbedPane tabs = frame.getTabs();
        IssuesAndSolutionsPanel issues = frame.getIssuesAndSolutionsTab();
        if (step == 0) {
            Configuration config = Configuration.get();
            check(config.getLocale().equals(java.util.Locale.SIMPLIFIED_CHINESE)
                    && java.util.Locale.getDefault().equals(config.getLocale()), "Locale mismatch");
            if (studio) {
                config.setLocale(java.util.Locale.GERMAN);
                check(config.getLocale().equals(java.util.Locale.GERMAN), "Cannot switch languages");
                check("en".equals(Preferences.userNodeForPackage(Configuration.class)
                        .get("Configuration.locale.lang", "")), "Overwrote stock language");
                config.setLocale(java.util.Locale.SIMPLIFIED_CHINESE);
            }
            check(tabs.indexOfComponent(issues) >= 0, "Missing Issues and Solutions tab");
            if (studio) check(studioPanel(tabs) != null, "Studio did not open automatically");
            frame.setSize(1680, 990);
            frame.validate();
            tabs.setSelectedComponent(issues);
        } else if (step == 1) {
            check(issues.isShowing(), "Issues tab not showing");
            // Respect OpenPnP's delayed automatic search before testing a manual refresh.
            if (machine.getSolutions().getRowCount() == 0) return;
            issues.findIssuesAndSolutions();
            rowCount = machine.getSolutions().getRowCount();
            check(rowCount > 0, "No issues found");
            check(machine.getSolutions().getIssues().stream().anyMatch(issue ->
                    issue.getIssue().codePoints().anyMatch(ch -> Character.UnicodeScript.of(ch)
                            == Character.UnicodeScript.HAN)), "Expected a Chinese task description");
        } else if (step == 2) {
            capture(frame, "issues");
            if (prefix.endsWith("-1")) {
                milestones(machine, issues);
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    if (tabs.isEnabledAt(i)) {
                        tabs.setSelectedIndex(i);
                        check(tabs.getSelectedComponent().isShowing(), "Unreachable tab " + i);
                        if (studio) {
                            frame.validate();
                            Component page = tabs.getSelectedComponent();
                            if (page == frame.getJobTab() || page == frame.getPanelsTab()
                                    || page == frame.getBoardsTab() || page == issues) {
                                JSplitPane split = java.util.Arrays.stream(((Container) page).getComponents())
                                        .filter(JSplitPane.class::isInstance).map(JSplitPane.class::cast)
                                        .findFirst().orElseThrow();
                                check(split.getTopComponent().getHeight() >= 100
                                        && split.getBottomComponent().getHeight() >= 100,
                                        "Collapsed list or details on " + tabs.getTitleAt(i));
                            }
                            // Avoid collecting log contents or runner paths.
                            if (page == frame.getJobTab() || page == frame.getPanelsTab()
                                    || page == frame.getBoardsTab() || page == frame.getFeedersTab()
                                    || page == frame.getVisionSettingsTab() || page == frame.getMachineSetupTab()
                                    || page == frame.getPartsTab() || page == frame.getPackagesTab()) {
                                capture(frame, "page-" + i);
                            }
                        }
                    }
                }
                console.println("TABS PASS " + prefix + " count=" + tabs.getTabCount());
            }
            openStudio(frame);
        } else if (step == 3) {
            StudioPanel panel = studioPanel(tabs);
            check(panel != null && panel.isShowing(), "Studio not showing");
            check(unknownAxes(panel) >= 5, "Unexpected pose on an offline machine");
            check(panel.getVisibleRect().width >= panel.getWidth()-1,
                    "Panel is clipped horizontally: " + panel.getVisibleRect() + " / " + panel.getSize());
            capture(frame, "studio");
            tabs.setSelectedComponent(issues);
        } else {
            check(issues.isShowing(), "Cannot return to Issues tab");
            timer.stop();
            done.countDown();
        }
        step++;
    }

    public static void main(String[] args) {
        int exit = 1;
        try {
            isolate();
            Thread watchdog = new Thread(() -> {
                try { Thread.sleep(150_000); } catch (InterruptedException e) { return; }
                errors.println("GUI smoke watchdog expired");
                Runtime.getRuntime().halt(124);
            }, "gui-smoke-watchdog");
            watchdog.setDaemon(true);
            watchdog.start();
            Main.main(new String[0]);
            // Main has installed its normal logger. The EDT startup task emits
            // this report only after both the real paint and Startup script.
            System.setOut(new PrintStream(System.out, true) {
                @Override public void println(String text) {
                    if (text != null && text.startsWith("[startup] stage=")) {
                        timings.add(text);
                        if (text.startsWith("[startup] stage=frame.firstPaint ")) painted = true;
                    }
                    super.println(text);
                }
            });
            Timer poll = new Timer(120, event -> {
                Timer self = (Timer)event.getSource();
                try { tick(self); }
                catch (Throwable e) {
                    self.stop();
                    failure.compareAndSet(null, e);
                    done.countDown();
                }
            });
            poll.start();
            check(done.await(125, TimeUnit.SECONDS), "Timeout waiting for GUI paint or test completion");
            if (failure.get() != null) throw new AssertionError("GUI smoke failure", failure.get());
            check(timings.stream().anyMatch(s -> s.startsWith("[startup] stage=app.startupScript ")),
                    "Startup script did not return");
            Files.write(results.resolve(prefix + "-timing.log"), timings, StandardCharsets.UTF_8);
            for (String record : timings) console.println(prefix + " " + record);
            console.println("GUI PASS " + prefix + " welcomeClosed=" + closedWelcome
                    + " issues=" + rowCount + " axes=unknown");
            exit = 0;
        } catch (Throwable error) {
            error.printStackTrace(errors);
        }
        System.exit(exit);
    }
}
