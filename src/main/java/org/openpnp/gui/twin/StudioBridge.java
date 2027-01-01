// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Locale;
import javax.swing.*;

import org.openpnp.gui.MainFrame;
import org.openpnp.spi.Camera;
import org.openpnp.spi.Head;
import org.openpnp.spi.Machine;
import org.openpnp.model.Configuration;
import org.openpnp.model.LengthUnit;
import org.openpnp.model.Location;
import org.openpnp.spi.base.AbstractHead;

/** Read-only controller and camera adapter. Created on demand so the normal GUI need not render 3D. */
public final class StudioBridge implements StudioPanel.Observer {
    private final Machine machine;
    private final TwinPoseFeed feed;
    private final Configuration config;
    private final StudioPanel panel;
    private final JScrollPane scroll;

    public StudioBridge(MainFrame frame, Configuration config) {
        this.config=config;
        machine=config.getMachine();
        feed=TwinPoseFeed.observe(machine);
        panel=new StudioPanel(this,config.getConfigurationDirectory().toPath().resolve("studio-v41-layout.properties"),null);
        scroll=new JScrollPane(panel);
        scroll.setBorder(null);
        scroll.setMinimumSize(new Dimension(200,200));
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.getHorizontalScrollBar().setUnitIncrement(18);
        scroll.getViewport().addChangeListener(e -> {
            Dimension area=scroll.getViewport().getExtentSize();
            Dimension size=new Dimension(Math.max(790,area.width),Math.max(555,area.height));
            if (!size.equals(panel.getPreferredSize())) {
                panel.setPreferredSize(size);
                panel.revalidate();
            }
        });
        frame.getTabs().addTab("3D · LumenPnP",scroll);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                feed.close();
            }
        });
    }

    public void show(MainFrame frame) {
        try {
            Head head=machine.getDefaultHead();
            double[] bottom=null;
            for (Camera camera : machine.getCameras()) {
                if (camera.getLooking()==Camera.Looking.Up) {
                    bottom=xyz(camera.getLocation());
                    break;
                }
            }
            if (head.getNozzles().size()==2) {
                panel.scene.setNozzleOffsets(xyz(head.getNozzles().get(0).getHeadOffsets()),
                        xyz(head.getNozzles().get(1).getHeadOffsets()));
            }
            if (head instanceof AbstractHead) {
                AbstractHead h=(AbstractHead)head;
                panel.setCalibration(bottom,xyz(h.getCalibrationPrimaryFiducialLocation()),
                        xyz(h.getCalibrationSecondaryFiducialLocation()));
            }
        }
        catch (Exception missingConfiguration) {
            panel.setCalibration(null,null,null);
        }
        frame.getTabs().setSelectedComponent(scroll);
    }

    private static double[] xyz(Location location) {
        if (location==null) {
            return null;
        }
        Location l=location.convertToUnits(LengthUnit.Millimeters);
        if (!Double.isFinite(l.getX()) || !Double.isFinite(l.getY()) || !Double.isFinite(l.getZ())
                || (l.getX()==0 && l.getY()==0)) {
            return null;
        }
        return new double[]{l.getX(),l.getY(),l.getZ()};
    }

    @Override public StudioPanel.Reading latest() {
        if (machine!=config.getMachine()) {
            return new StudioPanel.Reading("配置已切换","请重启工作台后重新确认位置");
        }
        TwinPoseFeed.Snapshot s=feed.latest();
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
                return new StudioPanel.Reading("当前配置不受支持","仅显示 4.1 参考台面与自定义物件");
            default:
                return new StudioPanel.Reading("状态未知","无法确认位置，已隐藏机头");
        }
    }

    /** User aligns the existing head camera's crosshair. Do not read a commanded TCP as a measured point. */
    @Override public double[] crosshair() {
        try {
            TwinPoseFeed.Snapshot s=feed.latest();
            if (!s.isKnown() || config.getMachine()!=machine || machine.isBusy()) {
                return null;
            }
            Camera camera=machine.getDefaultHead().getDefaultCamera();
            if (camera.getLooking()!=Camera.Looking.Down) {
                return null;
            }
            Location loc=camera.getLocation().convertToUnits(LengthUnit.Millimeters);
            Location off=camera.getHeadOffsets().convertToUnits(LengthUnit.Millimeters);
            double x=loc.getX(),y=loc.getY();
            TwinPoseFeed.Snapshot after=feed.latest();
            if (!after.isKnown() || machine.isBusy() || after.x!=s.x || after.y!=s.y
                    || !Double.isFinite(Math.hypot(x-off.getX()-s.x,y-off.getY()-s.y))
                    || Math.hypot(x-off.getX()-s.x,y-off.getY()-s.y)>0.05) {
                return null;
            }
            return new double[]{x,y};
        }
        catch (Exception unavailable) {
            return null;
        }
    }
}
