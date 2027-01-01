// SPDX-License-Identifier: GPL-3.0-or-later
// Same observer and disposable simulator setup for stock OpenPnP 2.6 and Studio.
import java.awt.Dialog;
import java.awt.Window;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.prefs.Preferences;
import javax.swing.Timer;
import org.openpnp.Main;
import org.openpnp.gui.MainFrame;
import org.openpnp.model.Configuration;

public final class WindowProbeRun {
    public static void main(String[] args) throws Exception {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS")) || !"true".equals(System.getenv("CI"))
                || !"Windows".equals(System.getenv("RUNNER_OS"))
                || args.length != 1 || !args[0].matches("[123]-[1-3]")) {
            throw new IllegalStateException("GitHub Windows runner only");
        }
        Path dir = Files.createTempDirectory(Path.of(System.getenv("RUNNER_TEMP")), "comparison");
        System.setProperty("user.home", dir.toString());
        System.setProperty("configDir", Files.createDirectory(dir.resolve("empty")).toString());
        try (InputStream in = ClassLoader.getSystemResourceAsStream("config/machine.xml")) {
            String xml = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (!xml.contains(".NullDriver") || !xml.contains(".ImageCamera")
                    || !xml.contains(".SimulatedUpCamera") || xml.contains("Gcode")) {
                throw new IllegalStateException("Expected the bundled simulator");
            }
        }
        Preferences prefs = Preferences.userNodeForPackage(Configuration.class);
        prefs.put("Configuration.locale.lang", "zh");
        prefs.put("Configuration.locale.country", "CN");
        prefs.node("studioV41").clear();
        Path report = Path.of("gui-results", "startup-" + args[0] + ".txt");
        Thread watchdog = new Thread(() -> {
            try { Thread.sleep(105000); } catch (InterruptedException ignored) { return; }
            Runtime.getRuntime().halt(2);
        });
        watchdog.setDaemon(true);
        watchdog.start();
        Main.main(new String[0]);
        new Timer(120, event -> {
            for (Window window : Window.getWindows()) {
                if (window.isShowing() && window instanceof Dialog && ((Dialog) window).isModal()
                        && window.getClass().getName().equals("org.openpnp.gui.Welcome2_0Dialog")
                        && window.getOwner() instanceof MainFrame) {
                    window.dispose();
                }
            }
        }).start();
        // Don't poll the file from Swing. Wait for the agent to close the UTF-8 report.
        for (int i = 0; i < 475; i++) {
            Thread.sleep(200);
            if (Files.exists(report) && Files.readString(report).contains("status=OPENED")) {
                System.exit(0);
            }
        }
        System.exit(1);
    }
}
