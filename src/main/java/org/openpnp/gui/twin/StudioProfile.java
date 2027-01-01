// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.util.Arrays;
import java.util.Locale;
import org.openpnp.machine.reference.axis.ReferenceMappedAxis;
import org.openpnp.machine.reference.driver.GcodeDriver;
import org.openpnp.machine.reference.driver.SerialPortCommunications;
import org.openpnp.model.Length;
import org.openpnp.model.LengthUnit;
import org.openpnp.model.Location;
import org.openpnp.spi.Axis;
import org.openpnp.spi.Camera;
import org.openpnp.spi.ControllerAxis;
import org.openpnp.spi.Head;
import org.openpnp.spi.Machine;
import org.openpnp.spi.Nozzle;
import org.openpnp.spi.base.AbstractHead;

/** Read only local configuration. Never enumerate ports, capture a frame, or send a command. */
final class StudioProfile {
    double[] bottom, primary, secondary, left, right;
    String geometry = "请核对单机头与双吸嘴配置";
    String serial = "需要单个同步串口 GcodeDriver";
    boolean downCamera;

    static StudioProfile read(Machine machine) {
        StudioProfile p = new StudioProfile();
        try {
            if (machine.getDrivers().size() == 1 && machine.getDrivers().get(0).getClass() == GcodeDriver.class) {
                GcodeDriver driver = (GcodeDriver) machine.getDrivers().get(0);
                SerialPortCommunications s = driver.getSerial();
                boolean match = s.getBaud() == 115200 && "RtsCts".equals(s.getFlowControl().name())
                        && "Eight".equals(s.getDataBits().name()) && "One".equals(s.getStopBits().name())
                        && "None".equals(s.getParity().name());
                p.serial = !TwinPoseFeed.supported(machine, driver) ? "请核对串口、毫米单位、轴字母及模拟模式"
                        : match ? "配置匹配 115200 · 8N1 · RTS/CTS，连接需另验"
                        : "串口设置与 115200 · 8N1 · RTS/CTS 不同，请核对固件";
            }
            if (machine.getHeads().size() != 1) {
                return p;
            }
            Head head = machine.getDefaultHead();
            if (head instanceof AbstractHead) {
                AbstractHead h = (AbstractHead) head;
                p.primary = point(h.getCalibrationPrimaryFiducialLocation());
                p.secondary = point(h.getCalibrationSecondaryFiducialLocation());
            }
            int count = 0;
            for (Camera camera : machine.getCameras()) {
                if (camera.getLooking() == Camera.Looking.Up) {
                    p.bottom = point(camera.getHeadOffsets());
                    count++;
                }
            }
            if (count != 1) {
                p.bottom = null;
            }
            if (head.getNozzles().size() != 2) {
                return p;
            }
            Nozzle n1 = head.getNozzles().get(0);
            Nozzle n2 = head.getNozzles().get(1);
            if (axis(n1.getAxisRotation(), "B")) {
                Nozzle temp = n1;
                n1 = n2;
                n2 = temp;
            }
            p.left = point(n1.getHeadOffsets());
            p.right = point(n2.getHeadOffsets());
            p.geometry = mapping(n1, n2, p.left, p.right);
            if (!head.getCameras().isEmpty()) {
                Camera top = head.getDefaultCamera();
                Location offset = top.getHeadOffsets().convertToUnits(LengthUnit.Millimeters);
                p.downCamera = top.getLooking() == Camera.Looking.Down && top.getAxisX() == n1.getAxisX()
                        && top.getAxisY() == n1.getAxisY() && offset.getX() == 0 && offset.getY() == 0;
            }
            if (p.geometry == null && !p.downCamera) {
                p.geometry = "请核对下视相机的 XY 轴及机头原点";
            }
        }
        catch (Exception incomplete) {
            p.geometry = "配置不完整，无法确认机头结构";
        }
        return p;
    }

    private static boolean axis(Axis value, String letter) {
        return value instanceof ControllerAxis && letter.equals(((ControllerAxis) value).getLetter());
    }

    private static String mapping(Nozzle a, Nozzle b, double[] left, double[] right) {
        if (!axis(a.getAxisX(), "X") || !axis(a.getAxisY(), "Y") || a.getAxisX() != b.getAxisX()
                || a.getAxisY() != b.getAxisY() || !axis(a.getAxisRotation(), "A")
                || !axis(b.getAxisRotation(), "B")) {
            return "请核对共用 XY 和 A、B 旋转轴";
        }
        if (!axis(a.getAxisZ(), "Z") || !(b.getAxisZ() instanceof ReferenceMappedAxis)) {
            return "第二吸嘴必须使用反向映射 Z 轴";
        }
        ReferenceMappedAxis map = (ReferenceMappedAxis) b.getAxisZ();
        if (map.getInputAxis() != a.getAxisZ() || !reversed(mm(map.getMapInput0()), mm(map.getMapOutput0()),
                mm(map.getMapInput1()), mm(map.getMapOutput1()))) {
            return "当前 Z 联动与 v4.1 的 63 − Z 不符";
        }
        if (left == null || right == null || left[0] >= right[0]) {
            return "请核对 A 轴左嘴与 B 轴右嘴偏移";
        }
        return null;
    }

    static boolean reversed(double in0, double out0, double in1, double out1) {
        return Math.abs(in1 - in0) > 1e-6 && Math.abs(in0 + out0 - 63) < 1e-6
                && Math.abs(in1 + out1 - 63) < 1e-6;
    }

    private static double mm(Length value) {
        return value.convertToUnits(LengthUnit.Millimeters).getValue();
    }

    static double[] point(Location location) {
        if (location == null) {
            return null;
        }
        Location l = location.convertToUnits(LengthUnit.Millimeters);
        if (!Double.isFinite(l.getX()) || !Double.isFinite(l.getY()) || !Double.isFinite(l.getZ())
                || (l.getX() == 0 && l.getY() == 0)) {
            return null;
        }
        return new double[] {l.getX(), l.getY(), l.getZ()};
    }

    boolean sameConfiguration(StudioProfile other) {
        return sameGeometry(other) && java.util.Objects.equals(geometry, other.geometry)
                && serial.equals(other.serial) && downCamera == other.downCamera;
    }

    boolean sameGeometry(StudioProfile other) {
        return other != null && Arrays.equals(bottom, other.bottom) && Arrays.equals(primary, other.primary)
                && Arrays.equals(secondary, other.secondary) && Arrays.equals(left, other.left)
                && Arrays.equals(right, other.right);
    }

    // v4.1 places the two calibration fixtures on opposite Y sides of the up camera.
    // A projection alone also accepts the newer side-by-side fixture, far from the lens.
    boolean incompatibleLayout() {
        if (primary == null || bottom == null || secondary == null) {
            return false;
        }
        double dx = secondary[0] - primary[0], dy = secondary[1] - primary[1];
        double projection = dx * (bottom[0] - primary[0]) + dy * (bottom[1] - primary[1]);
        return !((primary[1] - bottom[1]) * (secondary[1] - bottom[1]) < 0
                && projection > 0 && projection < dx * dx + dy * dy);
    }

    String calibration() {
        if (bottom == null || primary == null || secondary == null) {
            return "校准待核对" + (primary == null ? " · 主片参考位" : "")
                    + (bottom == null ? " · 相机参考位" : "") + (secondary == null ? " · 次片未设置" : "");
        }
        return incompatibleLayout() ? "相机不在两片之间 · 请核对 v4.1 配置"
                : "底部相机投影在两片之间 · 请核对实物";
    }

    private static String position(double[] p) {
        return p == null ? "未设置" : String.format(Locale.ROOT, "X %.3f    Y %.3f    Z %.3f mm", p[0], p[1], p[2]);
    }

    String[][] checks() {
        return new String[][] {
            {"驱动与串口", serial}, {"双吸嘴", geometry == null ? "A 左嘴 · B 右嘴 · Z 反向联动" : geometry},
            {"顶部相机", downCamera ? "下视方向与机头原点匹配" : "请核对下视方向与 XY 轴"},
            {"主校准片", position(primary)}, {"底部上视相机", position(bottom)},
            {"次级校准片", position(secondary)}, {"位置关系", calibration()}
        };
    }
}
