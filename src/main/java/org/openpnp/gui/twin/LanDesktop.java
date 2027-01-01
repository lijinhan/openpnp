// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.Window;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.openpnp.gui.MainFrame;
import org.openpnp.gui.lan.LanServer;
import org.openpnp.gui.lan.LanServer.Conflict;
import org.openpnp.gui.twin.MachineScene.Bin;
import org.openpnp.model.Configuration;
import org.openpnp.spi.Machine;

/** Explicit, non-motion controls. No UI event injection or calls to machine actions. */
public final class LanDesktop implements LanServer.Desktop {
    private final MainFrame frame;
    private final Machine machine;
    private final StudioBridge bridge;
    private final StudioPanel panel;
    private final Map<String, Component> pages = new LinkedHashMap<>();

    public LanDesktop(MainFrame frame, StudioBridge bridge, Machine machine) {
        this.frame = frame;
        this.machine = machine;
        this.bridge = bridge;
        panel = bridge.panel();
        pages.put("三维工作台", bridge.view());
        pages.put("任务", frame.getJobTab());
        pages.put("拼板", frame.getPanelsTab());
        pages.put("单板", frame.getBoardsTab());
        pages.put("元件库", frame.getPartsTab());
        pages.put("封装库", frame.getPackagesTab());
        pages.put("视觉", frame.getVisionSettingsTab());
        pages.put("飞达", frame.getFeedersTab());
        pages.put("机器配置", frame.getMachineSetupTab());
        pages.put("问题与解决方案", frame.getIssuesAndSolutionsTab());
    }

    private String blocked() {
        if (!frame.isShowing() || !frame.isEnabled() || machine != Configuration.get().getMachine()) {
            return "工作台暂时不可操作";
        }
        if (machine.isBusy() || !"Stopped".equals(frame.getJobTab().getJobRunState())) {
            return "设备或作业正在使用，请在本机完成操作";
        }
        if (panel.editingLayout() || frame.hasActiveInstructions()) {
            return "本机正在编辑或执行向导";
        }
        for (Window w : Window.getWindows()) {
            if (w.isShowing() && w instanceof Dialog && ((Dialog)w).isModal()) {
                return "请先处理本机对话框";
            }
        }
        return "";
    }

    @Override public Object state(boolean edit) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("edit", edit);
        state.put("blocked", blocked());
        var job = frame.getJobTab().getJob();
        state.put("job", job == null || job.getFile() == null ? "未命名任务" : job.getFile().getName());
        state.put("run", frame.getJobTab().getJobRunState());
        state.put("progress", frame.studioProgress());
        state.put("enabled", machine.isEnabled());
        state.put("busy", machine.isBusy());
        state.put("pages", List.copyOf(pages.keySet()));
        state.put("page", pages.entrySet().stream()
                .filter(e -> frame.getTabs().getSelectedComponent() == e.getValue())
                .map(Map.Entry::getKey).findFirst().orElse("其他页面"));
        StudioPanel.Reading reading = bridge.latest();
        state.put("position", reading.title);
        state.put("detail", reading.detail);
        state.put("checks", StudioProfile.read(machine).checks());
        state.put("items", List.copyOf(panel.items));
        state.put("revision", panel.layoutRevision);
        state.put("dirty", panel.save.isEnabled());
        state.put("saved", panel.load.isEnabled());
        return state;
    }

    @Override public void apply(Map<String, String> fields) {
        String lock = blocked();
        if (!lock.isEmpty()) {
            throw new Conflict(lock);
        }
        String command = fields.getOrDefault("command", "");
        if ("page".equals(command)) {
            Component page = pages.get(fields.get("page"));
            int index = page == null ? -1 : frame.getTabs().indexOfComponent(page);
            if (index < 0 || !frame.getTabs().isEnabledAt(index)) {
                throw new Conflict("此页面不可用。");
            }
            frame.getTabs().setSelectedIndex(index);
        }
        else if ("top".equals(command) || "angle".equals(command)) {
            bridge.show(frame);
            if ("top".equals(command)) {
                panel.scene.setView(0, 89, 1);
            }
            else {
                panel.scene.resetView();
            }
        }
        else {
            layout(panel, command, fields);
        }
    }

    static void layout(StudioPanel panel, String command, Map<String, String> input) {
        if (panel.editingLayout() || !Long.toString(panel.layoutRevision).equals(input.get("revision"))) {
            throw new Conflict("布局正在编辑或已经变化，请刷新后重试。");
        }
        if ("load".equals(command)) {
            if (panel.save.isEnabled()) {
                throw new Conflict("本机有未保存的修改，不能载入。");
            }
            panel.loadLayout();
            if (Long.toString(panel.layoutRevision).equals(input.get("revision"))) {
                throw new Conflict("布局文件不可用，已保留原布局。");
            }
            return;
        }
        if ("save".equals(command)) {
            if (!panel.save.isEnabled() || !"yes".equals(input.get("confirm"))) {
                throw new Conflict("请确认保存布局。");
            }
            try {
                panel.writeLayout();
            }
            catch (IOException ex) {
                throw new Conflict("保存失败，请在桌面检查目录权限。");
            }
            return;
        }
        List<Bin> next = new ArrayList<>(panel.items);
        int index = Integer.parseInt(input.get("index"));
        if (index < -1 || index >= next.size()) {
            throw new IllegalArgumentException();
        }
        if ("remove".equals(command) && index >= 0 && "yes".equals(input.get("confirm"))) {
            next.remove(index);
        }
        else if ("update".equals(command)) {
            String shape = input.getOrDefault("shape", "");
            Bin item = TrayLayout.bin(input.getOrDefault("name", ""), shape, number(input, "cx"),
                    number(input, "cy"), number(input, "width"), number(input, "depth"),
                    number(input, "height"), number(input, "rotation"));
            if ("tray".equals(shape)) {
                item = item.withGrid(Integer.parseInt(input.get("columns")), Integer.parseInt(input.get("rows")));
            }
            if (index == -1) {
                if (next.size() >= TrayLayout.LIMIT) {
                    throw new Conflict("物件数量已达上限。");
                }
                index = next.size();
                next.add(item);
            }
            else {
                next.set(index, item);
            }
        }
        else {
            throw new IllegalArgumentException();
        }
        panel.items.clear();
        panel.items.addAll(next);
        panel.refresh(Math.min(index, next.size() - 1), true);
    }

    private static double number(Map<String, String> input, String key) {
        return Double.parseDouble(input.getOrDefault(key, ""));
    }

    private StudioProfile previewProfile;
    private long previewRevision;
    private final Map<String, LanServer.Picture> pictures = new LinkedHashMap<>();

    // Always static. Only keep the two current views. No live position enters this cache.
    @Override public LanServer.Picture preview(String view) {
        StudioProfile profile = StudioProfile.read(machine);
        if (panel.layoutRevision != previewRevision || !profile.sameGeometry(previewProfile)) {
            pictures.clear();
            previewRevision = panel.layoutRevision;
            previewProfile = profile;
        }
        return pictures.computeIfAbsent(view, key -> new StaticPreview(key, profile, List.copyOf(panel.items)));
    }

    private static final class StaticPreview implements LanServer.Picture {
        private final String view;
        private final StudioProfile profile;
        private final List<Bin> items;
        private byte[] png;

        StaticPreview(String view, StudioProfile profile, List<Bin> items) {
            this.view = view;
            this.profile = profile;
            this.items = items;
        }

        @Override public synchronized byte[] render() throws IOException {
            if (png != null) {
                return png;
            }
            MachineSceneRenderer renderer = new MachineSceneRenderer(960, 600);
            boolean top = "top".equals(view);
            renderer.begin(top ? 0 : 26, top ? 89 : 35, 1.08, 0, 0);
            new MachineSceneModel(renderer).draw(null,
                    profile.bottom == null ? MachineSceneModel.BOTTOM : profile.bottom,
                    profile.primary == null ? MachineSceneModel.PRIMARY : profile.primary,
                    profile.secondary, null, null, items);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(renderer.image, "png", out);
            png = out.toByteArray();
            return png;
        }
    }
}
