// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.openpnp.studio.pick.PickProfile.bound;
import static org.openpnp.studio.pick.PickVision.format;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Samples are measured, signed residuals, not commands. Never apply a correction here. */
public final class TrialReview {
    public static final String HEADER = "key,id,phase,vacuum,vision,dxMm,dyMm,angleDeg,nozzleDeg";
    public final boolean qualified;
    public final String title, report;

    private TrialReview(boolean qualified,String title,String report) {
        this.qualified=qualified;
        this.title=title;
        this.report=report;
    }

    private static final class Samples {
        final List<Double> x=new ArrayList<>(), y=new ArrayList<>(), angle=new ArrayList<>(), radius=new ArrayList<>();
        void add(double dx,double dy,double a) {
            x.add(dx);
            y.add(dy);
            angle.add(a);
            radius.add(Math.hypot(dx,dy));
        }

        double spread() {
            double cx=HeightFit.median(x), cy=HeightFit.median(y), max=0;
            for (int i=0; i<x.size(); i++) {
                max=Math.max(max,Math.hypot(x.get(i)-cx,y.get(i)-cy));
            }
            return max;
        }

        double quantile(List<Double> samples,double q) {
            double[] a=samples.stream().mapToDouble(Math::abs).sorted().toArray();
            return a[(int)Math.ceil(q*a.length)-1];
        }

        String describe(String label) {
            return String.format(Locale.ROOT,
                    "%s · %d 颗\n  XY 中位 %.4f   P95 %.4f   最大 %.4f mm\n  角度绝对值中位 %.3f   P95 %.3f   最大 %.3f°\n",
                    label,x.size(),HeightFit.median(radius),quantile(radius,.95),quantile(radius,1),
                    HeightFit.median(angle.stream().map(Math::abs).collect(java.util.stream.Collectors.toList())),
                    quantile(angle,.95),quantile(angle,1));
        }

        boolean inBounds(PickProfile p) {
            return quantile(radius,1)<=p.tolerance && quantile(angle,1)<=p.rotation;
        }
    }

    public static TrialReview analyze(PickProfile p,String input) {
        var records=HeightFit.rows(input,HEADER,p.key);
        if (records.isEmpty()) {
            return new TrialReview(false,"等待试吸记录","先由现场负责人核对硬件与安全条件，按原流程试吸一颗。");
        }
        if (!p.verified || p.high<=p.low) {
            throw new IllegalArgumentException("请先标定本吸嘴的真空合格区间，确认空吸不在区间内。");
        }
        List<String> phases=List.of("PICK","VERIFY","PLACE");
        Samples pick=new Samples(), verify=new Samples(), place=new Samples();
        List<Samples> groups=List.of(pick,verify,place);
        FirstPass run=new FirstPass();
        int group=0;
        for (String[] r : records) {
            int next=phases.indexOf(r[2]);
            if (next<group || next>group+1 || (next>group && groups.get(group).x.size()<3)) {
                throw new IllegalArgumentException("记录须按 PICK、VERIFY、PLACE 排列，前两组各至少三颗。");
            }
            group=next;
            if (group==2 && p.micro) {
                run.record(r,p,place);
                continue;
            }
            if (!r[4].equals("OK")) {
                throw new IllegalArgumentException("样本 "+r[1]+" 视觉、吸取或落料异常。停止分析，请保留原始记录。");
            }
            double vacuum=bound(r[3],-1e6,1e6,"vacuum");
            if (vacuum<p.low || vacuum>p.high) {
                throw new IllegalArgumentException("样本 "+r[1]+" 真空超出本吸嘴范围，请检查空吸、堵塞或掉料。");
            }
            double dx=bound(r[5],-5,5,"dxMm"), dy=bound(r[6],-5,5,"dyMm");
            double angle=bound(r[7],-90,90,"angleDeg"), rotation=bound(r[8],-360,360,"nozzleDeg");
            if (Math.hypot(dx,dy)>.25 || Math.abs(angle)>10) {
                throw new IllegalArgumentException("样本 "+r[1]+" 偏差过大，禁止拟合。");
            }
            if (group==2 && rotation!=0) {
                throw new IllegalArgumentException("PLACE 采用测试板坐标，nozzleDeg 必须为 0。");
            }
            double a=Math.toRadians(-rotation);
            groups.get(group).add(dx*Math.cos(a)-dy*Math.sin(a),dx*Math.sin(a)+dy*Math.cos(a),angle);
        }

        String report=(p.micro ? "试吸和复测的真空及视觉记录合格。\n" :
                "共 "+records.size()+" 颗，记录内真空和视觉标记均合格。\n")+pick.describe("试吸");
        if (pick.x.size()<3) {
            return new TrialReview(false,"试吸样本不足",report+"至少三颗独立样本，不能复制同一行。");
        }
        double x=HeightFit.median(pick.x), y=HeightFit.median(pick.y), a=HeightFit.median(pick.angle);
        if (pick.spread()>.04 || pick.angle.stream().anyMatch(v -> Math.abs(v-a)>1.5)) {
            return new TrialReview(false,"偏差不稳定，停止学习",report+"检查料穴、镜头、吸嘴跳动和机械松动。");
        }
        boolean adjust=!pick.inBounds(p);
        if (Math.hypot(x,y)>.20 || Math.abs(a)>5) {
            return new TrialReview(false,"偏差超出建议范围",report+"核对标定和坐标符号，禁止限幅后直接套用。");
        }
        report+=adjust ? "初始取料方向的局部候选量（仅供验证）\n  ΔX "+format(x)+"    ΔY "+format(y)
                +" mm    角度残差 "+format(a)+"°\n不要叠加原底视补偿，未写入任何参数。\n"
                : "试吸已在公差内，建议保留原值。\n";
        if (verify.x.size()<3) {
            return new TrialReview(false,"等待独立复测",report+"冻结候选值，记录至少三颗新样件。");
        }
        report+=verify.describe("复测");
        if (!verify.inBounds(p) || verify.spread()>.04 || (adjust &&
                Math.max(verify.quantile(verify.radius,.95)/p.tolerance,verify.quantile(verify.angle,.95)/p.rotation)
                >=Math.max(pick.quantile(pick.radius,.95)/p.tolerance,pick.quantile(pick.angle,.95)/p.rotation))) {
            return new TrialReview(false,"复测未通过，撤销候选",report+"不应用建议，请核查夹具和标定。");
        }
        if (p.micro) {
            return run.review(place,report);
        }
        if (!place.x.isEmpty()) {
            report+=place.describe("独立试放");
            if (!place.inBounds(p)) {
                return new TrialReview(false,"试放超限，请停止",report+"检查板基准、贴装高度、释放和滑移。");
            }
        }
        if (place.x.size()<30) {
            return new TrialReview(false,"等待独立试放",report+"还缺 "+(30-place.x.size())+" 颗独立试放记录。");
        }
        return new TrialReview(true,"记录满足试点条件",report+"仅供工艺复核。不能替代机台验收或批量生产授权。");
    }

    /** One row per planned position, never per retry. Do not omit an unmeasurable failure. */
    private static final class FirstPass {
        private int total,passed;
        private String failure;

        void record(String[] row,PickProfile p,Samples measured) {
            String expected=String.format(Locale.ROOT,"P%03d",++total);
            if (!row[1].equals(expected)) {
                throw new IllegalArgumentException("0402 试放必须连续编号，缺少 "+expected+"。失败也要保留。");
            }
            String reason;
            switch (row[4]) {
                case "MISS": reason="漏吸";
                    break;
                case "DROP": reason="掉料";
                    break;
                case "RETRY": reason="重试";
                    break;
                case "FAIL": reason="失败或无法确认";
                    break;
                case "FIRST":
                    double vacuum=bound(row[3],-1e6,1e6,"vacuum");
                    double x=bound(row[5],-5,5,"dxMm"), y=bound(row[6],-5,5,"dyMm");
                    double angle=bound(row[7],-90,90,"angleDeg");
                    if (bound(row[8],-360,360,"nozzleDeg")!=0) {
                        throw new IllegalArgumentException("0402 试放必须使用板坐标，nozzleDeg 填 0。");
                    }
                    measured.add(x,y,angle);
                    if (vacuum<p.low || vacuum>p.high) {
                        reason="真空越界";
                    }
                    else if (Math.hypot(x,y)>p.tolerance || Math.abs(angle)>p.rotation) {
                        reason="落点或角度超差";
                    }
                    else {
                        passed++;
                        return;
                    }
                    break;
                default:
                    throw new IllegalArgumentException("0402 试放需明确首次结果，填 FIRST、RETRY、MISS、DROP 或 FAIL。");
            }
            if (failure==null) {
                failure=expected+" · "+reason;
            }
        }

        TrialReview review(Samples measured,String report) {
            boolean met=total>=100 && failure==null;
            String title="0402 首次合格 "+passed+"/"+total;
            String summary="连续试放目标 · 至少 100 颗，首次全部合格\n";
            if (failure!=null) {
                summary+="首个异常 "+failure+"。本批未达标，停止并保留失败记录。\n";
            }
            else if (!met) {
                summary+="样本不足，还缺 "+(100-total)+" 颗独立试放记录。\n";
            }
            else {
                summary+="仅本批记录达标，不代表长期良率。\n";
            }
            if (!measured.x.isEmpty()) {
                summary+=measured.describe("标记 FIRST 的落点")
                        +"板坐标中位偏差 X "+format(HeightFit.median(measured.x))
                        +"  Y "+format(HeightFit.median(measured.y))+" mm\n";
            }
            return new TrialReview(met,title,summary+"\n"+report);
        }
    }
}
