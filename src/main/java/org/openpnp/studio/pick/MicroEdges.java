// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.util.ArrayList;
import java.util.List;
import org.openpnp.studio.pick.PickVision.Feature;

/** Opposite edge midpoints are insensitive to uniform mask growth. Physical coordinates, Y up. */
final class MicroEdges {
    private final byte[] gray;
    private final int w,h;
    private final PickProfile p;
    private final double x,y;
    private final boolean shortCore;

    private MicroEdges(byte[] gray,int w,int h,PickProfile p,Feature f) {
        this.gray=gray;
        this.w=w;
        this.h=h;
        this.p=p;
        shortCore=f.length<.81;
        x=f.x*p.sx;
        y=-f.y*p.sy;
    }

    private double sample(double u,double v) {
        double a=u/p.sx-.5, b=-v/p.sy-.5;
        if (a<0 || b<0 || a>=w-1 || b>=h-1) {
            throw new IllegalArgumentException("0402 边缘超出画面。");
        }
        int i=(int)a+w*(int)b;
        double dx=a-(int)a, dy=b-(int)b;
        return (1-dy)*((gray[i]&255)*(1-dx)+(gray[i+1]&255)*dx)
                +dy*((gray[i+w]&255)*(1-dx)+(gray[i+w+1]&255)*dx);
    }

    // Average along the tangent and apply a symmetric binomial filter along the normal.
    // Only short cores need this extra support for weak metal-to-tape contrast.
    private double profile(double cx,double cy,double nx,double ny,double d) {
        double u=cx+nx*d, v=cy+ny*d;
        if (!shortCore) {
            return sample(u,v);
        }
        double sum=0;
        for (int k=-2;k<=2;k++) {
            double a=u-ny*k*.012, b=v+nx*k*.012;
            double dx=nx*.012, dy=ny*.012;
            sum+=6*sample(a,b)+4*(sample(a+dx,b+dy)+sample(a-dx,b-dy))
                    +sample(a+2*dx,b+2*dy)+sample(a-2*dx,b-2*dy);
        }
        return sum/80;
    }

    // First moment of a contrast transition along the outward normal, sampled at <= half a pixel.
    private double edge(double cx,double cy,double nx,double ny,double radius) {
        double span=.08;
        int count=(int)Math.ceil(4*span/Math.min(p.sx,p.sy));
        double initial=profile(cx,cy,nx,ny,radius-span);
        double prev=initial, sum=0, moment=0;
        for (int i=1;i<=count;i++) {
            double d=radius-span+2*span*i/count;
            double next=profile(cx,cy,nx,ny,d);
            double change=Math.max(0,p.dark ? next-prev : prev-next);
            sum+=change;
            moment+=change*(d-span/count);
            prev=next;
        }
        double strength=p.dark ? prev-initial : initial-prev;
        if (strength<30 || strength<sum*.70) {
            return Double.NaN;
        }
        return moment/sum;
    }

    // A short binary core cannot establish the length. Check each end independently
    // on the original intensities, including the boundary between metal and tape.
    private void checkTerminals(double c,double s) {
        for (int sign : new int[]{-1,1}) {
            int support=0;
            for (int i=-6;i<=6;i++) {
                double cx=x-s*i*.021, cy=y+c*i*.021;
                double a=c*sign,b=s*sign;
                double core=sample(cx+a*.22,cy+b*.22);
                double cap=sample(cx+a*.423,cy+b*.423);
                double outside=sample(cx+a*.57,cy+b*.57);
                if (cap-core>=45 && outside-cap>=30) {
                    support++;
                }
            }
            if (support<10) {
                throw new IllegalArgumentException("0402 短轮廓缺少清晰的双端边缘，无法确认元件长度。");
            }
        }
    }

    private static final class Axis {
        double shift,size,slope;
    }

    // Normal (nx,ny), tangent (-ny,nx). Ignore corners and require support on both halves.
    private Axis scan(double nx,double ny,double size,double side) {
        List<Double> offsets=new ArrayList<>(), mids=new ArrayList<>(), widths=new ArrayList<>();
        for (int i=-8;i<=8;i++) {
            double t=side*i*.04;
            double cx=x-ny*t, cy=y+nx*t;
            double pos=edge(cx,cy,nx,ny,size/2);
            double neg=edge(cx,cy,-nx,-ny,size/2);
            if (Math.abs(pos+neg-size)<=size*.12) {
                offsets.add(t);
                mids.add((pos-neg)/2);
                widths.add(pos+neg);
            }
        }
        if (mids.size()<12) {
            throw new IllegalArgumentException("0402 对边不清晰，请检查端头反光、遮挡与对焦。");
        }
        List<Double> slopes=new ArrayList<>();
        for (int i=0;i<mids.size();i++) {
            for (int j=i+1;j<mids.size();j++) {
                double delta=offsets.get(j)-offsets.get(i);
                if (delta>=side*.25) {
                    slopes.add((mids.get(j)-mids.get(i))/delta);
                }
            }
        }
        Axis axis=new Axis();
        axis.slope=HeightFit.median(slopes);
        axis.size=HeightFit.median(widths);
        List<Double> centers=new ArrayList<>();
        for (int i=0;i<mids.size();i++) {
            centers.add(mids.get(i)-axis.slope*offsets.get(i));
        }
        axis.shift=HeightFit.median(centers);
        int support=0;
        for (int i=0;i<mids.size();i++) {
            if (Math.abs(centers.get(i)-axis.shift)<=.012 && Math.abs(widths.get(i)-axis.size)<=.024) {
                support++;
            }
        }
        if (support<12 || Math.abs(axis.shift)>.04 || Math.abs(axis.slope)>.08) {
            throw new IllegalArgumentException("0402 轮廓不稳定，请复核外形、遮挡和标尺。");
        }
        return axis;
    }

    static Feature refine(byte[] gray,int w,int h,PickProfile p,Feature seed) {
        MicroEdges image=new MicroEdges(gray,w,h,p,seed);
        double a=Math.toRadians(seed.angle);
        double c=Math.cos(a), s=Math.sin(a);
        if (image.shortCore) {
            image.checkTerminals(c,s);
        }
        Axis across=image.scan(-s,c,p.width,p.length);
        Axis along=image.scan(c,s,p.length,p.width);
        if (Math.abs(across.slope-along.slope)>.04) {
            throw new IllegalArgumentException("0402 两组边的方向不一致，请检查反光和轮廓。");
        }
        double u=(along.shift+along.slope*across.shift)/(1+along.slope*across.slope);
        double v=across.shift-across.slope*u;
        double x=image.x+c*u-s*v, y=image.y+s*u+c*v;
        if (Math.hypot(x-w*p.sx/2,y+h*p.sy/2)>.4) {
            throw new IllegalArgumentException("请将 0402 元件移至画面中心附近再测。");
        }
        double angle=PickVision.axis(seed.angle-Math.toDegrees(Math.atan(across.slope)));
        return new Feature(x/p.sx,-y/p.sy,angle,along.size,across.size,seed.fill);
    }
}
