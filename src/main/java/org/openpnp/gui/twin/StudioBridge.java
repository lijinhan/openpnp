// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;
import javax.swing.*;

import org.openpnp.gui.MainFrame;
import org.openpnp.spi.Camera;
import org.openpnp.spi.Machine;
import org.openpnp.model.Configuration;
import org.openpnp.model.LengthUnit;
import org.openpnp.model.Location;

/** Read-only controller and camera adapter. Created on demand so the normal GUI need not render 3D. */
public final class StudioBridge implements StudioPanel.Observer {
    private StudioProfile profile;
    private final MainFrame frame;
    private final Machine machine;
    private final TwinPoseFeed feed;
    private final Configuration config;
    private final StudioPanel panel;
    private final JScrollPane scroll;

    public StudioBridge(MainFrame frame, Configuration config) {
        this.frame=frame;
        this.config=config;
        machine=config.getMachine();
        feed=TwinPoseFeed.observe(machine);
        panel=new StudioPanel(this,config.getConfigurationDirectory().toPath().resolve("studio-v41-layout.properties"),null);
        boolean production = Boolean.getBoolean("openpnp.studio");
        if (production) {
            panel.main.add(new ProductionHome(frame,config.getConfigurationDirectory().toPath()),
                    java.awt.BorderLayout.NORTH);
        }
        scroll=new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.setMinimumSize(new Dimension(200,200));
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.getHorizontalScrollBar().setUnitIncrement(18);
        // The viewport expands a non-scrollable view to fill the available space.
        panel.setPreferredSize(new Dimension(476,production ? 610 : 555));
        frame.getTabs().addTab("3D · LumenPnP",scroll);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                feed.close();
            }
        });
    }

    StudioPanel panel() {
        return panel;
    }

    JScrollPane view() {
        return scroll;
    }

    public boolean isView(java.awt.Component tab) {
        return tab == scroll;
    }

    public void show(MainFrame frame) {
        StudioProfile next = StudioProfile.read(machine);
        if (profile != null && !next.sameConfiguration(profile)) {
            feed.configurationChanged();
        }
        refreshProfile(next);
        frame.getTabs().setSelectedComponent(scroll);
    }

    private void refreshProfile(StudioProfile next) {
        if (!next.sameGeometry(profile)) {
            panel.scene.setNozzleOffsets(next.left, next.right);
            panel.setCalibration(next.bottom, next.primary, next.secondary);
        }
        profile = next;
        panel.setProfile(next);
    }

    @Override public StudioPanel.Reading latest() {
        if (machine!=config.getMachine()) {
            return new StudioPanel.Reading("配置已切换","请重启工作台后重新确认位置");
        }
        TwinPoseFeed.Snapshot s=feed.latest();
        // The first poll runs during StudioPanel construction.
        if (panel != null) {
            StudioProfile next = StudioProfile.read(machine);
            if (!next.sameConfiguration(profile)) {
                feed.configurationChanged();
                refreshProfile(next);
                s=feed.latest();
            }
            if (next.incompatibleLayout()) {
                return new StudioPanel.Reading("布局与 v4.1 不符","核对校准片与相机位置 · 已隐藏机头");
            }
            if (s.isKnown() && next.geometry != null) {
                return new StudioPanel.Reading("机头映射待核对", next.geometry);
            }
        }
        switch (s.status) {
            case CONFIRMED:
                return new StudioPanel.Reading("已收到坐标",String.format(Locale.ROOT,
                        "回报距今 %.1f 秒  ·  非编码器实测",s.ageMillis/1000.0), s.x,s.y,s.z,s.a,s.b);
            case UNHOMED:
                return new StudioPanel.Reading("尚未确认回零","未观察到完整回零，已隐藏机头");
            case DISCONNECTED:
            case CLOSED:
                return new StudioPanel.Reading("设备未连接","未取得可信位置，已隐藏机头");
            case MOVING:
                return new StudioPanel.Reading("尚未确认停止","等待运动结束后的坐标回报");
            case STALE:
                return new StudioPanel.Reading("坐标已过期","已隐藏机头，等待控制器回报");
            case WAITING:
                return new StudioPanel.Reading("等待位置回报","等待新的五轴回报");
            case UNSUPPORTED:
                return new StudioPanel.Reading("当前配置不受支持","模拟器或非标准驱动 · 仅显示参考台面");
            default:
                return new StudioPanel.Reading("回报无效","请检查通信和指令顺序，需重新确认回零");
        }
    }

    /** User aligns the existing head camera's crosshair. Do not read a commanded TCP as a measured point. */
    @Override public long session() {
        return feed.session();
    }

    @Override public double[] crosshair() {
        try {
            TwinPoseFeed.Snapshot s=feed.latest();
            if (!s.isKnown() || config.getMachine()!=machine || machine.isBusy()) {
                return null;
            }
            Camera camera=machine.getDefaultHead().getDefaultCamera();
            StudioProfile current = StudioProfile.read(machine);
            if (current.geometry != null || current.incompatibleLayout() || !current.sameConfiguration(profile)
                    || camera.getLooking()!=Camera.Looking.Down
                    || frame.getCameraViews().getCameraView(camera) == null
                    || !frame.getCameraViews().getCameraView(camera).isShowing()) {
                return null;
            }
            Location loc=camera.getLocation().convertToUnits(LengthUnit.Millimeters);
            Location off=camera.getHeadOffsets().convertToUnits(LengthUnit.Millimeters);
            TwinPoseFeed.Snapshot after=feed.latest();
            return confirmedPoint(s, after, machine.isBusy() || config.getMachine() != machine, loc, off);
        }
        catch (Exception unavailable) {
            return null;
        }
    }

    // Compare the application/tool location, but return only the observed XY plus the camera offset.
    static double[] confirmedPoint(TwinPoseFeed.Snapshot before, TwinPoseFeed.Snapshot after,
            boolean busy, Location location, Location offset) {
        if (busy || !before.isKnown() || !after.isKnown() || before.sequence != after.sequence
                || before.x != after.x || before.y != after.y || before.z != after.z
                || before.a != after.a || before.b != after.b) {
            return null;
        }
        double x = before.x + offset.getX(), y = before.y + offset.getY();
        double delta = Math.hypot(location.getX() - x, location.getY() - y);
        if (!Double.isFinite(delta) || delta > 0.05 || x < 0 || y < 0 || x > 433 || y > 487) {
            return null;
        }
        return new double[] {x, y};
    }
}
