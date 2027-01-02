// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.openpnp.studio.pick.PickVision.format;
import java.awt.image.BufferedImage;
import java.util.List;
import org.openpnp.studio.pick.PickVision.Reading;

/** An immutable evidence bundle. There is deliberately no machine, pose or controller interface. */
public final class PickSession {
    public final String profile, height, trials, source;
    public final List<BufferedImage> frames;
    public final boolean practice;

    public PickSession(String profile, String height, String trials, String source, List<BufferedImage> frames,
            boolean practice) {
        this.profile=profile;
        this.height=height;
        this.trials=trials;
        this.source=source;
        this.frames=List.copyOf(frames);
        this.practice=practice || profile.contains("DEMO-") || height.contains("DEMO-") || trials.contains("DEMO-");
    }

    public static PickSession empty() {
        return new PickSession(PickProfile.TEMPLATE,HeightFit.HEADER+"\n",TrialReview.HEADER+"\n","尚未采图",List.of(),false);
    }

    public static final class Result {
        public final Reading reading;
        public final String title, report;
        public final boolean criteriaMet;
        private Result(Reading reading, String title, String report, boolean criteriaMet) {
            this.reading=reading;
            this.title=title;
            this.report=report;
            this.criteriaMet=criteriaMet;
        }
    }

    public Result evaluate() {
        StringBuilder notes=new StringBuilder(practice ? "练习数据 · 不得用于设备\n" : "离线分析 · 不构成运动或生产授权\n");
        notes.append("图像来源  ").append(source).append("    ").append(frames.size()).append(" 帧\n");
        String stage="输入";
        Reading first=null;
        try {
            PickProfile p=new PickProfile(profile);
            notes.append("记录标识  ").append(p.key).append("\n").append(p.mode).append("    英制 ").append(p.body)
                    .append("    ").append(p.dark ? "深色" : "浅色").append("目标\n");
            if (frames.size()!=1 && frames.size()!=3) {
                throw new IllegalArgumentException("请选择一张预览照片或三帧静止图像。");
            }
            stage="识别";
            var seen=new java.util.ArrayList<Reading>();
            int i=0;
            for (BufferedImage frame : frames) {
                i++;
                if (frame.getWidth()!=frames.get(0).getWidth() || frame.getHeight()!=frames.get(0).getHeight()) {
                    throw new IllegalArgumentException("连续帧分辨率不一致。");
                }
                Reading current=PickVision.locate(frame,p);
                if (first==null) {
                    first=current;
                }
                notes.append("\n第 ").append(i).append(" 帧   ΔX ").append(format(current.dx))
                        .append("   ΔY ").append(format(current.dy)).append(" mm   θ ").append(format(current.target.angle))
                        .append("°\n");
                for (Reading prev : seen) {
                    if (Math.hypot(current.dx-prev.dx,current.dy-prev.dy)>(p.micro ? .02 : .04)
                            || Math.abs(PickVision.axis(current.target.angle-prev.target.angle))>(p.micro ? 1 : 2)) {
                        throw new IllegalArgumentException("多帧中心或角度漂移，请等待稳定后重新采图。");
                    }
                }
                if (p.micro || seen.isEmpty()) {
                    seen.add(current);
                }
            }
            if (p.micro) {
                notes.append("\n0402 · 四边亚像素定位");
                if (seen.size()==3) {
                    double x=HeightFit.median(List.of(first.dx,seen.get(1).dx,seen.get(2).dx));
                    double y=HeightFit.median(List.of(first.dy,seen.get(1).dy,seen.get(2).dy));
                    notes.append("  三帧中位\nΔX ").append(format(x)).append("   ΔY ").append(format(y)).append(" mm\n");
                }
            }
            notes.append("\n相对画面中心，右为 +X，上为 +Y，逆时针为正。\n")
                    .append("外形 ").append(format(first.target.length)).append(" × ").append(format(first.target.width))
                    .append(" mm    灰度阈值 ").append(first.threshold).append("\n");
            if (p.tape) {
                notes.append("检测到一对定位孔。邻料间距 ")
                        .append(first.pitch==0 ? "未确认" : format(first.pitch)+" mm，仅参考").append("\n");
            }
            if (frames.size()!=3 || !p.verified) {
                return new Result(first,"仅预览，未进入测高",notes+"需三帧、现场核实的比例及批次信息。",false);
            }
            stage="测高";
            HeightFit z=HeightFit.evaluate(p,height);
            notes.append("\n").append(z.note).append("\n\n");
            stage="试吸";
            TrialReview review=TrialReview.analyze(p,trials);
            return new Result(first,review.title,notes+review.report,review.qualified && !practice);
        }
        catch (IllegalArgumentException invalid) {
            return new Result(stage.equals("识别") ? null : first,stage+"检查未通过",notes+"\n停止 · "+invalid.getMessage(),false);
        }
    }
}
