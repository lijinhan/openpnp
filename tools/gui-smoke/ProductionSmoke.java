// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import org.openpnp.Translations;
import org.openpnp.gui.MainFrame;
import org.openpnp.gui.Welcome2_0Dialog;
import org.openpnp.gui.importer.ReferenceCsvImporter;
import org.openpnp.model.Board;
import org.openpnp.model.Configuration;
import org.openpnp.studio.production.ProductionPlan;
import org.openpnp.studio.production.StockBook;
import org.openpnp.studio.production.StockBook.Item;

/** Execute only in a disposable desktop account. Starts with a new profile and no hardware. */
public final class ProductionSmoke {
    static Path output, profile;
    static MainFrame frame;
    static ProductionDesk desk;
    static JTabbedPane tabs;
    static volatile Board board;

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    static <T> List<T> all(Container owner, Class<T> type) {
        List<T> result = new ArrayList<>();
        for (Component c : owner.getComponents()) {
            if (type.isInstance(c) && c.isShowing()) result.add(type.cast(c));
            if (c instanceof Container) result.addAll(all((Container)c,type));
        }
        return result;
    }

    static JButton button(Container owner, String caption) {
        return all(owner,JButton.class).stream().filter(b -> caption.equals(b.getText()))
                .findFirst().orElseThrow(() -> new AssertionError("Button missing: " + caption));
    }

    static void capture(Container content, String name) {
        try {
            content.validate();
            BufferedImage image = new BufferedImage(content.getWidth(),content.getHeight(),BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            content.printAll(g);
            g.dispose();
            ImageIO.write(image,"png",output.resolve("prep-" + name + ".png").toFile());
        }
        catch (Exception e) { throw new AssertionError(e); }
    }

    static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 320; i++) {
            Thread.sleep(250);
            boolean[] done = {false};
            SwingUtilities.invokeAndWait(() -> done[0] = condition.getAsBoolean());
            if (done[0]) return;
        }
        throw new AssertionError("Timeout");
    }

    static PickDesk assistant;

    static void pick() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            button(frame,"智能取料").doClick(0);
            for (Window w : Window.getWindows()) {
                if (w instanceof PickDesk && w.isShowing()) assistant = (PickDesk)w;
            }
            check(assistant!=null,"Pick desk missing");
            assistant.validate();
            capture(assistant.getContentPane(),"pick-start");
        });
        String[] expected={"记录满足试点条件","测高检查未通过","识别检查未通过","试吸检查未通过","偏差不稳定，停止学习","试放超限，请停止",
                "0402 首次合格 100/100","0402 首次合格 99/100"};
        for(int i=0; i<expected.length; i++) {
            int index=i;
            SwingUtilities.invokeAndWait(() -> {
                all(assistant,JComboBox.class).get(0).setSelectedIndex(index);
                button(assistant,"载入练习").doClick(0);
            });
            waitFor(() -> button(assistant,"重新分析").isEnabled());
            SwingUtilities.invokeAndWait(() -> {
                check(all(assistant,JLabel.class).stream().anyMatch(t -> expected[index].equals(t.getText())),"Pick result "+index);
                capture(assistant.getContentPane(),"pick-"+index);
                if (index>=6) {
                    check(all(assistant,JTextArea.class).stream().anyMatch(t -> t.getText().contains("三帧中位")
                            && t.getText().contains("检测到一对定位孔") && (index!=7 || t.getText().contains("P041"))),
                            "Missing 0402 details");
                }
                if(index==0) {
                    var tabs=all(assistant,JTabbedPane.class).get(0);
                    check(all(assistant,JTextArea.class).stream().anyMatch(t -> t.getText().contains("10.8000 mm")),"Wrong top Z");
                    for(int j=1;j<=3;j++) {
                        tabs.setSelectedIndex(j);
                        capture(assistant.getContentPane(),"pick-page-"+j);
                    }
                    tabs.setSelectedIndex(1);
                    all(assistant,JTextArea.class).stream().filter(t->t.isEditable()).findFirst().orElseThrow().append("\n");
                    check(all(assistant,JLabel.class).stream().anyMatch(t -> "参数已变化".equals(t.getText())),"Stale result");
                    tabs.setSelectedIndex(0);
                }
            });
        }
        if (Boolean.getBoolean("studio.testCameraCallbacks")) {
            SwingUtilities.invokeAndWait(() -> button(assistant,"读取上相机").doClick(0));
            waitFor(() -> button(assistant,"重新分析").isEnabled());
            SwingUtilities.invokeAndWait(() -> {
                capture(assistant.getContentPane(),"pick-camera");
                check(all(assistant,JTextArea.class).stream().anyMatch(t -> t.getText().contains("模拟相机    3 帧")),"No simulator callbacks");
                System.out.println("PICK CAMERA PASS fresh callbacks=3");
            });
        }
        SwingUtilities.invokeAndWait(() -> {
            button(assistant,"清空").doClick(0);
            check(all(assistant,JLabel.class).stream().anyMatch(t -> "等待图像".equals(t.getText())),"Could not reset");
            assistant.setVisible(false);
            check(!Configuration.get().getMachine().isEnabled(),"Pick assistant enabled machine");
            System.out.println("PICK PASS cases=8 stale-reset=true motion=false");
        });
    }

    static void run(Path bom, Path cpl) throws Exception {
        ProductionPlan plan = ProductionPlan.read(bom,cpl);
        long expectedBottom = plan.points().stream().filter(p -> "Bottom".equals(p.side)).count();
        waitFor(() -> {
            for (Window w : Window.getWindows()) {
                if (w.isShowing() && w instanceof Dialog && ((Dialog)w).isModal()) {
                    check(w instanceof Welcome2_0Dialog, "Unexpected dialog " + w.getClass());
                    w.dispose();
                    return false;
                }
            }
            frame = MainFrame.get();
            if (frame == null || !frame.isShowing()) return false;
            var machine = Configuration.get().getMachine();
            check(!machine.isEnabled() && machine.getDrivers().stream().allMatch(
                    d -> d instanceof org.openpnp.machine.reference.driver.NullDriver), "Not the simulator");
            return button(frame,"生产向导").isEnabled();
        });
        SwingUtilities.invokeAndWait(() -> {
            frame.setSize(1510,930);
            ((JSplitPane)SwingUtilities.getAncestorOfClass(JSplitPane.class,frame.getTabs())).setDividerLocation(502);
            frame.validate();
            check(!frame.getDroLabel().isShowing(),"Tool DRO on dashboard");
            capture(frame.getContentPane(),"home");
            frame.setSize(1040,740);
            frame.validate();
            capture(frame.getContentPane(),"compact");
        });
        pick();
        SwingUtilities.invokeAndWait(() -> {
            button(frame,"生产向导").doClick(0);
            for (Window w : Window.getWindows()) {
                if (w instanceof ProductionDesk && w.isShowing()) desk = (ProductionDesk)w;
            }
            check(desk != null,"Missing desk");
            tabs = all(desk,JTabbedPane.class).get(0);
            check(!tabs.isEnabledAt(1),"Empty plan activated");
            capture(desk.getContentPane(),"import");
            button(desk,"载入练习").doClick(0);
        });
        waitFor(() -> tabs.getSelectedIndex() == 1);
        SwingUtilities.invokeAndWait(() -> {
            check(all(desk,JTable.class).get(0).getRowCount() == 4,"Example material count");
            tabs.setSelectedIndex(3);
            check(!button(desk,"导出 Reference CSV").isEnabled(),"Practice export");
            tabs.setSelectedIndex(0);
            desk.setFile(true,bom);
            desk.setFile(false,cpl);
            check(!tabs.isEnabledAt(3),"Stale plan");
            button(desk,"开始核对").doClick(0);
        });
        waitFor(() -> tabs.getSelectedIndex() == 1);
        SwingUtilities.invokeAndWait(() -> {
            capture(desk.getContentPane(),"materials");
            tabs.setSelectedIndex(2);
            capture(desk.getContentPane(),"preview");
            var layer = all(desk,JComboBox.class).get(0);
            layer.setSelectedIndex(1);
            check(all(desk,JTable.class).get(0).getRowCount()==expectedBottom,"Bottom preview");
            capture(desk.getContentPane(),"bottom");
            tabs.setSelectedIndex(3);
            check(!button(desk,"导出 Reference CSV").isEnabled(),"Confirmation missing");
            List<JCheckBox> boxes = all(desk,JCheckBox.class);
            check(boxes.size()==2,"Checks missing");
            boxes.forEach(b -> b.doClick(0));
            check(button(desk,"导出 Reference CSV").isEnabled(),"Cannot hand off");
            capture(desk.getContentPane(),"check");
            tabs.setSelectedIndex(4);
            capture(desk.getContentPane(),"inventory");
            JTable table = all(desk,JTable.class).get(0);
            table.getRowSorter().toggleSortOrder(4);
            check((Integer)table.getValueAt(0,4)==6,"Stock sorted as text");
            JCheckBox low = all(desk,JCheckBox.class).get(0);
            low.doClick(0);
            check(table.getRowCount()==1,"Low stock filter");
            low.doClick(0);
            button(desk,"重新读取").doClick(0);
            tabs.setSelectedIndex(3);
            check(!button(desk,"导出 Reference CSV").isEnabled(),"Stale stock approval");
            boxes.forEach(b -> b.doClick(0));
            check(button(desk,"导出 Reference CSV").isEnabled(),"Cannot reconfirm");
            tabs.setSelectedIndex(0);
            all(desk,JSpinner.class).get(0).setValue(100);
            tabs.setSelectedIndex(1);
            check(button(desk,"导出缺料单").isEnabled(),"No shortage");
            capture(desk.getContentPane(),"shortage");
            tabs.setSelectedIndex(3);
            check(!button(desk,"导出 Reference CSV").isEnabled(),"Stale approval");
            button(desk,"前往单板").doClick(0);
            check(frame.getTabs().getSelectedComponent()==frame.getBoardsTab(),"Boards tab not selected");
            desk.dispose();
        });

        Path target = profile.resolve("handoff.csv");
        plan.verifyInputs();
        Files.write(target,plan.referenceCsv(new StockBook(profile).items(),1,true));
        SwingUtilities.invokeLater(() -> {
            try { board = new ReferenceCsvImporter().importBoard(frame); }
            catch (Exception e) { throw new AssertionError(e); }
        });
        waitFor(() -> {
            for (Window w : Window.getWindows()) {
                if (w.isShowing() && w.getClass().getName().endsWith("CsvImporter$Dlg")) {
                    all((Container)w,JTextField.class).get(0).setText(target.toString());
                    JButton submit = button((Container)w,Translations.getString("CsvImporter.Import2Action.Name"));
                    SwingUtilities.invokeLater(() -> submit.doClick(0));
                    return true;
                }
            }
            return false;
        });
        waitFor(() -> {
            for (Window w : Window.getWindows()) {
                if (w.isShowing() && w instanceof Dialog && ((Dialog)w).isModal()
                        && !w.getClass().getName().endsWith("CsvImporter$Dlg")) {
                    capture((Container)w,"error");
                    throw new AssertionError("Import error " + ((Dialog)w).getTitle());
                }
            }
            return board != null;
        });
        check(board.getPlacements().size()==plan.points().size(),"Dropped placements");
        for (var p : plan.points()) {
            var placed = board.getPlacements().stream().filter(q -> q.getId().equals(p.ref)).findFirst().orElseThrow();
            var loc = placed.getLocation();
            check(loc.getX()==p.x && loc.getY()==p.y && (loc.getRotation()-p.angle)%360==0
                    && placed.getSide().name().equals(p.side)
                    && placed.getPart().getId().equals(p.demand.footprint+"-"+p.demand.code),"Mismatch " + p.ref);
        }
        check(!Configuration.get().getMachine().isEnabled(),"Machine enabled");
        System.out.println("PRODUCTION PASS points=" + plan.points().size() + " manual=" + plan.manualCount());
    }

    public static void main(String[] args) throws Exception {
        check(Boolean.getBoolean("openpnp.studio") && Boolean.getBoolean("openpnp.studio.zh"),"Studio required");
        output = Files.createDirectories(Path.of(args[0]));
        profile = Files.createTempDirectory("studio-planning-");
        System.setProperty("configDir",profile.toString());
        System.setProperty("user.home",profile.toString());
        Path bom = profile.resolve("test-bom.csv"), cpl = profile.resolve("test-cpl.csv");
        if (args.length == 3) {
            Files.copy(Path.of(args[1]),bom);
            Files.copy(Path.of(args[2]),cpl);
        }
        else {
            String path = "org/openpnp/studio/production/sample-";
            for (String ext : List.of("bom","cpl")) {
                try (var in = ClassLoader.getSystemResourceAsStream(path + ext + ".csv")) {
                    Files.copy(in,profile.resolve("test-" + ext + ".csv"));
                }
            }
        }
        var book = new StockBook(profile);
        int i = 0;
        for (var l : ProductionPlan.read(bom,cpl).match(book.items(),1)) {
            book.change(null,new Item(l.part.code,l.part.value,l.part.footprint,"A-0"+(++i),i*3+3,8));
        }
        new java.util.Timer(true).schedule(new java.util.TimerTask() {
            @Override public void run() {
                System.err.println("Production smoke timed out");
                Runtime.getRuntime().halt(2);
            }
        }, 180000);
        new Thread(() -> {
            try {
                run(bom,cpl);
                System.exit(0);
            }
            catch (Throwable error) {
                error.printStackTrace();
                System.exit(1);
            }
        }).start();
        org.openpnp.Main.main(new String[0]);
    }
}
