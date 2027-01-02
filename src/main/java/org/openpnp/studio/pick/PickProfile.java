// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Immutable setup for one batch, one fixture and one nozzle. Does not load machine configuration. */
public final class PickProfile {
    public static final String TEMPLATE = String.join("\n",
            "session=UNSET", "part=UNSET", "slot=UNSET", "tip=UNSET", "revision=UNSET",
            "mode=TAPE8", "body=0603", "contrast=DARK", "mmPerPixelX=0.01302", "mmPerPixelY=0.01309",
            "verified=NO", "topZ=UNKNOWN", "zUncertainty=0", "zMargin=0", "mechanical=0", "material=0",
            "vacLow=0", "vacHigh=0", "maxXY=0.05", "maxAngle=2", "");
    public final double sx, sy, length, width, margin, mechanical, material, low, high, tolerance, rotation;
    public final boolean tape, dark, verified, micro;
    public final String session, key, top, body, mode, tip;
    public final double uncertainty;

    public PickProfile(String raw) {
        Map<String,String> m = new LinkedHashMap<>();
        for (String line : raw.split("\\R")) {
            String row=line.strip();
            if (row.isEmpty() || row.startsWith("#")) {
                continue;
            }
            String[] pair=row.split("=",-1);
            if (pair.length!=2 || m.put(pair[0].strip(),pair[1].strip())!=null) {
                throw new IllegalArgumentException("配置项重复或格式错误，请使用每行一个键值对。");
            }
        }
        session = id(m,"session");
        String part = id(m,"part"), slot = id(m,"slot");
        tip = id(m,"tip");
        String rev = id(m,"revision");
        key = String.join("/", session,part,slot,tip,rev);
        mode = one(m,"mode","TAPE8","TRAY","LOOSE");
        tape = mode.equals("TAPE8");
        body = one(m,"body","0402","0603","0805");
        micro = body.equals("0402");
        length = micro ? 1.0 : body.equals("0603") ? 1.60 : 2.00;
        width = micro ? .5 : body.equals("0603") ? .80 : 1.25;
        dark = one(m,"contrast","DARK","LIGHT").equals("DARK");
        sx = bound(m.remove("mmPerPixelX"),.003,.05,"mmPerPixelX");
        sy = bound(m.remove("mmPerPixelY"),.003,.05,"mmPerPixelY");
        verified = one(m,"verified","YES","NO").equals("YES");
        if (verified && key.contains("UNSET")) {
            throw new IllegalArgumentException("请先填写批次、料号、料位、吸嘴与标定版本。");
        }
        top = m.remove("topZ");
        if (!"UNKNOWN".equals(top) && !"PARALLAX".equals(top)) {
            bound(top,-100,100,"topZ");
        }
        uncertainty = bound(m.remove("zUncertainty"),0,5,"zUncertainty");
        margin = bound(m.remove("zMargin"),0,5,"zMargin");
        mechanical = bound(m.remove("mechanical"),0,5,"mechanical");
        material = bound(m.remove("material"),0,5,"material");
        low = bound(m.remove("vacLow"),-1e6,1e6,"vacLow");
        high = bound(m.remove("vacHigh"),-1e6,1e6,"vacHigh");
        tolerance = bound(m.remove("maxXY"),.001,.25,"maxXY");
        rotation = bound(m.remove("maxAngle"),.05,10,"maxAngle");
        if (micro && (tolerance>.05 || rotation>2)) {
            throw new IllegalArgumentException("0402 试点上限为径向 0.05 mm、角度 2°，请按焊盘收紧。");
        }
        if (!m.isEmpty()) {
            throw new IllegalArgumentException("存在未知配置项，请对照原始模板。");
        }
    }

    private static String id(Map<String,String> m,String name) {
        String v = m.remove(name);
        if (v == null || !v.matches("[\\p{L}0-9_.-]{1,48}")) {
            throw new IllegalArgumentException("请核对标识 " + name + "，使用文字、数字、点、下划线或连字符。");
        }
        return v;
    }

    private static String one(Map<String,String> m,String name,String... options) {
        String value = m.remove(name);
        if (value == null || !Set.of(options).contains(value)) {
            throw new IllegalArgumentException(name+" 请填写 "+String.join(" 或 ",options));
        }
        return value;
    }

    static double bound(String raw, double min, double max, String name) {
        if (raw != null && raw.length()<=24 && raw.matches("[+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)")) {
            double value = Double.parseDouble(raw);
            if (Double.isFinite(value) && value>=min && value<=max) {
                return value;
            }
        }
        throw new IllegalArgumentException("请检查 "+name+" 数值，范围 "+min+" 至 "+max+"。");
    }
}
