// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.openpnp.studio.pick.PickVision.format;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Standalone offline entry point. No OpenPnP bootstrap, configuration, scripts, camera or motion. */
public final class PickBench {
    public static final String LABELS="key,id,expected,xPx,yPx,angleDeg";
    private PickBench() {
    }

    public static String score(Path dir, PickProfile p) throws IOException {
        int positive=0, correct=0, unsafe=0, falsePick=0, missed=0;
        var errors=new ArrayList<Double>();
        var details=new StringBuilder();
        Set<String> ids=new HashSet<>();
        for (String[] row : HeightFit.rows(PickFiles.text(dir,"labels.csv"),LABELS,p.key)) {
            String id=row[1];
            if (!ids.add(id.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("样本文件名重复。");
            }
            var image=PickFiles.readImage(dir.resolve(id+".png"));
            boolean ok="OK".equals(row[2]);
            double x=0, y=0, angle=0;
            if (ok) {
                positive++;
                x=PickProfile.bound(row[3],0,image.getWidth(),"xPx");
                y=PickProfile.bound(row[4],0,image.getHeight(),"yPx");
                angle=PickProfile.bound(row[5],-90,90,"angleDeg");
            }
            else if (row[2].equals("BLOCK") && (row[3]+row[4]+row[5]).isEmpty()) {
                unsafe++;
            }
            else {
                throw new IllegalArgumentException("标注应为 OK 加三个实测值，或 BLOCK 加三个空字段。");
            }
            details.append(id).append("  ");
            try {
                var t=PickVision.locate(image,p).target;
                if (!ok) {
                    falsePick++;
                    details.append("错误检出");
                }
                else {
                    double d=Math.hypot((t.x-x)*p.sx,(t.y-y)*p.sy);
                    double r=Math.abs(PickVision.axis(t.angle-angle));
                    errors.add(d);
                    boolean in=d<=Math.min(.05,p.tolerance) && r<=p.rotation;
                    if (in) {
                        correct++;
                    }
                    details.append(in ? "命中" : "超差").append("  ").append(format(d)).append(" mm  ")
                            .append(format(r)).append("°");
                }
            }
            catch (IllegalArgumentException invalid) {
                if (ok) {
                    missed++;
                }
                details.append(ok ? "漏检 " : "拒绝 ").append(invalid.getMessage());
            }
            details.append('\n');
        }
        errors.sort(Double::compare);
        double p95=errors.isEmpty() ? Double.POSITIVE_INFINITY : errors.get((int)Math.ceil(.95*errors.size())-1);
        boolean passed=unsafe>=20 && falsePick==0 && p95<=.05 && (p.micro
                ? positive>=100 && correct==positive : positive>=80 && correct>=positive*.95);
        return "单帧离线评估 · "+p.key+"\n正常命中 "+correct+"/"+positive+"    漏检 "+missed
                +"    危险样本错误检出 "+falsePick+"/"+unsafe+"\n已检出正常样本的中心误差 P95 "
                +(errors.isEmpty() ? "无数据" : format(p95)+" mm")+"\n"
                +(p.micro ? "0402 要求至少 100 张正常图全部命中，至少 20 张拒绝图零误检。\n" : "")
                +(passed ? "达到离线筛选门槛" : "未达到离线筛选门槛或样本不够")
                +"，不能代替机台验收。\n\n"+details;
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=2) {
            throw new IllegalArgumentException("PickBench examples | score | pairs | inspect 目录");
        }
        Path dir=Path.of(args[1]);
        String output;
        switch (args[0]) {
            case "examples":
                Files.createDirectory(dir);
                PickFiles.save(dir,PickSession.empty());
                for (var c : PickPractice.Case.values()) {
                    PickFiles.save(Files.createDirectory(dir.resolve(c.name())),PickPractice.sample(c));
                }
                System.out.println(dir);
                return;
            case "inspect":
                var r=PickFiles.load(dir).evaluate();
                output=r.title+"\n"+r.report;
                break;
            case "score":
                output=score(dir,new PickProfile(PickFiles.text(dir,"setup.txt")));
                break;
            case "pairs":
                output=PairTracker.extract(dir,new PickProfile(PickFiles.text(dir,"setup.txt")));
                break;
            default:
                throw new IllegalArgumentException("未知操作。");
        }
        Path dest=Files.createTempFile(dir,"pick-"+args[0]+"-",args[0].equals("pairs") ? ".csv" : ".txt");
        Files.writeString(dest,output,StandardOpenOption.TRUNCATE_EXISTING);
        System.out.println(dest);
    }
}
