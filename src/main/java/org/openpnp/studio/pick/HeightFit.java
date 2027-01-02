// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.openpnp.studio.pick.PickProfile.bound;
import static org.openpnp.studio.pick.PickVision.format;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Offline optical estimate from repeated lateral displacements at two reference planes. */
public final class HeightFit {
    public static final String HEADER = "key,id,plane,zMm,travelMm,xBeforePx,xAfterPx";
    public final double z, error;
    public final String note;

    private HeightFit(double z, double error, String note) {
        this.z = z;
        this.error = error;
        this.note = note;
    }

    static double median(List<Double> values) {
        double[] a=values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return (a[a.length/2]+a[(a.length-1)/2])/2;
    }

    static List<String[]> rows(String text,String header,String key) {
        if (text.length()>262144) {
            throw new IllegalArgumentException("记录过大，请按批次拆分。");
        }
        String[] input=text.strip().split("\\R");
        if (!input[0].equals(header) || input.length>1001) {
            throw new IllegalArgumentException("请检查 CSV 表头与行数，最多 1000 行。");
        }
        int size=header.split(",").length;
        List<String[]> rows=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for (int i=1; i<input.length; i++) {
            String[] cells=Arrays.stream(input[i].split(",",-1)).map(String::strip).toArray(String[]::new);
            if (cells.length!=size || !cells[0].equals(key) || !cells[1].matches("[A-Za-z0-9_.-]{1,32}")
                    || !seen.add(cells[1])) {
                throw new IllegalArgumentException("第 "+(i+1)+" 行标识、列数、批次或重复样本有误。预期 "+key);
            }
            rows.add(cells);
        }
        return rows;
    }

    public static HeightFit evaluate(PickProfile p,String csv) {
        if (p.top.equals("UNKNOWN")) {
            throw new IllegalArgumentException("高度未知，请取得顶面示教值或独立验证双高度标定。");
        }
        if (!p.verified || p.mechanical<=0 || p.material<=0 || p.margin<=0 || p.uncertainty<=0) {
            throw new IllegalArgumentException("未核实标定、机械误差、材料公差、测高不确定度或安全余量。");
        }
        double z=0, error=p.uncertainty;
        String source="已示教顶面";
        List<String[]> records=rows(csv,HEADER,p.key);
        if (p.top.equals("PARALLAX")) {
            Map<String,List<Double>> scale=new LinkedHashMap<>();
            Map<String,Double> known=new LinkedHashMap<>();
            for (String plane : List.of("A","B","CHECK","TARGET")) {
                scale.put(plane,new ArrayList<>());
            }
            for (String[] r : records) {
                String plane=r[2];
                if (!scale.containsKey(plane)) {
                    throw new IllegalArgumentException("测高分组只能是 A、B、CHECK、TARGET。");
                }
                if (!plane.equals("TARGET")) {
                    double v=bound(r[3],-100,100,"zMm");
                    if (known.computeIfAbsent(plane,k -> v)!=v) {
                        throw new IllegalArgumentException("同一标定面存在多个高度。");
                    }
                }
                else if (!r[3].isEmpty()) {
                    throw new IllegalArgumentException("目标高度列必须留空。");
                }
                double dx=bound(r[4],-50,50,"travelMm");
                double du=bound(r[5],0,5000,"xBeforePx")-bound(r[6],0,5000,"xAfterPx");
                if (Math.abs(du)<50 || Math.abs(dx)<1 || dx*du<=0) {
                    throw new IllegalArgumentException("视差过小或相机方向不符。");
                }
                double value=dx/du;
                if (Math.abs(value/p.sx-1)>.30) {
                    throw new IllegalArgumentException("测得比例与相机标定相差过大。");
                }
                scale.get(plane).add(value);
            }
            for (var entry : scale.entrySet()) {
                if (entry.getValue().size()<3) {
                    throw new IllegalArgumentException(entry.getKey()+" 至少需要三次独立测量。");
                }
            }
            double a=known.get("A"), b=known.get("B"), check=known.get("CHECK");
            double sa=median(scale.get("A")), sb=median(scale.get("B"));
            if (!(a<check && check<b) || sa-sb<.005*sa) {
                throw new IllegalArgumentException("校验面必须位于两标定面之间，且较高面每像素长度应明显减小。");
            }
            double slope=(b-a)/(sb-sa);
            z=a+(median(scale.get("TARGET"))-sa)*slope;
            double worst=0;
            for (var entry : scale.entrySet()) {
                double reference=known.getOrDefault(entry.getKey(),z);
                for (double sample : entry.getValue()) {
                    double projected=a+(sample-sa)*slope;
                    if (entry.getKey().equals("TARGET") && (projected<a || projected>b)) {
                        throw new IllegalArgumentException("目标超出标定区间，禁止外推。");
                    }
                    worst=Math.max(worst,Math.abs(projected-reference));
                }
            }
            error += worst;
            source="多视点估计，最大残差 "+format(worst)+" mm";
        }
        else {
            if (!records.isEmpty()) {
                throw new IllegalArgumentException("存在测高数据，请用 PARALLAX 或移除无关测量行。");
            }
            z=Double.parseDouble(p.top);
        }
        double budget=error+p.mechanical+p.material;
        if (budget>=p.margin) {
            throw new IllegalArgumentException("Z 误差预算 "+format(budget)+" mm 未小于余量 "+format(p.margin)+" mm。");
        }
        return new HeightFit(z,budget,source+"\n顶面 Z "+format(z)+" mm    总误差预算 "+format(budget)
                +" mm    余量 "+format(p.margin)+" mm\n只评估顶面，未生成吸嘴下降指令。");
    }
}
