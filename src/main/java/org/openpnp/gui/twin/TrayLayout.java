// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.gui.twin;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.openpnp.gui.twin.MachineScene.Bin;

/** Visual annotations only. Nothing here knows how to move an axis or configure a feeder. */
public final class TrayLayout {
    public static final int LIMIT = 80;
    private TrayLayout() {
    }

    public static Bin bin(String name, String shape, double x, double y, double w, double d, double h, double angle) {
        String title = name.strip();
        if (title.isEmpty() || title.length() > 32 || title.startsWith("<") || title.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("请填写 1 至 32 个字符的名称。");
        }
        if (!List.of("rect", "round", "tray", "pcb").contains(shape)) {
            throw new IllegalArgumentException("无法识别该外形。");
        }
        for (double v : new double[] {x,y,w,d,h,angle}) {
            if (!Double.isFinite(v)) {
                throw new IllegalArgumentException("请填写有效数值。");
            }
        }
        if (x < 0 || x > 433 || y < 0 || y > 487) {
            throw new IllegalArgumentException("中心应位于模板范围内，X 为 0–433，Y 为 0–487。");
        }
        if (w <= 0 || w > 450 || d <= 0 || d > 500 || h <= 0 || h > 100 || Math.abs(angle) > 360) {
            throw new IllegalArgumentException("请核对长、宽、高和旋转角度。");
        }
        return new Bin(x,y,w,"round".equals(shape) ? w : d,h,angle,shape,title);
    }

    /** Two taught points: box centre and midpoint of the local +X edge. */
    public static double[] edge(double cx, double cy, double ex, double ey) {
        double width = 2 * Math.hypot(ex-cx, ey-cy);
        if (!Double.isFinite(width) || width < 0.5 || width > 450) {
            throw new IllegalArgumentException("边缘点与中心的距离无效。请对准右边中点。");
        }
        return new double[] {width, Math.toDegrees(Math.atan2(ey-cy,ex-cx))};
    }

    public static void write(Path destination, List<Bin> bins) throws IOException {
        if (bins.size() > LIMIT) {
            throw new IOException("物件数量超过限制。");
        }
        Properties p = new Properties();
        p.setProperty("format","LumenPnP-4.1-mm-1");
        p.setProperty("count", Integer.toString(bins.size()));
        for (int i = 0; i < bins.size(); i++) {
            Bin b = bins.get(i);
            p.setProperty(i+".name",b.name);
            p.setProperty(i+".shape",b.shape);
            if ("tray".equals(b.shape)) {
                p.setProperty(i+".grid", b.columns+","+b.rows);
            }
            p.setProperty(i+".geometry",b.cx+","+b.cy+","+b.width+","+b.depth+","+b.height+","+b.rotation);
        }
        Path temp = Files.createTempFile(destination.toAbsolutePath().getParent(), ".layout-", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp)) {
                p.store(out,"Visual objects only. No machine pose, pick points or motion commands.");
            }
            Files.move(temp,destination,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }
        finally {
            Files.deleteIfExists(temp);
        }
    }

    public static List<Bin> read(Path path) throws IOException {
        if (Files.size(path) > 131072) {
            throw new IOException("布局文件过大。");
        }
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(path)) {
            p.load(r);
        }
        if (!"LumenPnP-4.1-mm-1".equals(p.getProperty("format"))) {
            throw new IOException("布局版本不匹配。");
        }
        int count = Integer.parseInt(p.getProperty("count","-1"));
        if (count < 0 || count > LIMIT) {
            throw new IOException("物件数量无效。");
        }
        for (String key : p.stringPropertyNames()) {
            if (key.matches("[0-9]+[.].*") && Integer.parseInt(key.substring(0,key.indexOf('.'))) >= count) {
                throw new IOException("布局数量与条目不一致。");
            }
        }
        List<Bin> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String[] d = p.getProperty(i+".geometry","").split(",",-1);
            if (d.length != 6) {
                throw new IOException("布局坐标不完整。");
            }
            Bin item = bin(p.getProperty(i+".name",""),p.getProperty(i+".shape",""),Double.parseDouble(d[0]),
                Double.parseDouble(d[1]),Double.parseDouble(d[2]),Double.parseDouble(d[3]),
                Double.parseDouble(d[4]),Double.parseDouble(d[5]));
            String grid = p.getProperty(i+".grid");
            if (grid != null) {
                String[] sides = grid.split(",", -1);
                if (sides.length != 2) {
                    throw new IOException("分格参数不完整。");
                }
                item = item.withGrid(Integer.parseInt(sides[0]), Integer.parseInt(sides[1]));
            }
            list.add(item);
        }
        return list;
    }
}
