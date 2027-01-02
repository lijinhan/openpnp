// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Measures a contrasting, isolated rectangular body. All outputs are image-relative. */
public final class PickVision {
    private PickVision() {
    }

    public static final class Feature {
        public final double x, y, angle, length, width, fill;
        Feature(double x, double y, double angle, double length, double width, double fill) {
            this.x = x;
            this.y = y;
            this.angle = angle;
            this.length = length;
            this.width = width;
            this.fill = fill;
        }
    }

    public static final class Reading {
        public final Feature target;
        public final List<Feature> holes;
        public final double dx, dy, pitch, sx, sy;
        public final int threshold;
        Reading(Feature target, List<Feature> holes, double dx, double dy, double pitch, int threshold, double sx, double sy) {
            this.sx = sx;
            this.sy = sy;
            this.target = target;
            this.holes = List.copyOf(holes);
            this.dx = dx;
            this.dy = dy;
            this.pitch = pitch;
            this.threshold = threshold;
        }
    }

    public static double axis(double degrees) {
        return degrees - 180 * Math.floor((degrees + 90) / 180);
    }

    private static int threshold(int[] hist, long sum, int n) {
        double best = 0;
        long left = 0;
        int count = 0, cut = -1;
        for (int i=0; i<255; i++) {
            left += (long)i * hist[i];
            count += hist[i];
            if (count == 0 || count == n) {
                continue;
            }
            double separation = (sum-left)/(double)(n-count) - left/(double)count;
            double score = separation * separation * count * (n-count);
            if (score > best) {
                best = score;
                cut = separation >= 35 ? i : -1;
            }
        }
        if (cut < 0) {
            throw new IllegalArgumentException("对比度不足，请检查光照、焦距和遮挡。");
        }
        return cut;
    }

    /** Connected component principal axes and oriented bounds, in physical image units. */
    private static Feature rectangle(int[] pixels, int count, int w, double sx, double sy) {
        double x = 0, y = 0, xx = 0, yy = 0, xy = 0;
        for (int i=0; i<count; i++) {
            double u = (pixels[i]%w + .5)*sx, v = -(pixels[i]/w + .5)*sy;
            x += u;
            y += v;
            xx += u*u;
            xy += u*v;
            yy += v*v;
        }
        x /= count;
        y /= count;
        double a = Math.atan2(2*(xy/count-x*y),xx/count-x*x-yy/count+y*y)/2;
        double cos = Math.cos(a), sin = Math.sin(a);
        double lo = 0, hi = 0, bottom = 0, top = 0;
        for (int i=0; i<count; i++) {
            double u = (pixels[i]%w+.5)*sx-x, v = -(pixels[i]/w+.5)*sy-y;
            double s = u*cos+v*sin, t = v*cos-u*sin;
            lo = Math.min(s,lo);
            hi = Math.max(s,hi);
            bottom = Math.min(t,bottom);
            top = Math.max(t,top);
        }
        double length = hi-lo+sx, width = top-bottom+sy;
        return new Feature(x/sx,-y/sy,axis(Math.toDegrees(a)),length,width,count*sx*sy/(length*width));
    }

    private static boolean near(double value, double expected, double tolerance) {
        return Math.abs(value-expected) <= tolerance;
    }

    static double pitch(List<Feature> bodies, Feature target, double sx, double sy) {
        // Estimate only when there are matching neighbours on BOTH sides.
        double best = Double.POSITIVE_INFINITY;
        for (Feature a : bodies) {
            if (a == target || Math.abs(axis(a.angle-target.angle)) > 8) {
                continue;
            }
            double d = Math.hypot((a.x-target.x)*sx,(a.y-target.y)*sy);
            if (d < 1.65 || d >= best) {
                continue;
            }
            for (Feature b : bodies) {
                if (b != target && b != a && Math.abs(axis(b.angle-target.angle)) <= 8
                        && Math.hypot((a.x+b.x-2*target.x)*sx,(a.y+b.y-2*target.y)*sy) < .18) {
                    best = d;
                }
            }
        }
        return Double.isFinite(best) ? best : 0;
    }

    public static Reading locate(BufferedImage image, PickProfile p) {
        int w=image.getWidth(), h=image.getHeight();
        checkSize(w,h);
        double sx=p.sx, sy=p.sy;
        if (p.micro && p.width/Math.max(sx,sy)<24) {
            throw new IllegalArgumentException("0402 短边不足 24 像素，请复核上相机标尺与光学分辨率。");
        }
        int[] pixels = image.getRGB(0,0,w,h,null,0,w);
        int[] hist = new int[256];
        long sum = 0;
        for (int i=0; i<pixels.length; i++) {
            int color = pixels[i];
            if ((color >>> 24) != 255) {
                throw new IllegalArgumentException("请使用不透明的原始相机图像。");
            }
            int gray = (77*(color>>16&255)+150*(color>>8&255)+29*(color&255))>>8;
            pixels[i] = gray;
            hist[gray]++;
            sum += gray;
        }
        int cut = threshold(hist,sum,pixels.length);
        // The second pass uses unthresholded intensities on the target edges only.
        byte[] gray = p.micro ? new byte[pixels.length] : null;
        for (int i=0; i<pixels.length; i++) {
            if (gray!=null) {
                gray[i]=(byte)pixels[i];
            }
            pixels[i] = (pixels[i] <= cut) == p.dark ? 1 : 0;
        }
        List<Feature> parts = new ArrayList<>(), holes = new ArrayList<>();
        int[] queue = new int[pixels.length], steps = {-1,1,-w,w};
        boolean obstruction = false;
        for (int i=0; i<pixels.length; i++) {
            if (pixels[i] == 0) {
                continue;
            }
            queue[0] = i;
            pixels[i] = 0;
            boolean edge = false, central = false;
            int count = 1;
            for (int j=0; j<count; j++) {
                int at = queue[j], x=at%w, y=at/w;
                if (x == 0 || x == w-1 || y == 0 || y == h-1) {
                    edge = true;
                }
                if (Math.abs(x-w/2)*sx < .25 && Math.abs(y-h/2)*sy < .25) {
                    central = true;
                }
                for (int step : steps) {
                    if ((step==-1 && x==0) || (step==1 && x==w-1)) {
                        continue;
                    }
                    int n = at+step;
                    if (n>=0 && n<pixels.length && pixels[n] != 0) {
                        pixels[n] = 0;
                        queue[count++] = n;
                    }
                }
            }
            if (count < 30 || count*sx*sy < .03) {
                continue;
            }
            if (edge || count*sx*sy > 8) {
                obstruction |= central;
                continue;
            }
            Feature f = rectangle(queue,count,w,sx,sy);
            if (near(f.length,p.length,p.length*.19) && near(f.width,p.width,p.width*.19)
                    && f.fill >= .82 && f.length/f.width >= 1.3) {
                parts.add(f);
            }
            // A dark resistor with two reflective terminations may only segment its core.
            // This is a seed only. MicroEdges must see both terminals and both outer edges.
            else if (p.micro && p.dark && f.length>=.62 && f.length<.81
                    && near(f.width,.5,.08) && f.length/f.width>=1.2 && f.fill>=.82) {
                parts.add(f);
            }
            else if (near(f.length,1.5,.17) && near(f.width,1.5,.17) && near(f.fill,.785,.085)) {
                holes.add(f);
            }
            else {
                obstruction |= central;
            }
            if (parts.size()+holes.size()>256) {
                throw new IllegalArgumentException("候选过多，请检查比例和背景。");
            }
        }
        Feature target = null;
        for (Feature f : parts) {
            if (Math.hypot((f.x-w*.5)*sx,(f.y-h*.5)*sy) <= (p.micro ? .40 : .75)) {
                if (target != null) {
                    throw new IllegalArgumentException("中心附近有多个候选，请分开元件并重新对准。");
                }
                target = f;
            }
        }
        if (target == null || obstruction) {
            throw new IllegalArgumentException("中心无唯一清晰元件。检查空穴、遮挡、反光与比例，不选邻料。");
        }
        double pitch = pitch(parts,target,sx,sy);
        List<Feature> pair = new ArrayList<>();
        if (p.tape) {
            double best = Double.POSITIVE_INFINITY;
            for (Feature a : holes) {
                for (Feature b : holes) {
                    double x=(a.x-b.x)*sx,y=(a.y-b.y)*sy,d=Math.hypot(x,y);
                    if (!near(d,4,.18)) {
                        continue;
                    }
                    double u=((a.x+b.x)/2-target.x)*sx,v=((a.y+b.y)/2-target.y)*sy;
                    double along=Math.abs(u*x+v*y)/d, across=Math.abs(u*y-v*x)/d;
                    if (near(across,3.5,.45) && along<=2.25 && along<best) {
                        best = along;
                        pair = List.of(a,b);
                    }
                }
            }
            if (pair.isEmpty()) {
                throw new IllegalArgumentException("未确认 8 mm 料带的成对定位孔，请保留孔列和目标入镜。");
            }
        }
        if (p.micro) {
            target=MicroEdges.refine(gray,w,h,p,target);
        }
        return new Reading(target,pair,(target.x-w*.5)*sx,(h*.5-target.y)*sy,pitch,cut,sx,sy);
    }

    public static void checkSize(int w, int h) {
        if (w<64 || h<64 || w>5000 || h>5000 || (long)w*h>6000000) {
            throw new IllegalArgumentException("图像尺寸不支持，要求每边 64 至 5000 像素，最多 600 万像素。");
        }
    }

    public static String format(double value) {
        return String.format(Locale.ROOT,"%.4f",value);
    }
}
