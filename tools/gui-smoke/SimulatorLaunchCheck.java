// SPDX-License-Identifier: GPL-3.0-or-later
// Test-only agent. Runs the packaged entry point without modifying the application jar.
import java.awt.Dialog;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import org.openpnp.gui.MainFrame;
import org.openpnp.gui.Welcome2_0Dialog;
import org.openpnp.machine.reference.driver.NullDriver;
import org.openpnp.model.Configuration;

public final class SimulatorLaunchCheck {
    public static void premain(String unused) throws Exception {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS")) || !"Windows".equals(System.getenv("RUNNER_OS"))) {
            throw new IllegalStateException("Only for Windows CI");
        }
        Path dir = Path.of(System.getProperty("configDir")).toRealPath();
        String layout = "studio-v41-layout.properties";
        if (!dir.getParent().equals(Path.of(System.getenv("TEMP")).toRealPath())
                || !dir.getFileName().toString().matches("OpenPnP-V41-[0-9]+-[0-9]+")
                || Files.exists(dir.resolve("machine.xml"))
                || !Files.readString(dir.resolve(layout)).equals(Files.readString(Path.of("examples", layout)))
                || !Boolean.getBoolean("openpnp.studio") || !Boolean.getBoolean("openpnp.studio.zh")) {
            throw new IllegalStateException("Simulator must start in its own empty machine profile with the example");
        }
        new Thread(() -> {
            try {
                Thread.sleep(105000);
            }
            catch (InterruptedException ignored) {
            }
            Runtime.getRuntime().halt(2);
        }, "Test deadline").start();
        new Thread(() -> {
            try {
                AtomicBoolean welcome = new AtomicBoolean();
                AtomicBoolean opened = new AtomicBoolean();
                while (!opened.get()) {
                    Thread.sleep(250);
                    SwingUtilities.invokeAndWait(() -> {
                        for (Window w : Window.getWindows()) {
                            if (w.isShowing() && w instanceof Dialog && ((Dialog) w).isModal()) {
                                // MainFrame constructs this modal before its own setVisible(true).
                                if (!(w instanceof Welcome2_0Dialog) || !(w.getOwner() instanceof MainFrame)
                                        || !welcome.compareAndSet(false, true)) {
                                    throw new AssertionError("Unexpected dialog " + w.getClass());
                                }
                                w.dispose();
                                return;
                            }
                            if (w instanceof MainFrame && w.isShowing()) {
                                if (!welcome.get()) {
                                    throw new AssertionError("Expected first-run guide before main window");
                                }
                                var machine = Configuration.get().getMachine();
                                if (machine.isEnabled() || machine.getDrivers().isEmpty()
                                        || !machine.getDrivers().stream().allMatch(d -> d.getClass() == NullDriver.class)) {
                                    throw new AssertionError("Expected disabled simulation");
                                }
                                opened.set(true);
                            }
                        }
                    });
                }
                System.out.println("SIMULATOR LAUNCH PASS");
                System.exit(0);
            }
            catch (Throwable failure) {
                failure.printStackTrace();
                System.exit(1);
            }
        }, "Test launcher").start();
    }
}
